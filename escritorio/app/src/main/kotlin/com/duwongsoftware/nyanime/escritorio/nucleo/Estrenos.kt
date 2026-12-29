package com.duwongsoftware.nyanime.escritorio.nucleo

import com.duwongsoftware.nyanime.idioma.tr
import android.util.Log
import com.duwongsoftware.nyanime.api.Fuente
import com.duwongsoftware.nyanime.api.ResultadoBusqueda
import com.duwongsoftware.nyanime.sincro.Listas
import com.duwongsoftware.nyanime.sugerir.PorTitulo
import com.duwongsoftware.nyanime.sugerir.Titulos
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.time.LocalDate
import java.time.ZoneId

/** Un episodio que sale (o salió) en Japón. [momento] en milisegundos. */
data class Estreno(val titulo: String, val otroTitulo: String, val episodio: Int, val momento: Long, val imagen: String)

/** El calendario de estrenos, de AniList: lo mismo que la pestaña Estrenos de Android. */
object Estrenos {
    private const val VALE_MS = 3 * 3_600_000L
    const val DIAS = 7
    private var guardado: Triple<LocalDate, Long, List<Estreno>>? = null

    private const val CONSULTA = "query (\$p: Int, \$d: Int, \$h: Int) { Page(page: \$p, perPage: 50) { pageInfo { hasNextPage } " +
        "airingSchedules(airingAt_greater: \$d, airingAt_lesser: \$h, sort: TIME) { airingAt episode media { isAdult title { romaji english } coverImage { large } } } } }"

    /** De hoy a una semana. Usa la red. */
    @Synchronized fun semana(forzar: Boolean = false): List<Estreno> {
        val hoy = LocalDate.now()
        guardado?.let { (dia, cuando, l) -> if (!forzar && dia == hoy && System.currentTimeMillis() - cuando < VALE_MS) return l }
        val zona = ZoneId.systemDefault()
        val desde = hoy.atStartOfDay(zona).toEpochSecond()
        val hasta = hoy.plusDays(DIAS.toLong()).atStartOfDay(zona).toEpochSecond()
        val salida = ArrayList<Estreno>()
        var pagina = 1
        do {
            if (pagina > 1) Thread.sleep(700) // AniList limita los pedidos por minuto
            val (l, hayMas) = leer(pedir(JSONObject().put("query", CONSULTA)
                .put("variables", JSONObject().put("p", pagina).put("d", desde - 1).put("h", hasta)).toString()))
            salida += l
            pagina++
        } while (hayMas && pagina <= 12)
        guardado = Triple(hoy, System.currentTimeMillis(), salida)
        return salida
    }

    internal fun leer(texto: String): Pair<List<Estreno>, Boolean> {
        val p = JSONObject(texto).getJSONObject("data").getJSONObject("Page")
        val a = p.getJSONArray("airingSchedules")
        fun JSONObject.texto(k: String) = if (isNull(k)) "" else optString(k)
        val l = (0 until a.length()).mapNotNull { a.optJSONObject(it) }.mapNotNull { e ->
            val m = e.optJSONObject("media") ?: return@mapNotNull null
            if (m.optBoolean("isAdult")) return@mapNotNull null
            val t = m.optJSONObject("title") ?: return@mapNotNull null
            val romaji = t.texto("romaji")
            val ingles = t.texto("english")
            if (romaji.isBlank() && ingles.isBlank()) return@mapNotNull null
            Estreno(romaji.ifBlank { ingles }, ingles, e.optInt("episode"), e.getLong("airingAt") * 1000, m.optJSONObject("coverImage")?.texto("large").orEmpty())
        }
        return l to (p.optJSONObject("pageInfo")?.optBoolean("hasNextPage") ?: false)
    }

    private fun pedir(cuerpo: String): String {
        val c = URI("https://graphql.anilist.co").toURL().openConnection() as HttpURLConnection
        try {
            c.requestMethod = "POST"
            c.connectTimeout = 15_000
            c.readTimeout = 15_000
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            c.setRequestProperty("Accept", "application/json")
            c.setRequestProperty("User-Agent", "NyAnime-App")
            c.outputStream.use { it.write(cuerpo.toByteArray()) }
            if (c.responseCode !in 200..299) throw IOException(tr("AniList contestó {0}", c.responseCode))
            return c.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
        } finally {
            c.disconnect()
        }
    }

    /** Lo que se sigue: con aviso, en favoritos o visto hace poco (y no abandonado). */
    class Seguido(val url: String, val titulo: String, val imagen: String)

    fun seguidos(l: List<Estreno>): Map<Estreno, Seguido> {
        val todos = Avisos.lista.value.map { Seguido(it.urlAnime, it.titulo, it.imagen) } +
            Biblioteca.historial().take(60).map { Seguido(it.urlAnime, it.titulo, it.imagen) } +
            Biblioteca.favoritos().map { Seguido(it.urlAnime, it.titulo, it.imagen) }
        val indice = PorTitulo(todos.filter { Listas.ABANDONADOS !in MisListas.listas.de(it.url) }.map { it.titulo to it })
        return l.mapNotNull { e -> indice.buscar(e.titulo, e.otroTitulo)?.let { e to it } }.toMap()
    }

    /** El anime en la web elegida, o null si no está. Usa la red. */
    fun buscar(f: Fuente, e: Estreno) = buscar(f, e.titulo, e.otroTitulo)

    /** [titulos]: los nombres del mismo anime. */
    fun buscar(f: Fuente, vararg titulos: String): ResultadoBusqueda? {
        val claves = titulos.filter { it.isNotBlank() }.map(Titulos::clave)
        for (t in titulos.map { PorTitulo.consulta(it) }.filter { it.isNotBlank() }.distinct()) {
            val r = f.buscar(t).firstOrNull { x -> listOf(x.titulo, x.tituloCorto).filter { it.isNotBlank() }.map(Titulos::clave).any { c -> claves.any { Titulos.mismo(it, c) } } }
            if (r != null) return r
        }
        Log.i("Estrenos", "${titulos.first()} no está en ${f.nombre}")
        return null
    }
}
