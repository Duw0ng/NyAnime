package com.duwongsoftware.NyAnime.Utiles

import org.jsoup.Connection
import org.jsoup.Jsoup

/**
 * Punto único para las conexiones a jkanime.
 * Si el sitio cambia algo (user agent, tiempos, cabeceras), se corrige acá y listo.
 */
object Red {
    /** Mismo user agent que usan el WebView y ExoPlayer: si se cambia, cambiarlo en todos lados a la vez. */
    const val USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/105.0.0.0 Safari/537.36"

    /** Antes había conexiones con timeout(0) = esperar para siempre si el sitio no responde. */
    const val TIMEOUT_MS = 20_000

    fun conectar(url: String): Connection =
        Jsoup.connect(url)
            .userAgent(USER_AGENT)
            .timeout(TIMEOUT_MS)
            .maxBodySize(0)
}
