package com.duwongsoftware.NyAnime.Utiles

import org.jsoup.nodes.Document
import org.jsoup.select.Elements

/**
 * Devuelve la URL de la portada de un anime de jkanime, o "" si no la encuentra.
 *
 * jkanime cambió la página: antes la portada estaba en un atributo data-setbg,
 * ahora es un <img src="..."> normal. Se prueban varias formas, de la más confiable
 * a la menos, para que no se rompa si vuelven a cambiar algo:
 *   1. <meta property="og:image"> de la página
 *   2. <img> de la portada dentro de la info del anime
 *   3. data-setbg (formato viejo)
 *   4. cualquier <img> dentro de la info del anime
 */
fun obtenerPortada(info: Elements, pagina: Document? = null): String {
    pagina?.selectFirst("meta[property=og:image]")?.attr("abs:content")
        ?.takeIf { it.startsWith("http") }
        ?.let { return it }

    info.select("img[src]").firstOrNull { it.absUrl("src").contains("/animes/image/") }
        ?.absUrl("src")
        ?.let { return it }

    info.select("[data-setbg]").firstOrNull()?.absUrl("data-setbg")
        ?.takeIf { it.startsWith("http") }
        ?.let { return it }

    info.select("img[src]").firstOrNull()?.absUrl("src")
        ?.takeIf { it.startsWith("http") }
        ?.let { return it }

    return ""
}
