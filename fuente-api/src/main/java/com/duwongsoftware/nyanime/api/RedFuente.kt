package com.duwongsoftware.nyanime.api

import org.jsoup.Connection
import org.jsoup.Jsoup

/** Ayuda de red para las fuentes: mismo user agent y timeout que usa la app. */
object RedFuente {
    const val USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/105.0.0.0 Safari/537.36"
    const val TIMEOUT_MS = 20_000

    /** Conexión Jsoup lista para usar: conectar(url).get() o .referrer(...).execute().body() */
    fun conectar(url: String): Connection =
        Jsoup.connect(url).userAgent(USER_AGENT).timeout(TIMEOUT_MS).maxBodySize(0)
}
