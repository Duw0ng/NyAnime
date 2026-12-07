package com.duwongsoftware.NyAnime.Utiles.Seguimiento

import android.content.Context
import android.util.Log
import com.duwongsoftware.NyAnime.inicio.RoomInicio
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.text.Normalizer

/**
 * Seguimiento en AniList / MyAnimeList, como en Mihon: cada anime de la web se vincula con su
 * ficha allá, y al marcar episodios vistos en NyAnime se actualiza el progreso de tu lista
 * (nunca lo baja: si allá ibas más adelantado, se deja como está).
 *
 * Si el anime no está vinculado, se busca solo por el título y se vincula únicamente si el
 * nombre coincide exacto; si no, se puede elegir a mano desde la ficha (botón de seguimiento).
 */
object Seguimiento {
    private const val TAG = "Seguimiento"
    private const val PREFS = "seguimiento_vinculos"

    val rastreadores: List<Rastreador> = listOf(AniList, MyAnimeList)

    fun conectados(context: Context) = rastreadores.filter { it.configurado(context) && it.conectado(context) }

    data class Vinculo(val animeId: Long, val titulo: String, val total: Int?)

    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private fun clave(r: Rastreador, urlAnime: String) = r.id + "|" + urlAnime.trim().trimEnd('/')

    fun vinculo(context: Context, r: Rastreador, urlAnime: String): Vinculo? =
        prefs(context).getString(clave(r, urlAnime), null)?.let { texto ->
            runCatching {
                val j = JSONObject(texto)
                Vinculo(j.getLong("id"), j.optString("titulo"), j.optInt("total").takeIf { it > 0 })
            }.getOrNull()
        }

    fun vincular(context: Context, r: Rastreador, urlAnime: String, anime: AnimeRemoto): Vinculo {
        val v = Vinculo(anime.id, anime.titulo, anime.episodios)
        prefs(context).edit()
            .putString(clave(r, urlAnime), JSONObject().put("id", v.animeId).put("titulo", v.titulo).put("total", v.total ?: 0).toString())
            .remove("enviado|" + clave(r, urlAnime))
            .apply()
        return v
    }

    fun desvincular(context: Context, r: Rastreador, urlAnime: String) {
        prefs(context).edit().remove(clave(r, urlAnime)).remove("enviado|" + clave(r, urlAnime)).apply()
    }

    /** Lo llama EpisodiosVistos cada vez que se marcan episodios como vistos. */
    fun alVer(context: Context, urlAnime: String, tituloAnime: String, vistos: Set<Int>) {
        val app = context.applicationContext
        val maximo = vistos.maxOrNull() ?: return
        if (urlAnime.isBlank() || conectados(app).isEmpty()) return
        RoomInicio.appScope.launch {
            for (r in conectados(app)) {
                try {
                    sincronizar(app, r, urlAnime, tituloAnime, maximo)
                } catch (e: Exception) {
                    Log.w(TAG, "${r.nombre}: no se pudo actualizar $tituloAnime: ${e.message}")
                }
            }
        }
    }

    /** Sube el progreso [episodios] a [r]. Bloqueante. Devuelve el vínculo usado (o null si no hay). */
    @Synchronized
    fun sincronizar(context: Context, r: Rastreador, urlAnime: String, tituloAnime: String, episodios: Int, forzar: Boolean = false): Vinculo? {
        val v = vinculo(context, r, urlAnime) ?: autoVincular(context, r, urlAnime, tituloAnime) ?: return null
        val claveEnviado = "enviado|" + clave(r, urlAnime)
        if (!forzar && episodios <= prefs(context).getInt(claveEnviado, 0)) return v
        val actual = r.estado(context, v.animeId)?.progreso ?: 0
        if (episodios > actual) {
            r.actualizar(context, v.animeId, episodios, v.total)
            Log.i(TAG, "${r.nombre}: ${v.titulo} → $episodios episodios")
        }
        prefs(context).edit().putInt(claveEnviado, episodios).apply()
        return v
    }

    /** Busca el anime por su título y lo vincula solo si algún nombre coincide exacto. */
    private fun autoVincular(context: Context, r: Rastreador, urlAnime: String, tituloAnime: String): Vinculo? {
        val buscado = normal(tituloAnime)
        if (buscado.isBlank()) return null
        val exacto = r.buscar(context, tituloAnime).firstOrNull { a -> a.titulos.any { normal(it) == buscado } } ?: return null
        Log.i(TAG, "${r.nombre}: \"$tituloAnime\" vinculado solo con ${exacto.titulo}")
        return vincular(context, r, urlAnime, exacto)
    }

    /** "Shingeki no Kyojin: Season 3!" -> "shingekinokyojinseason3" (sin acentos ni signos). */
    fun normal(texto: String): String =
        Normalizer.normalize(texto.lowercase(), Normalizer.Form.NFD)
            .replace(Regex("\\p{M}+"), "")
            .replace(Regex("[^\\p{L}\\p{N}]+"), "")
}
