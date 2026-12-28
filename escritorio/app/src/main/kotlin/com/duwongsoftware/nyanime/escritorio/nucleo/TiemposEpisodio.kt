package com.duwongsoftware.nyanime.escritorio.nucleo

import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLEncoder
import java.text.Normalizer
import java.util.UUID

/**
 * Dónde empiezan y terminan el opening y el ending de cada episodio.
 *
 * Los tiempos salen de AniSkip (base colaborativa por episodio) y, si no los tiene, de lo que marcó el usuario.
 * Es lo mismo que hace AsistenteReproductor.kt en Android. Todo queda guardado en saltos.json.
 * [buscar] y [enviar] usan la red: llamarlas en segundo plano.
 */
object TiemposEpisodio {
    private const val TAG = "TiemposEpisodio"
    private const val ARCHIVO = "saltos.json"
    private const val UN_DIA = 24L * 60 * 60 * 1000

    class Resultado(val opening: Tramo?, val ending: Tramo?, val malId: Int?)
    private class Candidato(val id: Int, val titulos: List<String>, val esTV: Boolean)

    private val datos: JSONObject by lazy { Datos.leerObjeto(ARCHIVO) }

    @Synchronized private fun leer(clave: String): JSONObject? = datos.optJSONObject(clave)
    @Synchronized private fun guardar(clave: String, valor: JSONObject?) {
        if (valor == null) datos.remove(clave) else datos.put(clave, valor)
        Datos.guardarTexto(ARCHIVO, datos.toString())
    }

    fun claveDe(nombreAnime: String) = normalizar(nombreAnime).replace(' ', '-')

    fun buscar(nombreAnime: String, urlAnime: String, episodio: Int, duracion: Double): Resultado {
        var mal: Int? = null
        val deAniSkip = try {
            mal = idMal(nombreAnime, urlAnime)
            mal?.let { pedirSaltos(it, episodio, duracion) }
        } catch (e: Exception) {
            Log.w(TAG, "No se pudieron obtener los tiempos: ${e.message ?: e}")
            null
        }
        val clave = claveDe(nombreAnime)
        val opening = ReglasSalto.openingValido(deAniSkip?.first, duracion)
            ?: ReglasSalto.openingValido(leer("local_${clave}_$episodio")?.let { Tramo(it.getDouble("i"), it.getDouble("f")) }, duracion)
        val ending = ReglasSalto.endingValido(deAniSkip?.second, duracion)
        Log.i(TAG, "$nombreAnime ep $episodio (MAL ${mal ?: "?"}): opening=$opening ending=$ending")
        return Resultado(opening, ending, mal)
    }

    // ------------------------------------------------------------ lo que marca el usuario

    /** Cuánto dura el opening de este anime, si ya se marcó en algún episodio. */
    fun duracionTipica(nombreAnime: String): Double? = leer("dur_${claveDe(nombreAnime)}")?.optDouble("d")?.takeIf { it > 0 }

    fun guardarOpening(nombreAnime: String, episodio: Int, t: Tramo) {
        val clave = claveDe(nombreAnime)
        guardar("local_${clave}_$episodio", JSONObject().put("i", t.inicio).put("f", t.fin))
        guardar("dur_$clave", JSONObject().put("d", t.duracion))
    }

    /** Comparte con AniSkip el opening marcado, para que le sirva a cualquiera que vea ese episodio. */
    fun enviar(mal: Int, episodio: Int, t: Tramo, duracion: Double) {
        fun redondear(v: Double) = Math.round(v * 1000) / 1000.0
        val usuario = leer("usuario")?.optString("id")?.ifBlank { null }
            ?: UUID.randomUUID().toString().also { guardar("usuario", JSONObject().put("id", it)) }
        val cuerpo = JSONObject().put("skipType", "op").put("providerName", "NyAnime")
            .put("startTime", redondear(t.inicio)).put("endTime", redondear(t.fin))
            .put("episodeLength", redondear(duracion)).put("submitterId", usuario)
        try {
            pedir("https://api.aniskip.com/v2/skip-times/$mal/$episodio", cuerpo.toString())
            guardar("aniskip_${mal}_$episodio", null) // la próxima vez se consulta de nuevo
            Log.i(TAG, "Opening enviado a AniSkip")
        } catch (e: Exception) {
            Log.w(TAG, "No se pudo enviar a AniSkip (queda guardado en la PC): ${e.message ?: e}")
        }
    }

    // ------------------------------------------------------------ AniSkip

    private fun pedirSaltos(mal: Int, ep: Int, duracion: Double): Pair<Tramo?, Tramo?>? {
        val clave = "aniskip_${mal}_$ep"
        leer(clave)?.let { g ->
            g.optJSONArray("r")?.let { return leerTramos(it) }
            if (System.currentTimeMillis() - g.optLong("t") < UN_DIA) return null
        }
        // Primero con la duración real (elige la versión que coincide); si no, cualquier versión
        for (largo in listOf(duracion.toInt(), 0)) {
            val r = JSONObject(pedir("https://api.aniskip.com/v2/skip-times/$mal/$ep?types%5B%5D=op&types%5B%5D=ed&episodeLength=$largo", acepta404 = true))
            val lista = r.optJSONArray("results")
            if (r.optBoolean("found") && lista != null && lista.length() > 0) {
                guardar(clave, JSONObject().put("r", lista))
                return leerTramos(lista)
            }
        }
        guardar(clave, JSONObject().put("t", System.currentTimeMillis()))
        return null
    }

    private fun leerTramos(r: JSONArray): Pair<Tramo?, Tramo?> {
        fun primero(tipo: String): Tramo? = (0 until r.length()).asSequence().mapNotNull { r.optJSONObject(it) }
            .filter { it.optString("skipType") == tipo }
            .mapNotNull { it.optJSONObject("interval") }
            .map { Tramo(it.optDouble("startTime"), it.optDouble("endTime")) }
            .firstOrNull { it.fin > it.inicio }
        return primero("op") to primero("ed")
    }

    // ------------------------------------------------------------ id de MyAnimeList (lo pide AniSkip)

    /** Se busca una vez por anime. Si una web está caída, se prueba con la siguiente. */
    private fun idMal(nombreAnime: String, urlAnime: String): Int? {
        val clave = "mal_${claveDe(nombreAnime)}"
        leer(clave)?.let { g ->
            val id = g.optInt("id")
            if (id > 0) return id
            if (System.currentTimeMillis() - g.optLong("t") < UN_DIA) return null
        }
        // El final del link suele ser el nombre en japonés (romaji), que es como mejor se encuentra
        val delLink = runCatching { URI(urlAnime).path.trimEnd('/').substringAfterLast('/').replace('-', ' ') }.getOrDefault("")
        val consultas = listOf(nombreAnime, delLink).map { it.trim() }.filter { it.length > 1 }.distinctBy { normalizar(it) }
        val webs: List<Pair<String, (String) -> List<Candidato>>> =
            listOf("MyAnimeList" to ::buscarEnMal, "AniList" to ::buscarEnAniList, "Jikan" to ::buscarEnJikan)
        var mejor: Pair<Int, Int>? = null // id, puntaje
        var respondio = false
        webs@ for ((web, buscarEn) in webs) {
            for (q in consultas) {
                val candidatos = try { buscarEn(q).also { respondio = true } } catch (e: Exception) {
                    Log.w(TAG, "$web no respondió (${e.message ?: e}), se prueba otra")
                    continue@webs
                }
                for (c in candidatos) {
                    val p = puntaje(c.titulos, c.esTV, consultas)
                    if (p > (mejor?.second ?: 0)) mejor = c.id to p
                }
                if ((mejor?.second ?: 0) >= 100) break@webs
            }
        }
        val id = mejor?.takeIf { it.second >= 70 }?.first
        // Si no respondió ninguna (sin internet) no se guarda nada: se reintenta en el próximo episodio
        if (id != null || respondio) guardar(clave, JSONObject().put("id", id ?: 0).put("t", System.currentTimeMillis()))
        return id
    }

    private fun buscarEnMal(q: String): List<Candidato> {
        val json = JSONObject(pedir("https://myanimelist.net/search/prefix.json?type=anime&keyword=" + URLEncoder.encode(q, Charsets.UTF_8)))
        val items = json.optJSONArray("categories")?.optJSONObject(0)?.optJSONArray("items") ?: return emptyList()
        return (0 until items.length()).mapNotNull { items.optJSONObject(it) }
            .map { Candidato(it.optInt("id"), listOf(it.optString("name")), it.optJSONObject("payload")?.optString("media_type") == "TV") }
            .filter { it.id > 0 }
    }

    private fun buscarEnAniList(q: String): List<Candidato> {
        val consulta = "query (\$q: String) { Page(perPage: 10) { media(search: \$q, type: ANIME) " +
            "{ idMal format title { romaji english native } synonyms } } }"
        val cuerpo = JSONObject().put("query", consulta).put("variables", JSONObject().put("q", q))
        val lista = JSONObject(pedir("https://graphql.anilist.co", cuerpo.toString()))
            .optJSONObject("data")?.optJSONObject("Page")?.optJSONArray("media") ?: return emptyList()
        return (0 until lista.length()).mapNotNull { lista.optJSONObject(it) }.map { m ->
            val t = m.optJSONObject("title")
            Candidato(m.optInt("idMal", 0), listOf("romaji", "english", "native").map { t?.optString(it).orEmpty() } + textos(m.optJSONArray("synonyms")),
                m.optString("format") == "TV")
        }.filter { it.id > 0 }
    }

    private fun buscarEnJikan(q: String): List<Candidato> {
        val lista = JSONObject(pedir("https://api.jikan.moe/v4/anime?limit=10&q=" + URLEncoder.encode(q, Charsets.UTF_8)))
            .optJSONArray("data") ?: return emptyList()
        return (0 until lista.length()).mapNotNull { lista.optJSONObject(it) }.map { a ->
            Candidato(a.optInt("mal_id"), listOf(a.optString("title"), a.optString("title_english")) + textos(a.optJSONArray("title_synonyms")),
                a.optString("type") == "TV")
        }.filter { it.id > 0 }
    }

    private fun textos(a: JSONArray?): List<String> = if (a == null) emptyList() else (0 until a.length()).map { a.optString(it) }

    /**
     * 100 = título idéntico. Si uno contiene al otro vale menos cuanto más distinto sea el largo, para no confundir
     * temporadas ("Anime" con "Anime 2nd Season": tienen otros tiempos).
     */
    internal fun puntaje(titulos: List<String>, esTV: Boolean, consultas: List<String>): Int {
        val buscados = consultas.map { normalizar(it) }.filter { it.isNotEmpty() }
        var mejor = 0
        for (t in titulos.map { normalizar(it) }.filter { it.isNotEmpty() && it != "null" }) for (b in buscados) {
            val diferencia = minOf(20, kotlin.math.abs(t.length - b.length))
            val p = when {
                t == b -> 100
                t.startsWith(b) || b.startsWith(t) -> 90 - diferencia
                t.contains(b) || b.contains(t) -> 80 - diferencia
                else -> 0
            }
            if (p > mejor) mejor = p
        }
        return if (mejor > 0 && esTV) mejor + 2 else mejor
    }

    internal fun normalizar(s: String): String = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD)
        .replace(Regex("\\p{M}"), "").replace(Regex("[^a-z0-9]+"), " ").trim()

    /** GET, o POST de JSON si hay [cuerpo]. */
    private fun pedir(url: String, cuerpo: String? = null, acepta404: Boolean = false): String {
        val c = URI(url).toURL().openConnection() as HttpURLConnection
        c.connectTimeout = 6000
        c.readTimeout = 8000
        c.setRequestProperty("User-Agent", "NyAnime/1.0 (Windows)")
        c.setRequestProperty("Accept", "application/json")
        try {
            if (cuerpo != null) {
                c.requestMethod = "POST"
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json")
                c.outputStream.use { it.write(cuerpo.toByteArray(Charsets.UTF_8)) }
            }
            val codigo = c.responseCode
            // AniSkip contesta 404 cuando no tiene datos
            if (codigo == 404 && acepta404) return "{}"
            if (codigo !in 200..299) throw IOException("HTTP $codigo")
            return c.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
        } finally {
            c.disconnect()
        }
    }
}
