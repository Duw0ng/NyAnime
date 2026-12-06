package com.duwongsoftware.NyAnime.Utiles.Transmision

import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.content.ContextCompat
import com.duwongsoftware.NyAnime.Clases.Persistencia.Historial.HistorialEntity
import com.duwongsoftware.NyAnime.Utiles.EpisodiosVistos
import com.duwongsoftware.NyAnime.Utiles.Extractores.ResolverEpisodio
import com.duwongsoftware.NyAnime.Utiles.Fuentes.EpisodiosActuales
import com.duwongsoftware.NyAnime.Utiles.Fuentes.Fuentes
import com.duwongsoftware.NyAnime.inicio.RoomInicio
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
    /** "Capitulo 5" */
    val capitulo: String = "",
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
    var aviso: String? = null
        private set

    private var dlna: ClienteDLNA? = null
    private var webos: ClienteWebOS? = null
    private var enlace: ServidorTransmision.Enlace? = null
    /** En un HLS convertido, la tele cuenta desde 0 cada vez que se pide desde otro minuto. */
    private var desplazamientoMs = 0L
    private var appContext: Context? = null

    private val alcance = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var vigilante: Job? = null
    @Volatile private var pasandoAlSiguiente = false

    /** Avisos de cambios (los escucha la notificación). Se llaman desde cualquier hilo. */
    private val oyentes = mutableSetOf<() -> Unit>()
    fun escuchar(oyente: () -> Unit) = synchronized(oyentes) { oyentes.add(oyente) }
    fun dejarDeEscuchar(oyente: () -> Unit) = synchronized(oyentes) { oyentes.remove(oyente) }
    private fun avisarCambio() = synchronized(oyentes) { oyentes.toList() }.forEach { runCatching { it() } }
    private fun ponerAviso(texto: String?) { aviso = texto; avisarCambio() }

    val activa get() = tv != null
    /** Solo DLNA informa posición y permite adelantar a un minuto exacto. */
    val permiteBuscar get() = dlna != null
    /** El episodio que sigue al que se está viendo, si se conoce. */
    val siguienteEpisodio get() = video?.linkEpisodio?.let { EpisodiosActuales.siguiente(it) }

    /**
     * Manda [videoTV] a [televisor]. [alPedirPermiso] avisa que en el LG apareció el cartel para aceptar.
     * Tira una excepción con un mensaje entendible si algo falla.
     */
    suspend fun empezar(context: Context, televisor: Televisor, videoTV: VideoParaTV, alPedirPermiso: () -> Unit) {
        detener(context, cerrarServicio = false)
        val app = context.applicationContext
        appContext = app
        // El servicio mantiene vivo el servidor aunque se bloquee el celular
        ContextCompat.startForegroundService(app, Intent(app, TransmisionServicio::class.java).putExtra(TransmisionServicio.EXTRA_TV, televisor.nombre))

        withContext(Dispatchers.IO) {
            val e = ServidorTransmision.preparar(app, videoTV.url, videoTV.encabezados, videoTV.esHls)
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
                TipoTV.WEBOS -> {
                    val cliente = ClienteWebOS(app, televisor.ip)
                    if (!cliente.conectar(alPedirPermiso)) {
                        throw IllegalStateException("No se pudo conectar con la tele. ¿Está prendida y aceptaste el aviso?")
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
        }
        avisarCambio()
        vigilar(app)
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

    private fun autoSiguienteActivado(context: Context) =
        context.getSharedPreferences("Configuracion General", Context.MODE_PRIVATE).getBoolean("AutoSiguiente", true)

    /**
     * Mira cada pocos segundos si el episodio terminó en la tele.
     * DLNA: la tele pasa a STOPPED estando cerca del final.
     * webOS: no informa el minuto; se usa que el celular ya le pasó el video entero (HLS convertido)
     * y que la tele cerró el reproductor.
     */
    private fun vigilar(context: Context) {
        vigilante?.cancel()
        val inicioServido = ServidorTransmision.finDelFlujo
        vigilante = alcance.launch {
            var vioReproducir = false
            var ultimaPos = 0L
            var ultimaDur = 0L
            var appVisor: String? = null
            while (isActive && activa) {
                delay(2500)
                val d = dlna
                val w = webos
                val terminado = try {
                    when {
                        d != null -> {
                            val estado = d.estado()
                            if (estado == "PLAYING") {
                                vioReproducir = true
                                posicion()?.let { (p, dur) -> ultimaPos = p; if (dur > 0) ultimaDur = dur }
                            }
                            vioReproducir && !enPausa && estado in setOf("STOPPED", "NO_MEDIA_PRESENT") &&
                                ((ultimaDur > 0 && ultimaPos >= ultimaDur - 120_000) || ServidorTransmision.finDelFlujo > inicioServido)
                        }
                        w != null -> {
                            val app = w.appEnPrimerPlano()
                            if (appVisor == null && app != null) appVisor = app
                            ServidorTransmision.finDelFlujo > inicioServido && app != null && app != appVisor
                        }
                        else -> false
                    }
                } catch (e: Exception) { false }
                if (terminado) {
                    Log.i(TAG, "El episodio terminó en la tele")
                    if (autoSiguienteActivado(context) && siguienteEpisodio != null) {
                        alcance.launch { siguiente(context) }
                    } else {
                        ponerAviso("Terminó el episodio")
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
    suspend fun siguiente(context: Context): Boolean {
        if (pasandoAlSiguiente) return false
        val actual = video ?: return false
        val televisor = tv ?: return false
        val sig = siguienteEpisodio ?: run { ponerAviso("No hay episodio siguiente"); return false }
        pasandoAlSiguiente = true
        try {
            ponerAviso("Buscando ${sig.Cap}…")
            val extraido = withContext(Dispatchers.IO) {
                Fuentes.paraFicha(sig.Link)?.let { fuente -> ResolverEpisodio.resolver(fuente, sig.Link) }
            }
            if (extraido == null) {
                ponerAviso("No se pudo abrir ${sig.Cap} solo: abrilo desde el celular")
                return false
            }
            val nuevo = actual.copy(
                url = extraido.url,
                encabezados = extraido.encabezados,
                esHls = extraido.esHls,
                titulo = "${actual.nombreAnime} ${sig.Cap}".trim(),
                posicionMs = 0,
                linkEpisodio = sig.Link,
                capitulo = sig.Cap,
            )
            empezar(context, televisor, nuevo) {}
            registrarVisto(context, nuevo)
            return true
        } catch (e: Exception) {
            Log.w(TAG, "No se pudo pasar al siguiente", e)
            ponerAviso("No se pudo pasar al siguiente: ${e.message}")
            return false
        } finally {
            pasandoAlSiguiente = false
        }
    }

    /** Como al abrirlo en el celular: queda visto y en el historial ("Continuar viendo"). */
    private fun registrarVisto(context: Context, v: VideoParaTV) {
        val link = v.linkEpisodio ?: return
        EpisodiosVistos.numeroDe(v.capitulo)?.let { n ->
            if (EpisodiosActuales.contiene(link)) {
                EpisodiosVistos.marcar(context, EpisodiosActuales.urlAnime, v.nombreAnime, listOf(n), true)
            }
        }
        RoomInicio.appScope.launch {
            runCatching {
                RoomInicio.database_historial.HistorialDao().addTask(HistorialEntity(
                    name = "${v.nombreAnime} ${v.capitulo}", url = link, NombreAnime = v.nombreAnime,
                    CapAnime = v.capitulo, CapMax = EpisodiosActuales.lista.size.toString()))
            }
        }
    }

    // ------------------------------------------------------------------ controles

    suspend fun alternarPausa() = withContext(Dispatchers.IO) {
        if (enPausa) { dlna?.play(); webos?.play() } else { dlna?.pausa(); webos?.pausa() }
        enPausa = !enPausa
        avisarCambio()
    }

    /** Adelanta o atrasa (solo DLNA). */
    suspend fun mover(deltaMs: Long) {
        val (pos, dur) = posicion() ?: return
        val destino = (pos + deltaMs).coerceAtLeast(0).let { if (dur > 0) it.coerceAtMost(dur - 1000) else it }
        irA(destino)
    }

    suspend fun irA(ms: Long) = withContext(Dispatchers.IO) {
        val c = dlna ?: return@withContext
        val e = enlace
        if (e != null && e.continuo) {
            // Video armado desde HLS: se le vuelve a mandar empezando en ese minuto
            val inicio = e.indiceInicio(ms)
            c.reproducir(e.desde(inicio), video?.titulo.orEmpty(), e.mime, video?.imagen)
            desplazamientoMs = inicio
            enPausa = false
            avisarCambio()
        } else c.irA(ms)
    }

    /** (posición, duración) en ms, o null si la tele no lo informa. */
    suspend fun posicion(): Pair<Long, Long>? = withContext(Dispatchers.IO) {
        try {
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
    }

    /** Corta la transmisión, apaga el servidor y la notificación. */
    suspend fun detener(context: Context, cerrarServicio: Boolean = true) = withContext(Dispatchers.IO) {
        vigilante?.cancel()
        vigilante = null
        try { dlna?.detener() } catch (e: Exception) { }
        try { webos?.detener() } catch (e: Exception) { }
        webos?.cerrar()
        dlna = null
        webos = null
        enlace = null
        desplazamientoMs = 0
        tv = null
        video = null
        enPausa = false
        if (cerrarServicio) {
            aviso = null
            ServidorTransmision.detener()
            context.applicationContext.stopService(Intent(context.applicationContext, TransmisionServicio::class.java))
        }
        avisarCambio()
    }
}
