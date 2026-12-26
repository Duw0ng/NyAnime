package com.duwongsoftware.nyanime.escritorio.nucleo

import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.ImageInfo
import uk.co.caprica.vlcj.factory.MediaPlayerFactory
import uk.co.caprica.vlcj.factory.discovery.NativeDiscovery
import uk.co.caprica.vlcj.log.LogEventListener
import uk.co.caprica.vlcj.log.LogLevel
import uk.co.caprica.vlcj.player.base.MediaPlayer
import uk.co.caprica.vlcj.player.base.MediaPlayerEventAdapter
import uk.co.caprica.vlcj.player.embedded.EmbeddedMediaPlayer
import uk.co.caprica.vlcj.player.embedded.videosurface.callback.BufferFormat
import uk.co.caprica.vlcj.player.embedded.videosurface.callback.BufferFormatCallback
import uk.co.caprica.vlcj.player.embedded.videosurface.callback.RenderCallback
import uk.co.caprica.vlcj.player.embedded.videosurface.callback.format.RV32BufferFormat
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean
import javax.swing.SwingUtilities

/**
 * Reproductor basado en el VLC instalado en la PC (libVLC a través de vlcj).
 *
 * VLC decodifica y le pasa cada cuadro a NyAnime, que lo dibuja dentro de la ventana de Compose
 * (así los controles se pueden poner encima del video, cosa que no se puede con una ventana nativa).
 */
class VideoVlc(private val eventos: Eventos) {

    interface Eventos {
        fun alEmpezar() {}
        fun alTerminar() {}
        fun alFallar() {}
    }

    companion object {
        private const val TAG = "VideoVlc"

        /** ¿Se encontró VLC en la PC? Se busca una sola vez. */
        val disponible: Boolean by lazy {
            runCatching { NativeDiscovery().discover() }.onFailure { Log.w(TAG, "No se pudo buscar VLC", it) }.getOrDefault(false)
        }
    }

    /** Último cuadro, listo para dibujar. */
    var cuadro by mutableStateOf<ImageBitmap?>(null)
        private set

    private val fabrica = MediaPlayerFactory(
        "--no-video-title-show", "--quiet", "--network-caching=2000", "--http-reconnect",
        // Sin decodificación por hardware: los cuadros se copian a la app (RV32). Con AV1, el decodificador de ffmpeg
        // (avcodec) solo funciona con GPU: probaba dxva2/d3d11/vaapi, VLC armaba y desarmaba la salida de video y la
        // app se cerraba entera. dav1d decodifica AV1 por software sin ese problema.
        "--avcodec-hw=none", "--codec=dav1d,any"
    )
    val jugador: EmbeddedMediaPlayer = fabrica.mediaPlayers().newEmbeddedMediaPlayer()

    /** Mensajes de VLC (advertencias y errores) al registro de la app. */
    private val registroVlc = runCatching {
        fabrica.application().newLog().apply {
            level = if (ProxyVideo.detallado) LogLevel.NOTICE else LogLevel.WARNING
            addLogListener(object : LogEventListener {
                override fun log(level: LogLevel?, module: String?, file: String?, line: Int?, name: String?,
                                 header: String?, id: Int?, message: String?) {
                    if (level == LogLevel.DEBUG) {
                        val m = message.orEmpty()
                        val interesa = listOf("chroma", "using ", "converter", "vout", "format", "size", "decoder").any { m.contains(it, true) }
                        if (!interesa || m.contains("recursion")) return
                    }
                    Log.i("VLC", "[$level] $module: $message")
                }
            })
        }
    }.onFailure { Log.w(TAG, "Sin registro de VLC", it) }.getOrNull()

    private var ancho = 0
    private var alto = 0
    private var bytes = ByteArray(0)
    private val bitmap = Bitmap()
    private val pendiente = AtomicBoolean(false)
    @Volatile private var liberado = false

    init {
        val formato = object : BufferFormatCallback {
            override fun getBufferFormat(sourceWidth: Int, sourceHeight: Int): BufferFormat {
                ancho = sourceWidth
                alto = sourceHeight
                Log.i(TAG, "Formato de cuadro pedido por VLC: ${sourceWidth}x$sourceHeight")
                bytes = ByteArray(sourceWidth * sourceHeight * 4)
                return RV32BufferFormat(sourceWidth, sourceHeight)
            }

            override fun allocatedBuffers(buffers: Array<out ByteBuffer>) {}
        }
        val dibujo = object : RenderCallback {
            override fun display(mediaPlayer: MediaPlayer, nativeBuffers: Array<out ByteBuffer>, bufferFormat: BufferFormat) {
                if (primerCuadro == 0L) primerCuadro = System.currentTimeMillis()
                if (liberado || !pendiente.compareAndSet(false, true)) return // si la pantalla no llegó a dibujar el anterior, se saltea
                val buf = nativeBuffers[0]
                buf.rewind()
                val n = minOf(buf.remaining(), bytes.size)
                buf.get(bytes, 0, n)
                val w = ancho
                val h = alto
                SwingUtilities.invokeLater {
                    try {
                        if (!liberado && w > 0 && h > 0) {
                            val info = ImageInfo(w, h, ColorType.BGRA_8888, ColorAlphaType.OPAQUE)
                            if (bitmap.installPixels(info, bytes, w * 4)) cuadro = bitmap.asComposeImageBitmap()
                        }
                    } finally {
                        pendiente.set(false)
                    }
                }
            }
        }
        jugador.videoSurface().set(fabrica.videoSurfaces().newVideoSurface(formato, dibujo, true))
        jugador.events().addMediaPlayerEventListener(object : MediaPlayerEventAdapter() {
            override fun playing(mediaPlayer: MediaPlayer) { cargando = false; eventos.alEmpezar() }
            override fun finished(mediaPlayer: MediaPlayer) { cargando = false; eventos.alTerminar() }
            override fun error(mediaPlayer: MediaPlayer) { cargando = false; eventos.alFallar() }
            override fun opening(mediaPlayer: MediaPlayer) { cargando = true }
            override fun buffering(mediaPlayer: MediaPlayer, newCache: Float) { cargando = newCache < 100f }
        })
    }

    /** Reproduce [url] empezando en [desdeMs]. */
    fun reproducir(url: String, desdeMs: Long = 0) {
        cuadro = null
        primerCuadro = 0L
        val opciones = buildList {
            if (desdeMs > 5_000) add(":start-time=${desdeMs / 1000}")
        }
        jugador.media().play(url, *opciones.toTypedArray())
    }

    fun detener() = runCatching { jugador.controls().stop() }

    val tiempo: Long get() = runCatching { jugador.status().time() }.getOrDefault(0L)
    val duracion: Long get() = runCatching { jugador.status().length() }.getOrDefault(0L)
    val reproduciendo: Boolean get() = runCatching { jugador.status().isPlaying }.getOrDefault(false)

    @Volatile private var primerCuadro = 0L

    /**
     * true cuando ya se dibujan cuadros hace un rato. Antes de eso no conviene saltar: con algunos videos
     * (AV1 de AnimeAV1) un salto mientras VLC arma la salida de video cierra toda la app.
     */
    val estable: Boolean get() = primerCuadro > 0 && System.currentTimeMillis() - primerCuadro > 2000

    /** true mientras abre el video o se queda cargando (para "esperar a todos" en las salas). */
    @Volatile var cargando = false
        private set

    fun alternarPausa() = jugador.controls().pause()
    fun play() = runCatching { jugador.controls().setPause(false) }
    fun pausa() = runCatching { jugador.controls().setPause(true) }
    /** Velocidad (1.0 normal); la usan las salas para alcanzar a los demás sin saltar. */
    fun velocidad(v: Float) = runCatching { jugador.controls().setRate(v) }
    fun irA(ms: Long) = jugador.controls().setTime(ms.coerceAtLeast(0))
    fun saltar(ms: Long) = jugador.controls().skipTime(ms)

    var volumen: Int
        get() = runCatching { jugador.audio().volume() }.getOrDefault(100)
        set(v) { jugador.audio().setVolume(v.coerceIn(0, 150)) }

    fun liberar() {
        if (liberado) return
        liberado = true
        runCatching { jugador.controls().stop() }
        runCatching { registroVlc?.release() }
        runCatching { jugador.release() }
        runCatching { fabrica.release() }
        bitmap.close()
    }
}
