package com.duwongsoftware.nyanime.escritorio.nucleo

import com.duwongsoftware.nyanime.idioma.tr
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.sun.jna.platform.win32.Guid
import com.sun.jna.platform.win32.KnownFolders
import com.sun.jna.platform.win32.Shell32Util
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.awt.image.BufferedImage
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import javax.imageio.ImageIO

/** Capturas y clips de lo que se está viendo. Siguen aunque se cierre el reproductor. */
object Capturas {
    /** Lo que se avisa al terminar. [imagen]: la captura, para poder copiarla. */
    class Aviso(val texto: String, val archivo: File? = null, val imagen: BufferedImage? = null, val trabajando: Boolean = false)

    var aviso by mutableStateOf<Aviso?>(null)

    private const val TAG = "Capturas"
    private val alcance = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var guardandoClip = false

    val imagenes: File by lazy { File(deWindows(KnownFolders.FOLDERID_Pictures) ?: File(System.getProperty("user.home"), "Pictures"), "NyAnime") }
    val videos: File by lazy { File(deWindows(KnownFolders.FOLDERID_Videos) ?: File(System.getProperty("user.home"), "Videos"), "NyAnime") }

    internal val descargas: File by lazy { deWindows(KnownFolders.FOLDERID_Downloads) ?: File(System.getProperty("user.home"), "Downloads") }

    /** Dónde tiene el usuario esa carpeta (puede estar en OneDrive o en otro disco). */
    private fun deWindows(cual: Guid.GUID): File? =
        if (!System.getProperty("os.name").orEmpty().startsWith("Windows")) null
        else runCatching { File(Shell32Util.getKnownFolderPath(cual)) }.getOrNull()

    fun captura(imagen: BufferedImage?, titulo: String, episodio: Int, ms: Long) {
        if (imagen == null) { aviso = Aviso(tr("Todavía no hay imagen para capturar")); return }
        alcance.launch {
            aviso = try {
                val f = NombreCaptura.libre(imagenes.apply { mkdirs() }, titulo, episodio, ms, "png")
                check(ImageIO.write(imagen, "png", f)) { "sin formato PNG" }
                Logros.contar("capturas")
                Aviso(tr("Captura guardada en Imágenes"), f, imagen)
            } catch (e: Exception) {
                Log.w(TAG, "No se pudo guardar la captura", e)
                Aviso(tr("No se pudo guardar la captura"))
            }
        }
    }

    /** Guarda lo que va de [desdeMs] a [hastaMs]. [url]: el link local que se le dio a VLC. */
    fun clip(url: String, alto: Int, titulo: String, episodio: Int, desdeMs: Long, hastaMs: Long) {
        if (guardandoClip) { aviso = Aviso(tr("Ya se está guardando un clip"), trabajando = true); return }
        val vlc = VideoVlc.programa
        if (vlc == null) { aviso = Aviso(tr("Falta una parte de VLC para guardar clips. Volvé a instalar NyAnime")); return }
        val desde = desdeMs.coerceAtLeast(0)
        if (hastaMs - desde < 1_000) { aviso = Aviso(tr("Todavía no hay nada para guardar")); return }
        guardandoClip = true
        aviso = Aviso(tr("Guardando los últimos {0} segundos…", (hastaMs - desde + 500) / 1000), trabajando = true)
        alcance.launch {
            val antes = System.currentTimeMillis()
            aviso = try {
                val f = NombreCaptura.libre(videos.apply { mkdirs() }, titulo, episodio, desde, "mp4")
                Recorte(vlc.path, File(Datos.carpeta, "clip"), ::leer).hacer(url, desde, hastaMs, alto, f)
                Log.i(TAG, "Clip de ${(hastaMs - desde) / 1000} s guardado en ${(System.currentTimeMillis() - antes) / 1000} s (${f.length() / 1024} KB)")
                Logros.contar("clips")
                Aviso(tr("Clip guardado en Videos"), f)
            } catch (e: RecorteMp4.ImagenRota) {
                Log.w(TAG, "VLC no puede recortar este video")
                Aviso(tr("Este video no se puede recortar (suele pasar con los AV1). Probá con otro servidor"))
            } catch (e: Exception) {
                Log.w(TAG, "No se pudo guardar el clip", e)
                Aviso(tr("No se pudo guardar el clip"))
            } finally {
                guardandoClip = false
            }
        }
    }

    private fun leer(link: String): String {
        val c = URI(link).toURL().openConnection(java.net.Proxy.NO_PROXY) as HttpURLConnection
        c.connectTimeout = 10_000
        c.readTimeout = 30_000
        return c.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
    }
}

/** "Naruto - Episodio 5 - 12m34s.png" */
internal object NombreCaptura {
    fun de(titulo: String, episodio: Int, ms: Long): String {
        val limpio = titulo.map { if (it in "\\/:*?\"<>|" || it < ' ') ' ' else it }.joinToString("").replace(Regex("\\s+"), " ").trim().take(80).trimEnd('.', ' ')
        val s = ms / 1000
        val minuto = if (s >= 3600) "${s / 3600}h${"%02d".format(s / 60 % 60)}m${"%02d".format(s % 60)}s" else "${"%02d".format(s / 60)}m${"%02d".format(s % 60)}s"
        return "${limpio.ifEmpty { "NyAnime" }} - Episodio $episodio - $minuto"
    }

    /** Un archivo que todavía no existe. */
    fun libre(carpeta: File, titulo: String, episodio: Int, ms: Long, tipo: String): File {
        val nombre = de(titulo, episodio, ms)
        return generateSequence(1) { it + 1 }.map { File(carpeta, if (it == 1) "$nombre.$tipo" else "$nombre ($it).$tipo") }.first { !it.exists() }
    }
}
