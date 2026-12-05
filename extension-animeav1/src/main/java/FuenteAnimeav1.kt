package com.duwongsoftware.nyanime.ext.animeav1

import com.duwongsoftware.nyanime.api.EmisionProgramada
import com.duwongsoftware.nyanime.api.EpisodioFuente
import com.duwongsoftware.nyanime.api.FichaAnime
import com.duwongsoftware.nyanime.api.FiltroFuente
import com.duwongsoftware.nyanime.api.Fuente
import com.duwongsoftware.nyanime.api.FuenteConFiltros
import com.duwongsoftware.nyanime.api.OpcionFiltro
import com.duwongsoftware.nyanime.api.PaginaResultados
import com.duwongsoftware.nyanime.api.RedFuente
import com.duwongsoftware.nyanime.api.ResultadoBusqueda
import com.duwongsoftware.nyanime.api.Servidor
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.net.URLEncoder

/**
 * Fuente: AnimeAV1 (animeav1.com) — SvelteKit: el HTML viene armado desde el servidor,
 * así que alcanza con Jsoup (sin navegador).
 *
 * Estructura de la web (revisada el 01/12/2026):
 *  - Búsqueda:  /catalogo?search=texto&page=N  -> 20 <article> por página:
 *               a[href^=/media/slug], h3 (título), img (portada en cdn.animeav1.com/covers/ID.jpg),
 *               y el tipo (TV Anime, ONA, Película...) en el recuadro de la portada.
 *  - Inicio:    sección "Episodios" (últimos episodios: /media/slug/N, miniatura thumbnails/ID.jpg)
 *               y sección "Animes" (recién agregados, mismas tarjetas que el catálogo)
 *  - Top:       /catalogo?order=popular (también existe order=score: mejor calificados)
 *  - Filtros:   el catálogo acepta search, genre (varios), category (varios), status, minYear,
 *               maxYear, letter, order y page, todos juntos (ver filtros() / buscarConFiltros())
 *  - Anime:     /media/slug -> h1, h2 (nombre japonés), géneros a[href*=genre=], sinopsis,
 *               "ONA • 2026 • Temporada Otoño • En emisión", portada (alt "... Poster").
 *               El HTML solo trae 50 episodios, pero los datos de SvelteKit (dentro de un <script>)
 *               traen TODOS: episodes:[{id:60357,number:1},...]
 *  - Episodio:  /media/slug/N -> en el <script>: embeds:{SUB:[{server:"HLS",url:"https://player.zilla-networks.com/play/ID"}, Voe, ...]}
 *               El reproductor "HLS" da el video directo cambiando /play/ por /m3u8/.
 */
object FuenteAnimeav1 : Fuente, FuenteConFiltros {
    override val id = "animeav1"
    override val nombre = "AnimeAV1"
    override val dominio = "animeav1.com"
    private const val BASE = "https://animeav1.com"
    private const val CDN = "https://cdn.animeav1.com"

    private fun pedir(url: String): Document =
        RedFuente.conectar(url).referrer("$BASE/").get()

    /** "dark-summoner-to-dekiteiru" para .../media/dark-summoner-to-dekiteiru(/9) */
    private fun slugDe(url: String): String =
        url.substringAfter("/media/", "").substringBefore('?').substringBefore('#').trim('/').substringBefore('/')

    /** La web dice "TV Anime"; la app filtra las series por "Serie" (como jkanime). */
    private fun tipoLegible(t: String): String = when {
        t.isBlank() -> "Serie"
        t.startsWith("TV", true) -> "Serie"
        t.contains("pel", true) || t.contains("movie", true) -> "Pelicula"
        else -> t.trim()
    }

    /** Tarjeta de anime del catálogo / búsqueda. */
    private fun tarjeta(card: Element): ResultadoBusqueda? {
        val a = card.selectFirst("a[href^=/media/]") ?: return null
        val link = a.absUrl("href")
        if (slugDe(link).isEmpty() || link.substringAfter("/media/").trim('/').contains('/')) return null
        val titulo = card.selectFirst("h3")?.text()?.trim().orEmpty()
        if (titulo.isBlank()) return null
        return ResultadoBusqueda(
            titulo = titulo,
            urlAnime = link,
            imagen = card.selectFirst("figure img")?.absUrl("src").orEmpty(),
            // El recuadro con el tipo está al lado de la portada: <figure>...</figure><div><div>ONA</div></div>
            tipo = tipoLegible(card.selectFirst("figure ~ div > div")?.text().orEmpty()),
            estado = "",
            fuente = id
        )
    }

    // ---------------------------------------------------------------- búsqueda

    override fun buscar(texto: String): List<ResultadoBusqueda> {
        val q = URLEncoder.encode(texto.trim(), "UTF-8")
        val todos = mutableListOf<ResultadoBusqueda>()
        // 20 por página: se piden hasta 3 páginas (60 resultados) para no tardar de más
        for (pagina in 1..3) {
            val doc = pedir("$BASE/catalogo?search=$q&page=$pagina")
            val lista = doc.select("article").mapNotNull { tarjeta(it) }
            todos += lista
            val hayOtra = doc.selectFirst("a[href*=page=${pagina + 1}]") != null
            if (lista.size < 20 || !hayOtra) break
        }
        return todos.distinctBy { it.urlAnime }
    }

    // ---------------------------------------------------------------- filtros de la web

    /**
     * Los mismos filtros que tiene el catálogo de animeav1.com (revisados el 01/12/2026).
     * Todos se combinan con el texto: /catalogo?search=...&genre=a&genre=b&category=...&status=...
     *   &minYear=...&maxYear=...&letter=...&order=...&page=N
     */
    override fun filtros(): List<FiltroFuente> {
        val anioActual = java.util.Calendar.getInstance().get(java.util.Calendar.YEAR).coerceAtLeast(2026)
        val anios = (anioActual downTo 1990).map { OpcionFiltro(it.toString(), it.toString()) }
        return listOf(
            FiltroFuente("order", "Ordenar por", listOf(
                OpcionFiltro("default", "Predeterminado"),
                OpcionFiltro("popular", "Más populares"),
                OpcionFiltro("score", "Mejor calificados"),
                OpcionFiltro("latest_added", "Recién agregados"),
                OpcionFiltro("latest_released", "Últimos estrenos"),
                OpcionFiltro("title", "Nombre (A-Z)")
            ), porDefecto = "default"),
            FiltroFuente("category", "Tipo", listOf(
                OpcionFiltro("tv-anime", "TV Anime"),
                OpcionFiltro("pelicula", "Película"),
                OpcionFiltro("ova", "OVA"),
                OpcionFiltro("ona", "ONA"),
                OpcionFiltro("especial", "Especial")
            ), multiple = true),
            FiltroFuente("status", "Estado", listOf(
                OpcionFiltro("emision", "En emisión"),
                OpcionFiltro("finalizado", "Finalizado"),
                OpcionFiltro("proximamente", "Próximamente")
            )),
            FiltroFuente("genre", "Género", GENEROS.map { (slug, nombre) -> OpcionFiltro(slug, nombre) }, multiple = true),
            FiltroFuente("minYear", "Desde el año", anios, enUnaLinea = true),
            FiltroFuente("maxYear", "Hasta el año", anios, enUnaLinea = true),
            FiltroFuente("letter", "Letra", ('A'..'Z').map { OpcionFiltro(it.toString(), it.toString()) }, enUnaLinea = true)
        )
    }

    override fun buscarConFiltros(texto: String, filtros: Map<String, List<String>>, pagina: Int): PaginaResultados {
        val p = mutableListOf<String>()
        fun agregar(clave: String, valor: String) {
            if (valor.isNotBlank()) p += clave + "=" + URLEncoder.encode(valor.trim(), "UTF-8")
        }
        agregar("search", texto)
        for ((clave, valores) in filtros) {
            if (clave == "order" && valores.firstOrNull() == "default") continue
            valores.forEach { agregar(clave, it) }
        }
        agregar("page", pagina.coerceAtLeast(1).toString())
        val doc = pedir("$BASE/catalogo?" + p.joinToString("&"))
        val lista = doc.select("article").mapNotNull { tarjeta(it) }.distinctBy { it.urlAnime }
        // La web dice cuántas páginas hay en sus datos: pagination:{currentPage:1,...,totalPages:50,...}
        val ultima = Regex("totalPages:(\\d+)").find(scriptDatos(doc))?.groupValues?.get(1)?.toIntOrNull()
            ?: if (lista.size >= 20) pagina + 1 else pagina
        return PaginaResultados(lista, ultima.coerceAtLeast(1))
    }

    /** Géneros y temáticas del catálogo (slug de la web -> nombre). */
    private val GENEROS = listOf(
        "accion" to "Acción", "aventura" to "Aventura", "ciencia-ficcion" to "Ciencia Ficción",
        "comedia" to "Comedia", "deportes" to "Deportes", "drama" to "Drama", "fantasia" to "Fantasía",
        "misterio" to "Misterio", "recuentos-de-la-vida" to "Recuentos de la Vida", "romance" to "Romance",
        "seinen" to "Seinen", "shoujo" to "Shoujo", "shounen" to "Shounen", "sobrenatural" to "Sobrenatural",
        "suspenso" to "Suspenso", "terror" to "Terror", "antropomorfico" to "Antropomórfico",
        "artes-marciales" to "Artes Marciales", "carreras" to "Carreras", "detectives" to "Detectives",
        "ecchi" to "Ecchi", "elenco-adulto" to "Elenco Adulto", "escolares" to "Escolares",
        "espacial" to "Espacial", "gore" to "Gore", "gourmet" to "Gourmet", "harem" to "Harem",
        "historico" to "Histórico", "idols-hombre" to "Idols (Hombre)", "idols-mujer" to "Idols (Mujer)",
        "infantil" to "Infantil", "isekai" to "Isekai", "josei" to "Josei",
        "juegos-estrategia" to "Juegos Estrategia", "mahou-shoujo" to "Mahou Shoujo", "mecha" to "Mecha",
        "militar" to "Militar", "mitologia" to "Mitología", "musica" to "Música", "parodia" to "Parodia",
        "psicologico" to "Psicológico", "samurai" to "Samurai", "shoujo-ai" to "Shoujo Ai",
        "shounen-ai" to "Shounen Ai", "superpoderes" to "Superpoderes", "vampiros" to "Vampiros"
    )

    /** Una sección del inicio por su título ("Episodios", "Animes"). */
    private fun seccionInicio(doc: Document, titulo: String): Element? =
        doc.select("section").firstOrNull { it.selectFirst("h2, h3")?.text()?.trim().equals(titulo, true) }

    /** Portada del anime a partir de la miniatura de un episodio (thumbnails/ID.jpg -> covers/ID.jpg). */
    private fun portadaDe(miniatura: String): String {
        val idImg = Regex("/(\\d+)\\.\\w+$").find(miniatura)?.groupValues?.get(1)
        return if (idImg != null) "$CDN/covers/$idImg.jpg" else miniatura
    }

    /** "Recién agregados": la sección "Animes" del inicio (los últimos animes que sumó la web). */
    override fun recientes(): List<ResultadoBusqueda> {
        val doc = pedir("$BASE/")
        val agregados = seccionInicio(doc, "Animes")?.select("article")?.mapNotNull { tarjeta(it) }.orEmpty()
        if (agregados.isNotEmpty()) return agregados.distinctBy { it.urlAnime }
        // Respaldo: los animes de los últimos episodios
        return ultimosEpisodios(doc).map { it.first }.distinctBy { it.urlAnime }
    }

    /** "Top animes": los más populares del catálogo (Shingeki, Death Note, One Punch Man...). */
    override fun destacados(): List<ResultadoBusqueda> = populares(1)

    /** Catálogo ordenado por popularidad (20 por página). */
    override fun populares(pagina: Int): List<ResultadoBusqueda> =
        pedir("$BASE/catalogo?order=popular&page=${pagina.coerceAtLeast(1)}")
            .select("article").mapNotNull { tarjeta(it) }.distinctBy { it.urlAnime }

    /**
     * "Últimos episodios": la sección "Episodios" del inicio. Cada uno abre directo el episodio
     * (la app lo manda al reproductor), con "hace X horas" como fecha.
     */
    override fun horario(): List<EmisionProgramada> =
        ultimosEpisodios(pedir("$BASE/")).map { it.second }

    /** Pares (anime, episodio) de la sección "Episodios" del inicio. */
    private fun ultimosEpisodios(doc: Document): List<Pair<ResultadoBusqueda, EmisionProgramada>> {
        val seccion = seccionInicio(doc, "Episodios") ?: return emptyList()
        return seccion.select("article").mapNotNull { art ->
            val a = art.selectFirst("a[href^=/media/]") ?: return@mapNotNull null
            val urlEpisodio = a.absUrl("href")
            val slug = slugDe(urlEpisodio)
            val numero = urlEpisodio.substringBefore('#').trimEnd('/').substringAfterLast('/').toIntOrNull()
            val titulo = art.selectFirst("header")?.text()?.trim().orEmpty()
            if (slug.isEmpty() || numero == null || titulo.isBlank()) return@mapNotNull null
            val miniatura = art.selectFirst("img")?.absUrl("src").orEmpty()
            // En la miniatura: <span>hace 16 horas</span> <span>76</span> (el segundo son comentarios)
            val cuando = art.select("figure span").map { it.text().trim() }.firstOrNull { it.startsWith("hace", true) }.orEmpty()
            val anime = ResultadoBusqueda(
                titulo = titulo,
                urlAnime = "$BASE/media/$slug",
                imagen = portadaDe(miniatura),
                tipo = "Serie",
                estado = "En emisión",
                fuente = id
            )
            val episodio = EmisionProgramada(
                titulo = titulo,
                url = urlEpisodio,
                imagen = miniatura.ifBlank { anime.imagen },
                episodio = "Episodio $numero",
                cuando = cuando
            )
            anime to episodio
        }
    }

    // ---------------------------------------------------------------- ficha

    override fun ficha(urlAnime: String): FichaAnime {
        require(esDeEstaFuente(urlAnime)) { "El link no es de AnimeAV1: $urlAnime" }
        val slug = slugDe(urlAnime)
        require(slug.isNotEmpty()) { "Link de anime inválido: $urlAnime" }
        val url = "$BASE/media/$slug"
        val doc = pedir(url)

        val cabecera = doc.selectFirst("main article header")
        val titulo = cabecera?.selectFirst("h1")?.text()?.trim().orEmpty()
        // Mejor un error claro que una ficha vacía (la app muestra el aviso y vuelve atrás)
        check(titulo.isNotBlank()) { "La página no tiene el formato de ficha de AnimeAV1" }

        val alternativo = cabecera?.selectFirst("h2")?.text()?.trim().orEmpty()
        val generos = cabecera?.select("a[href*=genre=]")?.map { it.text().trim() }?.filter { it.isNotEmpty() }.orEmpty()
        // "ONA • 2026 • Temporada Otoño • En emisión"
        val datosLinea = cabecera?.select("span")?.map { it.text().trim() }
            ?.filter { it.isNotEmpty() && it != "•" }.orEmpty()
        val estado = datosLinea.firstOrNull {
            it.contains("emisi", true) || it.contains("finaliz", true) || it.contains("próxim", true) || it.contains("proxim", true)
        }.orEmpty()
        val sinopsis = doc.select("main article p")
            .map { it.text().trim() }
            .filter { it.isNotEmpty() }
            .joinToString("\n\n")
            .ifBlank { datoDelScript(doc, "synopsis").orEmpty() }
        val imagen = doc.selectFirst("main article img[alt$=Poster]")?.absUrl("src")
            ?: doc.selectFirst("main article figure img")?.absUrl("src").orEmpty()

        val episodios = leerEpisodios(doc, slug)
        val total = Regex("episodesCount:(\\d+)").find(scriptDatos(doc))?.groupValues?.get(1)?.toIntOrNull()
            ?: episodios.size.takeIf { it > 0 }

        val datos = linkedMapOf<String, String>()
        datosLinea.getOrNull(0)?.let { datos["Tipo"] = it }
        datosLinea.firstOrNull { it.matches(Regex("\\d{4}")) }?.let { datos["Año"] = it }
        datosLinea.firstOrNull { it.startsWith("Temporada", true) }?.let { datos["Temporada"] = it.removePrefix("Temporada").trim() }
        if (alternativo.isNotEmpty()) datos["Título original"] = alternativo

        return FichaAnime(
            titulo = titulo,
            urlAnime = url,
            imagen = imagen,
            sinopsis = sinopsis,
            generos = generos,
            estado = estado,
            totalEpisodios = total,
            fuente = id,
            datos = datos,
            relacionados = emptyList()
        )
    }

    // ---------------------------------------------------------------- episodios

    override fun episodios(urlAnime: String): List<EpisodioFuente> {
        require(esDeEstaFuente(urlAnime)) { "El link no es de AnimeAV1: $urlAnime" }
        val slug = slugDe(urlAnime)
        require(slug.isNotEmpty()) { "Link de anime inválido: $urlAnime" }
        return leerEpisodios(pedir("$BASE/media/$slug"), slug)
    }

    private fun leerEpisodios(doc: Document, slug: String): List<EpisodioFuente> {
        // 1) Datos de SvelteKit: traen todos los episodios (el HTML solo muestra 50)
        val bloque = Regex("episodes:\\[([^\\]]*)\\]").find(scriptDatos(doc))?.groupValues?.get(1).orEmpty()
        val numeros = Regex("number:(\\d+)(?![\\d.])").findAll(bloque).mapNotNull { it.groupValues[1].toIntOrNull() }.toList()
        if (numeros.isNotEmpty()) {
            return numeros.distinct().sorted().map { n -> EpisodioFuente(n, "$BASE/media/$slug/$n", "Episodio $n") }
        }
        // 2) Respaldo: links de la lista visible
        return doc.select("a[href^=/media/$slug/]").mapNotNull { a ->
            val n = a.attr("href").substringAfterLast('/').toIntOrNull() ?: return@mapNotNull null
            EpisodioFuente(n, a.absUrl("href"), "Episodio $n")
        }.distinctBy { it.numero }.sortedBy { it.numero }
    }

    /** El <script> donde SvelteKit deja los datos de la página ("" si no está). */
    private fun scriptDatos(doc: Document): String =
        doc.select("script").map { it.data() }.firstOrNull { it.contains("kit.start") || it.contains("__sveltekit") }.orEmpty()

    /** Un texto simple de los datos de SvelteKit: clave:"valor" */
    private fun datoDelScript(doc: Document, clave: String): String? =
        Regex("$clave:\"((?:[^\"\\\\]|\\\\.)*)\"").find(scriptDatos(doc))?.groupValues?.get(1)
            ?.replace("\\n", "\n")?.replace("\\\"", "\"")

    // ---------------------------------------------------------------- video

    override fun video(urlEpisodio: String): String? {
        require(esDeEstaFuente(urlEpisodio)) { "El link no es de AnimeAV1: $urlEpisodio" }
        val doc = pedir(urlEpisodio)
        val script = scriptDatos(doc)
        // embeds:{SUB:[{server:"HLS",url:"..."},...],DUB:[...]} — se prefiere SUB
        val embeds = script.substringAfter("embeds:{", "").substringBefore("},downloads")
        val links = Regex("url:\"(https?://[^\"]+)\"").findAll(embeds).map { it.groupValues[1] }.toList() +
                doc.select("iframe[src]").map { it.absUrl("src") }

        return links.firstNotNullOfOrNull { directo(it) }
    }

    /**
     * Todos los reproductores del episodio (HLS, VOE, Byse, MP4Upload...), subtitulados primero
     * y después los doblados. La app saca el video de cada uno con sus propios extractores.
     */
    override fun servidores(urlEpisodio: String): List<Servidor> {
        require(esDeEstaFuente(urlEpisodio)) { "El link no es de AnimeAV1: $urlEpisodio" }
        val embeds = scriptDatos(pedir(urlEpisodio)).substringAfter("embeds:{", "").substringBefore("},downloads")
        val lista = mutableListOf<Servidor>()
        for ((idioma, etiqueta) in listOf("SUB" to "", "DUB" to " (Doblaje)")) {
            val bloque = embeds.substringAfter("$idioma:[", "").substringBefore("]")
            Regex("""server:"([^"]+)",url:"(https?://[^"]+)"""").findAll(bloque).forEach {
                lista += Servidor(it.groupValues[1] + etiqueta, it.groupValues[2])
            }
        }
        return lista
    }

    /** Link reproducible directo, o null si es un reproductor embebido que no sabemos abrir. */
    private fun directo(url: String): String? {
        val u = url.lowercase()
        return when {
            // zilla-networks: /play/ID es la página del reproductor; /m3u8/ID es la lista HLS
            u.contains("zilla-networks.com/play/") -> url.replace("/play/", "/m3u8/")
            u.contains("zilla-networks.com/m3u8/") -> url
            u.substringBefore('?').let { it.endsWith(".m3u8") || it.endsWith(".mp4") } -> url
            else -> null
        }
    }

    /**
     * Encabezados para el reproductor. El video está en player.zilla-networks.com, con Cloudflare:
     * la lista (.../m3u8/ID) la da a cualquiera, pero los segmentos (.../segs/ID/000.html, 001.html...) dan 403
     * si el pedido no se parece al del reproductor web de zilla (que los pide desde su propia página).
     * Por eso se manda el Referer de zilla (NO el de animeav1) y los Sec-Fetch-* de un pedido
     * de reproductor (fetch/XHR), no de una página.
     */
    override fun encabezadosVideo(urlEpisodio: String): Map<String, String> = mapOf(
        "User-Agent" to RedFuente.USER_AGENT,
        "Referer" to "$ZILLA/",
        "Accept" to "*/*",
        "Accept-Language" to "es-ES,es;q=0.9,en;q=0.8",
        "Sec-Fetch-Dest" to "empty",
        "Sec-Fetch-Mode" to "cors",
        "Sec-Fetch-Site" to "same-origin"
    )

    private const val ZILLA = "https://player.zilla-networks.com"
}
