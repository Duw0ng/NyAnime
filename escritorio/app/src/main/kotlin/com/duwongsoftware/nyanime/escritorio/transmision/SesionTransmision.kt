package com.duwongsoftware.nyanime.escritorio.transmision

import com.duwongsoftware.nyanime.idioma.tr
import android.util.Log
import com.duwongsoftware.nyanime.api.EpisodioFuente
import com.duwongsoftware.nyanime.escritorio.nucleo.Ajustes
import com.duwongsoftware.nyanime.escritorio.nucleo.Biblioteca
import com.duwongsoftware.nyanime.escritorio.nucleo.EntradaHistorial
import com.duwongsoftware.nyanime.escritorio.nucleo.Fuentes
import com.duwongsoftware.nyanime.escritorio.nucleo.ResolverEpisodio
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Lo que hace falta para mandar un video a la tele. */
data class VideoParaTV(
    val url: String,
    val encabezados: Map<String, String>,
    val esHls: Boolean,
    val titulo: String,
    val imagen: String? = null,
    /** Desde dónde seguir (lo que ya se vio en el celular). */
    val posicionMs: Long = 0,
    /** Link del episodio en la web (para saber cuál sigue). */
    val linkEpisodio: String? = null,
    val nombreAnime: String = "",
    /** "Episodio 5" */
    val capitulo: String = "",
    // Para pasar solo al siguiente y guardar el historial
    val fuenteId: String = "",
    val urlAnime: String = "",
    val imagenAnime: String = "",
    val episodios: List<EpisodioFuente> = emptyList(),
    val indice: Int = -1,
)

/**
 * La transmisión en curso (una sola a la vez): a qué tele, qué video y los controles.
 * Además vigila la tele: cuando el episodio termina, manda solo el siguiente
 * (si está activado "Siguiente episodio automático" en Ajustes).
 */
object SesionTransmision {
    private const val TAG = "SesionTransmision"

    var tv: Televisor? = null
        private set
    var video: VideoParaTV? = null
        private set
    var enPausa = false
        private set
    /** Texto corto de lo que está pasando ("Buscando Capitulo 6…"), para la notificación y el panel. */
    /** Por qué se cortó la última transmisión (la tele no pudo reproducir...), para mostrarlo. */
    var ultimoError: String? = null
        private set
    var aviso: String? = null
        private set

    private var dlna: ClienteDLNA? = null
    private var webos: ClienteWebOS? = null
    private var cast: ClienteChromecast? = null
    private var enlace: ServidorTransmision.Enlace? = null
    /** En un HLS convertido, la tele cuenta desde 0 cada vez que se pide desde otro minuto. */
    private var desplazamientoMs = 0L

    private val alcance = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * Último minuto conocido del episodio en la tele (y su duración). Se guarda en el historial cada
     * pocos segundos: así la PC sigue exactamente donde quedó la tele si se corta o se deja de transmitir.
     * En los LG webOS la tele no informa el minuto: se calcula con el reloj (desde dónde empezó + lo reproducido).
     */
    @Volatile var posicionTele = 0L
        private set
    @Volatile var duracionTele = 0L
        private set
    @Volatile private var relojDesde = 0L
    private var vigilante: Job? = null
    @Volatile private var pasandoAlSiguiente = false

    /** Avisos de cambios (los escucha la notificación). Se llaman desde cualquier hilo. */
    private val oyentes = mutableSetOf<() -> Unit>()
    fun escuchar(oyente: () -> Unit) = synchronized(oyentes) { oyentes.add(oyente) }
    fun dejarDeEscuchar(oyente: () -> Unit) = synchronized(oyentes) { oyentes.remove(oyente) }
    private fun avisarCambio() = synchronized(oyentes) { oyentes.toList() }.forEach { runCatching { it() } }
    private fun ponerAviso(texto: String?) { aviso = texto; avisarCambio() }

    val activa get() = tv != null
    /** DLNA y Chromecast informan la posición y permiten adelantar a un minuto exacto (webOS no). */
    val permiteBuscar get() = dlna != null || cast != null
    /** El episodio que sigue al que se está viendo, si se conoce. */
    val siguienteEpisodio: EpisodioFuente? get() = video?.let { v -> v.episodios.getOrNull(v.indice + 1) }

    /**
     * Manda [videoTV] a [televisor]. [alPedirPermiso] avisa que en el LG apareció el cartel para aceptar.
     * Tira una excepción con un mensaje entendible si algo falla.
     */
    suspend fun empezar(televisor: Televisor, videoTV: VideoParaTV, alPedirPermiso: () -> Unit) {
        detener(cerrarServicio = false)
        ServidorTransmision.ipTele = televisor.ip

        withContext(Dispatchers.IO) {
            ultimoError = null
            val convertir = Ajustes.booleano("convertir_tv", false)
            val e = if (televisor.tipo == TipoTV.CHROMECAST) ServidorTransmision.prepararCast(videoTV.url, videoTV.encabezados, videoTV.esHls, convertir)
                else ServidorTransmision.preparar(videoTV.url, videoTV.encabezados, videoTV.esHls, convertir)
            // Un HLS convertido puede arrancar directo en el minuto donde iba el celular
            val inicio = if (e.continuo && videoTV.posicionMs > 5000) e.indiceInicio(videoTV.posicionMs) else 0L
            val url = e.desde(inicio)
            Log.i(TAG, "Mandando a ${televisor.nombre} (${televisor.tipo}): $url [${e.mime}]")
            when (televisor.tipo) {
                TipoTV.DLNA -> {
                    val cliente = ClienteDLNA(televisor)
                    cliente.reproducir(url, videoTV.titulo, e.mime, videoTV.imagen)
                    dlna = cliente
                    if (!e.continuo && videoTV.posicionMs > 5000) seguirDesde(cliente, videoTV.posicionMs)
                }
                TipoTV.CHROMECAST -> {
                    val cliente = ClienteChromecast(televisor.ip, televisor.puerto.takeIf { it > 0 } ?: 8009)
                    try {
                        cliente.conectar()
                        // HLS: el Chromecast arranca solo en el minuto pedido; un video convertido ya empieza ahí
                        val desde = if (e.continuo) 0L else videoTV.posicionMs.takeIf { it > 5000 } ?: 0L
                        cliente.reproducir(url, e.mime, videoTV.titulo, videoTV.imagen, desde, e.duracionMs, e.hlsFmp4)
                    } catch (ex: Exception) {
                        cliente.cerrar()
                        throw IllegalStateException(ex.message ?: tr("No se pudo conectar con el Chromecast"))
                    }
                    cast = cliente
                }
                TipoTV.WEBOS -> {
                    val cliente = ClienteWebOS(televisor.ip)
                    if (!cliente.conectar(alPedirPermiso)) {
                        throw IllegalStateException(tr("No se pudo conectar con la tele. ¿Está prendida y aceptaste el aviso?"))
                    }
                    cliente.reproducir(url, videoTV.titulo, e.mime, videoTV.imagen)
                    webos = cliente
                }
            }
            enlace = e
            desplazamientoMs = inicio
            tv = televisor
            video = videoTV
            enPausa = false
            aviso = null
            posicionTele = videoTV.posicionMs
            duracionTele = e.duracionMs
            relojDesde = System.currentTimeMillis()
            guardarProgreso()
        }
        avisarCambio()
        vigilar()
    }

    /** Espera a que la tele arranque y salta al minuto donde iba en el celular. */
    private suspend fun seguirDesde(cliente: ClienteDLNA, ms: Long) {
        repeat(20) {
            delay(750)
            val estado = try { cliente.estado() } catch (e: Exception) { "" }
            if (estado == "PLAYING") {
                try { cliente.irA(ms) } catch (e: Exception) { Log.w(TAG, "La tele no dejó adelantar: ${e.message}") }
                return
            }
        }
    }

    // ------------------------------------------------------------------ fin del episodio

    private fun autoSiguienteActivado() = Ajustes.booleano("auto_siguiente", true)

    /**
     * Mira cada pocos segundos si el episodio terminó en la tele.
     * DLNA: la tele pasa a STOPPED estando cerca del final.
     * webOS: no informa el minuto; se usa que el celular ya le pasó el video entero (HLS convertido)
     * y que la tele cerró el reproductor.
     */
    private fun vigilar() {
        vigilante?.cancel()
        val inicioServido = ServidorTransmision.finDelFlujo
        val desde = System.currentTimeMillis()
        val bytesAlEmpezar = ServidorTransmision.bytesEnviados
        val convertido = enlace?.convertido == true
        vigilante = alcance.launch {
            var vioReproducir = false
            var ultimaPos = 0L
            var ultimaDur = 0L
            var appVisor: String? = null
            var fallos = 0
            var vueltas = 0
            while (isActive && activa) {
                delay(2500)
                val d = dlna
                val w = webos
                // ¿Sigue la tele del otro lado? (se apagó, se fue de la red...)
                val responde = try {
                    when {
                        d != null -> d.estado().isNotEmpty()
                        w != null -> w.conectado
                        cast != null -> cast!!.conectado
                        else -> true
                    }
                } catch (e: Exception) { false }
                fallos = if (responde) 0 else fallos + 1
                if (fallos >= 3) {
                    cortar(tr("Se perdió la conexión con {0}. El episodio quedó guardado donde iba.", tv?.nombre ?: tr("la tele")))
                    return@launch
                }
                if (!responde) continue
                actualizarPosicion()
                if (++vueltas % 4 == 0) guardarProgreso()
                // ¿La tele nunca llegó a reproducir? Entonces se corta y se avisa, en vez de quedar "transmitiendo"
                val segundos = (System.currentTimeMillis() - desde) / 1000
                val recibido = ServidorTransmision.bytesEnviados - bytesAlEmpezar
                val noArranco = try {
                    when {
                        d != null -> !vioReproducir && segundos >= 25 &&
                            d.estado().let { it in setOf("STOPPED", "NO_MEDIA_PRESENT", "") || recibido < 256 * 1024 }
                        w != null -> segundos >= 35 && recibido < 1024 * 1024
                        cast != null -> cast!!.let { c ->
                            if (c.estado == "PLAYING" || c.estado == "PAUSED") vioReproducir = true
                            !vioReproducir && ((c.estado == "IDLE" && c.motivoFin == "ERROR") || (segundos >= 40 && c.estado != "BUFFERING"))
                        }
                        else -> false
                    }
                } catch (e: Exception) { false }
                if (noArranco) {
                    Log.w(TAG, "La tele no reproduce el video (recibió $recibido bytes en ${segundos}s)")
                    vigilante = null // que detener() no cancele este mismo vigilante a mitad de camino
                    detener()
                    ultimoError = if (convertido) tr("La tele no pudo reproducir el video ni convertido. Probá con otro servidor.")
                        else tr("La tele no pudo reproducir este video (formato no compatible). Activá \"Convertir el video para la tele\" y probá de nuevo.")
                    avisarCambio()
                    return@launch
                }
                val terminado = try {
                    when {
                        d != null -> {
                            val estado = d.estado()
                            if (estado == "PLAYING") {
                                vioReproducir = true
                                posicion()?.let { (p, dur) -> ultimaPos = p; if (dur > 0) ultimaDur = dur }
                            }
                            val parado = vioReproducir && !enPausa && estado in setOf("STOPPED", "NO_MEDIA_PRESENT")
                            val alFinal = (ultimaDur > 0 && ultimaPos >= ultimaDur - 120_000) || ServidorTransmision.finDelFlujo > inicioServido
                            if (parado && !alFinal) {
                                // Se cerró el video desde la tele (botón atrás, otra entrada...): no es el final del episodio
                                cortar(tr("La tele dejó de reproducir el video. El episodio quedó guardado donde iba."))
                                return@launch
                            }
                            parado && alFinal
                        }
                        cast != null -> {
                            val c = cast!!
                            if (c.appCerrada || (vioReproducir && c.estado == "IDLE" && c.motivoFin in setOf("CANCELLED", "INTERRUPTED"))) {
                                cortar(tr("Se cerró el video en {0}. El episodio quedó guardado donde iba.", tv?.nombre ?: tr("el Chromecast")))
                                return@launch
                            }
                            if (vioReproducir && c.estado == "IDLE" && c.motivoFin == "ERROR") {
                                cortar(tr("El Chromecast no pudo seguir reproduciendo el video. El episodio quedó guardado donde iba."))
                                return@launch
                            }
                            vioReproducir && c.estado == "IDLE" && c.motivoFin == "FINISHED"
                        }
                        w != null -> {
                            val app = w.appEnPrimerPlano()
                            if (appVisor == null && app != null) appVisor = app
                            val cerroVisor = app != null && appVisor != null && app != appVisor
                            if (cerroVisor && ServidorTransmision.finDelFlujo <= inicioServido) {
                                cortar(tr("Se cerró el video en la tele. El episodio quedó guardado donde iba."))
                                return@launch
                            }
                            ServidorTransmision.finDelFlujo > inicioServido && cerroVisor
                        }
                        else -> false
                    }
                } catch (e: Exception) { false }
                if (terminado) {
                    Log.i(TAG, "El episodio terminó en la tele")
                    guardarProgreso(terminado = true)
                    if (autoSiguienteActivado() && siguienteEpisodio != null) {
                        alcance.launch { siguiente() }
                    } else {
                        ponerAviso(tr("Terminó el episodio"))
                    }
                    return@launch
                }
            }
        }
    }

    /**
     * Busca el video del episodio siguiente y lo manda a la misma tele.
     * Lo usan el fin automático, la notificación y el panel. Devuelve false si no se pudo.
     */
    suspend fun siguiente(): Boolean {
        if (pasandoAlSiguiente) return false
        val actual = video ?: return false
        val televisor = tv ?: return false
        val sig = siguienteEpisodio ?: run { ponerAviso(tr("No hay episodio siguiente")); return false }
        pasandoAlSiguiente = true
        try {
            ponerAviso(tr("Buscando el episodio {0}…", sig.numero))
            val extraido = withContext(Dispatchers.IO) {
                Fuentes.porId(actual.fuenteId)?.let { fuente -> ResolverEpisodio.resolver(fuente, sig.urlEpisodio) }
            }
            if (extraido == null) {
                ponerAviso(tr("No se pudo abrir el episodio {0}: probá elegirlo a mano", sig.numero))
                return false
            }
            val nuevo = actual.copy(
                url = extraido.url,
                encabezados = extraido.encabezados,
                esHls = extraido.esHls,
                titulo = tr("{0} - Episodio {1}", actual.nombreAnime, sig.numero).trim(),
                posicionMs = 0,
                linkEpisodio = sig.urlEpisodio,
                capitulo = tr("Episodio {0}", sig.numero),
                indice = actual.indice + 1,
            )
            empezar(televisor, nuevo) {}
            registrarVisto(nuevo)
            return true
        } catch (e: Exception) {
            Log.w(TAG, "No se pudo pasar al siguiente", e)
            ponerAviso(tr("No se pudo pasar al siguiente: {0}", e.message))
            return false
        } finally {
            pasandoAlSiguiente = false
        }
    }

    /** Queda en el historial ("Seguir viendo"); el visto se marca al pasar el 85 %, igual que en la PC. */
    fun registrarVisto(v: VideoParaTV) {
        if (video === v) guardarProgreso() else {
            val ep = v.episodios.getOrNull(v.indice) ?: return
            if (v.urlAnime.isBlank()) return
            Biblioteca.registrar(EntradaHistorial(v.urlAnime, v.nombreAnime, v.imagenAnime, ep.urlEpisodio, ep.numero, v.posicionMs, 0, total = v.episodios.size))
        }
    }

    /** Guarda en el historial el minuto actual de la tele, y marca visto si ya pasó el 85 % (o si terminó). */
    private fun guardarProgreso(terminado: Boolean = false) {
        val v = video ?: return
        val ep = v.episodios.getOrNull(v.indice) ?: return
        if (v.urlAnime.isBlank()) return
        val dur = duracionTele
        val pos = if (terminado && dur > 0) dur else posicionTele
        Biblioteca.registrar(EntradaHistorial(v.urlAnime, v.nombreAnime, v.imagenAnime, ep.urlEpisodio, ep.numero, pos, dur, total = v.episodios.size))
        if (terminado || (dur > 0 && pos >= dur * 0.85)) {
            if (ep.numero !in Biblioteca.vistos(v.urlAnime)) Biblioteca.marcar(v.urlAnime, listOf(ep.numero), true, v.nombreAnime)
        }
    }

    /** Actualiza el minuto de la tele (DLNA lo pregunta; webOS lo calcula con el reloj). */
    private suspend fun actualizarPosicion() {
        val ahora = System.currentTimeMillis()
        if (dlna != null || cast != null) {
            posicion()?.let { (p, d) -> if (p > 0) posicionTele = p; if (d > 0) duracionTele = d }
        } else if (webos != null && !enPausa) {
            posicionTele += ahora - relojDesde
            if (duracionTele > 0) posicionTele = posicionTele.coerceAtMost(duracionTele)
        }
        relojDesde = ahora
    }

    /** La tele se desconectó o cerró el video: se guarda dónde quedó y la sesión se termina. */
    private suspend fun cortar(motivo: String) {
        Log.w(TAG, "Fin de la transmisión: $motivo")
        guardarProgreso()
        vigilante = null // que detener() no cancele este mismo vigilante a mitad de camino
        detener(avisarALaTele = false)
        ultimoError = motivo
        avisarCambio()
    }

    // ------------------------------------------------------------------ controles

    suspend fun alternarPausa() = withContext(Dispatchers.IO) {
        actualizarPosicion()
        if (enPausa) { dlna?.play(); webos?.play(); cast?.play() } else { dlna?.pausa(); webos?.pausa(); cast?.pausa() }
        enPausa = !enPausa
        guardarProgreso()
        avisarCambio()
    }

    /** Adelanta o atrasa (solo DLNA). */
    suspend fun mover(deltaMs: Long) {
        val (pos, dur) = posicion() ?: return
        val destino = (pos + deltaMs).coerceAtLeast(0).let { if (dur > 0) it.coerceAtMost(dur - 1000) else it }
        irA(destino)
    }

    suspend fun irA(ms: Long) = withContext(Dispatchers.IO) {
        cast?.let { cc ->
            val e = enlace
            if (e != null && e.continuo) {
                val inicio = e.indiceInicio(ms)
                cc.reproducir(e.desde(inicio), e.mime, video?.titulo.orEmpty(), video?.imagen, 0, e.duracionMs, null)
                desplazamientoMs = inicio
                posicionTele = inicio
            } else { cc.irA(ms); posicionTele = ms }
            enPausa = false
            relojDesde = System.currentTimeMillis()
            avisarCambio()
            return@withContext
        }
        val c = dlna ?: return@withContext
        val e = enlace
        if (e != null && e.continuo) {
            // Video armado desde HLS: se le vuelve a mandar empezando en ese minuto
            val inicio = e.indiceInicio(ms)
            c.reproducir(e.desde(inicio), video?.titulo.orEmpty(), e.mime, video?.imagen)
            desplazamientoMs = inicio
            enPausa = false
            posicionTele = inicio
            avisarCambio()
        } else { c.irA(ms); posicionTele = ms }
        relojDesde = System.currentTimeMillis()
    }

    /** (posición, duración) en ms, o null si la tele no lo informa. */
    suspend fun posicion(): Pair<Long, Long>? = withContext(Dispatchers.IO) {
        try {
            cast?.let { cc ->
                cc.actualizar()
                val e = enlace
                return@withContext if (e != null && e.continuo) (cc.posicionMs + desplazamientoMs) to e.duracionMs
                    else cc.posicionMs to (cc.duracionMs.takeIf { it > 0 } ?: e?.duracionMs ?: 0L)
            }
            val c = dlna ?: return@withContext null
            val (pos, dur) = c.posicion()
            val e = enlace
            if (e != null && e.continuo) (pos + desplazamientoMs) to e.duracionMs else pos to dur
        } catch (e: Exception) { null }
    }

    suspend fun volumen(subir: Boolean) = withContext(Dispatchers.IO) {
        dlna?.let { c ->
            val actual = c.volumen() ?: 15
            c.ponerVolumen(actual + if (subir) 3 else -3)
        }
        webos?.let { if (subir) it.subirVolumen() else it.bajarVolumen() }
        cast?.let { it.ponerVolumen(it.volumenActual + if (subir) 0.05 else -0.05) }
    }

    /** Corta la transmisión, apaga el servidor y la notificación. */
    suspend fun detener(cerrarServicio: Boolean = true, avisarALaTele: Boolean = true) = withContext(Dispatchers.IO) {
        vigilante?.cancel()
        vigilante = null
        if (avisarALaTele && video != null) {
            // Último minuto antes de cortar, para que la PC siga desde ahí
            runCatching { actualizarPosicion(); guardarProgreso() }
            try { dlna?.detener() } catch (e: Exception) { }
            try { webos?.detener() } catch (e: Exception) { }
            try { cast?.detener() } catch (e: Exception) { }
        }
        webos?.cerrar()
        cast?.cerrar()
        dlna = null
        webos = null
        cast = null
        enlace = null
        desplazamientoMs = 0
        tv = null
        video = null
        enPausa = false
        if (cerrarServicio) {
            aviso = null
            ServidorTransmision.detener()
        }
        avisarCambio()
    }
}
