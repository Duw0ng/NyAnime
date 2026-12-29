package com.duwongsoftware.nyanime.ext.jkanime

import android.util.Base64
import android.util.Log
import com.duwongsoftware.nyanime.api.EmisionProgramada
import com.duwongsoftware.nyanime.api.EpisodioFuente
import com.duwongsoftware.nyanime.api.FichaAnime
import com.duwongsoftware.nyanime.api.Fuente
import com.duwongsoftware.nyanime.api.Genero
import com.duwongsoftware.nyanime.api.Herramientas
import com.duwongsoftware.nyanime.api.PaginaResultados
import com.duwongsoftware.nyanime.api.RedFuente
import com.duwongsoftware.nyanime.api.ResultadoBusqueda
import com.duwongsoftware.nyanime.api.Servidor
import org.jsoup.HttpStatusException
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.select.Elements
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder

/**
 * JKAnime como extensión: el mismo scraper que usaba la app adentro, pasado al modelo de plugins.
 *
 *  - buscar:     /buscar/<texto>/                       (lo mismo que la búsqueda básica de Explorar)
 *  - recientes:  portada, bloque "trending_div"         (lo mismo que "Agregados" del inicio)
 *  - ficha:      .anime__details__content               (lo mismo que Animes_Info_Activity)
 *  - episodios:  navegador interno de la app (WebView), igual que la ficha de la app;
 *                si no está disponible, "Episodios: N" de la ficha
 *  - video:      episodio -> reproductor jkplayer/um -> url: atob('...') -> .m3u8 (ResolverVideo)
 *
 * jkanime responde 429 si se le piden muchas páginas seguidas: [pedir] reintenta con espera.
 */
object FuenteJkanime : Fuente {
    override val id = "jkanime"
    override val nombre = "JKAnime"
    override val dominio = "jkanime.net"
    private const val BASE = "https://jkanime.net"
    private const val TAG = "FuenteJkanime"

    // ------------------------------------------------------------------ búsqueda

    override fun buscar(texto: String): List<ResultadoBusqueda> {
        val url = "$BASE/buscar/" + URLEncoder.encode(texto.trim(), "UTF-8").replace("+", "%20") + "/"
        val doc = pedir(url)
        return doc.select(".anime__page__content .row .anime__item").mapNotNull { item ->
            val titulo = item.select("h5").text()
            val link = item.selectFirst("a[href]")?.absUrl("href").orEmpty()
            if (titulo.isBlank() || link.isBlank()) return@mapNotNull null
            ResultadoBusqueda(
                titulo = titulo,
                urlAnime = link,
                imagen = item.selectFirst("[data-setbg]")?.absUrl("data-setbg")?.takeIf { it.isNotBlank() }
                    ?: item.selectFirst("img[src]")?.absUrl("src").orEmpty(),
                tipo = item.select(".anime").text(),
                estado = estadoLegible(item.select("li").first()?.text().orEmpty()),
                fuente = id
            )
        }
    }

    override fun recientes(): List<ResultadoBusqueda> {
        val doc = inicio()
        return doc.select(".contenido .trending_div .p-3").mapNotNull { e ->
            val titulo = e.select("h5").text()
            val link = e.selectFirst("a[href]")?.absUrl("href").orEmpty()
            if (titulo.isBlank() || link.isBlank()) return@mapNotNull null
            val insignias = e.select(".badge")
            ResultadoBusqueda(
                titulo = titulo,
                urlAnime = link,
                imagen = e.selectFirst("img[src]")?.absUrl("src").orEmpty(),
                tipo = insignias.last()?.text().orEmpty(),
                estado = estadoLegible(insignias.first()?.text().orEmpty()),
                fuente = id
            )
        }
    }

    // ------------------------------------------------------------------ inicio y explorar (opcionales)

    /** Igual que la vieja pantalla de carga: abre la portada en el navegador para que queden las cookies. */
    override fun preparar() {
        try {
            Herramientas.navegador?.html(BASE, esperaMs = 1500, tiempoMaxMs = 15_000)
        } catch (e: Exception) {
            Log.w(TAG, "No se pudo preparar jkanime (se sigue igual)", e)
        }
    }

    /** "Top" de la portada (.toplist), lo mismo que "Destacados" del inicio. */
    override fun destacados(): List<ResultadoBusqueda> =
        inicio().select(".contenido .toplist").mapNotNull { e ->
            val titulo = e.select("h5").text()
            val link = e.selectFirst("a[href]")?.absUrl("href").orEmpty()
            if (titulo.isBlank() || link.isBlank()) return@mapNotNull null
            ResultadoBusqueda(titulo, link, e.selectFirst("img[src]")?.absUrl("src").orEmpty(), fuente = id)
        }

    /** Programación de la portada (.trending__anime .mb-3), lo mismo que "Programación" del inicio. */
    override fun horario(): List<EmisionProgramada> =
        inicio().select(".trending__anime .mb-3").mapNotNull { e ->
            val titulo = e.select("h5").text()
            val link = e.selectFirst("a[href]")?.absUrl("href").orEmpty()
            if (titulo.isBlank() || link.isBlank()) return@mapNotNull null
            EmisionProgramada(
                titulo = titulo,
                url = link,
                imagen = e.selectFirst("img[src]")?.absUrl("src").orEmpty(),
                episodio = e.select("h6").text(),
                cuando = e.select("span").text()
            )
        }

    override fun populares(pagina: Int): List<ResultadoBusqueda> =
        directorio(mapOf("filtro" to "popularidad"), pagina).animes

    override fun generos(): List<Genero> = GENEROS.map { (clave, nombre) -> Genero(clave, nombre) }

    override fun porGenero(genero: String, pagina: Int): List<ResultadoBusqueda> =
        directorio(mapOf("genero" to genero), pagina).animes

    /**
     * Directorio de jkanime. Filtros que entiende (los mismos parámetros de la web):
     * filtro (nombre/popularidad), orden (asc), letra, genero, demografia, categoria, tipo, estado,
     * fecha (año) y temporada. Los datos vienen en un JSON adentro de la página ("var animes = {...};").
     */
    override fun directorio(filtros: Map<String, String>, pagina: Int): PaginaResultados {
        val parametros = (filtros.filterValues { it.isNotEmpty() }.map { (k, v) ->
            URLEncoder.encode(k, "UTF-8") + "=" + URLEncoder.encode(v, "UTF-8")
        } + "p=$pagina").joinToString("&")
        val html = RedFuente.conectar("$BASE/directorio?$parametros").ignoreContentType(true).execute().body()
        val json = Regex("""var animes = (\{.*?\});\s*\n""", RegexOption.DOT_MATCHES_ALL)
            .find(html)?.groupValues?.get(1) ?: throw IOException("El directorio no trajo datos ($parametros)")
        val datos = JSONObject(json)
        val items = datos.getJSONArray("data")
        val animes = (0 until items.length()).mapNotNull { i ->
            val o = items.getJSONObject(i)
            val titulo = o.optString("title").trim()
            val url = o.optString("url")
            if (titulo.isBlank() || url.isBlank()) return@mapNotNull null
            fun texto(clave: String) = o.optString(clave).let { if (it == "null") "" else it.trim() }
            ResultadoBusqueda(
                titulo = titulo,
                urlAnime = url,
                imagen = texto("image"),
                tipo = texto("tipo"),
                estado = texto("estado"),
                fuente = id,
                idFuente = texto("id"),
                tituloCorto = texto("short_title"),
                sinopsis = texto("synopsis"),
                estudio = texto("studios")
            )
        }
        return PaginaResultados(animes, datos.optInt("last_page", pagina).coerceAtLeast(1))
    }

    // La portada se pide una sola vez por minuto aunque la usen recientes, destacados y horario
    @Volatile private var portadaGuardada: Pair<Long, Document>? = null

    private fun inicio(): Document {
        portadaGuardada?.let { (cuando, doc) -> if (System.currentTimeMillis() - cuando < 60_000) return doc }
        return pedir(BASE).also { portadaGuardada = System.currentTimeMillis() to it }
    }

    /** Géneros que acepta el directorio de jkanime (los mismos que usa Explorar). */
    private val GENEROS = listOf(
        "accion" to "Acción", "aventura" to "Aventura", "comedia" to "Comedia", "drama" to "Drama",
        "fantasia" to "Fantasía", "romance" to "Romance", "sci-fi" to "Sci-Fi", "sobrenatural" to "Sobrenatural",
        "misterio" to "Misterio", "colegial" to "Colegial", "cosas-de-la-vida" to "Cosas de la vida",
        "isekai" to "Isekai", "psicologico" to "Psicológico", "thriller" to "Thriller", "terror" to "Terror",
        "deportes" to "Deportes", "mecha" to "Mecha", "magia" to "Magia", "musica" to "Música",
        "super-poderes" to "Super poderes", "harem" to "Harem", "ecchi" to "Ecchi", "historico" to "Histórico",
        "militar" to "Militar", "artes-marciales" to "Artes marciales", "demonios" to "Demonios",
        "vampiros" to "Vampiros", "samurai" to "Samurái", "space" to "Espacio", "juegos" to "Juegos",
        "parodia" to "Parodia", "policial" to "Policial", "autos" to "Autos", "dementia" to "Dementia",
        "shounen" to "Shounen", "seinen" to "Seinen", "shoujo" to "Shoujo", "josei" to "Josei",
        "nios" to "Niños", "shoujo-ai" to "Shoujo Ai", "shounen-ai" to "Shounen Ai", "yuri" to "Yuri",
        "yaoi" to "Yaoi", "latino" to "Español Latino", "hentai" to "Hentai"
    )

    // ------------------------------------------------------------------ ficha y episodios

    override fun ficha(urlAnime: String): FichaAnime {
        val doc = pedir(urlAnime)
        val info = cabecera(doc)
        val titulo = titulo(info)
            ?: throw IOException("No se encontró el anime en la página (¿cambió jkanime?)")
        val datos = datosDeFicha(doc)
        return FichaAnime(
            titulo = titulo,
            urlAnime = urlAnime,
            imagen = portada(info, doc),
            sinopsis = sinopsis(doc, info),
            generos = datos.select("a[href*=/genero/]").map { it.text() }.filter { it.isNotBlank() },
            estado = estadoLegible(dato(datos, "Estado")),
            totalEpisodios = totalEpisodios(doc, datos, urlAnime),
            fuente = id,
            datos = datosLegibles(datos),
            relacionados = relacionados(doc)
        )
    }

    /** Los datos de la ficha tal cual los muestra la app ("Tipo: Serie", "Estado: Finalizado"...). */
    private fun datosLegibles(datos: Elements): Map<String, String> {
        val mapa = LinkedHashMap<String, String>()
        for (li in datos) {
            val texto = li.text()
            if (!texto.contains(":")) continue
            val clave = texto.substringBefore(":").trim()
                .replace("Generos", "Géneros").replace("Genero", "Género")
                .replace("Duracion", "Duración").replace("Demografia", "Demografía")
            var valor = texto.substringAfter(":").trim()
                .replace("Japones", "Japonés").replace("En emision", "En emisión")
            if (clave.startsWith("Estado")) valor = estadoLegible(valor).ifBlank { "Finalizado" }
            if (clave.isNotEmpty()) mapa[clave] = valor
        }
        return mapa
    }

    /** Animes relacionados: se abre cada uno para tener su portada y estado. */
    private fun relacionados(doc: Document): List<ResultadoBusqueda> {
        // Desde el rediseño de diciembre de 2026 están debajo de títulos "Secuela", "Derivado"... (todos con el id "aditional")
        val bloque = doc.selectFirst("h5#aditional")?.parent()
            ?: doc.select(".anime__details__content .aninfo").last() ?: return emptyList()
        val links = bloque.select("a").toList().filter {
            val href = it.absUrl("href")
            href.startsWith("http") && href.contains("jkanime.net") && !href.contains("/ajax/") && !href.contains("#")
        }.distinctBy { it.absUrl("href") }.take(12)
        return links.mapNotNull { a ->
            val link = a.absUrl("href")
            val pagina = try { pedir(link) } catch (e: Exception) {
                Log.w(TAG, "No se pudo cargar el relacionado $link", e); return@mapNotNull null
            }
            val tipo = a.text().substringAfter("(", "").substringBefore(")").let { if (it.contains("Serie")) "Anime" else it }
            ResultadoBusqueda(
                titulo = a.text().substringBefore("(").trim(),
                urlAnime = link,
                imagen = portada(cabecera(pagina), pagina),
                tipo = tipo,
                estado = estadoLegible(dato(datosDeFicha(pagina), "Estado").ifBlank { pagina.select(".enemision").text() }),
                fuente = id
            )
        }
    }

    /**
     * Lista de episodios con el MISMO método que usaba la ficha de la app:
     *  1. Se abre la ficha en el navegador interno (la lista .epcontent la arma JavaScript).
     *  2. El último episodio sale de #uep (en emisión, del link; si no, del texto "Título - N").
     *     Si no está, de "Episodios: N"; y si tampoco, de cuántos .epcontent hay.
     *  3. Si la página mostró todos los episodios, se usan esos links tal cual.
     *     Si mostró menos (la lista viene paginada), se arman del 1 al último.
     * Si el navegador no está disponible (en la PC no hay) o falla, se usa el método sin navegador, con el mismo cuidado:
     * en los que están en emisión "Episodios: N" son los que va a tener, no los que salieron (ver [cuantosSalieron]).
     */
    override fun episodios(urlAnime: String): List<EpisodioFuente> {
        val base = "$BASE/${slugDe(urlAnime)}/"
        val navegador = Herramientas.navegador
        if (navegador != null) {
            try {
                val html = navegador.html(urlAnime, esperarA = ".epcontent", esperaMs = 2000)
                val lista = episodiosDesdeNavegador(Jsoup.parse(html, urlAnime), urlAnime, base)
                if (lista.isNotEmpty()) return lista
            } catch (e: Exception) {
                Log.w(TAG, "El navegador no pudo leer los episodios de $urlAnime, se usa el método simple", e)
            }
        }
        val doc = pedir(urlAnime)
        val total = cuantosSalieron(doc, datosDeFicha(doc), urlAnime)
            ?: throw IOException("No se encontró la cantidad de episodios")
        return (1..total).map { EpisodioFuente(it, "$base$it/") }
    }

    private fun episodiosDesdeNavegador(pagina: Document, urlAnime: String, base: String): List<EpisodioFuente> {
        val titulo = titulo(cabecera(pagina)).orEmpty()
        val datos = datosDeFicha(pagina)
        val slug = Regex.escape(slugDe(urlAnime))
        val numeroDeLink = Regex("""jkanime\.net/$slug/(\d+)""")

        // Último episodio según #uep
        val uep = pagina.selectFirst("#uep")
        var ultimo: Int? = if (datos.text().contains("En emision", ignoreCase = true)) {
            uep?.selectFirst("a[href]")?.absUrl("href")?.let { numeroDeLink.find(it)?.groupValues?.get(1)?.toIntOrNull() }
                ?: uep?.absUrl("href")?.let { numeroDeLink.find(it)?.groupValues?.get(1)?.toIntOrNull() }
        } else {
            uep?.text()?.replace(titulo, "")?.substringAfter(" - ")?.substringBefore("Nuevo")?.trim()?.toIntOrNull()
        }

        // Episodios que mostró la página
        val encontrados = pagina.select(".epcontent").mapNotNull { e ->
            val link = e.selectFirst("a[href]")?.absUrl("href")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val texto = e.select(".anime__item__text").text()
            val numero = numeroDeLink.find(link)?.groupValues?.get(1)?.toIntOrNull()
                ?: Regex("""\d+""").findAll(texto).lastOrNull()?.value?.toIntOrNull()
                ?: return@mapNotNull null
            EpisodioFuente(numero, link, texto.ifBlank { "Capitulo $numero" })
        }.distinctBy { it.numero }.sortedBy { it.numero }

        if (ultimo == null && !porEstrenar(datos)) ultimo = dato(datos, "Episodios").substringBefore(" ").trim().toIntOrNull()
        val total = ultimo?.takeIf { it > 0 } ?: encontrados.size
        Log.i(TAG, "Episodios de $urlAnime: último=$total, en la página=${encontrados.size}")

        return when {
            total == 0 -> emptyList()
            encontrados.size >= total -> encontrados
            else -> (1..total).map { n -> encontrados.firstOrNull { it.numero == n } ?: EpisodioFuente(n, "$base$n/") }
        }
    }

    private fun porEstrenar(datos: Elements) = dato(datos, "Estado").contains("estrenar", true)

    /** El último episodio que ya salió, sin navegador. 0 si todavía no se estrenó. */
    internal fun cuantosSalieron(doc: Document, datos: Elements, urlAnime: String): Int? {
        val estado = dato(datos, "Estado")
        val estrenar = porEstrenar(datos)
        if (estrenar || estado.contains("emisi", true)) {
            // La ficha enlaza el último que salió ("Título - 13 Nuevo")
            (ultimoEnlazado(doc.select("#uep").outerHtml(), urlAnime) ?: ultimoEnlazado(doc.html(), urlAnime))?.let { return it }
            if (estrenar) return 0
        }
        return totalEpisodios(doc, datos, urlAnime)
    }

    /** "Episodios: 12" de la ficha; si no es un número, el episodio más alto que aparezca enlazado. */
    private fun totalEpisodios(doc: Document, datos: Elements, urlAnime: String): Int? {
        dato(datos, "Episodios").substringBefore(" ").trim().toIntOrNull()?.takeIf { it > 0 }?.let { return it }
        return ultimoEnlazado(doc.html(), urlAnime)
    }

    private fun ultimoEnlazado(html: String, urlAnime: String): Int? {
        val slug = Regex.escape(slugDe(urlAnime))
        return Regex("""jkanime\.net/$slug/(\d+)/?""").findAll(html).mapNotNull { it.groupValues[1].toIntOrNull() }.maxOrNull()
    }

    // ------------------------------------------------------------------ video

    override fun video(urlEpisodio: String): String? {
        val html = pedir(urlEpisodio).html()
        val reproductor = Regex("""https://jkanime\.net/jkplayer/um\?[^"'\\\s]+""").find(html)?.value
            ?: throw IOException("No se encontró el reproductor en el episodio")
        val htmlReproductor = RedFuente.conectar(reproductor)
            .referrer(urlEpisodio)
            .ignoreContentType(true)
            .execute()
            .body()
        val enBase64 = Regex("""url:\s*atob\(\s*['"]([A-Za-z0-9+/=_-]+)['"]\s*\)""")
            .find(htmlReproductor)?.groupValues?.get(1)
        val link = if (enBase64 != null) String(Base64.decode(enBase64, Base64.DEFAULT))
        else Regex("""https?://[^"'\s]+\.m3u8[^"'\s]*""").find(htmlReproductor)?.value
        return link?.trim()?.takeIf { it.startsWith("http") }
    }

    // El servidor del video solo acepta pedidos que parezcan venir del mismo navegador que abrió jkanime
    override fun encabezadosVideo(urlEpisodio: String): Map<String, String> =
        mapOf("User-Agent" to RedFuente.USER_AGENT, "Referer" to "$BASE/", "Origin" to BASE)

    /**
     * Servidores alternativos (lo que antes armaba VideoExtractor con JavaScript):
     * los nombres salen de los botones .servers y los reproductores del arreglo video[n] de la página.
     */
    override fun servidores(urlEpisodio: String): List<Servidor> {
        val doc = pedir(urlEpisodio)
        val html = doc.html()
        // 1) Reproductores propios de jkanime (Desu, Magi): botones .servers + video[n] = '<iframe src=...>'
        //    (video[0] es Desu, video[1] Magi...; antes se buscaba desde video[1] y se perdía uno)
        val nombres = doc.select(".servers").map { it.text().trim() }
        val reproductores = Regex("""video\[(\d+)\]\s*=\s*['"](.*?)['"]\s*;""")
            .findAll(html)
            .associate { it.groupValues[1].toInt() to it.groupValues[2] }
        val desfase = if (reproductores.containsKey(0)) 0 else 1
        val propios = nombres.mapIndexedNotNull { i, nombre ->
            val iframe = reproductores[i + desfase] ?: return@mapIndexedNotNull null
            val src = iframe.substringAfter("src=\"", iframe).substringBefore("\"").trim()
            if (src.isBlank()) return@mapIndexedNotNull null
            val url = if (src.startsWith("http")) src else BASE + (if (src.startsWith("/")) "" else "/") + src
            Servidor(nombre.ifBlank { "Servidor ${i + 1}" }, url)
        }
        // 2) Servidores externos: var servers = [{"remote":"<link en base64>","server":"Streamwish",...}, ...]
        val externos = try {
            val json = Regex("""var\s+servers\s*=\s*(\[.*?\])\s*;""", RegexOption.DOT_MATCHES_ALL).find(html)?.groupValues?.get(1)
            if (json == null) emptyList() else {
                val arreglo = org.json.JSONArray(json)
                (0 until arreglo.length()).mapNotNull { i ->
                    val s = arreglo.optJSONObject(i) ?: return@mapNotNull null
                    val link = runCatching { String(Base64.decode(s.optString("remote"), Base64.DEFAULT)).trim() }.getOrNull()
                    if (link.isNullOrBlank() || !link.startsWith("http")) null
                    else Servidor(s.optString("server").ifBlank { "Servidor" }, link)
                }
            }
        } catch (e: Exception) {
            Log.w("FuenteJkanime", "No se pudo leer la lista de servidores externos", e)
            emptyList()
        }
        return (propios + externos).distinctBy { it.url }
    }

    // ------------------------------------------------------------------ utilidades

    /** Pide una página; si jkanime pide frenar (429) o falla la red, espera y reintenta un par de veces. */
    private fun pedir(url: String): Document {
        var intento = 0
        while (true) {
            try {
                return RedFuente.conectar(url).get()
            } catch (e: HttpStatusException) {
                intento++
                if (e.statusCode != 429 || intento > 2) throw e
                Thread.sleep(4000L * intento)
            } catch (e: IOException) {
                intento++
                if (intento > 1) throw e
                Thread.sleep(2000L)
            }
        }
    }

    /** El encabezado de la ficha: .anime-hero desde el rediseño de diciembre de 2026; antes, .anime__details__content. */
    private fun cabecera(doc: Document): Elements = doc.select(".anime-hero").ifEmpty { doc.select(".anime__details__content") }

    private fun titulo(info: Elements): String? =
        (info.select("h1").first() ?: info.select("h3").first())?.text()?.takeIf { it.isNotBlank() }

    /**
     * Los datos (Tipo, Estado, Episodios...), cada uno como un renglón "Clave: valor". En el diseño nuevo vienen en
     * pares dt/dd y se arman acá; en los viejos ya eran <li>.
     */
    internal fun datosDeFicha(doc: Document): Elements {
        val pares = doc.select("dl.anime-meta-list dt")
        if (pares.isNotEmpty()) return Elements(pares.mapNotNull { dt ->
            val dd = dt.nextElementSibling()?.takeIf { it.tagName() == "dd" } ?: return@mapNotNull null
            // Algunos valores terminan con una coma suelta ("Japones,")
            val valor = dd.html().trim().removeSuffix(",")
            org.jsoup.Jsoup.parseBodyFragment("<li>${dt.html().trim()}: $valor</li>", dd.baseUri()).selectFirst("li")
        })
        val info = doc.select(".anime__details__content")
        return info.select(".anime_data.pc li").ifEmpty { info.select(".col-md-6 li") }
    }

    /** Texto después de "Clave:" en la lista de datos. */
    private fun dato(datos: Elements, clave: String): String =
        datos.firstOrNull { it.text().startsWith(clave) }?.text()?.substringAfter(":")?.trim().orEmpty()

    private fun sinopsis(doc: Document, info: Elements): String {
        info.select("p.anime-synopsis").first()?.text()?.takeIf { it.isNotBlank() }?.let { return it }
        val alternativa = doc.select(".anime__details__text p").first()?.text()
        val s = info.select("p.scroll").first()?.text() ?: alternativa ?: info.select("p").first()?.text() ?: ""
        return if (s == "Me gusta" || s == "Votar anime") alternativa.orEmpty() else s
    }

    /** Misma lógica que obtenerPortada() de la app: og:image, img de /animes/image/, data-setbg, cualquier img. */
    private fun portada(info: Elements, doc: Document): String {
        doc.selectFirst("meta[property=og:image]")?.attr("abs:content")?.takeIf { it.startsWith("http") }?.let { return it }
        info.select("img[src]").firstOrNull { it.absUrl("src").contains("/animes/image/") }?.absUrl("src")?.let { return it }
        info.select("[data-setbg]").firstOrNull()?.absUrl("data-setbg")?.takeIf { it.startsWith("http") }?.let { return it }
        return info.select("img[src]").firstOrNull()?.absUrl("src")?.takeIf { it.startsWith("http") }.orEmpty()
    }

    private fun estadoLegible(estado: String): String = when {
        estado.contains("Concluido", true) || estado.contains("Finalizado", true) -> "Finalizado"
        estado.contains("emision", true) || estado.contains("emisión", true) -> "En emisión"
        estado.contains("estrenar", true) -> "Por estrenar"
        else -> estado
    }

    /** "https://jkanime.net/boku-no-hero/3/" -> "boku-no-hero" */
    private fun slugDe(url: String): String = url.substringAfter("jkanime.net/", url).trim('/').substringBefore('/')

}
