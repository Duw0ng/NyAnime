package com.duwongsoftware.nyanime.escritorio.transmision

import com.duwongsoftware.nyanime.idioma.tr
import android.util.Log
import uk.co.caprica.vlcj.factory.MediaPlayerFactory
import uk.co.caprica.vlcj.player.base.MediaPlayer
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.ServerSocket
import java.net.URL

/**
 * Convierte el video a algo que cualquier tele reproduce (H.264 + AAC en MPEG-TS) usando el VLC de la PC.
 *
 * Hace falta cuando el servidor da el video en un formato que la tele no conoce (por ejemplo AV1 o HEVC
 * en fMP4: la tele dice "codec no reconocido"). VLC lee el video (por el proxy local, con los encabezados
 * correctos), lo convierte en vivo a la velocidad normal de reproducción y lo deja en un puerto local;
 * el servidor de transmisión se lo pasa a la tele. Para adelantar se vuelve a convertir desde otro minuto.
 * Solo hay una conversión a la vez (una tele a la vez).
 */
object ConversorVlc {
    private const val TAG = "ConversorVlc"

    private val fabrica: MediaPlayerFactory by lazy {
        MediaPlayerFactory("--quiet", "--vout=dummy", "--aout=dummy", "--no-video-title-show", "--network-caching=3000")
    }
    private var jugador: MediaPlayer? = null

    /** Empieza a convertir [urlLocal] desde [desdeMs] y devuelve el video convertido a medida que sale. */
    @Synchronized
    fun abrir(urlLocal: String, desdeMs: Long): InputStream {
        detener()
        val puerto = ServerSocket(0).use { it.localPort }
        val salida = "#transcode{vcodec=h264,venc=x264{preset=veryfast,profile=high,level=41},vb=5000," +
            "maxwidth=1920,maxheight=1080,acodec=mp4a,ab=192,channels=2,samplerate=48000,soverlay}" +
            ":std{access=http,mux=ts,dst=127.0.0.1:$puerto/tv.ts}"
        val opciones = buildList {
            add(":sout=$salida")
            add(":sout-keep")
            if (desdeMs > 1000) add(":start-time=${desdeMs / 1000}")
        }
        val j = fabrica.mediaPlayers().newMediaPlayer()
        jugador = j
        Log.i(TAG, "Convirtiendo para la tele desde ${desdeMs / 1000}s (puerto $puerto)")
        if (!j.media().play(urlLocal, *opciones.toTypedArray())) {
            detener()
            throw IOException(tr("VLC no pudo abrir el video para convertirlo"))
        }
        // VLC tarda un par de segundos en arrancar la salida: se reintenta hasta que conteste
        val fin = System.currentTimeMillis() + 20_000
        var ultimo: Exception? = null
        while (System.currentTimeMillis() < fin) {
            try {
                val con = (URL("http://127.0.0.1:$puerto/tv.ts").openConnection() as HttpURLConnection).apply {
                    connectTimeout = 2000
                    readTimeout = 30_000
                }
                if (con.responseCode == 200) {
                    val entrada = con.inputStream
                    return object : FilterInputStream(entrada) {
                        override fun close() {
                            runCatching { super.close() }
                            if (jugador === j) detener()
                        }
                    }
                }
                con.disconnect()
            } catch (e: Exception) {
                ultimo = e
            }
            Thread.sleep(400)
        }
        detener()
        throw IOException(tr("VLC no empezó a convertir el video: {0}", ultimo?.message ?: tr("sin respuesta")))
    }

    @Synchronized
    fun detener() {
        val j = jugador ?: return
        jugador = null
        runCatching { j.controls().stop() }
        runCatching { j.release() }
    }
}
