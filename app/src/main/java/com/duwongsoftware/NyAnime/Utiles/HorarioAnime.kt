package com.duwongsoftware.NyAnime.Utiles

import com.duwongsoftware.nyanime.idioma.tr
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.Normalizer
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/**
 * Un estreno de la programación semanal.
 */
data class AnimeProgramacion(
    val Titulo: String,
    val Episodio: String,      // "Episodio 8" o "Próximo episodio" si no se sabe
    val Estreno: String,       // "Miércoles 26/11 · 13:30"
    val Imagen: String,
    val Link: String,          // Link probable de jkanime (adivinado a partir del título)
    val LinkInfo: String,      // Página del anime en AniList / MyAnimeList
    val timestamp: Long,       // Momento de emisión en milisegundos (hora del celular)
    val diaSemana: Int,        // 0 = domingo, 1 = lunes ... 6 = sábado
    val fecha: String,         // "26/11"
    val hora: String,          // "01:30 PM"
    val fuente: String,        // "AniList" o "Jikan"
    val OtroTitulo: String = "" // En inglés, para reconocerlo en cada web
)

/**
 * Obtiene la programación de animes de esta semana y las siguientes.
 * Fuente principal: AniList. Alternativa: Jikan (MyAnimeList).
 * Usa Calendar en vez de java.time para funcionar desde Android 7 (minSdk 24).
 */
object HorarioAnime {

    private const val TAG = "HorarioAnime"
    private const val SEMANA_MS = 7L * 24 * 60 * 60 * 1000
    private val locale = Locale("es", "AR")
    private val DIAS = arrayOf(tr("Domingo"), tr("Lunes"), tr("Martes"), tr("Miércoles"), tr("Jueves"), tr("Viernes"), tr("Sábado"))

    /**
     * Devuelve los estrenos desde hoy hasta [semanas] semanas adelante, ordenados por fecha.
     * Primero intenta AniList; si falla o viene vacío, usa Jikan.
     */
    suspend fun obtenerProgramacion(semanas: Int = 2): List<AnimeProgramacion> =
        withContext(Dispatchers.IO) {
            val desde = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            }.timeInMillis
            val hasta = desde + semanas * SEMANA_MS

            val principal = try {
                desdeAniList(desde, hasta)
            } catch (e: Exception) {
                Log.e(TAG, "AniList falló, uso Jikan", e)
                emptyList()
            }
            if (principal.isNotEmpty()) return@withContext principal

            try {
                desdeJikan(desde, hasta)
            } catch (e: Exception) {
                Log.e(TAG, "Jikan también falló", e)
                emptyList()
            }
        }

    // ----------------------------------------------------------------------
    // AniList (principal): horarios exactos con número de episodio, varias semanas
    // ----------------------------------------------------------------------

    private val QUERY_ANILIST = """
        query (${'$'}page: Int, ${'$'}desde: Int, ${'$'}hasta: Int) {
          Page(page: ${'$'}page, perPage: 50) {
            pageInfo { hasNextPage }
            airingSchedules(airingAt_greater: ${'$'}desde, airingAt_lesser: ${'$'}hasta, sort: TIME) {
              airingAt
              episode
              media {
                isAdult
                siteUrl
                title { romaji english }
                coverImage { large }
              }
            }
          }
        }
    """.trimIndent()

    private suspend fun desdeAniList(desde: Long, hasta: Long): List<AnimeProgramacion> {
        val resultado = mutableListOf<AnimeProgramacion>()
        var pagina = 1
        var hayMas = true

        while (hayMas && pagina <= 20) {          // tope de seguridad
            val variables = JSONObject()
                .put("page", pagina)
                .put("desde", desde / 1000)
                .put("hasta", hasta / 1000)
            val cuerpo = JSONObject().put("query", QUERY_ANILIST).put("variables", variables)

            val json = JSONObject(post("https://graphql.anilist.co", cuerpo.toString()))
            val page = json.getJSONObject("data").getJSONObject("Page")
            val items = page.getJSONArray("airingSchedules")

            for (i in 0 until items.length()) {
                val item = items.getJSONObject(i)
                val media = item.optJSONObject("media") ?: continue
                if (media.optBoolean("isAdult", false)) continue

                val titulos = media.getJSONObject("title")
                val titulo = titulos.optStringOrNull("romaji")
                    ?: titulos.optStringOrNull("english") ?: continue

                resultado += crearItem(
                    titulo = titulo,
                    episodio = tr("Episodio {0}", item.optInt("episode")),
                    momentoMs = item.getLong("airingAt") * 1000,
                    imagen = media.optJSONObject("coverImage")?.optStringOrNull("large") ?: "",
                    linkInfo = media.optString("siteUrl"),
                    fuente = "AniList"
                ).copy(OtroTitulo = titulos.optStringOrNull("english").orEmpty())
            }

            hayMas = page.getJSONObject("pageInfo").optBoolean("hasNextPage", false)
            pagina++
            if (hayMas) delay(700)   // AniList limita la cantidad de pedidos por minuto
        }
        return resultado
    }

    // ----------------------------------------------------------------------
    // Jikan / MyAnimeList (alternativa): da el día y la hora de emisión semanal.
    // No sabe el número de episodio ni fechas futuras exactas, así que
    // repetimos el horario semanal para cada semana pedida.
    // ----------------------------------------------------------------------

    private val DIAS_JIKAN = listOf(
        "monday" to Calendar.MONDAY, "tuesday" to Calendar.TUESDAY,
        "wednesday" to Calendar.WEDNESDAY, "thursday" to Calendar.THURSDAY,
        "friday" to Calendar.FRIDAY, "saturday" to Calendar.SATURDAY,
        "sunday" to Calendar.SUNDAY
    )

    private suspend fun desdeJikan(desde: Long, hasta: Long): List<AnimeProgramacion> {
        val resultado = mutableListOf<AnimeProgramacion>()
        val vistos = mutableSetOf<Int>()   // evitar duplicados entre páginas

        for ((filtro, diaCalendar) in DIAS_JIKAN) {
            var pagina = 1
            var hayMas = true
            while (hayMas && pagina <= 5) {
                val json = JSONObject(
                    get("https://api.jikan.moe/v4/schedules?filter=$filtro&sfw=true&page=$pagina")
                )
                val data: JSONArray = json.getJSONArray("data")

                for (i in 0 until data.length()) {
                    val anime = data.getJSONObject(i)
                    val id = anime.optInt("mal_id")
                    if (!vistos.add(id)) continue

                    val titulo = anime.optStringOrNull("title") ?: continue
                    val imagen = anime.optJSONObject("images")?.optJSONObject("jpg")
                        ?.optStringOrNull("large_image_url") ?: ""
                    val broadcast = anime.optJSONObject("broadcast")
                    val (hh, mm) = broadcast?.optStringOrNull("time")
                        ?.split(":")?.mapNotNull { it.toIntOrNull() }
                        ?.takeIf { it.size >= 2 }?.let { it[0] to it[1] }
                        ?: (12 to 0)
                    val zona = TimeZone.getTimeZone(
                        broadcast?.optStringOrNull("timezone") ?: "Asia/Tokyo"
                    )

                    // Primera emisión (hora de Japón) en la semana de "desde", luego cada 7 días
                    val cal = Calendar.getInstance(zona).apply {
                        timeInMillis = desde
                        set(Calendar.HOUR_OF_DAY, hh); set(Calendar.MINUTE, mm)
                        set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
                        while (get(Calendar.DAY_OF_WEEK) != diaCalendar) add(Calendar.DAY_OF_MONTH, -1)
                    }
                    var emision = cal.timeInMillis
                    while (emision < desde) emision += SEMANA_MS

                    while (emision < hasta) {
                        resultado += crearItem(
                            titulo = titulo,
                            episodio = tr("Próximo episodio"),
                            momentoMs = emision,
                            imagen = imagen,
                            linkInfo = anime.optString("url"),
                            fuente = "Jikan"
                        )
                        emision += SEMANA_MS
                    }
                }

                hayMas = json.optJSONObject("pagination")?.optBoolean("has_next_page", false) ?: false
                pagina++
                delay(1100)   // Jikan permite ~3 pedidos por segundo y 60 por minuto
            }
        }
        return resultado.sortedBy { it.timestamp }
    }

    // ----------------------------------------------------------------------
    // Utilidades
    // ----------------------------------------------------------------------

    private fun crearItem(
        titulo: String, episodio: String, momentoMs: Long,
        imagen: String, linkInfo: String, fuente: String
    ): AnimeProgramacion {
        val cal = Calendar.getInstance().apply { timeInMillis = momentoMs }   // hora del celular
        val diaSemana = cal.get(Calendar.DAY_OF_WEEK) - 1                    // 0 = domingo
        val fecha = SimpleDateFormat("dd/MM", locale).format(cal.time)
        val hora24 = SimpleDateFormat("HH:mm", locale).format(cal.time)
        val hora12 = SimpleDateFormat("hh:mm a", Locale.US).format(cal.time)
        return AnimeProgramacion(
            Titulo = titulo,
            Episodio = episodio,
            Estreno = "${DIAS[diaSemana]} $fecha · $hora24",
            Imagen = imagen,
            Link = linkJkanime(titulo),
            LinkInfo = linkInfo,
            timestamp = momentoMs,
            diaSemana = diaSemana,
            fecha = fecha,
            hora = hora12,
            fuente = fuente
        )
    }

    /**
     * Adivina el link de jkanime a partir del título romaji
     * ("Sousou no Frieren" -> https://jkanime.net/sousou-no-frieren/).
     * No siempre coincide: jkanime a veces usa otro nombre.
     */
    fun linkJkanime(titulo: String): String {
        val slug = Normalizer.normalize(titulo, Normalizer.Form.NFD)
            .replace(Regex("\\p{M}"), "")
            .lowercase(Locale.ROOT)
            .replace(Regex("[^a-z0-9]+"), "-")
            .trim('-')
        return "https://jkanime.net/$slug/"
    }

    private fun get(url: String): String = pedir(url, "GET", null)
    private fun post(url: String, body: String): String = pedir(url, "POST", body)

    private fun pedir(url: String, metodo: String, body: String?): String {
        val con = URL(url).openConnection() as HttpURLConnection
        try {
            con.requestMethod = metodo
            con.connectTimeout = 15_000
            con.readTimeout = 15_000
            con.setRequestProperty("Accept", "application/json")
            con.setRequestProperty("User-Agent", "NyAnime-App")
            if (body != null) {
                con.doOutput = true
                con.setRequestProperty("Content-Type", "application/json")
                con.outputStream.use { it.write(body.toByteArray()) }
            }
            val codigo = con.responseCode
            val stream = if (codigo in 200..299) con.inputStream else con.errorStream
            val texto = stream?.bufferedReader()?.use { it.readText() } ?: ""
            if (codigo !in 200..299) throw RuntimeException("HTTP $codigo en $url: ${texto.take(200)}")
            return texto
        } finally {
            con.disconnect()
        }
    }

    private fun JSONObject.optStringOrNull(key: String): String? =
        if (isNull(key)) null else optString(key).takeIf { it.isNotBlank() }
}
