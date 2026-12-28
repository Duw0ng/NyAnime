package com.duwongsoftware.nyanime.ext.plantilla

import com.duwongsoftware.nyanime.api.EpisodioFuente
import com.duwongsoftware.nyanime.api.FichaAnime
import com.duwongsoftware.nyanime.api.Fuente
import com.duwongsoftware.nyanime.api.RedFuente
import com.duwongsoftware.nyanime.api.ResultadoBusqueda
import java.net.URLEncoder

/**
 * English guide, with a full example and a glossary: docs/EXTENSIONS.md
 *
 * PLANTILLA de fuente para una extensión. Todo lo marcado TODO depende de la web.
 *
 *  1. Completá id, nombre y dominio.
 *  2. Para cada función, abrí la página en Chrome (PC), clic derecho -> Inspeccionar, y buscá
 *     los selectores CSS de cada dato. Ponelos donde dicen TODO.
 *     Si la página arma la lista con JavaScript (en "Ver código fuente" no aparece), buscá en la
 *     pestaña Red (Network) el pedido que trae los datos y leelo directo (suele ser JSON).
 *  3. Instalá el APK, entrá a NyAnime > Ajustes > Extensiones, confiá en la extensión y tocá "Probar".
 *
 * RedFuente.conectar(url) ya pone user agent y timeout. Con Referer:
 *   RedFuente.conectar(url).referrer("https://...").get()
 */
object FuenteEjemplo : Fuente {
    override val id = "plantilla"          // TODO: id corto, fijo y único, sin espacios
    override val nombre = "Plantilla"      // TODO: nombre visible
    override val dominio = "ejemplo.com"   // TODO: dominio de la web
    override val idioma = "es"             // TODO: idioma del contenido ("es", "en", "pt"...)

    override fun buscar(texto: String): List<ResultadoBusqueda> {
        val url = "https://$dominio/buscar?q=" + URLEncoder.encode(texto, "UTF-8") // TODO: URL de búsqueda
        val doc = RedFuente.conectar(url).get()
        return doc.select(".TODO-tarjeta-de-resultado").mapNotNull { e ->      // TODO: selector de cada resultado
            val titulo = e.selectFirst(".TODO-titulo")?.text().orEmpty()       // TODO
            val link = e.selectFirst("a[href]")?.absUrl("href").orEmpty()
            if (titulo.isBlank() || link.isBlank()) return@mapNotNull null
            ResultadoBusqueda(
                titulo = titulo,
                urlAnime = link,
                imagen = e.selectFirst("img")?.absUrl("src").orEmpty(),        // TODO: a veces es data-src
                fuente = id
            )
        }
    }

    override fun ficha(urlAnime: String): FichaAnime {
        val doc = RedFuente.conectar(urlAnime).get()
        return FichaAnime(
            titulo = doc.selectFirst("h1")?.text().orEmpty(),                  // TODO
            urlAnime = urlAnime,
            imagen = doc.selectFirst(".TODO-portada img")?.absUrl("src").orEmpty(),
            sinopsis = doc.selectFirst(".TODO-sinopsis")?.text().orEmpty(),
            generos = doc.select(".TODO-generos a").map { it.text() },
            estado = doc.selectFirst(".TODO-estado")?.text().orEmpty(),
            fuente = id
        )
    }

    override fun episodios(urlAnime: String): List<EpisodioFuente> {
        val doc = RedFuente.conectar(urlAnime).get()
        return doc.select(".TODO-lista-episodios a[href]").mapNotNull { a ->  // TODO
            val numero = Regex("\\d+").findAll(a.text()).lastOrNull()?.value?.toIntOrNull()
                ?: return@mapNotNull null
            EpisodioFuente(numero, a.absUrl("href"))
        }.sortedBy { it.numero }
    }

    override fun video(urlEpisodio: String): String? {
        val doc = RedFuente.conectar(urlEpisodio).get()
        // TODO: buscar el iframe/reproductor y de ahí el .m3u8 o .mp4
        val iframe = doc.selectFirst("iframe[src]")?.absUrl("src") ?: return null
        val html = RedFuente.conectar(iframe).referrer(urlEpisodio).ignoreContentType(true).execute().body()
        return Regex("""https?://[^"'\s]+\.(m3u8|mp4)[^"'\s]*""").find(html)?.value
    }

    override fun encabezadosVideo(urlEpisodio: String) = mapOf("Referer" to urlEpisodio) // TODO si hace falta
}
