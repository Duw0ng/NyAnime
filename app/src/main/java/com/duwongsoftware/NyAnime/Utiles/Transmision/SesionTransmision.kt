package com.duwongsoftware.NyAnime.Utiles.Transmision

import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Lo que hace falta para mandar un video a la tele. */
data class VideoParaTV(
    val url: String,
    val encabezados: Map<String, String>,
    val esHls: Boolean,
    val titulo: String,
    val imagen: String? = null,
    /** Desde dónde seguir (lo que ya se vio en el celular). */
    val posicionMs: Long = 0
)

/**
 * La transmisión en curso (una sola a la vez): a qué tele, qué video y los controles.
 * Todas las funciones se llaman desde corrutinas; el trabajo de red va en segundo plano.
 */
object SesionTransmision {
    private const val TAG = "SesionTransmision"

    var tv: Televisor? = null
        private set
    var video: VideoParaTV? = null
        private set
    var enPausa = false
        private set

    private var dlna: ClienteDLNA? = null
    private var webos: ClienteWebOS? = null
    private var enlace: ServidorTransmision.Enlace? = null
    /** En un HLS convertido, la tele cuenta desde 0 cada vez que se pide desde otro minuto. */
    private var desplazamientoMs = 0L

    val activa get() = tv != null
    /** Solo DLNA informa posición y permite adelantar a un minuto exacto. */
    val permiteBuscar get() = dlna != null

    /**
     * Manda [videoTV] a [televisor]. [alPedirPermiso] avisa que en el LG apareció el cartel para aceptar.
     * Tira una excepción con un mensaje entendible si algo falla.
     */
    suspend fun empezar(context: Context, televisor: Televisor, videoTV: VideoParaTV, alPedirPermiso: () -> Unit) {
        detener(context, cerrarServicio = false)
        val app = context.applicationContext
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
        }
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

    suspend fun alternarPausa() = withContext(Dispatchers.IO) {
        if (enPausa) { dlna?.play(); webos?.play() } else { dlna?.pausa(); webos?.pausa() }
        enPausa = !enPausa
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
            ServidorTransmision.detener()
            context.applicationContext.stopService(Intent(context.applicationContext, TransmisionServicio::class.java))
        }
    }
}
