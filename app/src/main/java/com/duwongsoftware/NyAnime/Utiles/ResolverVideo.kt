package com.duwongsoftware.NyAnime.Utiles

import android.util.Base64
import android.util.Log
import org.jsoup.Jsoup

/**
 * Obtiene el link del video (.m3u8) de un episodio de jkanime SIN abrir el WebView,
 * para poder descargar varios episodios seguidos en segundo plano.
 * Es el mismo camino que usa el reproductor cuando reintenta:
 *   página del episodio -> reproductor jkplayer/um -> url: atob('...') -> .m3u8
 */
object ResolverVideo {

    private const val TAG = "ResolverVideo"

    /** true si [url] es la página de un episodio (no un link directo a video). */
    fun esPaginaDeEpisodio(url: String): Boolean =
        url.contains("jkanime.net/") && !url.contains(".m3u8") && !url.contains(".mp4") && !url.contains("/stream")

    /** Devuelve el link del video o null si no se pudo. */
    fun linkDeVideo(paginaEpisodio: String): String? = try {
        val html = Jsoup.connect(paginaEpisodio)
            .userAgent(Red.USER_AGENT)
            .timeout(Red.TIMEOUT_MS)
            .maxBodySize(0)
            .get()
            .html()
        val reproductor = Regex("""https://jkanime\.net/jkplayer/um\?[^"'\\\s]+""").find(html)?.value
        if (reproductor == null) {
            Log.e(TAG, "No se encontró el reproductor en $paginaEpisodio")
            null
        } else {
            val htmlReproductor = Jsoup.connect(reproductor)
                .userAgent(Red.USER_AGENT)
                .referrer(paginaEpisodio)
                .timeout(Red.TIMEOUT_MS)
                .maxBodySize(0)
                .ignoreContentType(true)
                .execute()
                .body()
            val enBase64 = Regex("""url:\s*atob\(\s*['"]([A-Za-z0-9+/=_-]+)['"]\s*\)""").find(htmlReproductor)?.groupValues?.get(1)
            val link = if (enBase64 != null) String(Base64.decode(enBase64, Base64.DEFAULT))
            else Regex("""https?://[^"'\s]+\.m3u8[^"'\s]*""").find(htmlReproductor)?.value
            link?.takeIf { it.startsWith("http") }.also {
                if (it == null) Log.e(TAG, "No se encontró el link del video en el reproductor de $paginaEpisodio")
            }
        }
    } catch (e: Exception) {
        Log.e(TAG, "Error obteniendo el video de $paginaEpisodio", e)
        null
    }
}
