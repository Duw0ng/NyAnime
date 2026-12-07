package com.duwongsoftware.nyanime.ext.latanime

import android.util.Base64
import android.util.Log
import com.duwongsoftware.nyanime.api.EmisionProgramada
import com.duwongsoftware.nyanime.api.EpisodioFuente
import com.duwongsoftware.nyanime.api.FichaAnime
import com.duwongsoftware.nyanime.api.FiltroFuente
import com.duwongsoftware.nyanime.api.Fuente
import com.duwongsoftware.nyanime.api.FuenteConFiltros
import com.duwongsoftware.nyanime.api.Genero
import com.duwongsoftware.nyanime.api.Herramientas
import com.duwongsoftware.nyanime.api.OpcionFiltro
import com.duwongsoftware.nyanime.api.PaginaResultados
import com.duwongsoftware.nyanime.api.RedFuente
import com.duwongsoftware.nyanime.api.ResultadoBusqueda
import com.duwongsoftware.nyanime.api.Servidor
import org.jsoup.HttpStatusException
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.io.IOException
import java.net.URLEncoder
import java.util.Calendar

/**
 * latanime.org: anime en español latino y castellano (cada versión es un anime aparte:
 * "one-piece-latino", "one-piece-castellano"...).
 *
 *  - buscar:      /buscar?q=texto                         (tarjetas .series)
 *  - recientes:   portada, "Añadidos recientemente"       (episodios /ver/<anime>-episodio-N)
 *  - destacados:  portada, "Series recientes"             (li.ficha_efecto)
 *  - populares:   /emision?p=N                            (lo que está en emisión)
 *  - horario:     /calendario                             (pestañas por día: lunes-tap-pane...)
 *  - directorio:  /animes?fecha=&genero=&letra=&categoria=&p=N   (también como filtros de Explorar)
 *  - ficha:       /anime/<slug>  (h1, "Episodios: N", géneros, estado .btn-estado, temporadas/versiones)
 *  - episodios:   la lista completa viene en la ficha (a[href*=/ver/])
 *  - video:       cada servidor es a.play-video[data-player] = link del reproductor en base64
 *                 (filemoon, doodstream, ok.ru, mp4upload, lulustream...). La app los extrae.
 *                 También se suman las descargas (Mediafire, Gofile, Mega).
 */
object FuenteLatanime : Fuente, FuenteConFiltros {
    override val id = "latanime"
    override val nombre = "Latanime"
    override val dominio = "latanime.org"
    private const val BASE = "https://latanime.org"
    private const val TAG = "FuenteLatanime"

    // ------------------------------------------------------------------ búsqueda y listas

    override fun buscar(texto: String): List<ResultadoBusqueda> =
        tarjetasSeries(pedir("$BASE/buscar?q=" + URLEncoder.encode(texto.trim(), "UTF-8")))

    /** Episodios recién agregados de la portada, como animes (sin repetir). */
    override fun recientes(): List<ResultadoBusqueda> =
        inicio().select("article a[href*=/ver/]").mapNotNull { a ->
            val linkEpisodio = a.absUrl("href")
            val urlAnime = animeDeEpisodio(linkEpisodio) ?: return@mapNotNull null
            val titulo = a.select("h3").text().replace(Regex("""^Episodio\s+[\d.]+\s*-\s*""", RegexOption.IGNORE_CASE), "").trim()
            if (titulo.isBlank()) return@mapNotNull null
            ResultadoBusqueda(
                titulo = titulo,
                urlAnime = urlAnime,
                imagen = imagen(a.selectFirst("img")),
                tipo = a.select(".info_cap span").text(),
                estado = "En emisión",
                fuente = id
            )
        }.distinctBy { it.urlAnime }

    /** "Series recientes" de la portada. */
    override fun destacados(): List<ResultadoBusqueda> =
        inicio().select("li.ficha_efecto a[href*=/anime/]").mapNotNull { a ->
            val titulo = a.select("h3").text().trim()
            if (titulo.isBlank()) return@mapNotNull null
            ResultadoBusqueda(titulo, a.absUrl("href"), imagen(a.selectFirst("img")), fuente = id)
        }.distinctBy { it.urlAnime }

    /** Lo que está en emisión ahora (latanime no tiene un orden por popularidad). */
    override fun populares(pagina: Int): List<ResultadoBusqueda> =
        tarjetasSeries(pedir("$BASE/emision" + if (pagina > 1) "?p=$pagina" else ""))

    /** Calendario semanal: cada pestaña es un día ("lunes-tap-pane"); "otros" = sin día fijo. */
    override fun horario(): List<EmisionProgramada> =
        pedir("$BASE/calendario").select(".tab-pane").flatMap { pestana ->
            val dia = pestana.id().substringBefore("-tap").replaceFirstChar { it.uppercase() }
                .replace("Miercoles", "Miércoles").replace("Sabado", "Sábado").replace("Otros", "Sin día fijo")
            pestana.select("li a[href*=/anime/]").mapNotNull { a ->
                val titulo = a.select("h3").text().trim()
                if (titulo.isBlank()) return@mapNotNull null
                EmisionProgramada(
                    titulo = titulo,
                    url = a.absUrl("href"),
                    imagen = imagen(a.selectFirst("img")),
                    episodio = a.select(".badge").text().replace(Regex("""Pr[oó]ximo\s*-\s*""", RegexOption.IGNORE_CASE), "Episodio ").trim(),
                    cuando = dia
                )
            }
        }

    override fun generos(): List<Genero> =
        opcionesDe("genero").map { Genero(it.valor, it.nombre) }

    override fun porGenero(genero: String, pagina: Int): List<ResultadoBusqueda> =
        directorio(mapOf("genero" to genero), pagina).animes

    /** Directorio con los filtros de la web: fecha (año), genero, letra, categoria. */
    override fun directorio(filtros: Map<String, String>, pagina: Int): PaginaResultados {
        val parametros = (filtros.filterValues { it.isNotBlank() && it != "false" }.map { (k, v) ->
            URLEncoder.encode(k, "UTF-8") + "=" + URLEncoder.encode(v, "UTF-8")
        } + "p=$pagina").joinToString("&")
        val doc = pedir("$BASE/animes?$parametros")
        return PaginaResultados(tarjetasSeries(doc), ultimaPagina(doc, pagina))
    }

    // ------------------------------------------------------------------ filtros de Explorar

    override fun filtros(): List<FiltroFuente> = listOf(
        FiltroFuente("genero", "Género", opcionesDe("genero")),
        FiltroFuente("categoria", "Tipo / idioma", opcionesDe("categoria")),
        FiltroFuente("fecha", "Año", opcionesDe("fecha"), enUnaLinea = true),
        FiltroFuente("letra", "Letra", opcionesDe("letra"), enUnaLinea = true),
    ).filter { it.opciones.isNotEmpty() }

    /**
     * Con texto se usa el buscador de la web (no acepta filtros ni páginas);
     * sin texto, el directorio filtrado.
     */
    override fun buscarConFiltros(texto: String, filtros: Map<String, List<String>>, pagina: Int): PaginaResultados {
        if (texto.isNotBlank()) {
            return PaginaResultados(if (pagina == 1) buscar(texto) else emptyList(), 1)
        }
        return directorio(filtros.mapValues { it.value.firstOrNull().orEmpty() }, pagina)
    }

    /** Las opciones de cada filtro salen de los <select> del directorio (se leen una vez por sesión). */
    @Volatile private var opcionesGuardadas: Map<String, List<OpcionFiltro>>? = null

    private fun opcionesDe(clave: String): List<OpcionFiltro> {
        val todas = opcionesGuardadas ?: try {
            pedir("$BASE/animes").select("select[name]").associate { s ->
                s.attr("name") to s.select("option").mapNotNull { o ->
                    val valor = o.attr("value").trim()
                    if (valor.isBlank() || valor == "false") null else OpcionFiltro(valor, o.text().trim())
                }
            }.also { opcionesGuardadas = it }
        } catch (e: Exception) {
            Log.w(TAG, "No se pudieron leer los filtros del directorio", e)
            emptyMap()
        }
        return todas[clave] ?: if (clave == "fecha") {
            val anio = Calendar.getInstance().get(Calendar.YEAR)
            (anio downTo 1980).map { OpcionFiltro(it.toString(), it.toString()) }
        } else emptyList()
    }

    // ------------------------------------------------------------------ ficha y episodios

    override fun ficha(urlAnime: String): FichaAnime {
        val doc = pedir(urlAnime)
        val titulo = doc.selectFirst("h1")?.text()?.trim()
            ?: throw IOException("No se encontró el anime en la página (¿cambió latanime?)")
        val columna = doc.selectFirst("h1")?.parent()
        val generos = columna?.select("a[href*=/genero/] span, a[href*=genero] span")?.map { it.text().trim() }
            ?.filter { it.isNotBlank() }?.distinct().orEmpty()
        val estado = estadoLegible(doc.select(".btn-estado").firstOrNull { !it.id().contains("follow") }?.text().orEmpty())
        val textoColumna = columna?.text().orEmpty()
        val totalDeclarado = Regex("""Episodios:\s*(\d+)""").find(textoColumna)?.groupValues?.get(1)?.toIntOrNull()
        val estreno = columna?.select(".span-tiempo")?.text()?.substringAfter(":")?.trim().orEmpty()

        val datos = LinkedHashMap<String, String>()
        if (estado.isNotBlank()) datos["Estado"] = estado
        if (estreno.isNotBlank()) datos["Estreno"] = estreno
        totalDeclarado?.let { datos["Episodios"] = it.toString() }
        when {
            titulo.endsWith("Latino", true) -> datos["Idioma"] = "Español latino"
            titulo.endsWith("Castellano", true) -> datos["Idioma"] = "Castellano"
        }
        if (generos.isNotEmpty()) datos["Géneros"] = generos.joinToString(", ")

        return FichaAnime(
            titulo = titulo,
            urlAnime = urlAnime,
            imagen = portada(doc),
            sinopsis = sinopsis(doc),
            generos = generos,
            estado = estado,
            totalEpisodios = totalDeclarado ?: episodiosDe(doc, urlAnime).size.takeIf { it > 0 },
            fuente = id,
            datos = datos,
            relacionados = relacionados(doc, urlAnime)
        )
    }

    override fun episodios(urlAnime: String): List<EpisodioFuente> {
        val lista = episodiosDe(pedir(urlAnime), urlAnime)
        if (lista.isEmpty()) throw IOException("La ficha no trajo episodios")
        return lista
    }

    /** La lista completa de episodios viene en la ficha: /ver/<anime>-episodio-N */
    private fun episodiosDe(doc: Document, urlAnime: String): List<EpisodioFuente> {
        val slug = Regex.escape(slugDe(urlAnime))
        val patron = Regex("""/ver/$slug-episodio-(\d+)/?$""")
        return doc.select("a[href*=/ver/]").mapNotNull { a ->
            val link = a.absUrl("href").substringBefore('?')
            val numero = patron.find(link)?.groupValues?.get(1)?.toIntOrNull() ?: return@mapNotNull null
            EpisodioFuente(numero, link)
        }.distinctBy { it.numero }.sortedBy { it.numero }
    }

    /** "Temporadas y versiones disponibles": otras temporadas y el doblaje latino/castellano. */
    private fun relacionados(doc: Document, urlAnime: String): List<ResultadoBusqueda> {
        val propio = urlAnime.trimEnd('/')
        val links = doc.select("a.badge[href*=/anime/]").toList().filter { it.absUrl("href").trimEnd('/') != propio }
            .distinctBy { it.absUrl("href") }.take(10)
        return links.mapNotNull { a ->
            val link = a.absUrl("href")
            val pagina = try { pedir(link) } catch (e: Exception) {
                Log.w(TAG, "No se pudo cargar el relacionado $link", e); return@mapNotNull null
            }
            ResultadoBusqueda(
                titulo = a.text().trim(),
                urlAnime = link,
                imagen = portada(pagina),
                estado = estadoLegible(pagina.select(".btn-estado").firstOrNull { !it.id().contains("follow") }?.text().orEmpty()),
                fuente = id
            )
        }
    }

    // ------------------------------------------------------------------ video

    /** latanime no tiene un video propio: todos son servidores externos (ver [servidores]). */
    override fun video(urlEpisodio: String): String? = null

    override fun encabezadosVideo(urlEpisodio: String): Map<String, String> =
        mapOf("User-Agent" to RedFuente.USER_AGENT, "Referer" to "$BASE/")

    /**
     * Cada botón a.play-video lleva en data-player el link del reproductor en base64
     * (la web lo decodifica con atob). Después se suman las descargas (Mediafire, Gofile, Mega).
     */
    override fun servidores(urlEpisodio: String): List<Servidor> {
        val doc = pedir(urlEpisodio)
        val reproductores = doc.select("a.play-video[data-player]").mapNotNull { a ->
            val link = decodificar(a.attr("data-player")) ?: return@mapNotNull null
            Servidor(nombreServidor(a.text(), link), link)
        }
        val descargas = doc.select("a[href]").mapNotNull { a ->
            val link = a.absUrl("href")
            val nombre = when {
                link.contains("mediafire.com") -> "Mediafire"
                link.contains("gofile.io") -> "Gofile"
                link.contains("mega.nz") -> "Mega"
                link.contains("pixeldrain") -> "Pixeldrain"
                else -> return@mapNotNull null
            }
            Servidor(nombre, link)
        }
        return (reproductores + descargas).distinctBy { it.url }
    }

    private fun decodificar(valor: String): String? {
        val texto = valor.trim()
        if (texto.startsWith("http")) return texto
        return try {
            String(Base64.decode(texto, Base64.DEFAULT)).trim().takeIf { it.startsWith("http") }
        } catch (e: Exception) { null }
    }

    /** "filemoon" -> "Filemoon", "ok" -> "Ok.ru"; si no hay texto, el dominio. */
    private fun nombreServidor(texto: String, link: String): String {
        val t = texto.trim()
        if (t.equals("ok", true)) return "Ok.ru"
        if (t.isNotBlank()) return t.replaceFirstChar { it.uppercase() }
        return link.substringAfter("://").substringBefore('/').removePrefix("www.")
    }

    // ------------------------------------------------------------------ utilidades

    /** Tarjetas .series del buscador, el directorio y "En emisión". */
    private fun tarjetasSeries(doc: Document): List<ResultadoBusqueda> =
        doc.select("a[href*=/anime/]").mapNotNull { a ->
            val detalles = a.selectFirst(".seriedetails") ?: return@mapNotNull null
            val titulo = detalles.select("h2, h3").first()?.text()?.trim().orEmpty()
            if (titulo.isBlank()) return@mapNotNull null
            ResultadoBusqueda(
                titulo = titulo,
                urlAnime = a.absUrl("href"),
                imagen = imagen(a.selectFirst("img")),
                tipo = detalles.select(".opacity-75").text().trim(),
                fuente = id
            )
        }.distinctBy { it.urlAnime }

    /** Las imágenes cargan tarde (lozad): la real está en data-src. */
    private fun imagen(img: Element?): String {
        if (img == null) return ""
        return img.absUrl("data-src").takeIf { it.startsWith("http") }
            ?: img.absUrl("src").takeIf { it.startsWith("http") }.orEmpty()
    }

    private fun portada(doc: Document): String =
        imagen(doc.selectFirst(".serieimgficha img")).ifBlank {
            doc.selectFirst("meta[property=og:image]")?.attr("abs:content").orEmpty()
        }

    private fun sinopsis(doc: Document): String {
        val titulo = doc.select("h2").firstOrNull { it.text().contains("Sinopsis", true) }
        return titulo?.nextElementSibling()?.text()?.trim()
            ?: doc.selectFirst("meta[name=description]")?.attr("content").orEmpty()
    }

    private fun ultimaPagina(doc: Document, actual: Int): Int =
        doc.select("a[href]").mapNotNull { Regex("""[?&]p=(\d+)""").find(it.attr("href"))?.groupValues?.get(1)?.toIntOrNull() }
            .maxOrNull()?.coerceAtLeast(actual) ?: actual

    private fun estadoLegible(estado: String): String = when {
        estado.contains("finaliz", true) || estado.contains("concluido", true) -> "Finalizado"
        estado.contains("emisi", true) -> "En emisión"
        estado.contains("estren", true) || estado.contains("próximo", true) -> "Por estrenar"
        else -> estado.trim()
    }

    /** "https://latanime.org/ver/black-clover-latino-episodio-12" -> ".../anime/black-clover-latino" */
    private fun animeDeEpisodio(linkEpisodio: String): String? {
        val slug = linkEpisodio.substringAfter("/ver/", "").substringBefore('?').trimEnd('/')
            .replace(Regex("""-episodio-[\d.]+$"""), "")
        return if (slug.isBlank()) null else "$BASE/anime/$slug"
    }

    /** "https://latanime.org/anime/black-clover-latino" -> "black-clover-latino" */
    private fun slugDe(url: String): String = url.substringAfter("/anime/", url).trim('/').substringBefore('/').substringBefore('?')

    // La portada se pide una sola vez por minuto aunque la usen recientes y destacados
    @Volatile private var portadaGuardada: Pair<Long, Document>? = null

    private fun inicio(): Document {
        portadaGuardada?.let { (cuando, doc) -> if (System.currentTimeMillis() - cuando < 60_000) return doc }
        return pedir(BASE).also { portadaGuardada = System.currentTimeMillis() to it }
    }

    /**
     * Pide una página. Si la web frena (429) o falla la red, reintenta;
     * si responde 403/503 (protección anti‑bots), la abre en el navegador interno de la app.
     */
    private fun pedir(url: String): Document {
        var intento = 0
        while (true) {
            try {
                return RedFuente.conectar(url).get()
            } catch (e: HttpStatusException) {
                if (e.statusCode == 403 || e.statusCode == 503) {
                    val html = Herramientas.navegador?.html(url, esperaMs = 1500) ?: throw e
                    return Jsoup.parse(html, url)
                }
                intento++
                if (e.statusCode != 429 || intento > 2) throw e
                Thread.sleep(3000L * intento)
            } catch (e: IOException) {
                intento++
                if (intento > 1) throw e
                Thread.sleep(1500L)
            }
        }
    }
}
