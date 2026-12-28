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
import uk.co.caprica.vlcj.factory.discovery.strategy.NativeDiscoveryStrategy
import uk.co.caprica.vlcj.factory.discovery.strategy.WindowsNativeDiscoveryStrategy
import uk.co.caprica.vlcj.factory.discovery.strategy.LinuxNativeDiscoveryStrategy
import uk.co.caprica.vlcj.factory.discovery.strategy.OsxNativeDiscoveryStrategy
import uk.co.caprica.vlcj.log.LogEventListener
import uk.co.caprica.vlcj.log.LogLevel
import uk.co.caprica.vlcj.player.base.MediaPlayer
import uk.co.caprica.vlcj.player.base.MediaPlayerEventAdapter
import uk.co.caprica.vlcj.player.embedded.EmbeddedMediaPlayer
import uk.co.caprica.vlcj.player.embedded.videosurface.callback.BufferFormat
import uk.co.caprica.vlcj.player.embedded.videosurface.callback.BufferFormatCallback
import uk.co.caprica.vlcj.player.embedded.videosurface.callback.RenderCallback
import uk.co.caprica.vlcj.player.embedded.videosurface.callback.format.RV32BufferFormat
import java.awt.image.BufferedImage
import java.io.File
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean
import javax.swing.SwingUtilities

/**
 * Reproductor basado en el motor de VLC (libVLC a través de vlcj). En Windows viene con la app;
 * si por algo no está, se usa el VLC instalado en la PC.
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

        /** El motor de VLC que viene con la app (la arma la tarea copiarVlc de Gradle), o null si no está. */
        private val carpetaIncluida: File? by lazy {
            System.getProperty("compose.application.resources.dir")?.let { File(it, "vlc") }
                ?.takeIf { File(it, "libvlc.dll").exists() && File(it, "libvlccore.dll").exists() }
        }

        /** Le indica a vlcj la carpeta incluida. Los plugins están al lado de las .dll: VLC los encuentra solo. */
        private object VlcIncluido : NativeDiscoveryStrategy {
            override fun supported() = carpetaIncluida != null
            override fun discover(): String? = carpetaIncluida?.absolutePath
            override fun onFound(path: String) = true
            override fun onSetPluginPath(path: String) = true
        }

        @Volatile private var carpetaEncontrada: File? = null

        /** El programa de VLC, para guardar clips por separado de lo que se está viendo; null si no está. */
        val programa: File? get() = if (!disponible) null else listOfNotNull(carpetaIncluida, carpetaEncontrada)
            .firstNotNullOfOrNull { c -> listOf("vlc.exe", "vlc").map { File(c, it) }.firstOrNull { it.isFile } }

        /** ¿Hay motor de VLC? Se busca una sola vez: primero el incluido y después el instalado en la PC. */
        val disponible: Boolean by lazy {
            runCatching {
                val busqueda = NativeDiscovery(VlcIncluido, WindowsNativeDiscoveryStrategy(), LinuxNativeDiscoveryStrategy(), OsxNativeDiscoveryStrategy())
                busqueda.discover().also { if (it) carpetaEncontrada = busqueda.discoveredPath()?.let { p -> File(p) } }.also { Log.i(TAG, if (it) "Motor de VLC: ${busqueda.discoveredPath()}" else "No se encontró el motor de VLC") }
            }.onFailure { Log.w(TAG, "No se pudo buscar VLC", it) }.getOrDefault(false)
        }

        /**
         * Carga VLC de antemano (en segundo plano, al abrir la app) y, la primera vez, arma su lista de plugins
         * (plugins.dat). Sin esa lista VLC revisa sus ~300 archivos cada vez que se abre un episodio.
         */
        @Synchronized
        fun preparar() {
            if (listo) return
            try { armarListaDePlugins() } finally { listo = true }
        }

        /** true cuando ya terminó [preparar]: desde ahí crear el reproductor es rápido y no traba la ventana. */
        @Volatile var listo = false
            private set

        private fun armarListaDePlugins() {
            if (!disponible) return
            val carpeta = carpetaIncluida ?: return
            val lista = File(carpeta, "plugins/plugins.dat")
            val marca = "${carpeta.absolutePath}|${File(carpeta, "libvlccore.dll").lastModified()}"
            if (lista.exists() && Datos.leerTexto("vlc-plugins.txt") == marca) return
            runCatching {
                MediaPlayerFactory("--quiet", "--reset-plugins-cache").release()
                if (lista.exists()) Datos.guardarTexto("vlc-plugins.txt", marca)
                Log.i(TAG, "Lista de plugins de VLC: ${if (lista.exists()) "lista" else "no se pudo guardar"}")
            }.onFailure { Log.w(TAG, "No se pudo armar la lista de plugins", it) }
        }
    }

    /** Último cuadro, listo para dibujar. */
    var cuadro by mutableStateOf<ImageBitmap?>(null)
        private set

    private val fabrica = MediaPlayerFactory(
        "--no-video-title-show", "--quiet", "--network-caching=2000", "--http-reconnect",
        // Por defecto sin decodificación por hardware (se pide para cada video, ver reproducir).
        // Con AV1, el decodificador de ffmpeg
        // (avcodec) solo funciona con GPU: probaba dxva2/d3d11/vaapi, VLC armaba y desarmaba la salida de video y la
        // app se cerraba entera. dav1d decodifica AV1 por software sin ese problema.
        "--avcodec-hw=none", "--codec=dav1d,any"
    )
    val jugador: EmbeddedMediaPlayer = fabrica.mediaPlayers().newEmbeddedMediaPlayer()

    /** Mensajes de VLC (advertencias y errores) al registro de la app. */
    private val registroVlc = runCatching {
        fabrica.application().newLog().apply {
            level = LogLevel.NOTICE // para saber si usa la placa de video
            addLogListener(object : LogEventListener {
                override fun log(level: LogLevel?, module: String?, file: String?, line: Int?, name: String?,
                                 header: String?, id: Int?, message: String?) {
                    if (level == LogLevel.NOTICE) {
                        AceleradorVideo.atenderRegistro(message.orEmpty())
                        if (!ProxyVideo.detallado) return
                    }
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

    /** Una copia del cuadro que se está viendo, en su tamaño real. Hay que llamarla desde el hilo de la ventana. */
    fun captura(): BufferedImage? {
        if (liberado || cuadro == null || bitmap.width <= 0) return null
        val w = bitmap.width
        val h = bitmap.height
        val b = bitmap.readPixels(ImageInfo(w, h, ColorType.BGRA_8888, ColorAlphaType.OPAQUE), w * 4) ?: return null
        val pixeles = IntArray(w * h) { i -> val p = i * 4; ((b[p + 2].toInt() and 255) shl 16) or ((b[p + 1].toInt() and 255) shl 8) or (b[p].toInt() and 255) }
        return BufferedImage(w, h, BufferedImage.TYPE_INT_RGB).also { it.setRGB(0, 0, w, h, pixeles, 0, w) }
    }

    /** true si el video que se está viendo se pidió con la placa de video. */
    @Volatile var conGpu = false
        private set
    /** ¿Ya se dibujó algún cuadro de este video? */
    val hayImagen: Boolean get() = primerCuadro > 0

    /** Reproduce [url] empezando en [desdeMs]. Con [gpu], VLC intenta decodificar con la placa de video y si no puede usa el procesador. */
    fun reproducir(url: String, desdeMs: Long = 0, gpu: Boolean = false) {
        conGpu = gpu
        if (gpu) AceleradorVideo.marcar()
        cuadro = null
        primerCuadro = 0L
        val opciones = buildList {
            if (desdeMs > 5_000) add(":start-time=${desdeMs / 1000}")
            if (gpu) add(":avcodec-hw=any")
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
    fun irA(ms: Long) {
        if (conGpu) AceleradorVideo.marcar()
        jugador.controls().setTime(ms.coerceAtLeast(0))
    }
    fun saltar(ms: Long) = jugador.controls().skipTime(ms)

    var volumen: Int
        get() = runCatching { jugador.audio().volume() }.getOrDefault(100)
        set(v) { jugador.audio().setVolume(v.coerceIn(0, 150)) }

    /** Una pista de audio o de subtítulos del video. */
    data class Pista(val id: Int, val nombre: String)

    private fun pistas(l: List<uk.co.caprica.vlcj.player.base.TrackDescription>) =
        l.map { Pista(it.id(), ReglasReproductor.nombrePista(it.id(), it.description())) }

    val pistasAudio: List<Pista> get() = runCatching { pistas(jugador.audio().trackDescriptions()).filter { it.id >= 0 } }.getOrDefault(emptyList())
    var pistaAudio: Int
        get() = runCatching { jugador.audio().track() }.getOrDefault(-1)
        set(id) { runCatching { jugador.audio().setTrack(id) } }

    /** Sin contar "Desactivados" (que es -1). */
    val pistasSubtitulos: List<Pista> get() = runCatching { pistas(jugador.subpictures().trackDescriptions()).filter { it.id >= 0 } }.getOrDefault(emptyList())
    var pistaSubtitulos: Int
        get() = runCatching { jugador.subpictures().track() }.getOrDefault(-1)
        set(id) { runCatching { jugador.subpictures().setTrack(id) } }

    /** Agrega un archivo de subtítulos (.srt, .ass…) al video que se está viendo y lo activa. */
    fun cargarSubtitulos(archivo: File): Boolean = runCatching { jugador.subpictures().setSubTitleFile(archivo) }.getOrDefault(false)

    /** Cuánto se atrasan los subtítulos (negativo: se adelantan). */
    var retrasoSubtitulosMs: Long
        get() = runCatching { jugador.subpictures().delay() / 1000 }.getOrDefault(0L)
        set(ms) { runCatching { jugador.subpictures().setDelay(ms * 1000) } }

    fun liberar() {
        if (liberado) return
        liberado = true
        runCatching { jugador.controls().stop() }
        runCatching { registroVlc?.release() }
        runCatching { jugador.release() }
        runCatching { fabrica.release() }
        bitmap.close()
        AceleradorVideo.borrarMarca()
    }
}
