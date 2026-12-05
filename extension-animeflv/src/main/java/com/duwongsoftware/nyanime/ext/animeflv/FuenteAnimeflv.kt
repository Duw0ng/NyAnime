package com.duwongsoftware.nyanime.ext.animeflv

import android.util.Base64
import com.duwongsoftware.nyanime.api.EpisodioFuente
import com.duwongsoftware.nyanime.api.FichaAnime
import com.duwongsoftware.nyanime.api.Fuente
import com.duwongsoftware.nyanime.api.RedFuente
import com.duwongsoftware.nyanime.api.ResultadoBusqueda
import org.json.JSONArray
import org.jsoup.nodes.Document
import java.net.URLEncoder

/**
 * Fuente: AnimeFLV (animeflv.or.at) — WordPress, todo viene en el HTML (sin JavaScript).
 *
 * Estructura de la web (revisada el 30/11/2026):
 *  - Búsqueda:  /?s=texto  -> #recent-content .search-series-card (a.thumbnail-link, h2.entry-title, img.anime-image)
 *  - Portada:   .listCatsHome .ht_grid_1_5 (mismas clases que la búsqueda)
 *  - Anime:     /anime/slug/ -> h1.anime-title, .anime-synopsis, .genre-tag, img.poster-image
 *               episodios en <script type="application/json" class="animeflv-episodes-data">
 *               [{ "permalink": url, "number": n, ... }]
 *  - Episodio:  botones .server_btn con data-src = URL del reproductor en Base64.
 *               "HLS" (player.zilla-networks.com/m3u8/...) devuelve directo el .m3u8.
 *               Voe / Byse / MP4Upload son reproductores embebidos (no se extraen todavía).
 */
object FuenteAnimeflv : Fuente {
    override val id = "animeflv"
    override val nombre = "AnimeFLV"
    override val dominio = "animeflv.or.at"
    private const val BASE = "https://animeflv.or.at"

    private fun pedir(url: String): Document =
        RedFuente.conectar(url).referrer("$BASE/").get()

    /** Las imágenes vienen como "...-260x200.jpg"; sin ese sufijo es la imagen original. */
    private fun imagenGrande(url: String): String =
        url.replace(Regex("-\\d+x\\d+(?=\\.\\w+$)"), "")

    /** Tarjetas de anime (búsqueda y portada usan las mismas clases). */
    private fun tarjetas(doc: Document, selector: String): List<ResultadoBusqueda> =
        doc.select(selector).mapNotNull { card ->
            val a = card.selectFirst("a.thumbnail-link") ?: return@mapNotNull null
            val link = a.absUrl("href")
            val titulo = card.selectFirst("h2.entry-title")?.text().orEmpty()
            if (titulo.isBlank() || !link.contains("/anime/")) return@mapNotNull null
            ResultadoBusqueda(
                titulo = titulo,
                urlAnime = link,
                imagen = imagenGrande(card.selectFirst("img.anime-image")?.absUrl("src").orEmpty()),
                // La app filtra por "Serie" (como jkanime); la web dice "Anime" para las series
                tipo = card.selectFirst(".Type")?.text()?.trim()
                    ?.takeIf { it.isNotBlank() && !it.equals("Anime", true) } ?: "Serie",
                estado = if (card.selectFirst(".Estreno") != null) "En emisión" else "",
                fuente = id
            )
        }.distinctBy { it.urlAnime }

    // ---------------------------------------------------------------- búsqueda

    override fun buscar(texto: String): List<ResultadoBusqueda> {
        val q = URLEncoder.encode(texto.trim(), "UTF-8")
        return tarjetas(pedir("$BASE/?s=$q"), "#recent-content .search-series-card")
    }

    override fun recientes(): List<ResultadoBusqueda> =
        tarjetas(pedir("$BASE/"), ".listCatsHome .ht_grid_1_5")

    // ---------------------------------------------------------------- ficha

    override fun ficha(urlAnime: String): FichaAnime {
        require(esDeEstaFuente(urlAnime)) { "El link no es de AnimeFLV: $urlAnime" }
        val doc = pedir(urlAnime)
        val titulo = doc.selectFirst("h1.anime-title")?.text().orEmpty()
        // Mejor un error claro que una ficha vacía (la app muestra el aviso y vuelve atrás)
        check(titulo.isNotBlank()) { "La página no tiene el formato de ficha de AnimeFLV" }
        val sinopsis = doc.select(".anime-synopsis p")
            .map { it.text().trim() }
            .filter { it.isNotEmpty() }
            .joinToString("\n\n")
        val generos = doc.select(".anime-genres .genre-tag").map { it.text().trim() }.filter { it.isNotEmpty() }
        val imagen = imagenGrande(doc.selectFirst("img.poster-image")?.absUrl("src").orEmpty())
        val total = doc.selectFirst(".animeflv-episodes[data-max-episode]")
            ?.attr("data-max-episode")?.toIntOrNull()
            ?: leerEpisodios(doc).size.takeIf { it > 0 }
        val puntaje = doc.selectFirst(".anime-rating .rating-score")?.text()?.trim().orEmpty()

        return FichaAnime(
            titulo = titulo,
            urlAnime = urlAnime,
            imagen = imagen,
            sinopsis = sinopsis,
            generos = generos,
            estado = "", // la web no muestra si está en emisión o finalizado
            totalEpisodios = total,
            fuente = id,
            datos = if (puntaje.isNotEmpty()) mapOf("Puntuación" to puntaje) else emptyMap(),
            relacionados = emptyList()
        )
    }

    // ---------------------------------------------------------------- episodios

    override fun episodios(urlAnime: String): List<EpisodioFuente> {
        require(esDeEstaFuente(urlAnime)) { "El link no es de AnimeFLV: $urlAnime" }
        return leerEpisodios(pedir(urlAnime))
    }

    private fun leerEpisodios(doc: Document): List<EpisodioFuente> {
        // 1) JSON embebido (trae todos los episodios, aunque el anime sea largo)
        val json = doc.selectFirst("script.animeflv-episodes-data")?.data()?.trim().orEmpty()
        if (json.startsWith("[")) {
            val lista = runCatching {
                val arr = JSONArray(json)
                (0 until arr.length()).mapNotNull { i ->
                    val o = arr.optJSONObject(i) ?: return@mapNotNull null
                    val url = o.optString("permalink")
                    val num = o.optInt("number", -1)
                    if (url.isBlank() || num < 0) null else EpisodioFuente(num, url, "Episodio $num")
                }
            }.getOrDefault(emptyList())
            if (lista.isNotEmpty()) return lista.distinctBy { it.numero }.sortedBy { it.numero }
        }
        // 2) Respaldo: links de la grilla, por si algún día vienen en el HTML
        return doc.select(".episodes-grid .episode-number").mapNotNull { div ->
            val a = div.selectFirst("a[href]") ?: return@mapNotNull null
            val num = div.attr("data-episode").toIntOrNull() ?: a.text().toIntOrNull() ?: return@mapNotNull null
            EpisodioFuente(num, a.absUrl("href"), "Episodio $num")
        }.distinctBy { it.numero }.sortedBy { it.numero }
    }

    // ---------------------------------------------------------------- video

    override fun video(urlEpisodio: String): String? {
        val doc = pedir(urlEpisodio)
        val reproductores = (doc.select(".server_btn[data-src]").map { it.attr("data-src") } +
                listOfNotNull(doc.selectFirst("#iframeHolder")?.attr("data-default-src")))
            .mapNotNull { decodificar(it) }
            .distinct()

        // Link directo (.m3u8 / .mp4) primero; el servidor "HLS" de zilla-networks ya lo es.
        return reproductores.firstOrNull { esDirecto(it) }
    }

    private fun esDirecto(url: String): Boolean {
        val u = url.lowercase()
        return u.contains("zilla-networks.com/m3u8/") ||
                u.substringBefore('?').let { it.endsWith(".m3u8") || it.endsWith(".mp4") }
    }

    private fun decodificar(b64: String): String? {
        if (b64.isBlank()) return null
        if (b64.startsWith("http")) return b64
        return runCatching { String(Base64.decode(b64, Base64.DEFAULT), Charsets.UTF_8).trim() }
            .getOrNull()
            ?.takeIf { it.startsWith("http") }
    }

    override fun encabezadosVideo(urlEpisodio: String): Map<String, String> =
        mapOf("User-Agent" to RedFuente.USER_AGENT, "Referer" to "$BASE/")
}
