package com.duwongsoftware.nyanime.ext.henaojara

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
 * Fuente: Henaojara (ww1.henaojara.net). El HTML viene armado desde el servidor (Jsoup alcanza).
 *
 * Estructura de la web (revisada el 01/12/2026):
 *  - Catálogo y búsqueda: /animes?buscar=texto&pag=N  (24 por página)
 *        <article class="li"> con a[href=./anime/slug], h3 (título), img[data-src] (portada,
 *        carga diferida) y <b class="t"> con el tipo (Anime, Película, OVA, Especial...).
 *    Filtros: genero y tipo (varios separados por coma: la web devuelve los que tengan ALGUNO),
 *        estado (en-emision, finalizado, proximamente) y orden (asc, desc).
 *    OJO: con texto (buscar=) la web IGNORA los filtros. Ahí el tipo se filtra acá con la tarjeta.
 *  - Inicio: ".ul.hm" = episodios nuevos (/ver/slug-N) y ".ul.blq" = nuevos animes agregados.
 *  - Anime: /anime/slug -> h1, h3 (nombre original), span.e (estado), .tx (sinopsis),
 *        ul.gn (géneros), ul.dt ("Tipo: Anime", "Episodios: 1180"), y los episodios en un
 *        <script>: var eps = [["1180","1",""], ...] = [número, tiene imagen, código extra].
 *        El link de cada uno es /ver/{data-sl}-{número}(-{código} si tiene).
 *  - Episodio: /ver/slug-N -> <ul class="opt" data-encrypt="HEX">. Los servidores se piden con
 *        POST /hj  acc=opt&i=HEX  (con X-Requested-With: XMLHttpRequest; sin eso viene vacío).
 *        Vuelven <li encrypt="HEX del link del reproductor" title="Opción filemoon 1">.
 *        Todos son reproductores embebidos (filemoon, streamwish, voe, mp4upload...): no hay link
 *        directo, así que video() da null y la app muestra servidores() para elegir.
 */
object FuenteHenaojara : Fuente, FuenteConFiltros {
    override val id = "henaojara"
    override val nombre = "Henaojara"
    // Sin el "ww1." para que siga reconociendo los links si la web cambia de subdominio
    override val dominio = "henaojara.net"
    private const val BASE = "https://ww1.henaojara.net"

    private fun pedir(url: String): Document =
        RedFuente.conectar(url).referrer("$BASE/").get()

    /** "one-piece" para .../anime/one-piece */
    private fun slugDe(url: String): String =
        url.substringAfter("/anime/", "").substringBefore('?').substringBefore('#').trim('/').substringBefore('/')

    /** Imagen con carga diferida: la real está en data-src (src es un "cargando..."). */
    private fun imagenDe(img: Element?): String {
        if (img == null) return ""
        return img.absUrl("data-src").ifBlank { img.absUrl("src") }
    }

    /** La web dice "Anime"; la app filtra las series por "Serie" (como jkanime). */
    private fun tipoLegible(t: String): String = when {
        t.isBlank() || t.equals("Anime", true) -> "Serie"
        t.startsWith("Pel", true) -> "Pelicula"
        t.equals("Ova", true) -> "OVA"
        else -> t.trim()
    }

    private fun estadoLegible(e: String): String = when {
        e.contains("emisi", true) -> "En emisión"
        e.contains("finaliz", true) -> "Finalizado"
        e.contains("pr", true) && e.contains("xim", true) -> "Próximamente"
        else -> e.trim()
    }

    /** Tarjeta de anime del catálogo / búsqueda / inicio. */
    private fun tarjeta(card: Element): ResultadoBusqueda? {
        val a = card.selectFirst("a[href*=anime/]") ?: return null
        val link = a.absUrl("href")
        if (slugDe(link).isEmpty()) return null
        val titulo = card.selectFirst("h3")?.text()?.trim().orEmpty()
        if (titulo.isBlank()) return null
        return ResultadoBusqueda(
            titulo = titulo,
            urlAnime = "$BASE/anime/${slugDe(link)}",
            imagen = imagenDe(card.selectFirst("img")),
            tipo = tipoLegible(card.selectFirst("b.t")?.text().orEmpty()),
            estado = "",
            fuente = id
        )
    }

    private fun tarjetas(doc: Document): List<ResultadoBusqueda> =
        doc.select("article.li").mapNotNull { tarjeta(it) }.distinctBy { it.urlAnime }

    /** Última página según los links de paginación (?pag=N). */
    private fun ultimaPagina(doc: Document): Int =
        doc.select("a[href*=pag=]").mapNotNull {
            Regex("pag=(\\d+)").find(it.attr("href"))?.groupValues?.get(1)?.toIntOrNull()
        }.maxOrNull() ?: 1

    // ---------------------------------------------------------------- búsqueda

    override fun buscar(texto: String): List<ResultadoBusqueda> {
        val q = URLEncoder.encode(texto.trim(), "UTF-8")
        val todos = mutableListOf<ResultadoBusqueda>()
        // 24 por página: hasta 3 páginas (72 resultados) para no tardar de más
        for (pagina in 1..3) {
            val doc = pedir("$BASE/animes?buscar=$q&pag=$pagina")
            val lista = tarjetas(doc)
            todos += lista
            if (lista.isEmpty() || pagina >= ultimaPagina(doc)) break
        }
        return todos.distinctBy { it.urlAnime }
    }

    /** "Recién agregados": la sección "Nuevos Animes Agregados" del inicio. */
    override fun recientes(): List<ResultadoBusqueda> =
        pedir("$BASE/").select(".ul.blq article.li").mapNotNull { tarjeta(it) }.distinctBy { it.urlAnime }

    /** "Top animes": la web no tiene ranking de populares; se muestran los que están en emisión. */
    override fun destacados(): List<ResultadoBusqueda> =
        tarjetas(pedir("$BASE/animes?estado=en-emision")).map { it.copy(estado = "En emisión") }

    override fun populares(pagina: Int): List<ResultadoBusqueda> =
        tarjetas(pedir("$BASE/animes?estado=en-emision&pag=${pagina.coerceAtLeast(1)}"))

    /** "Últimos episodios": la sección "Episodios nuevos" del inicio (abre directo el episodio). */
    override fun horario(): List<EmisionProgramada> =
        pedir("$BASE/").select(".ul.hm article.li").mapNotNull { art ->
            val a = art.selectFirst("a[href*=/ver/]") ?: return@mapNotNull null
            val urlEpisodio = a.absUrl("href")
            val titulo = art.selectFirst("h3")?.text()?.trim().orEmpty()
            val episodio = art.selectFirst("b.e")?.text()?.trim().orEmpty()
            if (titulo.isBlank()) return@mapNotNull null
            EmisionProgramada(
                titulo = titulo,
                url = urlEpisodio,
                imagen = imagenDe(art.selectFirst("img")),
                episodio = episodio.ifBlank { "Episodio " + urlEpisodio.substringAfterLast('-') },
                cuando = ""
            )
        }

    // ---------------------------------------------------------------- filtros de la web

    override fun filtros(): List<FiltroFuente> = listOf(
        FiltroFuente("orden", "Ordenar por", listOf(
            OpcionFiltro("desc", "Más nuevos primero"),
            OpcionFiltro("asc", "Más viejos primero")
        ), porDefecto = "desc"),
        FiltroFuente("tipo", "Tipo", listOf(
            OpcionFiltro("anime", "Anime"),
            OpcionFiltro("pelicula", "Película"),
            OpcionFiltro("especial", "Especial"),
            OpcionFiltro("ova", "OVA")
        ), multiple = true),
        FiltroFuente("estado", "Estado", listOf(
            OpcionFiltro("en-emision", "En emisión"),
            OpcionFiltro("finalizado", "Finalizado"),
            OpcionFiltro("proximamente", "Próximamente")
        )),
        // Varios géneros: la web devuelve los que tengan ALGUNO de ellos
        FiltroFuente("genero", "Género", GENEROS.map { (slug, nombre) -> OpcionFiltro(slug, nombre) }, multiple = true)
    )

    override fun buscarConFiltros(texto: String, filtros: Map<String, List<String>>, pagina: Int): PaginaResultados {
        val pag = pagina.coerceAtLeast(1)
        if (texto.isNotBlank()) {
            // Con texto la web ignora los filtros: se busca y el tipo se filtra con la tarjeta
            val q = URLEncoder.encode(texto.trim(), "UTF-8")
            val doc = pedir("$BASE/animes?buscar=$q&pag=$pag")
            val tipos = filtros["tipo"].orEmpty().map { tipoLegible(if (it == "anime") "" else it) }
            val lista = tarjetas(doc).filter { tipos.isEmpty() || tipos.any { t -> it.tipo.equals(t, true) } }
            return PaginaResultados(lista, ultimaPagina(doc).coerceAtLeast(pag))
        }
        val p = mutableListOf<String>()
        for ((clave, valores) in filtros) {
            val v = valores.filter { it.isNotBlank() }
            if (v.isEmpty() || (clave == "orden" && v.first() == "desc")) continue
            // Varios valores van separados por coma (genero=accion,comedia)
            p += clave + "=" + v.joinToString(",") { URLEncoder.encode(it, "UTF-8") }
        }
        p += "pag=$pag"
        val doc = pedir("$BASE/animes?" + p.joinToString("&"))
        val lista = tarjetas(doc).map {
            if (filtros["estado"]?.firstOrNull() == "en-emision") it.copy(estado = "En emisión") else it
        }
        return PaginaResultados(lista, ultimaPagina(doc).coerceAtLeast(pag))
    }

    /** Géneros del filtro de la web (slug -> nombre). La web tiene algunos repetidos con otro nombre. */
    private val GENEROS = listOf(
        "accion" to "Acción", "anime-latino" to "Anime Latino", "artes-marciales" to "Artes Marciales",
        "aventura" to "Aventura", "aventuras" to "Aventuras", "carreras" to "Carreras", "castellano" to "Castellano",
        "ciencia-ficcion" to "Ciencia Ficción", "comedia" to "Comedia", "comida" to "Comida",
        "cyberpunk" to "Cyberpunk", "demencia" to "Demencia", "demonios" to "Demonios", "deportes" to "Deportes",
        "drama" to "Drama", "ecchi" to "Ecchi", "escolares" to "Escolares", "escuela" to "Escuela",
        "espacial" to "Espacial", "fantasia" to "Fantasía", "gore" to "Gore", "harem" to "Harem",
        "historia-paralela" to "Historia paralela", "historico" to "Histórico", "horror" to "Horror",
        "infantil" to "Infantil", "josei" to "Josei", "juegos" to "Juegos", "latino" to "Latino",
        "lucha" to "Lucha", "magia" to "Magia", "mecha" to "Mecha", "militar" to "Militar",
        "misterio" to "Misterio", "musica" to "Música", "parodia" to "Parodia", "policia" to "Policía",
        "psicologico" to "Psicológico", "recuentos-de-la-vida" to "Recuentos de la vida",
        "romance" to "Romance", "samurai" to "Samurai", "seinen" to "Seinen", "shojo" to "Shojo",
        "shonen" to "Shonen", "shoujo" to "Shoujo", "shounen" to "Shounen", "shounen-ai" to "Shounen Ai",
        "sobrenatural" to "Sobrenatural", "superpoderes" to "Superpoderes", "suspenso" to "Suspenso",
        "terror" to "Terror", "vampiros" to "Vampiros", "yaoi" to "Yaoi", "yuri" to "Yuri"
    )

    // ---------------------------------------------------------------- ficha

    override fun ficha(urlAnime: String): FichaAnime {
        require(esDeEstaFuente(urlAnime)) { "El link no es de Henaojara: $urlAnime" }
        val slug = slugDe(urlAnime)
        require(slug.isNotEmpty()) { "Link de anime inválido: $urlAnime" }
        val url = "$BASE/anime/$slug"
        val doc = pedir(url)

        val info = doc.selectFirst(".info")
        val titulo = info?.selectFirst("h1")?.text()?.trim().orEmpty()
        // Mejor un error claro que una ficha vacía (la app muestra el aviso y vuelve atrás)
        check(titulo.isNotBlank()) { "La página no tiene el formato de ficha de Henaojara" }

        val datosLista = info?.select("ul.dt li")?.map { it.text().trim() }.orEmpty()
        fun dato(nombre: String) = datosLista.firstOrNull { it.startsWith("$nombre:", true) }
            ?.substringAfter(':')?.trim().orEmpty()

        val episodios = leerEpisodios(doc, slug)
        val datos = linkedMapOf<String, String>()
        dato("Tipo").takeIf { it.isNotEmpty() }?.let { datos["Tipo"] = it }
        info?.selectFirst("h3")?.text()?.trim()?.takeIf { it.isNotEmpty() }?.let { datos["Título original"] = it }

        return FichaAnime(
            titulo = titulo,
            urlAnime = url,
            imagen = imagenDe(info?.selectFirst("figure img")),
            sinopsis = info?.select(".tx p")?.map { it.text().trim() }?.filter { it.isNotEmpty() }?.joinToString("\n\n").orEmpty(),
            generos = info?.select("ul.gn a")?.map { it.text().trim() }?.filter { it.isNotEmpty() }.orEmpty(),
            estado = estadoLegible(info?.selectFirst("span.e")?.text().orEmpty()),
            totalEpisodios = dato("Episodios").toIntOrNull() ?: episodios.size.takeIf { it > 0 },
            fuente = id,
            datos = datos,
            relacionados = emptyList()
        )
    }

    // ---------------------------------------------------------------- episodios

    override fun episodios(urlAnime: String): List<EpisodioFuente> {
        require(esDeEstaFuente(urlAnime)) { "El link no es de Henaojara: $urlAnime" }
        val slug = slugDe(urlAnime)
        require(slug.isNotEmpty()) { "Link de anime inválido: $urlAnime" }
        return leerEpisodios(pedir("$BASE/anime/$slug"), slug)
    }

    /** Lee "var eps = [["1180","1",""],...]" y arma /ver/{slug}-{número}(-{código}). */
    private fun leerEpisodios(doc: Document, slugPorDefecto: String): List<EpisodioFuente> {
        val sl = doc.selectFirst("[data-sl]")?.attr("data-sl")?.ifBlank { null } ?: slugPorDefecto
        val script = doc.select("script").map { it.data() }.firstOrNull { it.contains("var eps") }.orEmpty()
        val bloque = script.substringAfter("var eps", "").substringAfter('[', "").substringBefore(";")
        return Regex("\\[\"([^\"]*)\",\"([^\"]*)\",\"([^\"]*)\"\\]").findAll(bloque).mapNotNull { m ->
            val (numero, _, codigo) = m.destructured
            val n = numero.toIntOrNull() ?: return@mapNotNull null
            val link = "$BASE/ver/$sl-$numero" + if (codigo.isNotEmpty()) "-$codigo" else ""
            EpisodioFuente(n, link, "Episodio $n")
        }.toList().distinctBy { it.numero }.sortedBy { it.numero }
    }

    // ---------------------------------------------------------------- video

    /** No hay link directo: todos los servidores son reproductores embebidos (ver servidores()). */
    override fun video(urlEpisodio: String): String? = null

    override fun servidores(urlEpisodio: String): List<Servidor> {
        require(esDeEstaFuente(urlEpisodio)) { "El link no es de Henaojara: $urlEpisodio" }
        val doc = pedir(urlEpisodio)
        val clave = doc.selectFirst("[data-encrypt]")?.attr("data-encrypt").orEmpty()
        if (clave.isEmpty()) return emptyList()
        // Sin X-Requested-With la web responde vacío
        val respuesta = RedFuente.conectar("$BASE/hj")
            .referrer(urlEpisodio)
            .header("X-Requested-With", "XMLHttpRequest")
            .header("Origin", BASE)
            .data("acc", "opt")
            .data("i", clave)
            .post()
        return respuesta.select("li[encrypt]").mapNotNull { li ->
            val link = deHex(li.attr("encrypt")) ?: return@mapNotNull null
            val nombre = li.selectFirst("span")?.text()?.trim()?.ifBlank { null }
                ?: li.attr("title").removePrefix("Opción").trim()
            Servidor(nombre.replaceFirstChar { it.uppercase() }, link)
        }.distinctBy { it.url }
    }

    /** "68747470..." -> "https://..." */
    private fun deHex(hex: String): String? {
        if (hex.length < 8 || hex.length % 2 != 0) return null
        return runCatching {
            String(ByteArray(hex.length / 2) { i -> hex.substring(i * 2, i * 2 + 2).toInt(16).toByte() }, Charsets.UTF_8)
        }.getOrNull()?.trim()?.takeIf { it.startsWith("http") }
    }

    override fun encabezadosVideo(urlEpisodio: String): Map<String, String> =
        mapOf("User-Agent" to RedFuente.USER_AGENT, "Referer" to "$BASE/")
}
