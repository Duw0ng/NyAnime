package com.duwongsoftware.nyanime.escritorio.ui

import com.duwongsoftware.nyanime.idioma.tr
import android.util.Log
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.rememberWindowState
import com.duwongsoftware.nyanime.api.EpisodioFuente
import com.duwongsoftware.nyanime.api.Fuente
import com.duwongsoftware.nyanime.api.Servidor
import com.duwongsoftware.nyanime.escritorio.transmision.SesionTransmision
import com.duwongsoftware.nyanime.escritorio.transmision.VideoParaTV
import com.duwongsoftware.nyanime.escritorio.nucleo.*
import com.duwongsoftware.nyanime.remoto.Aparato
import com.duwongsoftware.nyanime.remoto.Ordenes
import com.duwongsoftware.nyanime.salas.ClienteSala
import com.duwongsoftware.nyanime.salas.Medio
import com.duwongsoftware.nyanime.salas.PruebaWeb
import com.duwongsoftware.nyanime.salas.Sincronizador
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collectLatest
import java.awt.Desktop
import java.awt.FileDialog
import java.awt.GraphicsEnvironment
import java.awt.MouseInfo
import java.awt.Rectangle
import java.awt.Toolkit
import java.io.File
import java.net.URI

private sealed interface Fase {
    data class Buscando(val mensaje: String) : Fase
    data object Viendo : Fase
    data class Falla(val mensaje: String) : Fase
}

/**
 * Todo lo que pasa mientras se mira un episodio: qué episodio es, en qué servidor, por dónde va.
 * Está separado de la pantalla para poder mostrar el mismo video en la ventana normal o en la de
 * pantalla completa sin cortarlo.
 */
private class SesionReproductor(
    val p: Pantalla.Reproducir,
    val fuente: Fuente,
    private val alcance: CoroutineScope,
    private val nav: Navegacion
) {
    var indice by mutableStateOf(p.indice)
    var fase by mutableStateOf<Fase>(Fase.Buscando(tr("Buscando el video…")))
    var video by mutableStateOf<VideoExtraido?>(null)
    val saltear = mutableSetOf<String>()
    var intento by mutableStateOf(0)
    var tiempo by mutableStateOf(0L)
    var duracion by mutableStateOf(0L)
    var reproduciendo by mutableStateOf(false)
    var volumen by mutableStateOf(Ajustes.numero("volumen", 100).toInt())
    var controles by mutableStateOf(true)
    var ultimoMovimiento by mutableStateOf(System.currentTimeMillis())
    /** Ventanas o menús abiertos desde los controles (transmitir, crear sala, servidores): mientras haya, no se esconden. */
    var ventanasAbiertas by mutableStateOf(0)
    var arrastrando by mutableStateOf<Float?>(null)
    var pantallaCompleta by mutableStateOf(false)
    private var vistoMarcado = -1

    val episodio: EpisodioFuente get() = p.episodios[indice]

    /** Lo que se manda a la tele: el mismo video, desde el minuto donde va en la PC. */
    fun paraTV(): VideoParaTV? = video?.let { v ->
        VideoParaTV(
            url = v.url, encabezados = v.encabezados, esHls = v.esHls,
            titulo = tr("{0} - Episodio {1}", p.tituloAnime, episodio.numero),
            imagen = p.imagen.ifBlank { null },
            posicionMs = vlc.tiempo,
            linkEpisodio = episodio.urlEpisodio,
            nombreAnime = p.tituloAnime,
            capitulo = tr("Episodio {0}", episodio.numero),
            fuenteId = fuente.id, urlAnime = p.urlAnime, imagenAnime = p.imagen,
            episodios = p.episodios, indice = indice
        )
    }
    val haySiguiente get() = indice + 1 < p.episodios.size

    val vlc: VideoVlc = VideoVlc(object : VideoVlc.Eventos {
        override fun alEmpezar() {
            alcance.launch {
                fase = Fase.Viendo
                ponerVelocidad()
            }
        }
        override fun alTerminar() {
            alcance.launch {
                // Si "termina" enseguida es que el servidor no mandó el video: se trata como falla
                if (fase is Fase.Viendo && tiempo > 5_000) { if (sincroActivo == null) alFinal() } else fallo()
            }
        }
        override fun alFallar() { alcance.launch { fallo() } }
    }).also { it.volumen = volumen }

    /** Botones de saltar opening/ending y la cuenta para el siguiente episodio. */
    val asistente = AsistenteReproductor(alcance, p.tituloAnime, p.urlAnime, irA = { irA(it) }, alSiguiente = { siguiente() })

    /** El video llegó al final y se quedó ahí (el usuario no quiso pasar al siguiente): para seguir hay que abrirlo de nuevo. */
    private var terminado = false

    private fun alFinal() {
        if (haySiguiente && (asistente.cancelada || !Ajustes.booleano("auto_siguiente", true))) {
            terminado = true
            asistente.ocultar()
            mostrarControles()
        } else siguiente()
    }

    /** Vuelve a abrir el mismo video en [ms] después de que terminó. */
    private fun reabrir(ms: Long) {
        val v = video ?: return
        terminado = false
        pistasElegidas = false
        fase = Fase.Buscando(tr("Abriendo {0}…", v.servidor))
        abrir(v, ms)
        asistente.empezar(episodio.numero)
    }

    /** Este video se está volviendo a probar sin la placa de video. */
    private var sinGpu = false
    private var falloContado = false
    private var abiertoDesde = 0L
    private var linkLocal = ""

    private fun abrir(v: VideoExtraido, desde: Long) {
        abiertoDesde = desde
        linkLocal = ProxyVideo.registrar(v)
        vlc.reproducir(linkLocal, desde, gpu = AceleradorVideo.activo && !sinGpu)
    }

    /** Falló con la placa de video: antes de cambiar de servidor se prueba el mismo con el procesador. */
    private fun probarSinGpu(v: VideoExtraido) {
        Log.w("Reproductor", "Falló con la placa de video: se prueba con el procesador")
        sinGpu = true
        pistasElegidas = false
        fase = Fase.Buscando(tr("Abriendo {0} con el procesador…", v.servidor))
        abrir(v, maxOf(abiertoDesde, if (vlc.hayImagen) tiempo else 0L))
    }

    private fun fallo() {
        val v = video ?: return
        if (vlc.conGpu) { probarSinGpu(v); return }
        Log.w("Reproductor", "VLC no pudo reproducir ${v.servidor}: se prueba otro")
        saltear += v.clave
        if (v.clave != Descargas.CLAVE) ServidorPreferido.olvidar(fuente.id)
        intento++
    }

    fun siguiente() {
        if (!haySiguiente) { if (sincroActivo == null) salir(); return }
        cambiarEpisodio(indice + 1)
    }

    fun anterior() {
        if (indice > 0) cambiarEpisodio(indice - 1)
    }

    /** Cambia de episodio; en una sala se le pide a la sala (y el cambio llega para todos, este equipo incluido). */
    fun cambiarEpisodio(i: Int) {
        if (i !in p.episodios.indices) return
        if (SalaActiva.activa && SalaActiva.sala != null) {
            SalaActiva.ponerEpisodio(medioDe(i))
            return
        }
        asistente.parar()
        indice = i
        saltear.clear()
    }

    // ------------------------------------------------------------ salas

    fun medioDe(i: Int): Medio = SalaActiva.medioDe(fuente, p.urlAnime, p.tituloAnime, p.imagen, p.episodios[i])

    /** El que mantiene este reproductor al mismo minuto que la sala (null si no hay sala). */
    var sincro by mutableStateOf<Sincronizador?>(null)
        private set
    private var sincroDe: ClienteSala? = null

    /** El sincronizador, solo si este equipo está viendo lo mismo que la sala. */
    val sincroActivo: Sincronizador? get() = sincro?.takeIf { it.enSincronia }

    /** true si hay sala pero está viendo otra cosa (por ejemplo, el usuario abrió otro anime sin permiso). */
    val salaEnOtraCosa: Boolean get() {
        val m = SalaActiva.medio ?: return false
        return SalaActiva.activa && m.urlEpisodio != episodio.urlEpisodio
    }

    private val adaptador = object : Sincronizador.Reproductor {
        override val posicion: Long get() = vlc.tiempo
        override val duracion: Long get() = vlc.duracion
        override val reproduciendo: Boolean get() = vlc.reproduciendo
        override val cargando: Boolean get() = vlc.cargando || fase !is Fase.Viendo || !vlc.estable
        override fun play() { vlc.play() }
        override fun pausa() { vlc.pausa() }
        override fun irA(ms: Long) { vlc.irA(ms) }
        override fun velocidad(v: Float) { vlc.velocidad(v) }
    }

    /** Se llama cuando cambia la conexión con la sala. */
    fun conectarSala(c: ClienteSala?) {
        if (c === sincroDe) return
        sincroDe = c
        velocidad = 1f // en una sala todos van a la misma velocidad
        vlc.velocidad(1f)
        sincro = c?.let { Sincronizador(it, adaptador) }
        if (video != null) sincro?.episodioCargado = episodio.urlEpisodio
    }

    /** La sala cambió de episodio: si es de este anime, se cambia acá (si es de otro anime, lo abre SeguirSala). */
    fun seguirSala() {
        val m = SalaActiva.medio ?: return
        if (m.urlAnime != p.urlAnime) return
        val i = p.episodios.indexOfFirst { it.urlEpisodio == m.urlEpisodio }
        if (i >= 0 && i != indice) { indice = i; saltear.clear() }
    }

    /** Este equipo abrió un episodio que la sala no está viendo: si tiene permiso, pasa a verlo toda la sala. */
    fun proponerALaSala() {
        val sala = SalaActiva.sala ?: return
        if (sala.medio?.urlEpisodio == episodio.urlEpisodio) return
        if (SalaActiva.puedoControlar) SalaActiva.ponerEpisodio(medioDe(indice))
    }

    /** Los servidores de este episodio, para probarlos en la página web de la sala. */
    fun servidoresParaWeb(): () -> List<PruebaWeb.Servidor> {
        val f = fuente; val url = episodio.urlEpisodio; val v = video
        return { ResolverEpisodio.servidoresParaWeb(f, url, v) }
    }

    /** Deja la página web al día: la lista para elegir y, si está activado, el video de este episodio. */
    fun atenderWeb() {
        val c = SalaActiva.cliente ?: return
        if (salaEnOtraCosa) return
        c.ofrecerEpisodios(p.urlAnime, p.episodios.map { it.numero })
        if (SalaActiva.webAutomatica && video != null) SalaActiva.videoWeb.revisar(c, episodio.urlEpisodio, servidoresParaWeb())
    }

    /** Desde la web eligieron un episodio. */
    fun elegidoDesdeLaWeb(urlAnime: String, numero: Int) {
        if (urlAnime != p.urlAnime || !SalaActiva.puedoControlar) return
        val i = p.episodios.indexOfFirst { it.numero == numero }
        if (i >= 0 && i != indice) SalaActiva.ponerEpisodio(medioDe(i))
    }

    private fun sinPermiso() = SalaActiva.avisar(tr("Solo el anfitrión (o quien tenga permiso) puede controlar el video"), true)

    /** Play/pausa del usuario: en una sala pasa por la sala para que lo vean todos. */
    fun alternarPausa() {
        val sc = sincroActivo
        if (terminado && sc == null) reabrir(0) else if (sc == null) vlc.alternarPausa() else if (!sc.usuarioAlternarPausa()) sinPermiso()
    }

    fun irA(ms: Long) {
        if (!vlc.estable) return // recién arrancando: saltar ahora puede cerrar VLC (ver VideoVlc.estable)
        val destino = ms.coerceAtLeast(0)
        val sc = sincroActivo
        if (terminado && sc == null) { reabrir(destino); return }
        if (sc == null) vlc.irA(destino) else if (!sc.usuarioIrA(destino)) { sinPermiso(); return }
        tiempo = destino
    }

    fun saltar(ms: Long) = irA(vlc.tiempo + ms)

    var panelSala by mutableStateOf(SalaActiva.activa)

    fun salir() {
        pantallaCompleta = false
        ventanaChica?.let {
            // Se esconde ya: si la ventana de la app está minimizada, Compose puede tardar en sacarla
            guardarAlCerrar()
            vlc.detener()
            it.isVisible = false
        }
        nav.cerrarVideo()
    }

    // ------------------------------------------------------------ ventana chica

    /** true si se está viendo en la ventana chica siempre visible. */
    val chica: Boolean get() = nav.chica != null
    var ventanaChica: androidx.compose.ui.awt.ComposeWindow? = null

    /** Cuánto se ve la ventana chica, de 20 a 100. */
    var opacidadChica by mutableStateOf(Ajustes.numero("chica_opacidad", 100).toInt().coerceIn(20, 100))
    /** true: los clicks pasan a lo que está atrás de la ventana chica. */
    var atravesar by mutableStateOf(false)

    fun achicar() {
        pantallaCompleta = false
        panelSala = false
        nav.achicar()
    }

    fun agrandar() {
        // Primero vuelve la ventana de la app, por si estaba minimizada
        com.duwongsoftware.nyanime.escritorio.EnlacesSala.alMostrar?.invoke()
        nav.agrandar()
    }

    // ------------------------------------------------------------ velocidad, audio y subtítulos

    var velocidad by mutableStateOf(1f)
        private set

    private fun ponerVelocidad() { if (sincro == null) vlc.velocidad(velocidad) }

    fun cambiarVelocidad(v: Float) {
        if (sincro != null) { SalaActiva.avisar(tr("En una sala todos van a la misma velocidad"), true); return }
        velocidad = v
        vlc.velocidad(v)
    }

    /** Lo que se eligió, por nombre, para que siga igual en los episodios siguientes. */
    private var audioElegido: String? = null
    private var subtitulosElegidos: String? = null
    private var pistasElegidas = false

    fun elegirAudio(pista: VideoVlc.Pista) { audioElegido = pista.nombre; vlc.pistaAudio = pista.id }

    /** null = sin subtítulos. */
    fun elegirSubtitulos(pista: VideoVlc.Pista?) { subtitulosElegidos = pista?.nombre ?: ""; vlc.pistaSubtitulos = pista?.id ?: -1 }

    private fun ponerPistas() {
        audioElegido?.let { n -> vlc.pistasAudio.firstOrNull { it.nombre == n }?.let { if (it.id != vlc.pistaAudio) vlc.pistaAudio = it.id } }
        subtitulosElegidos?.let { n ->
            if (n.isEmpty()) vlc.pistaSubtitulos = -1
            else vlc.pistasSubtitulos.firstOrNull { it.nombre == n }?.let { if (it.id != vlc.pistaSubtitulos) vlc.pistaSubtitulos = it.id }
        }
    }

    // ------------------------------------------------------------ capturas y clips

    val sePuedeCapturar: Boolean get() = fase is Fase.Viendo && !enLaTele && vlc.hayImagen

    fun capturar() {
        if (sePuedeCapturar) Capturas.captura(vlc.captura(), p.tituloAnime, episodio.numero, vlc.tiempo)
    }

    /** Guarda los últimos [segundos] que se vieron. */
    fun guardarClip(segundos: Int) {
        if (!sePuedeCapturar) return
        val hasta = if (terminado) duracion else vlc.tiempo
        Capturas.clip(linkLocal, vlc.cuadro?.height ?: 0, p.tituloAnime, episodio.numero, hasta - segundos * 1000L, hasta)
    }

    // ------------------------------------------------------------ teclas multimedia

    fun teclaMultimedia(t: TeclasMultimedia.Tecla) {
        if (enLaTele) { // lo que se ve es la tele: se controla esa, sin arrancar el video también en la PC
            alcance.launch {
                runCatching {
                    when (t) {
                        TeclasMultimedia.Tecla.PAUSA -> SesionTransmision.alternarPausa()
                        TeclasMultimedia.Tecla.SIGUIENTE -> SesionTransmision.siguiente()
                        else -> {}
                    }
                }
            }
            return
        }
        when (t) {
            TeclasMultimedia.Tecla.PAUSA -> alternarPausa()
            TeclasMultimedia.Tecla.SIGUIENTE -> if (haySiguiente) siguiente()
            TeclasMultimedia.Tecla.ANTERIOR -> anterior()
            TeclasMultimedia.Tecla.DETENER -> if (vlc.reproduciendo) alternarPausa()
        }
        mostrarControles()
    }

    // ------------------------------------------------------------ el celular como control remoto

    /** Lo que ve y puede hacer el celular. Lo llaman desde otro hilo. */
    val aparato = object : Aparato {
        override fun estado(): org.json.JSONObject {
            val tele = enLaTele
            val f = fase
            return org.json.JSONObject().put("viendo", true).put("titulo", p.tituloAnime).put("episodio", episodio.numero).put("total", p.episodios.size)
                .put("imagen", p.imagen).put("tele", tele).put("hayAnterior", indice > 0).put("haySiguiente", haySiguiente)
                .put("posicion", if (tele) SesionTransmision.posicionTele else tiempo).put("duracion", if (tele) SesionTransmision.duracionTele else duracion)
                .put("reproduciendo", if (tele) !SesionTransmision.enPausa else reproduciendo)
                .put("mensaje", if (tele) "" else when (f) { is Fase.Buscando -> f.mensaje; is Fase.Falla -> f.mensaje; Fase.Viendo -> "" })
                .put("saltar", if (tele) "" else asistente.salto?.texto.orEmpty())
                .also { if (!tele) it.put("volumen", volumen) }
        }

        override fun orden(orden: String, numero: Long) {
            alcance.launch { runCatching { cumplir(orden, numero) }.onFailure { if (it is CancellationException) throw it } }
        }
    }

    private suspend fun cumplir(orden: String, numero: Long) {
        if (enLaTele) {
            when (orden) {
                Ordenes.PAUSA -> SesionTransmision.alternarPausa()
                Ordenes.SIGUIENTE -> if (haySiguiente) SesionTransmision.siguiente()
                Ordenes.MOVER -> SesionTransmision.mover(numero)
                Ordenes.IR -> SesionTransmision.irA(numero.coerceAtLeast(0))
                Ordenes.VOLUMEN -> SesionTransmision.volumen(numero > 0)
            }
            return
        }
        when (orden) {
            Ordenes.PAUSA -> alternarPausa()
            Ordenes.SIGUIENTE -> if (haySiguiente) siguiente()
            Ordenes.ANTERIOR -> anterior()
            Ordenes.MOVER -> saltar(numero.coerceIn(-600_000, 600_000))
            Ordenes.IR -> irA(if (duracion > 0) numero.coerceIn(0, duracion) else numero)
            Ordenes.VOLUMEN -> cambiarVolumen(volumen + numero.coerceIn(-20, 20).toInt())
            Ordenes.SALTAR -> asistente.saltar()
            Ordenes.PANTALLA -> if (chica) agrandar() else pantallaCompleta = !pantallaCompleta
        }
        mostrarControles()
    }

    fun mostrarControles() { controles = true; ultimoMovimiento = System.currentTimeMillis() }

    private var ultimoLugar: Offset? = null

    /** El mouse se movió de verdad: a veces llega un aviso sin movimiento, cuando cambia lo que tiene abajo. */
    fun mouseMovido(e: PointerEvent) {
        val lugar = e.changes.firstOrNull()?.position ?: return
        if (lugar == ultimoLugar) return
        ultimoLugar = lugar
        mostrarControles()
    }

    /** true si hay que mostrar los controles (y el mouse) aunque no se mueva: en pausa, cargando o con un error. */
    val controlesFijos: Boolean get() = fase !is Fase.Viendo || !reproduciendo

    fun cambiarVolumen(v: Int) {
        volumen = v.coerceIn(0, 150)
        vlc.volumen = volumen
        Ajustes.poner("volumen", volumen)
    }

    fun reproducirVideo(v: VideoExtraido) {
        video = v
        fase = Fase.Buscando(tr("Abriendo {0}…", v.servidor))
        val h = Biblioteca.historialDe(p.urlAnime)
        // Sigue donde quedó (en la PC o en la tele); si ya estaba casi terminado, empieza de nuevo
        val enLaSala = sincro != null && SalaActiva.medio?.urlEpisodio == episodio.urlEpisodio
        val desde = when {
            enLaSala -> SalaActiva.cliente?.posicionEsperada() ?: 0L
            h != null && h.urlEpisodio == episodio.urlEpisodio && h.posicionMs > 5_000 &&
                (h.duracionMs <= 0 || h.progreso < 0.95f) -> h.posicionMs
            else -> 0L
        }
        pistasElegidas = false
        sinGpu = false
        falloContado = false
        abrir(v, desde)
        sincro?.episodioCargado = episodio.urlEpisodio
        terminado = false
        asistente.empezar(episodio.numero)
        guardar(desde, h?.duracionMs ?: 0)
    }

    /** Id de la otra web en la que se está viendo, o null si es la de siempre. */
    @Volatile var webElegida: String? = null

    private fun enOtrasWebs(ep: EpisodioFuente, webs: List<Fuente>): VideoExtraido? =
        buscarEn(webs, ep) { fase = Fase.Buscando(tr("Buscando en {0}…", it)) }

    /** El episodio en la primera de [webs] que lo tenga y funcione. Usa la red. */
    fun buscarEn(webs: List<Fuente>, ep: EpisodioFuente, alProbar: (String) -> Unit): VideoExtraido? =
        OtraWeb.video(fuente, p.urlAnime, p.tituloAnime, ep.numero, p.episodios.size, saltear.toSet(), webs, alProbar)
            ?.let { (f, v) -> webElegida = f.id; v }

    /** Busca el video del episodio (o vuelve a buscar otro servidor si el anterior falló). */
    suspend fun buscar() {
        vlc.detener()
        asistente.parar()
        terminado = false
        video = null
        sincro?.episodioCargado = null
        val ep = episodio
        fase = Fase.Buscando(if (intento == 0) tr("Buscando el video del episodio {0}…", ep.numero) else tr("Ese servidor falló, probando otro…"))
        val v = withContext(Dispatchers.IO) {
            // Si ya se está viendo en otra web (falló la de siempre o se eligió a mano), se empieza por ella
            webElegida?.takeIf { Descargas.CLAVE in saltear || Descargas.videoDe(ep.urlEpisodio) == null }?.let { id -> enOtrasWebs(ep, OtraWeb.otras(fuente).filter { it.id == id }) }
                ?: runCatching {
                    ResolverEpisodio.resolver(fuente, ep.urlEpisodio, saltear) { nombre -> fase = Fase.Buscando(tr("Probando {0}…", nombre)) }
                }.getOrNull()?.also { webElegida = null }
                ?: if (OtraWeb.activa) enOtrasWebs(ep, OtraWeb.otras(fuente)) else null
        }
        if (v == null) fase = Fase.Falla((if (OtraWeb.activa && Fuentes.todas.size > 1) tr("No se encontró ningún servidor que funcione, tampoco en tus otras webs.")
            else tr("No se encontró ningún servidor que funcione para este episodio.")) +
            (if (Descargas.CLAVE in saltear) tr(" El archivo descargado tampoco se pudo abrir: borralo y volvé a descargarlo.") else ""))
        else reproducirVideo(v)
    }

    /** Si en 30 s no arrancó, se prueba otro servidor. */
    suspend fun vigilarArranque(v: VideoExtraido) {
        delay(30_000)
        if (fase !is Fase.Viendo && video == v) { saltear += v.clave; intento++ }
    }

    /** Actualiza tiempo/duración, esconde los controles y guarda el progreso. */
    private var pendienteMs = 0L

    /** Para las estadísticas: tiempo mirando de verdad, sin contar pausas ni cargas. */
    private fun contarTiempo(ms: Long) {
        val tele = enLaTele
        if (if (tele) !SesionTransmision.enPausa && SesionTransmision.posicionTele > 0 else fase is Fase.Viendo && reproduciendo && !terminado) pendienteMs += ms
        if (pendienteMs < 5_000) return
        val listo = pendienteMs
        pendienteMs = 0
        val n = episodio.numero
        val t = if (tele) SesionTransmision.posicionTele else tiempo
        val d = if (tele) SesionTransmision.duracionTele else duracion
        val acompanado = SalaActiva.activa && !salaEnOtraCosa && (SalaActiva.sala?.miembros?.size ?: 0) > 1
        alcance.launch(Dispatchers.IO) {
            MisEstadisticas.sumar(p.urlAnime, p.tituloAnime, p.imagen, listo)
            if (java.time.LocalTime.now().hour in 2..4) Logros.marcar("buho")
            if (acompanado) Logros.marcar("sala")
            if (d > 0 && t > d * 0.85) {
                MisEstadisticas.terminado(p.urlAnime, p.tituloAnime, p.imagen, n)
                MisListas.listas.alTerminar(p.urlAnime)
            }
        }
    }

    suspend fun seguir() {
        var vueltas = 0
        var antes = System.nanoTime()
        while (currentCoroutineContext().isActive) {
            delay(250)
            val ahora = System.nanoTime()
            contarTiempo(((ahora - antes) / 1_000_000).coerceIn(0, 2_000)) // más que eso: la PC estuvo suspendida
            antes = ahora
            if (vueltas % 2 == 0 && !enLaTele) runCatching { sincro?.revisar() }
            if (arrastrando == null) tiempo = vlc.tiempo
            duracion = vlc.duracion
            val andaba = reproduciendo
            reproduciendo = vlc.reproduciendo
            SincroPC.viendo = reproduciendo || (enLaTele && !SesionTransmision.enPausa)
            // Al pausar se manda enseguida el minuto, por si se sigue en el celular
            if (andaba && !reproduciendo && !enLaTele && !terminado && tiempo > 0 && duracion > 0) { guardar(tiempo, duracion); SincroPC.pedir(3_000) }
            if (!pistasElegidas && fase is Fase.Viendo && vlc.estable) {
                pistasElegidas = true
                ponerPistas()
                if (sinGpu && !falloContado) { falloContado = true; AceleradorVideo.falloLaPlaca() } // con el procesador anduvo
            }
            AceleradorVideo.revisar()
            if (vlc.conGpu) {
                // Suena pero no hay imagen: la placa no pudo
                val v = video
                if (v != null && fase is Fase.Viendo && !vlc.hayImagen && reproduciendo && vlc.tiempo - abiertoDesde > 10_000) probarSinGpu(v)
            }
            if (enLaTele) asistente.ocultar()
            else if (fase is Fase.Viendo && video != null && !terminado && arrastrando == null && vlc.estable) {
                asistente.revisar(tiempo, duracion, reproduciendo, controles, haySiguiente, enSala = SalaActiva.activa)
            }
            if (reproduciendo && ventanasAbiertas == 0 && System.currentTimeMillis() - ultimoMovimiento > 3000) controles = false
            if (vueltas % 4 == 0) contarEnDiscord()
            if (++vueltas % 20 == 0 && reproduciendo && !enLaTele) {
                guardar(tiempo, duracion)
                if (vistoMarcado != indice && duracion > 0 && tiempo > duracion * 0.85) {
                    vistoMarcado = indice
                    val n = episodio.numero
                    withContext(Dispatchers.IO) { Biblioteca.marcar(p.urlAnime, listOf(n), true, p.tituloAnime) }
                }
            }
        }
    }

    private fun contarEnDiscord() {
        if (!Ajustes.booleano(DiscordEstado.ACTIVO, false)) { DiscordEstado.poner(null); return }
        if (fase !is Fase.Viendo || duracion <= 0) return // entre un episodio y otro queda el anterior
        val sala = if (Ajustes.booleano(DiscordEstado.CON_SALA, false) && SalaActiva.activa && !SalaActiva.esLocal) SalaActiva.linkInvitacion() else null
        DiscordEstado.poner(DiscordEstado.Viendo(p.tituloAnime, episodio.numero, p.episodios.size, p.imagen, tiempo, duracion,
            reproduciendo, velocidad, enLaTele, sala))
    }

    /** Mientras este anime se ve en la tele, el que manda el minuto es la tele (no la PC en pausa). */
    val enLaTele: Boolean get() = SesionTransmision.activa && SesionTransmision.video?.urlAnime == p.urlAnime

    fun guardar(t: Long, d: Long) {
        if (enLaTele) return
        val ep = p.episodios.getOrNull(indice) ?: return
        Biblioteca.registrar(EntradaHistorial(p.urlAnime, p.tituloAnime, p.imagen, ep.urlEpisodio, ep.numero, t, d, total = p.episodios.size))
    }

    /**
     * Terminó la transmisión de este anime: la PC queda en el mismo episodio y minuto que la tele.
     * Si la tele pasó a otro episodio, se abre ese; si no, se salta al minuto y queda en pausa.
     */
    fun alVolverDeLaTele() {
        val h = Biblioteca.historialDe(p.urlAnime) ?: return
        val i = p.episodios.indexOfFirst { it.urlEpisodio == h.urlEpisodio }
        if (i < 0) return
        if (i != indice) {
            indice = i // busca el video de ese episodio y arranca donde quedó la tele
        } else if (video != null) {
            val terminado = h.duracionMs > 0 && h.progreso >= 0.95f
            vlc.irA(if (terminado) 0 else h.posicionMs)
            tiempo = h.posicionMs
            if (vlc.reproduciendo) vlc.alternarPausa()
        }
    }

    private var guardado = false

    private fun guardarAlCerrar() {
        if (guardado) return
        guardado = true
        val d = vlc.duracion
        if (!terminado && d > 0) guardar(vlc.tiempo, d) // si ya terminó, VLC informa 0: queda lo último guardado
    }

    fun cerrar() {
        DiscordEstado.poner(null)
        sincro = null
        guardarAlCerrar()
        SincroPC.viendo = false
        SincroPC.pedir(2_000)
        vlc.liberar()
    }
}

/** El reproductor: en la ventana de la app o, en pantalla completa, en una ventana aparte sin bordes. */
@Composable
fun PantallaReproductor(p: Pantalla.Reproducir) {
    val nav = LocalNav.current
    val fuente = remember(p.fuenteId) { Fuentes.porId(p.fuenteId) }
    // El motor se carga en segundo plano al abrir la app; la primera vez tarda, así que si todavía no está se avisa
    val hayMotor by produceState<Boolean?>(if (VideoVlc.listo) VideoVlc.disponible else null) {
        if (value == null) value = withContext(Dispatchers.IO) { VideoVlc.preparar(); VideoVlc.disponible }
    }
    if (hayMotor == null && fuente != null && p.episodios.isNotEmpty()) {
        Column(Modifier.fillMaxSize().padding(48.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            CircularProgressIndicator()
            Spacer(Modifier.height(16.dp))
            Text(tr("Preparando el reproductor…"), color = Colores.texto, fontSize = 16.sp)
            Spacer(Modifier.height(6.dp))
            Text(tr("La primera vez puede tardar unos segundos."), color = Colores.textoSuave, fontSize = 13.sp)
            Spacer(Modifier.height(16.dp))
            OutlinedButton(onClick = { nav.atras() }) { Text(tr("Volver")) }
        }
        return
    }
    if (hayMotor != true || fuente == null || p.episodios.isEmpty()) {
        Column(Modifier.fillMaxSize().padding(48.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Text(
                if (fuente == null) tr("La extensión de este anime ya no está activa.")
                else tr("No se pudo cargar el motor de video de NyAnime. Volvé a instalar la app; si sigue igual, instalá VLC (64 bits) desde videolan.org y abrila de nuevo."),
                color = Colores.texto, fontSize = 16.sp
            )
            Spacer(Modifier.height(16.dp))
            Row {
                if (fuente != null) OutlinedButton(onClick = { runCatching { Desktop.getDesktop().browse(URI("https://www.videolan.org/vlc/")) } }) { Text(tr("Descargar VLC")) }
                Spacer(Modifier.width(12.dp))
                Button(onClick = { nav.atras() }) { Text(tr("Volver")) }
            }
        }
        return
    }

    val alcance = rememberCoroutineScope()
    val s = remember { SesionReproductor(p, fuente, alcance, nav) }
    DisposableEffect(Unit) { onDispose { s.cerrar() } }
    // Con snapshotFlow y no con las claves de LaunchedEffect: si la ventana de la app está minimizada (viendo en la chica),
    // Compose no la vuelve a armar y el siguiente episodio no arrancaría
    LaunchedEffect(Unit) { snapshotFlow { s.indice to s.intento }.collectLatest { s.buscar() } }
    LaunchedEffect(Unit) { snapshotFlow { s.video }.collectLatest { v -> if (v != null) s.vigilarArranque(v) } }
    DisposableEffect(s) {
        val teclas = if (Ajustes.booleano("teclas_multimedia", true)) TeclasMultimedia.escuchar { t -> alcance.launch { s.teclaMultimedia(t) } } else null
        ControlRemoto.aparato = s.aparato
        onDispose {
            teclas?.close()
            if (ControlRemoto.aparato === s.aparato) ControlRemoto.aparato = null
        }
    }
    LaunchedEffect(Unit) { s.seguir() }
    // Salas: conectar el sincronizador, seguir los cambios de episodio y proponer el episodio propio
    val clienteSala = SalaActiva.cliente
    val hayEstadoSala = SalaActiva.sala != null
    LaunchedEffect(clienteSala) { s.conectarSala(clienteSala); if (clienteSala != null) s.panelSala = true }
    LaunchedEffect(SalaActiva.medio?.urlEpisodio) { s.seguirSala() }
    LaunchedEffect(s.indice, hayEstadoSala) { if (hayEstadoSala) s.proponerALaSala() }
    LaunchedEffect(SalaActiva.sala, s.video, s.indice, SalaActiva.webAutomatica) { s.atenderWeb() }
    LaunchedEffect(SalaActiva.pedidoDeLaWeb) {
        SalaActiva.pedidoDeLaWeb?.let { (anime, numero) -> SalaActiva.pedidoDeLaWeb = null; s.elegidoDesdeLaWeb(anime, numero) }
    }
    DisposableEffect(s) { onDispose { SalaActiva.cliente?.retirarEpisodios() } }
    val finSinCola = SalaActiva.finSinCola
    LaunchedEffect(finSinCola) {
        if (finSinCola != null && finSinCola == s.episodio.urlEpisodio) {
            SalaActiva.finSinCola = null
            if (SalaActiva.soyAnfitrion && s.haySiguiente) s.cambiarEpisodio(s.indice + 1)
        }
    }
    // Cuando se deja de transmitir (o la tele se desconecta), la PC sigue donde quedó la tele
    val versionTele = EstadoTransmision.version
    var estabaEnLaTele by remember { mutableStateOf(s.enLaTele) }
    LaunchedEffect(versionTele) {
        val ahora = s.enLaTele
        if (estabaEnLaTele && !ahora) s.alVolverDeLaTele()
        estabaEnLaTele = ahora
    }
    val ventanaApp = LocalVentanaAwt.current
    // Al salir de pantalla completa, el teclado tiene que volver a la ventana de la app
    LaunchedEffect(s.pantallaCompleta) {
        if (!s.pantallaCompleta) {
            delay(150)
            ventanaApp?.toFront()
        }
    }

    if (s.chica) {
        VentanaChica(s, ventanaApp)
    } else if (!s.pantallaCompleta) {
        VistaReproductor(s)
    } else {
        Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
            Text(tr("Reproduciendo en pantalla completa (Esc para salir)"), color = Colores.textoSuave)
        }
        // Ventana sin bordes que tapa todo el monitor donde está la app (también la barra de tareas)
        val monitor = remember {
            (ventanaApp?.graphicsConfiguration?.bounds
                ?: GraphicsEnvironment.getLocalGraphicsEnvironment().defaultScreenDevice.defaultConfiguration.bounds)
        }
        // Ventana común sin bordes del tamaño del monitor y siempre adelante (no la "pantalla completa exclusiva" de
        // Windows: con esa, en algunos equipos la ventana quedaba toda en blanco)
        val estado = rememberWindowState(
            placement = WindowPlacement.Floating,
            position = WindowPosition(monitor.x.dp, monitor.y.dp),
            size = DpSize(monitor.width.dp, monitor.height.dp)
        )
        Window(
            onCloseRequest = { s.pantallaCompleta = false },
            state = estado,
            undecorated = true,
            alwaysOnTop = true,
            resizable = false,
            title = "NyAnime",
            icon = painterResource("icono.png"),
            onPreviewKeyEvent = { AtajosTeclado.atender(it) }
        ) {
            DisposableEffect(window) {
                PantallaCompleta.ventana = window
                onDispose { PantallaCompleta.ventana = null }
            }
            LaunchedEffect(Unit) { window.toFront() }
            TemaNyAnime { VistaReproductor(s) }
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun VistaReproductor(s: SesionReproductor) {
    val foco = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(350); runCatching { foco.requestFocus() } }
    // Si no se pudo ver, se averigua si es la web
    LaunchedEffect(s.fase is Fase.Falla) { if (s.fase is Fase.Falla) Fuentes.porId(s.p.fuenteId)?.let { EstadoWebs.sospecha(it) } }
    val episodio = s.episodio
    DisposableEffect(s) {
        val atajos: (KeyEvent) -> Boolean = { e -> atajo(s, e) }
        AtajosTeclado.manejador = atajos
        onDispose { if (AtajosTeclado.manejador === atajos) AtajosTeclado.manejador = null }
    }

    Row(Modifier.fillMaxSize().background(Color.Black)) {
    Box(
        Modifier.weight(1f).fillMaxHeight().background(Color.Black)
            .focusRequester(foco).focusable()
            .esconderMouse(!s.controles && !s.controlesFijos)
            .onPointerEvent(PointerEventType.Move) { s.mouseMovido(it) }
    ) {
        // El video (un click pausa, doble click cambia a pantalla completa)
        Box(Modifier.fillMaxSize().pointerInput(Unit) {
            detectTapGestures(
                onTap = { s.alternarPausa(); s.mostrarControles(); runCatching { foco.requestFocus() } },
                onDoubleTap = { s.pantallaCompleta = !s.pantallaCompleta }
            )
        }) {
            s.vlc.cuadro?.let { img -> Image(img, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
        }

        when (val f = s.fase) {
            is Fase.Buscando -> Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator()
                Spacer(Modifier.height(14.dp))
                Text(f.mensaje, color = Color.White)
            }
            is Fase.Falla -> Column(Modifier.align(Alignment.Center).widthIn(max = 560.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(f.mensaje, color = Color.White, fontSize = 16.sp)
                Spacer(Modifier.height(14.dp))
                Row {
                    Button(onClick = { s.saltear.clear(); s.intento++ }) { Text(tr("Reintentar")) }
                    Spacer(Modifier.width(10.dp))
                    MenuServidores(s, s.fuente, episodio.urlEpisodio) { v -> s.reproducirVideo(v) }
                    Spacer(Modifier.width(10.dp))
                    OutlinedButton(onClick = { s.salir() }) { Text(tr("Volver")) }
                }
            }
            Fase.Viendo -> {}
        }

        ControlesVisibles(s.controles || s.controlesFijos,
            modifier = Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize()) {
                Row(
                    Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color(0xCC000000), Color.Transparent)))
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { s.salir() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, tr("Volver"), tint = Color.White) }
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f)) {
                        Text(s.p.tituloAnime, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(tr("Episodio {0}", episodio.numero) + (s.video?.let { " · ${it.servidor}" } ?: ""), color = Color(0xFFCCCCCC), fontSize = 13.sp)
                    }
                    MenuServidores(s, s.fuente, episodio.urlEpisodio) { v -> s.reproducirVideo(v) }
                    BotonSala(s)
                    BotonTransmitir(s)
                }

                Column(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xDD000000))))
                        .padding(horizontal = 20.dp, vertical = 12.dp)
                ) {
                    val total = s.duracion.coerceAtLeast(1)
                    val arr = s.arrastrando
                    val posicion = arr ?: (s.tiempo.toFloat() / total).coerceIn(0f, 1f)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(formatoTiempo(if (arr != null) (arr * total).toLong() else s.tiempo), color = Color.White, fontSize = 13.sp)
                        Slider(
                            value = posicion,
                            onValueChange = { s.arrastrando = it; s.mostrarControles() },
                            onValueChangeFinished = {
                                s.arrastrando?.let { s.irA((it * total).toLong()) }
                                s.arrastrando = null
                                runCatching { foco.requestFocus() }
                            },
                            enabled = s.duracion > 0,
                            modifier = Modifier.weight(1f).padding(horizontal = 12.dp),
                            colors = SliderDefaults.colors(thumbColor = Colores.naranja, activeTrackColor = Colores.naranja,
                                inactiveTrackColor = Color(0x55FFFFFF))
                        )
                        Text(formatoTiempo(s.duracion), color = Color.White, fontSize = 13.sp)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        BotonVideo(Icons.Filled.SkipPrevious, tr("Anterior"), s.indice > 0) { s.anterior() }
                        BotonVideo(Icons.Filled.Replay10, "-10 s") { s.saltar(-10_000) }
                        BotonVideo(if (s.reproduciendo) Icons.Filled.Pause else Icons.Filled.PlayArrow, tr("Pausa"), grande = true) { s.alternarPausa() }
                        BotonVideo(Icons.Filled.Forward10, "+10 s") { s.saltar(10_000) }
                        BotonVideo(Icons.Filled.SkipNext, tr("Siguiente"), s.haySiguiente) { s.siguiente() }
                        Spacer(Modifier.width(16.dp))
                        BotonVideo(if (s.volumen == 0) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp, tr("Silenciar")) {
                            s.cambiarVolumen(if (s.volumen == 0) 100 else 0)
                        }
                        Slider(
                            value = s.volumen.toFloat(), onValueChange = { s.cambiarVolumen(it.toInt()) }, valueRange = 0f..150f,
                            modifier = Modifier.width(if (SalaActiva.activa && s.panelSala) 70.dp else 130.dp),
                            colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Color.White,
                                inactiveTrackColor = Color(0x55FFFFFF))
                        )
                        Spacer(Modifier.weight(1f))
                        if (s.haySiguiente && s.duracion > 0 && s.duracion - s.tiempo < 120_000) {
                            Button(onClick = { s.siguiente() }) { Text(tr("Siguiente episodio")) }
                            Spacer(Modifier.width(12.dp))
                        }
                        MenuVelocidad(s)
                        MenuPistas(s)
                        MenuCapturas(s)
                        BotonVideo(Icons.Filled.PictureInPictureAlt, tr("Ventana chica siempre visible")) { s.achicar() }
                        BotonVideo(
                            if (s.pantallaCompleta) Icons.Filled.FullscreenExit else Icons.Filled.Fullscreen,
                            tr("Pantalla completa")
                        ) { s.pantallaCompleta = !s.pantallaCompleta }
                    }
                }
            }
        }

        if (s.fase is Fase.Viendo) BotonesAsistente(s.asistente, s.controles || !s.reproduciendo)

        AvisoCaptura(Modifier.align(Alignment.BottomCenter).padding(bottom = if (s.controles || !s.reproduciendo) 128.dp else 36.dp))

        // Salas: reacciones, avisos y "la sala está viendo otra cosa"
        if (SalaActiva.activa) {
            ReaccionesFlotantes(Modifier.fillMaxSize())
            Column(Modifier.align(Alignment.TopCenter).padding(top = 84.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                if (s.salaEnOtraCosa) SalaActiva.medio?.let { m ->
                    Row(
                        Modifier.clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp)).background(Color(0xDD20242D))
                            .padding(start = 14.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(tr("La sala está viendo {0}", m.descripcion), color = Color.White, fontSize = 14.sp)
                        Spacer(Modifier.width(8.dp))
                        TextButton(onClick = { SalaActiva.irAlMedio++ }) { Text(tr("Ir con la sala")) }
                    }
                }
                AvisosSala(Modifier)
            }
        }
    }
    if (SalaActiva.activa && s.panelSala) {
        val sig = if (s.haySiguiente) s.medioDe(s.indice + 1) else null
        PanelSala(Modifier.width(340.dp).fillMaxHeight(), sig,
            servidoresWeb = if (s.salaEnOtraCosa) null else s.servidoresParaWeb()
        ) { s.panelSala = false }
    }
    }
}

/** AnimatedVisibility común (adentro del Row, Kotlin elegía la versión de RowScope). */
@Composable
private fun ControlesVisibles(visible: Boolean, modifier: Modifier, content: @Composable androidx.compose.animation.AnimatedVisibilityScope.() -> Unit) =
    AnimatedVisibility(visible, modifier, enter = fadeIn(), exit = fadeOut(), content = content)

/**
 * Mientras [abierta] sea true los controles no se esconden. Las ventanas que se abren desde un botón de los controles
 * viven adentro de ellos: si los controles se esconden (3 s sin mover el mouse), la ventana se cierra sola.
 */
@Composable
private fun MantenerControles(s: SesionReproductor, abierta: Boolean) {
    if (abierta) DisposableEffect(s) {
        s.ventanasAbiertas++
        s.mostrarControles()
        onDispose { s.ventanasAbiertas--; s.ultimoMovimiento = System.currentTimeMillis() }
    }
}

/** Botón de salas en la barra de arriba: abre el panel de la sala, o arma una sala con este episodio. */
@Composable
private fun BotonSala(s: SesionReproductor) {
    var crear by remember { mutableStateOf(false) }
    MantenerControles(s, crear)
    val nuevos = SalaActiva.mensajesNuevos
    BadgedBox(badge = {
        if (SalaActiva.activa && !s.panelSala && nuevos > 0) Badge(containerColor = Colores.naranja) { Text(if (nuevos > 9) "9+" else "$nuevos") }
    }) {
        IconButton(onClick = { if (SalaActiva.activa) s.panelSala = !s.panelSala else crear = true }) {
            Icon(Icons.Filled.Groups, tr("Ver con otras personas"), tint = if (SalaActiva.activa) Colores.naranja else Color.White)
        }
    }
    if (crear) DialogoCrearSala { crear = false }
}

/** Mientras [si], el mouse no se ve encima de esto. */
private fun Modifier.esconderMouse(si: Boolean): Modifier =
    pointerHoverIcon(if (si) PointerIcon(CURSOR_INVISIBLE) else PointerIcon.Default, overrideDescendants = si)

/** Teclas del reproductor: espacio/K pausa, flechas ±10 s y volumen, F/F11 pantalla completa, N siguiente, S saltar opening/ending, P ventana chica, + y - velocidad, Esc salir. */
private fun atajo(s: SesionReproductor, e: KeyEvent): Boolean {
    if (e.type != KeyEventType.KeyDown) return false
    s.mostrarControles()
    when (e.key) {
        Key.Spacebar, Key.K -> s.alternarPausa()
        Key.DirectionLeft, Key.J -> s.saltar(-10_000)
        Key.DirectionRight, Key.L -> s.saltar(10_000)
        Key.DirectionUp -> s.cambiarVolumen(s.volumen + 10)
        Key.DirectionDown -> s.cambiarVolumen(s.volumen - 10)
        Key.F, Key.F11 -> if (s.chica) s.agrandar() else s.pantallaCompleta = !s.pantallaCompleta
        Key.P -> if (s.chica) s.agrandar() else s.achicar()
        Key.Plus, Key.Equals, Key.NumPadAdd -> s.cambiarVelocidad(ReglasReproductor.otraVelocidad(s.velocidad, 1))
        Key.Minus, Key.NumPadSubtract -> s.cambiarVelocidad(ReglasReproductor.otraVelocidad(s.velocidad, -1))
        Key.N -> s.siguiente()
        Key.S -> s.asistente.saltar()
        Key.C -> s.capturar()
        Key.G -> s.guardarClip(CLIP_RAPIDO)
        Key.Escape -> if (s.chica) s.agrandar() else if (s.pantallaCompleta) s.pantallaCompleta = false else s.salir()
        else -> return false
    }
    return true
}

@Composable
private fun BotonVideo(icono: androidx.compose.ui.graphics.vector.ImageVector, descripcion: String, activo: Boolean = true,
                       grande: Boolean = false, alClick: () -> Unit) {
    IconButton(onClick = alClick, enabled = activo, modifier = Modifier.size(if (grande) 56.dp else 44.dp)) {
        Icon(icono, descripcion, tint = if (activo) Color.White else Color(0x55FFFFFF), modifier = Modifier.size(if (grande) 38.dp else 28.dp))
    }
}

/** Cuántos segundos guarda la tecla G. */
private const val CLIP_RAPIDO = 20

/** Captura de lo que se ve, o clip de los últimos segundos. */
@Composable
private fun MenuCapturas(s: SesionReproductor) {
    var abierto by remember { mutableStateOf(false) }
    MantenerControles(s, abierto)
    Box {
        BotonVideo(Icons.Filled.PhotoCamera, tr("Capturas y clips"), s.fase is Fase.Viendo && !s.enLaTele) { abierto = true }
        DropdownMenu(abierto, onDismissRequest = { abierto = false }) {
            DropdownMenuItem(text = { Text(tr("Guardar captura (C)")) }, leadingIcon = { Icon(Icons.Filled.PhotoCamera, null) },
                onClick = { abierto = false; s.capturar() })
            HorizontalDivider()
            Text(tr("Guardar clip con lo último que viste"), color = Colores.textoSuave, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp))
            listOf(10, CLIP_RAPIDO, 30, 60).forEach { n ->
                DropdownMenuItem(text = { Text(if (n == 60) tr("1 minuto") else tr("{0} segundos", n) + (if (n == CLIP_RAPIDO) " (G)" else "")) },
                    leadingIcon = { Icon(Icons.Filled.ContentCut, null) }, onClick = { abierto = false; s.guardarClip(n) })
            }
        }
    }
}

/** Menú con todos los servidores del episodio, para elegir uno a mano. */
@Composable
private fun MenuServidores(s: SesionReproductor, fuente: Fuente, urlEpisodio: String, alElegir: (VideoExtraido) -> Unit) {
    var abierto by remember { mutableStateOf(false) }
    var servidores by remember(urlEpisodio) { mutableStateOf<List<Servidor>?>(null) }
    var probando by remember { mutableStateOf<String?>(null) }
    var noEsta by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(noEsta) { if (noEsta != null) { delay(4_000); noEsta = null } }
    MantenerControles(s, abierto || probando != null)
    val alcance = rememberCoroutineScope()
    Box {
        TextButton(onClick = {
            abierto = true
            if (servidores == null) alcance.launch {
                servidores = withContext(Dispatchers.IO) { ResolverEpisodio.todosLosServidores(fuente, urlEpisodio) }
            }
        }) {
            Icon(Icons.Filled.Dns, null, tint = Color.White)
            Spacer(Modifier.width(6.dp))
            Text(probando?.let { tr("Probando {0}…", it) } ?: noEsta?.let { tr("No está en {0}", it) } ?: tr("Servidores"), color = Color.White)
        }
        DropdownMenu(abierto, onDismissRequest = { abierto = false }) {
            val lista = servidores
            when {
                lista == null -> DropdownMenuItem(text = { Text(tr("Cargando…")) }, onClick = {})
                lista.isEmpty() -> DropdownMenuItem(text = { Text(tr("Esta extensión no da servidores alternativos")) }, onClick = {})
                else -> lista.forEach { srv ->
                    val nombre = ResolverEpisodio.nombreLindo(srv.nombre)
                    val extraible = Extractores.puedeExtraer(srv.url, srv.nombre)
                    DropdownMenuItem(
                        text = { Text(if (extraible) nombre else tr("{0} (abrir en el navegador)", nombre)) },
                        onClick = {
                            abierto = false
                            if (!extraible) {
                                runCatching { Desktop.getDesktop().browse(URI(srv.url)) }
                                return@DropdownMenuItem
                            }
                            probando = nombre
                            alcance.launch {
                                val v = withContext(Dispatchers.IO) { Extractores.extraer(srv.url, nombre, urlEpisodio) }
                                probando = null
                                if (v != null) { s.webElegida = null; alElegir(v) }
                            }
                        }
                    )
                }
            }
            val otras = remember { OtraWeb.otras(fuente) }
            if (otras.isNotEmpty()) {
                HorizontalDivider(color = Colores.borde)
                TituloMenu(tr("Ver en otra web"))
                otras.forEach { f ->
                    DropdownMenuItem(
                        text = { Text(f.nombre) },
                        leadingIcon = { Elegido(s.webElegida == f.id) },
                        onClick = {
                            abierto = false
                            probando = f.nombre
                            val ep = s.episodio
                            alcance.launch {
                                val v = withContext(Dispatchers.IO) { s.buscarEn(listOf(f), ep) {} }
                                probando = null
                                if (v == null) noEsta = f.nombre else if (s.episodio == ep) alElegir(v)
                            }
                        }
                    )
                }
            }
        }
    }
}

private fun formatoTiempo(ms: Long): String {
    val seg = (ms / 1000).coerceAtLeast(0)
    val h = seg / 3600
    val m = (seg % 3600) / 60
    val r = seg % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, r) else "%d:%02d".format(m, r)
}


/** Botón "Transmitir a la TV" de la barra de arriba del reproductor. */
@Composable
private fun BotonTransmitir(s: SesionReproductor) {
    @Suppress("UNUSED_VARIABLE") val cambio = EstadoTransmision.version
    var abierto by remember { mutableStateOf(false) }
    MantenerControles(s, abierto)
    IconButton(onClick = { abierto = true }, enabled = s.video != null || SesionTransmision.activa) {
        Icon(
            if (SesionTransmision.activa) Icons.Filled.CastConnected else Icons.Filled.Cast, tr("Transmitir a la TV"),
            tint = if (SesionTransmision.activa) Colores.naranja else Color.White
        )
    }
    if (abierto) {
        DialogoTransmitir(s.paraTV(), alCerrar = { abierto = false }, alEmpezar = {
            // La tele sigue desde donde iba: en la PC se pausa
            if (s.vlc.reproduciendo) s.vlc.alternarPausa()
        })
    }
}

// ===================================================================== velocidad, audio y subtítulos

@Composable
private fun Elegido(si: Boolean) {
    if (si) Icon(Icons.Filled.Check, tr("Elegido"), tint = Colores.naranja, modifier = Modifier.size(18.dp)) else Spacer(Modifier.size(18.dp))
}

@Composable
private fun MenuVelocidad(s: SesionReproductor) {
    var abierto by remember { mutableStateOf(false) }
    MantenerControles(s, abierto)
    Box {
        TextButton(onClick = { abierto = true }) {
            Text(ReglasReproductor.textoVelocidad(s.velocidad), color = if (s.velocidad == 1f) Color.White else Colores.naranja, fontWeight = FontWeight.SemiBold)
        }
        DropdownMenu(abierto, onDismissRequest = { abierto = false }) {
            ReglasReproductor.VELOCIDADES.forEach { v ->
                DropdownMenuItem(
                    text = { Text(if (v == 1f) tr("Normal") else ReglasReproductor.textoVelocidad(v)) },
                    leadingIcon = { Elegido(v == s.velocidad) },
                    onClick = { abierto = false; s.cambiarVelocidad(v) }
                )
            }
        }
    }
}

/** Audio y subtítulos. La mayoría de las webs trae el video con los subtítulos pegados y un solo audio: ahí solo sirve cargar un archivo. */
@Composable
private fun MenuPistas(s: SesionReproductor) {
    var abierto by remember { mutableStateOf(false) }
    MantenerControles(s, abierto)
    val ventanaApp = LocalVentanaAwt.current
    Box {
        BotonVideo(Icons.Filled.Subtitles, tr("Audio y subtítulos"), s.fase is Fase.Viendo) { abierto = true }
        DropdownMenu(abierto, onDismissRequest = { abierto = false }) {
            val audios = remember { s.vlc.pistasAudio }
            val audio = remember { s.vlc.pistaAudio }
            val subtitulos = remember { s.vlc.pistasSubtitulos }
            val subtitulo = remember { s.vlc.pistaSubtitulos }
            if (audios.size > 1) {
                TituloMenu(tr("Audio"))
                audios.forEach { p ->
                    DropdownMenuItem(text = { Text(p.nombre) }, leadingIcon = { Elegido(p.id == audio) }, onClick = { abierto = false; s.elegirAudio(p) })
                }
                HorizontalDivider(color = Colores.borde)
            }
            TituloMenu(tr("Subtítulos"))
            if (subtitulos.isEmpty()) Text(tr("Este video no trae subtítulos aparte"), color = Colores.textoSuave, fontSize = 13.sp,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
            else {
                DropdownMenuItem(text = { Text(tr("Desactivados")) }, leadingIcon = { Elegido(subtitulo < 0) }, onClick = { abierto = false; s.elegirSubtitulos(null) })
                subtitulos.forEach { p ->
                    DropdownMenuItem(text = { Text(p.nombre) }, leadingIcon = { Elegido(p.id == subtitulo) }, onClick = { abierto = false; s.elegirSubtitulos(p) })
                }
                var retraso by remember { mutableStateOf(s.vlc.retrasoSubtitulosMs) }
                fun mover(ms: Long) { retraso += ms; s.vlc.retrasoSubtitulosMs = retraso }
                Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(tr("Retraso"), fontSize = 14.sp, modifier = Modifier.width(70.dp))
                    IconButton(onClick = { mover(-250) }) { Icon(Icons.Filled.Remove, tr("Mostrarlos antes")) }
                    Text("%.2f s".format(retraso / 1000.0), fontSize = 14.sp)
                    IconButton(onClick = { mover(250) }) { Icon(Icons.Filled.Add, tr("Mostrarlos después")) }
                }
            }
            DropdownMenuItem(
                text = { Text(tr("Cargar un archivo…")) },
                leadingIcon = { Icon(Icons.Filled.FolderOpen, null, Modifier.size(18.dp)) },
                onClick = {
                    abierto = false
                    val dialogo = FileDialog(PantallaCompleta.ventana ?: ventanaApp, tr("Elegí el archivo de subtítulos"), FileDialog.LOAD)
                    dialogo.file = "*.srt;*.ass;*.ssa;*.vtt;*.sub"
                    dialogo.isVisible = true
                    val nombre = dialogo.file
                    if (nombre != null) s.vlc.cargarSubtitulos(File(dialogo.directory, nombre))
                }
            )
        }
    }
}

@Composable
private fun TituloMenu(texto: String) =
    Text(texto, color = Colores.naranja, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))

// ===================================================================== ventana chica

@Composable
private fun BotonChica(icono: androidx.compose.ui.graphics.vector.ImageVector, descripcion: String, alClick: () -> Unit) {
    IconButton(onClick = alClick, modifier = Modifier.size(34.dp)) { Icon(icono, descripcion, tint = Color.White, modifier = Modifier.size(18.dp)) }
}

/** El video en una ventana chica sin bordes, siempre adelante. Se mueve arrastrándola y se agranda desde los bordes. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun VentanaChica(s: SesionReproductor, ventanaApp: java.awt.Window?) {
    val inicial = remember {
        // El espacio libre de cada monitor, sin la barra de tareas; primero el de la app
        val propio = ventanaApp?.graphicsConfiguration?.device
        val monitores = GraphicsEnvironment.getLocalGraphicsEnvironment().screenDevices.sortedBy { if (it == propio) 0 else 1 }.map {
            val c = it.defaultConfiguration
            val margen = Toolkit.getDefaultToolkit().getScreenInsets(c)
            Rectangle(c.bounds.x + margen.left, c.bounds.y + margen.top, c.bounds.width - margen.left - margen.right, c.bounds.height - margen.top - margen.bottom)
        }
        val o = Ajustes.objeto("ventana_chica")
        val guardado = if (o.optInt("ancho") > 0) Rectangle(o.optInt("x"), o.optInt("y"), o.optInt("ancho"), o.optInt("alto")) else null
        ReglasReproductor.lugar(monitores, guardado, s.vlc.cuadro?.let { it.width.toFloat() / it.height } ?: (16f / 9))
    }
    val estado = rememberWindowState(
        placement = WindowPlacement.Floating,
        position = WindowPosition(inicial.x.dp, inicial.y.dp),
        size = DpSize(inicial.width.dp, inicial.height.dp)
    )
    Window(
        onCloseRequest = { s.salir() },
        state = estado,
        undecorated = true,
        alwaysOnTop = true,
        resizable = true,
        title = "NyAnime",
        icon = painterResource("icono.png"),
        onPreviewKeyEvent = { atajo(s, it) }
    ) {
        DisposableEffect(window) {
            window.minimumSize = java.awt.Dimension(ReglasReproductor.ANCHO_MINIMO, ReglasReproductor.ANCHO_MINIMO * 9 / 16)
            s.ventanaChica = window
            onDispose {
                s.ventanaChica = null
                s.atravesar = false
                Ajustes.poner("ventana_chica", org.json.JSONObject().put("x", window.x).put("y", window.y).put("ancho", window.width).put("alto", window.height))
            }
        }
        LaunchedEffect(s.opacidadChica, s.atravesar) { VentanaAtravesable.aplicar(window, s.opacidadChica / 100f, s.atravesar) }
        // Si algo falla hay que poder tocar "Reintentar"
        LaunchedEffect(s.fase) { if (s.fase is Fase.Falla) s.atravesar = false }
        if (s.atravesar) {
            val color = java.awt.Color(Colores.naranja.toArgb())
            LaunchedEffect(Unit) {
                val candado = CandadoFlotante(color) { s.atravesar = false }
                try {
                    candado.seguir(window)
                    candado.isVisible = true
                    while (true) { delay(300); candado.seguir(window) }
                } finally {
                    candado.dispose()
                }
            }
        }
        // Al cambiar el tamaño, el alto se acomoda a la forma del video para que no queden franjas negras
        LaunchedEffect(Unit) {
            snapshotFlow { estado.size.width to (s.vlc.cuadro?.let { it.width.toFloat() / it.height } ?: 0f) }.collectLatest { (ancho, forma) ->
                if (forma <= 0f) return@collectLatest
                delay(300)
                val alto = ReglasReproductor.alto(ancho.value.toInt(), forma)
                if (kotlin.math.abs(estado.size.height.value - alto) > 2) estado.size = DpSize(ancho, alto.dp)
            }
        }
        TemaNyAnime {
            var encima by remember { mutableStateOf(false) }
            var cambiandoOpacidad by remember { mutableStateOf(false) }
            val controles = !s.atravesar && ((encima && s.controles) || !s.reproduciendo)
            LaunchedEffect(controles) { if (!controles) cambiandoOpacidad = false }
            Box(
                Modifier.fillMaxSize().background(Color.Black)
                    .esconderMouse(!s.controles && !s.controlesFijos)
                    .onPointerEvent(PointerEventType.Enter) { encima = true; s.mostrarControles() }
                    .onPointerEvent(PointerEventType.Move) { encima = true; s.mouseMovido(it) }
                    .onPointerEvent(PointerEventType.Exit) { encima = false }
            ) {
                // Arrastrar mueve la ventana; un click pausa
                Box(Modifier.fillMaxSize().pointerInput(Unit) {
                    awaitEachGesture {
                        awaitFirstDown()
                        val desde = MouseInfo.getPointerInfo()?.location ?: return@awaitEachGesture
                        val origen = window.location
                        var movida = false
                        while (true) {
                            val e = awaitPointerEvent()
                            val ahora = MouseInfo.getPointerInfo()?.location ?: break
                            val dx = ahora.x - desde.x
                            val dy = ahora.y - desde.y
                            if (movida || kotlin.math.abs(dx) + kotlin.math.abs(dy) > 5) {
                                movida = true
                                window.setLocation(origen.x + dx, origen.y + dy)
                            }
                            if (e.changes.none { it.pressed }) break
                        }
                        if (!movida) s.alternarPausa()
                    }
                }) {
                    s.vlc.cuadro?.let { img -> Image(img, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
                }
                when (val f = s.fase) {
                    is Fase.Buscando -> CircularProgressIndicator(Modifier.align(Alignment.Center).size(32.dp))
                    is Fase.Falla -> Column(Modifier.align(Alignment.Center).padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(f.mensaje, color = Color.White, fontSize = 12.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                        TextButton(onClick = { s.saltear.clear(); s.intento++ }) { Text(tr("Reintentar")) }
                    }
                    Fase.Viendo -> {}
                }
                ControlesVisibles(controles, Modifier.fillMaxSize()) {
                    Box(Modifier.fillMaxSize()) {
                        Row(
                            Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color(0xCC000000), Color.Transparent))).padding(start = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("${s.p.tituloAnime} · Ep ${s.episodio.numero}", color = Color.White, fontSize = 12.sp, maxLines = 1,
                                overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            BotonChica(Icons.Filled.Opacity, tr("Transparencia")) { cambiandoOpacidad = !cambiandoOpacidad }
                            if (VentanaAtravesable.sePuede) BotonChica(Icons.Filled.TouchApp, tr("Tocar a través de la ventana")) { encima = false; s.atravesar = true }
                            BotonChica(Icons.Filled.OpenInFull, tr("Volver a la ventana grande")) { s.agrandar() }
                            BotonChica(Icons.Filled.Close, tr("Cerrar")) { s.salir() }
                        }
                        if (cambiandoOpacidad) Row(
                            Modifier.align(Alignment.TopCenter).padding(top = 38.dp, start = 12.dp, end = 12.dp).widthIn(max = 300.dp)
                                .clip(androidx.compose.foundation.shape.RoundedCornerShape(10.dp)).background(Color(0xDD20242D)).padding(horizontal = 12.dp).height(40.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Slider(
                                value = s.opacidadChica.toFloat(), onValueChange = { s.opacidadChica = it.toInt(); s.mostrarControles() }, valueRange = 20f..100f,
                                onValueChangeFinished = { Ajustes.poner("chica_opacidad", s.opacidadChica) }, modifier = Modifier.weight(1f),
                                colors = SliderDefaults.colors(thumbColor = Colores.naranja, activeTrackColor = Colores.naranja, inactiveTrackColor = Color(0x55FFFFFF))
                            )
                            Text("${s.opacidadChica} %", color = Color.White, fontSize = 12.sp, maxLines = 1, modifier = Modifier.padding(start = 8.dp).width(38.dp))
                        }
                        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xDD000000))))) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                                BotonVideo(Icons.Filled.SkipPrevious, tr("Anterior"), s.indice > 0) { s.anterior() }
                                BotonVideo(Icons.Filled.Replay10, "-10 s") { s.saltar(-10_000) }
                                BotonVideo(if (s.reproduciendo) Icons.Filled.Pause else Icons.Filled.PlayArrow, tr("Pausa")) { s.alternarPausa() }
                                BotonVideo(Icons.Filled.Forward10, "+10 s") { s.saltar(10_000) }
                                BotonVideo(Icons.Filled.SkipNext, tr("Siguiente"), s.haySiguiente) { s.siguiente() }
                            }
                            // Barra fina: un click salta a ese minuto
                            Box(Modifier.fillMaxWidth().height(14.dp).pointerInput(Unit) {
                                detectTapGestures { if (s.duracion > 0) s.irA((it.x / size.width * s.duracion).toLong()) }
                            }, contentAlignment = Alignment.BottomStart) {
                                Box(Modifier.fillMaxWidth().height(4.dp).background(Color(0x55FFFFFF)))
                                Box(Modifier.fillMaxWidth((s.tiempo.toFloat() / s.duracion.coerceAtLeast(1)).coerceIn(0f, 1f)).height(4.dp).background(Colores.naranja))
                            }
                        }
                    }
                }
                if (s.atravesar) {
                    var ayuda by remember { mutableStateOf(true) }
                    LaunchedEffect(Unit) { delay(5_000); ayuda = false }
                    if (ayuda) Text(
                        tr("Los clicks pasan de largo. Para volver, tocá el candado"), color = Color.White, fontSize = 12.sp,
                        modifier = Modifier.align(Alignment.BottomCenter).padding(10.dp)
                            .clip(androidx.compose.foundation.shape.RoundedCornerShape(8.dp)).background(Color(0xDD20242D)).padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
                // Saltar opening/ending y la cuenta para el siguiente
                if (s.fase is Fase.Viendo && !s.atravesar) Column(Modifier.align(Alignment.CenterEnd).padding(end = 10.dp), horizontalAlignment = Alignment.End) {
                    val cuenta = s.asistente.cuenta
                    if (cuenta != null) FilledTonalButton(onClick = { s.asistente.cancelarCuenta() }) { Text(tr("Siguiente en {0}… Cancelar", cuenta), fontSize = 12.sp) }
                    else s.asistente.salto?.let { x -> Button(onClick = { s.asistente.saltar() }) { Text(x.texto, fontSize = 12.sp) } }
                }
            }
        }
    }
}
