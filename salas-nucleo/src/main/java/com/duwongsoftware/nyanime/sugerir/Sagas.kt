package com.duwongsoftware.nyanime.sugerir

import com.duwongsoftware.nyanime.idioma.tr
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Una temporada, película u OVA de una saga. */
class Obra(
    val id: Int, val titulo: String, val otroTitulo: String, val formato: String,
    /** aaaammdd (0 = no se sabe). */
    val fecha: Int,
    val episodios: Int?, val estado: String, val imagen: String,
    /** Es parte de la historia principal. Si no, se puede saltear. */
    val principal: Boolean,
    /** Es el anime por el que se preguntó. */
    val actual: Boolean
) {
    val anio: Int get() = fecha / 10000
    val sinEstrenar: Boolean get() = estado == "NOT_YET_RELEASED"
    val enEmision: Boolean get() = estado == "RELEASING"
    val tipo: String get() = when (formato) { "TV" -> tr("Serie"); "TV_SHORT" -> tr("Cortos"); "MOVIE" -> tr("Película"); "SPECIAL" -> tr("Especial"); "OVA", "ONA" -> formato; else -> "" }

    /** "Película · 2019 · 1 episodio" */
    val detalle: String get() = listOfNotNull(tipo.ifBlank { null }, anio.takeIf { it > 0 }?.toString(),
        if (sinEstrenar) tr("todavía no salió") else if (enEmision) tr("en emisión") else episodios?.takeIf { it > 1 }?.let { tr("{0} episodios", it) }).joinToString(" · ")
}

/**
 * En qué orden ver una saga: sus temporadas, películas y OVAs por fecha de estreno, según las relaciones de AniList.
 * Lo usan Android y la PC. Se guarda unas semanas, para no volver a pedirlo.
 */
class Sagas(private val archivo: File, private val pedir: (String) -> String = ::aAniList) {
    private val datos: JSONObject by lazy { runCatching { JSONObject(archivo.readText()) }.getOrDefault(JSONObject()) }

    /** Lo que se guardó, sin usar la red. null si hay que pedirlo. */
    @Synchronized fun guardada(titulo: String): List<Obra>? {
        val o = datos.optJSONObject(clave(titulo)) ?: return null
        val l = o.optJSONArray("obras") ?: return null
        val vale = if (l.length() == 0) 3 else 14 // lo que no se encontró se vuelve a probar antes
        if (System.currentTimeMillis() - o.optLong("fecha") !in 0..vale * UN_DIA) return null
        return (0 until l.length()).mapNotNull { l.optJSONObject(it) }.map {
            Obra(it.optInt("id"), it.optString("t"), it.optString("o"), it.optString("f"), it.optInt("d"), it.optInt("e").takeIf { n -> n > 0 },
                it.optString("s"), it.optString("i"), it.optBoolean("p"), it.optBoolean("a"))
        }
    }

    /** La saga en orden. Vacía si no se encontró o si es una sola obra. Usa la red si no estaba guardada. */
    fun de(titulo: String): List<Obra> {
        guardada(titulo)?.let { return it }
        val l = buscar(titulo)
        guardar(titulo, l)
        return l
    }

    @Synchronized private fun guardar(titulo: String, l: List<Obra>) {
        datos.put(clave(titulo), JSONObject().put("fecha", System.currentTimeMillis()).put("obras", JSONArray().also { a ->
            l.forEach { a.put(JSONObject().put("id", it.id).put("t", it.titulo).put("o", it.otroTitulo).put("f", it.formato).put("d", it.fecha)
                .put("e", it.episodios ?: 0).put("s", it.estado).put("i", it.imagen).put("p", it.principal).put("a", it.actual)) }
        }))
        val claves = datos.keys().asSequence().map { it.toString() }.toList()
        if (claves.size > 200) claves.sortedBy { datos.optJSONObject(it)?.optLong("fecha") ?: 0 }.take(50).forEach { datos.remove(it) }
        runCatching {
            val tmp = File(archivo.path + ".tmp")
            tmp.writeText(datos.toString())
            if (!tmp.renameTo(archivo)) { archivo.delete(); tmp.renameTo(archivo) }
        }
    }

    private fun clave(titulo: String) = Titulos.clave(titulo).let { "${it.junto}|${it.temporada}|${it.parte}" }

    // ------------------------------------------------------------ AniList

    private class Nodo(val id: Int, val romaji: String, val ingles: String, val formato: String, val fecha: Int, val episodios: Int?, val estado: String,
        val imagen: String, val nombres: List<String>, val relaciones: List<Pair<String, Int>>)

    private fun buscar(titulo: String): List<Obra> {
        val buscada = Titulos.clave(titulo)
        var inicio: Nodo? = null
        for (t in listOf(titulo, PorTitulo.consulta(titulo)).filter { it.isNotBlank() }.distinct()) {
            inicio = leer(pedir(JSONObject().put("query", "query (\$t: String) { Page(perPage: 15) { media(search: \$t, type: ANIME) { $CAMPOS } } }")
                .put("variables", JSONObject().put("t", t)).toString())).let { l ->
                    l.firstOrNull { n -> n.nombres.any { Titulos.clave(it) == buscada } } ?: l.firstOrNull { n -> n.nombres.any { Titulos.mismo(Titulos.clave(it), buscada) } }
                }
            if (inicio != null) break
        }
        if (inicio == null) return emptyList()

        val nodos = LinkedHashMap<Int, Nodo>().also { it[inicio.id] = inicio }
        val aparte = HashSet<Int>() // se muestran, pero no se siguen sus relaciones
        var faltan = siguientes(inicio, aparte)
        var vueltas = 0
        while (vueltas++ < 8 && nodos.size < MAXIMO) {
            val ids = faltan.filter { it !in nodos }.distinct().take(minOf(50, MAXIMO - nodos.size))
            if (ids.isEmpty()) break
            val nuevos = leer(pedir(JSONObject().put("query", "query (\$l: [Int]) { Page(perPage: 50) { media(id_in: \$l, type: ANIME) { $CAMPOS } } }")
                .put("variables", JSONObject().put("l", JSONArray(ids))).toString()))
            if (nuevos.isEmpty()) break
            nuevos.forEach { nodos[it.id] = it }
            faltan = nuevos.filter { it.id !in aparte }.flatMap { siguientes(it, aparte) }
        }

        // La historia principal: lo que está unido por "sigue a" / "sigue en". Si hay varias cadenas, la más larga
        val grupo = HashMap<Int, Int>()
        for (n in nodos.values) {
            if (n.id in grupo) continue
            val cola = ArrayDeque(listOf(n.id))
            while (cola.isNotEmpty()) {
                val x = cola.removeFirst()
                if (grupo.put(x, n.id) != null) continue
                nodos.getValue(x).relaciones.forEach { (r, id) -> if (r in CADENA && id in nodos && id !in grupo) cola.addLast(id) }
                nodos.values.forEach { o -> if (o.id !in grupo && o.relaciones.any { (r, id) -> id == x && r in CADENA }) cola.addLast(o.id) }
            }
        }
        val tamanos = grupo.values.groupingBy { it }.eachCount()
        val mia = grupo.getValue(inicio.id)
        val mayor = tamanos.maxByOrNull { it.value }!!.let { if (it.value == tamanos[mia]) mia else it.key }

        val salida = nodos.values.filter { it.formato != "MUSIC" }.sortedWith(compareBy({ if (it.fecha > 0) it.fecha else Int.MAX_VALUE }, { it.id })).map {
            Obra(it.id, it.romaji.ifBlank { it.ingles }, it.ingles, it.formato, it.fecha, it.episodios, it.estado, it.imagen, grupo[it.id] == mayor, it.id == inicio.id)
        }
        return if (salida.size < 2) emptyList() else salida
    }

    private fun siguientes(n: Nodo, aparte: MutableSet<Int>): List<Int> = n.relaciones.mapNotNull { (r, id) ->
        when (r) {
            in CADENA, "PARENT" -> { aparte.remove(id); id }
            "SIDE_STORY", "SUMMARY", "SPIN_OFF" -> { aparte += id; id }
            else -> null
        }
    }

    private fun leer(texto: String): List<Nodo> {
        val a = JSONObject(texto).getJSONObject("data").getJSONObject("Page").getJSONArray("media")
        fun JSONObject.texto(k: String) = if (isNull(k)) "" else optString(k)
        return (0 until a.length()).mapNotNull { a.optJSONObject(it) }.filter { !it.optBoolean("isAdult") }.map { m ->
            val t = m.optJSONObject("title") ?: JSONObject()
            val d = m.optJSONObject("startDate") ?: JSONObject()
            val anio = d.optInt("year")
            val e = m.optJSONObject("relations")?.optJSONArray("edges") ?: JSONArray()
            val s = m.optJSONArray("synonyms") ?: JSONArray()
            val romaji = t.texto("romaji")
            val ingles = t.texto("english")
            Nodo(m.optInt("id"), romaji, ingles, m.texto("format"),
                // Sin el mes o el día, al final de ese año o de ese mes
                if (anio == 0) 0 else anio * 10000 + (d.optInt("month").takeIf { it > 0 } ?: 12) * 100 + (d.optInt("day").takeIf { it > 0 } ?: 31),
                m.optInt("episodes").takeIf { it > 0 }, m.texto("status"), m.optJSONObject("coverImage")?.texto("large").orEmpty(),
                (listOf(romaji, ingles) + (0 until s.length()).map { s.optString(it) }).filter { it.isNotBlank() },
                (0 until e.length()).mapNotNull { e.optJSONObject(it) }.mapNotNull { x ->
                    val n = x.optJSONObject("node") ?: return@mapNotNull null
                    if (n.optString("type") == "ANIME") x.texto("relationType") to n.optInt("id") else null
                })
        }
    }

    companion object {
        private const val UN_DIA = 24 * 3_600_000L
        private const val MAXIMO = 60
        private val CADENA = setOf("PREQUEL", "SEQUEL")
        private const val CAMPOS = "id isAdult format episodes status title { romaji english } synonyms startDate { year month day } coverImage { large } " +
            "relations { edges { relationType node { id type } } }"

        /** Una consulta a AniList (no hace falta cuenta). */
        fun aAniList(cuerpo: String): String {
            val c = URL("https://graphql.anilist.co").openConnection() as HttpURLConnection
            try {
                c.requestMethod = "POST"
                c.connectTimeout = 15_000
                c.readTimeout = 15_000
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json")
                c.setRequestProperty("Accept", "application/json")
                c.setRequestProperty("User-Agent", "NyAnime-App")
                c.outputStream.use { it.write(cuerpo.toByteArray(Charsets.UTF_8)) }
                if (c.responseCode !in 200..299) throw IOException(tr("AniList contestó {0}", c.responseCode))
                return c.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
            } finally {
                c.disconnect()
            }
        }

        /** Cuánto se vio de una obra, para mostrar. */
        fun avance(o: Obra, vistos: Int): String? = when {
            vistos <= 0 -> null
            o.episodios == null || o.enEmision -> if (vistos == 1) tr("1 visto") else tr("{0} vistos", vistos)
            vistos >= o.episodios -> tr("Vista")
            else -> tr("{0} de {1} vistos", vistos, o.episodios)
        }

        /** La primera de la historia principal que falta ver. [vistos]: cuántos episodios se vieron de cada una. */
        fun sigue(l: List<Obra>, vistos: (Obra) -> Int): Obra? =
            l.firstOrNull { o -> o.principal && !o.sinEstrenar && vistos(o).let { v -> v == 0 || (o.episodios != null && v < o.episodios) } }
    }
}
