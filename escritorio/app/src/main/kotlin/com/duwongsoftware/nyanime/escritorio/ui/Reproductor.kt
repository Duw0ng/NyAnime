package com.duwongsoftware.nyanime.escritorio.ui

import android.util.Log
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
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
import com.duwongsoftware.nyanime.salas.ClienteSala
import com.duwongsoftware.nyanime.salas.Medio
import com.duwongsoftware.nyanime.salas.Sincronizador
import kotlinx.coroutines.*
import java.awt.Desktop
import java.awt.GraphicsEnvironment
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
    private val alSalir: () -> Unit
) {
    var indice by mutableStateOf(p.indice)
    var fase by mutableStateOf<Fase>(Fase.Buscando("Buscando el video…"))
    var video by mutableStateOf<VideoExtraido?>(null)
    val saltear = mutableSetOf<String>()
    var intento by mutableStateOf(0)
    var tiempo by mutableStateOf(0L)
    var duracion by mutableStateOf(0L)
    var reproduciendo by mutableStateOf(false)
    var volumen by mutableStateOf(Ajustes.numero("volumen", 100).toInt())
    var controles by mutableStateOf(true)
    var ultimoMovimiento by mutableStateOf(System.currentTimeMillis())
    var arrastrando by mutableStateOf<Float?>(null)
    var pantallaCompleta by mutableStateOf(false)
    private var vistoMarcado = -1

    val episodio: EpisodioFuente get() = p.episodios[indice]

    /** Lo que se manda a la tele: el mismo video, desde el minuto donde va en la PC. */
    fun paraTV(): VideoParaTV? = video?.let { v ->
        VideoParaTV(
            url = v.url, encabezados = v.encabezados, esHls = v.esHls,
            titulo = "${p.tituloAnime} - Episodio ${episodio.numero}",
            imagen = p.imagen.ifBlank { null },
            posicionMs = vlc.tiempo,
            linkEpisodio = episodio.urlEpisodio,
            nombreAnime = p.tituloAnime,
            capitulo = "Episodio ${episodio.numero}",
            fuenteId = fuente.id, urlAnime = p.urlAnime, imagenAnime = p.imagen,
            episodios = p.episodios, indice = indice
        )
    }
    val haySiguiente get() = indice + 1 < p.episodios.size

    val vlc = VideoVlc(object : VideoVlc.Eventos {
        override fun alEmpezar() { alcance.launch { fase = Fase.Viendo } }
        override fun alTerminar() {
            alcance.launch {
                // Si "termina" enseguida es que el servidor no mandó el video: se trata como falla
                if (fase is Fase.Viendo && tiempo > 5_000) { if (sincroActivo == null) siguiente() } else fallo()
            }
        }
        override fun alFallar() { alcance.launch { fallo() } }
    }).also { it.volumen = volumen }

    private fun fallo() {
        val v = video ?: return
        Log.w("Reproductor", "VLC no pudo reproducir ${v.servidor}: se prueba otro")
        saltear += v.clave
        ServidorPreferido.olvidar(fuente.id)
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

    private fun sinPermiso() = SalaActiva.avisar("Solo el anfitrión (o quien tenga permiso) puede controlar el video", true)

    /** Play/pausa del usuario: en una sala pasa por la sala para que lo vean todos. */
    fun alternarPausa() {
        val sc = sincroActivo
        if (sc == null) vlc.alternarPausa() else if (!sc.usuarioAlternarPausa()) sinPermiso()
    }

    fun irA(ms: Long) {
        if (!vlc.estable) return // recién arrancando: saltar ahora puede cerrar VLC (ver VideoVlc.estable)
        val destino = ms.coerceAtLeast(0)
        val sc = sincroActivo
        if (sc == null) vlc.irA(destino) else if (!sc.usuarioIrA(destino)) { sinPermiso(); return }
        tiempo = destino
    }

    fun saltar(ms: Long) = irA(vlc.tiempo + ms)

    var panelSala by mutableStateOf(SalaActiva.activa)

    fun salir() {
        pantallaCompleta = false
        alSalir()
    }

    fun mostrarControles() { controles = true; ultimoMovimiento = System.currentTimeMillis() }

    fun cambiarVolumen(v: Int) {
        volumen = v.coerceIn(0, 150)
        vlc.volumen = volumen
        Ajustes.poner("volumen", volumen)
    }

    fun reproducirVideo(v: VideoExtraido) {
        video = v
        fase = Fase.Buscando("Abriendo ${v.servidor}…")
        val h = Biblioteca.historialDe(p.urlAnime)
        // Sigue donde quedó (en la PC o en la tele); si ya estaba casi terminado, empieza de nuevo
        val enLaSala = sincro != null && SalaActiva.medio?.urlEpisodio == episodio.urlEpisodio
        val desde = when {
            enLaSala -> SalaActiva.cliente?.posicionEsperada() ?: 0L
            h != null && h.urlEpisodio == episodio.urlEpisodio && h.posicionMs > 5_000 &&
                (h.duracionMs <= 0 || h.progreso < 0.95f) -> h.posicionMs
            else -> 0L
        }
        vlc.reproducir(ProxyVideo.registrar(v), desde)
        sincro?.episodioCargado = episodio.urlEpisodio
        guardar(desde, h?.duracionMs ?: 0)
    }

    /** Busca el video del episodio (o vuelve a buscar otro servidor si el anterior falló). */
    suspend fun buscar() {
        vlc.detener()
        video = null
        sincro?.episodioCargado = null
        val ep = episodio
        fase = Fase.Buscando(if (intento == 0) "Buscando el video del episodio ${ep.numero}…" else "Ese servidor falló, probando otro…")
        val v = withContext(Dispatchers.IO) {
            runCatching {
                ResolverEpisodio.resolver(fuente, ep.urlEpisodio, saltear) { nombre -> fase = Fase.Buscando("Probando $nombre…") }
            }.getOrNull()
        }
        if (v == null) fase = Fase.Falla("No se encontró ningún servidor que funcione para este episodio.")
        else reproducirVideo(v)
    }

    /** Si en 30 s no arrancó, se prueba otro servidor. */
    suspend fun vigilarArranque(v: VideoExtraido) {
        delay(30_000)
        if (fase !is Fase.Viendo && video == v) { saltear += v.clave; intento++ }
    }

    /** Actualiza tiempo/duración, esconde los controles y guarda el progreso. */
    suspend fun seguir() {
        var vueltas = 0
        while (currentCoroutineContext().isActive) {
            delay(250)
            if (vueltas % 2 == 0 && !enLaTele) runCatching { sincro?.revisar() }
            if (arrastrando == null) tiempo = vlc.tiempo
            duracion = vlc.duracion
            reproduciendo = vlc.reproduciendo
            if (reproduciendo && System.currentTimeMillis() - ultimoMovimiento > 3000) controles = false
            if (++vueltas % 20 == 0 && reproduciendo && !enLaTele) {
                guardar(tiempo, duracion)
                if (vistoMarcado != indice && duracion > 0 && tiempo > duracion * 0.85) {
                    vistoMarcado = indice
                    val n = episodio.numero
                    withContext(Dispatchers.IO) { Biblioteca.marcar(p.urlAnime, listOf(n), true) }
                }
            }
        }
    }

    /** Mientras este anime se ve en la tele, el que manda el minuto es la tele (no la PC en pausa). */
    val enLaTele: Boolean get() = SesionTransmision.activa && SesionTransmision.video?.urlAnime == p.urlAnime

    fun guardar(t: Long, d: Long) {
        if (enLaTele) return
        val ep = p.episodios.getOrNull(indice) ?: return
        Biblioteca.registrar(EntradaHistorial(p.urlAnime, p.tituloAnime, p.imagen, ep.urlEpisodio, ep.numero, t, d))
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

    fun cerrar() {
        sincro = null
        guardar(vlc.tiempo, vlc.duracion)
        vlc.liberar()
    }
}

/** El reproductor: en la ventana de la app o, en pantalla completa, en una ventana aparte sin bordes. */
@Composable
fun PantallaReproductor(p: Pantalla.Reproducir) {
    val nav = LocalNav.current
    val fuente = remember(p.fuenteId) { Fuentes.porId(p.fuenteId) }
    if (!VideoVlc.disponible || fuente == null || p.episodios.isEmpty()) {
        Column(Modifier.fillMaxSize().padding(48.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Text(
                if (fuente == null) "La extensión de este anime ya no está activa."
                else "No se encontró VLC en esta PC. NyAnime usa VLC (64 bits) para reproducir: instalalo desde videolan.org y volvé a abrir la app.",
                color = Colores.texto, fontSize = 16.sp
            )
            Spacer(Modifier.height(16.dp))
            Row {
                if (fuente != null) OutlinedButton(onClick = { runCatching { Desktop.getDesktop().browse(URI("https://www.videolan.org/vlc/")) } }) { Text("Descargar VLC") }
                Spacer(Modifier.width(12.dp))
                Button(onClick = { nav.atras() }) { Text("Volver") }
            }
        }
        return
    }

    val alcance = rememberCoroutineScope()
    val s = remember { SesionReproductor(p, fuente, alcance) { nav.atras() } }
    DisposableEffect(Unit) { onDispose { s.cerrar() } }
    LaunchedEffect(s.indice, s.intento) { s.buscar() }
    LaunchedEffect(s.video) { s.video?.let { s.vigilarArranque(it) } }
    LaunchedEffect(Unit) { s.seguir() }
    // Salas: conectar el sincronizador, seguir los cambios de episodio y proponer el episodio propio
    val clienteSala = SalaActiva.cliente
    val hayEstadoSala = SalaActiva.sala != null
    LaunchedEffect(clienteSala) { s.conectarSala(clienteSala); if (clienteSala != null) s.panelSala = true }
    LaunchedEffect(SalaActiva.medio?.urlEpisodio) { s.seguirSala() }
    LaunchedEffect(s.indice, hayEstadoSala) { if (hayEstadoSala) s.proponerALaSala() }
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

    if (!s.pantallaCompleta) {
        VistaReproductor(s)
    } else {
        Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
            Text("Reproduciendo en pantalla completa (Esc para salir)", color = Colores.textoSuave)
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
            .onPointerEvent(PointerEventType.Move) { s.mostrarControles() }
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
                    Button(onClick = { s.saltear.clear(); s.intento++ }) { Text("Reintentar") }
                    Spacer(Modifier.width(10.dp))
                    MenuServidores(s.fuente, episodio.urlEpisodio) { v -> s.reproducirVideo(v) }
                    Spacer(Modifier.width(10.dp))
                    OutlinedButton(onClick = { s.salir() }) { Text("Volver") }
                }
            }
            Fase.Viendo -> {}
        }

        ControlesVisibles(s.controles || s.fase !is Fase.Viendo || !s.reproduciendo,
            modifier = Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize()) {
                Row(
                    Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color(0xCC000000), Color.Transparent)))
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { s.salir() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Volver", tint = Color.White) }
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f)) {
                        Text(s.p.tituloAnime, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("Episodio ${episodio.numero}" + (s.video?.let { " · ${it.servidor}" } ?: ""), color = Color(0xFFCCCCCC), fontSize = 13.sp)
                    }
                    MenuServidores(s.fuente, episodio.urlEpisodio) { v -> s.reproducirVideo(v) }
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
                        BotonVideo(Icons.Filled.SkipPrevious, "Anterior", s.indice > 0) { s.anterior() }
                        BotonVideo(Icons.Filled.Replay10, "-10 s") { s.saltar(-10_000) }
                        BotonVideo(if (s.reproduciendo) Icons.Filled.Pause else Icons.Filled.PlayArrow, "Pausa", grande = true) { s.alternarPausa() }
                        BotonVideo(Icons.Filled.Forward10, "+10 s") { s.saltar(10_000) }
                        BotonVideo(Icons.Filled.SkipNext, "Siguiente", s.haySiguiente) { s.siguiente() }
                        Spacer(Modifier.width(16.dp))
                        BotonVideo(if (s.volumen == 0) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp, "Silenciar") {
                            s.cambiarVolumen(if (s.volumen == 0) 100 else 0)
                        }
                        Slider(
                            value = s.volumen.toFloat(), onValueChange = { s.cambiarVolumen(it.toInt()) }, valueRange = 0f..150f,
                            modifier = Modifier.width(130.dp),
                            colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Color.White,
                                inactiveTrackColor = Color(0x55FFFFFF))
                        )
                        Spacer(Modifier.weight(1f))
                        if (s.haySiguiente && s.duracion > 0 && s.duracion - s.tiempo < 120_000) {
                            Button(onClick = { s.siguiente() }) { Text("Siguiente episodio") }
                            Spacer(Modifier.width(12.dp))
                        }
                        BotonVideo(
                            if (s.pantallaCompleta) Icons.Filled.FullscreenExit else Icons.Filled.Fullscreen,
                            "Pantalla completa"
                        ) { s.pantallaCompleta = !s.pantallaCompleta }
                    }
                }
            }
        }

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
                        Text("La sala está viendo ${m.descripcion}", color = Color.White, fontSize = 14.sp)
                        Spacer(Modifier.width(8.dp))
                        TextButton(onClick = { SalaActiva.irAlMedio++ }) { Text("Ir con la sala") }
                    }
                }
                AvisosSala(Modifier)
            }
        }
    }
    if (SalaActiva.activa && s.panelSala) {
        val sig = if (s.haySiguiente) s.medioDe(s.indice + 1) else null
        PanelSala(Modifier.width(340.dp).fillMaxHeight(), sig) { s.panelSala = false }
    }
    }
}

/** AnimatedVisibility común (adentro del Row, Kotlin elegía la versión de RowScope). */
@Composable
private fun ControlesVisibles(visible: Boolean, modifier: Modifier, content: @Composable androidx.compose.animation.AnimatedVisibilityScope.() -> Unit) =
    AnimatedVisibility(visible, modifier, enter = fadeIn(), exit = fadeOut(), content = content)

/** Botón de salas en la barra de arriba: abre el panel de la sala, o arma una sala con este episodio. */
@Composable
private fun BotonSala(s: SesionReproductor) {
    var crear by remember { mutableStateOf(false) }
    val nuevos = SalaActiva.mensajesNuevos
    BadgedBox(badge = {
        if (SalaActiva.activa && !s.panelSala && nuevos > 0) Badge(containerColor = Colores.naranja) { Text(if (nuevos > 9) "9+" else "$nuevos") }
    }) {
        IconButton(onClick = { if (SalaActiva.activa) s.panelSala = !s.panelSala else crear = true }) {
            Icon(Icons.Filled.Groups, "Ver con otras personas", tint = if (SalaActiva.activa) Colores.naranja else Color.White)
        }
    }
    if (crear) DialogoCrearSala { crear = false }
}

/** Teclas del reproductor: espacio/K pausa, flechas ±10 s y volumen, F/F11 pantalla completa, N siguiente, Esc salir. */
private fun atajo(s: SesionReproductor, e: KeyEvent): Boolean {
    if (e.type != KeyEventType.KeyDown) return false
    s.mostrarControles()
    when (e.key) {
        Key.Spacebar, Key.K -> s.alternarPausa()
        Key.DirectionLeft, Key.J -> s.saltar(-10_000)
        Key.DirectionRight, Key.L -> s.saltar(10_000)
        Key.DirectionUp -> s.cambiarVolumen(s.volumen + 10)
        Key.DirectionDown -> s.cambiarVolumen(s.volumen - 10)
        Key.F, Key.F11 -> s.pantallaCompleta = !s.pantallaCompleta
        Key.N -> s.siguiente()
        Key.Escape -> if (s.pantallaCompleta) s.pantallaCompleta = false else s.salir()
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

/** Menú con todos los servidores del episodio, para elegir uno a mano. */
@Composable
private fun MenuServidores(fuente: Fuente, urlEpisodio: String, alElegir: (VideoExtraido) -> Unit) {
    var abierto by remember { mutableStateOf(false) }
    var servidores by remember(urlEpisodio) { mutableStateOf<List<Servidor>?>(null) }
    var probando by remember { mutableStateOf<String?>(null) }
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
            Text(probando?.let { "Probando $it…" } ?: "Servidores", color = Color.White)
        }
        DropdownMenu(abierto, onDismissRequest = { abierto = false }) {
            val lista = servidores
            when {
                lista == null -> DropdownMenuItem(text = { Text("Cargando…") }, onClick = {})
                lista.isEmpty() -> DropdownMenuItem(text = { Text("Esta extensión no da servidores alternativos") }, onClick = {})
                else -> lista.forEach { srv ->
                    val nombre = ResolverEpisodio.nombreLindo(srv.nombre)
                    val extraible = Extractores.puedeExtraer(srv.url, srv.nombre)
                    DropdownMenuItem(
                        text = { Text(if (extraible) nombre else "$nombre (abrir en el navegador)") },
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
                                if (v != null) alElegir(v)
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
    IconButton(onClick = { abierto = true }, enabled = s.video != null || SesionTransmision.activa) {
        Icon(
            if (SesionTransmision.activa) Icons.Filled.CastConnected else Icons.Filled.Cast, "Transmitir a la TV",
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
