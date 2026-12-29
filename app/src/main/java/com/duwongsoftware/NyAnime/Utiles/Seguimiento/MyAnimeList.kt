package com.duwongsoftware.NyAnime.Utiles.Seguimiento

import com.duwongsoftware.nyanime.idioma.tr
import android.content.Context
import android.net.Uri
import android.util.Base64
import org.json.JSONObject
import java.security.SecureRandom

/** MyAnimeList por su API v2. Login OAuth con PKCE (sin secreto, como app de Android). */
object MyAnimeList : Rastreador {
    override val id = "mal"
    override val nombre = "MyAnimeList"
    override fun configurado(context: Context) = ClavesSeguimiento.mal(context).isNotBlank()
    override val paginaClientId: String? = "https://myanimelist.net/apiconfig"
    override val redireccion = "nyanime://mal"

    private const val API = "https://api.myanimelist.net/v2"
    private const val REDIRECCION = "nyanime://mal"
    private fun prefs(c: Context) = c.getSharedPreferences("seguimiento_mal", Context.MODE_PRIVATE)

    override fun conectado(context: Context) = prefs(context).getString("token", null) != null
    override fun usuario(context: Context) = prefs(context).getString("usuario", null)

    override fun urlLogin(context: Context): String {
        // PKCE "plain": el verificador va en el pedido y se repite al canjear el código
        val bytes = ByteArray(48).also { SecureRandom().nextBytes(it) }
        val verificador = Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING).take(96)
        prefs(context).edit().putString("verificador", verificador).apply()
        return "https://myanimelist.net/v1/oauth2/authorize?response_type=code" +
            "&client_id=${ClavesSeguimiento.mal(context)}&code_challenge=$verificador" +
            "&code_challenge_method=plain&redirect_uri=${Uri.encode(REDIRECCION)}&state=nyanime"
    }

    override fun completarLogin(context: Context, uri: Uri) {
        val codigo = uri.getQueryParameter("code") ?: throw IllegalStateException(uri.getQueryParameter("error") ?: tr("MyAnimeList no devolvió el acceso"))
        val verificador = prefs(context).getString("verificador", null) ?: throw IllegalStateException(tr("Volvé a intentar conectar"))
        guardarTokens(context, Http.pedir("https://myanimelist.net/v1/oauth2/token", "POST", Http.formulario(
            "client_id" to ClavesSeguimiento.mal(context),
            "grant_type" to "authorization_code",
            "code" to codigo,
            "code_verifier" to verificador,
            "redirect_uri" to REDIRECCION,
        ), "application/x-www-form-urlencoded"))
        val nombre = runCatching { JSONObject(api(context, "$API/users/@me")).optString("name") }.getOrNull()
        prefs(context).edit().putString("usuario", nombre).remove("verificador").apply()
    }

    private fun guardarTokens(context: Context, respuesta: String) {
        val j = JSONObject(respuesta)
        prefs(context).edit()
            .putString("token", j.getString("access_token"))
            .putString("renovar", j.optString("refresh_token"))
            .apply()
    }

    /** El token dura un mes: si expiró, se renueva solo una vez y se repite el pedido. */
    private fun renovar(context: Context): Boolean {
        val r = prefs(context).getString("renovar", null)?.takeIf { it.isNotBlank() } ?: return false
        return try {
            guardarTokens(context, Http.pedir("https://myanimelist.net/v1/oauth2/token", "POST", Http.formulario(
                "client_id" to ClavesSeguimiento.mal(context), "grant_type" to "refresh_token", "refresh_token" to r,
            ), "application/x-www-form-urlencoded"))
            true
        } catch (e: Exception) { false }
    }

    private fun api(context: Context, url: String, metodo: String = "GET", cuerpo: String? = null): String {
        fun intento(): String {
            val token = prefs(context).getString("token", null)
            val enc = if (token != null) mapOf("Authorization" to "Bearer $token") else mapOf("X-MAL-CLIENT-ID" to ClavesSeguimiento.mal(context))
            return Http.pedir(url, metodo, cuerpo, "application/x-www-form-urlencoded", enc)
        }
        return try { intento() } catch (e: Http.Error) {
            if (e.codigo != 401) throw e
            if (renovar(context)) intento() else { desconectar(context); throw e }
        }
    }

    override fun desconectar(context: Context) { prefs(context).edit().clear().apply() }

    override fun buscar(context: Context, texto: String): List<AnimeRemoto> {
        val q = Uri.encode(texto.take(60))
        val j = JSONObject(api(context, "$API/anime?q=$q&limit=15&fields=num_episodes,alternative_titles,start_season,media_type&nsfw=true"))
        val datos = j.optJSONArray("data") ?: return emptyList()
        return (0 until datos.length()).mapNotNull { datos.optJSONObject(it)?.optJSONObject("node") }.map { n ->
            val alt = n.optJSONObject("alternative_titles")
            val titulos = listOfNotNull(n.optString("title"), alt?.optString("en"), alt?.optString("ja")).filter { it.isNotBlank() } +
                (alt?.optJSONArray("synonyms")?.let { s -> (0 until s.length()).map { s.optString(it) } } ?: emptyList())
            AnimeRemoto(
                id = n.optLong("id"),
                titulo = n.optString("title"),
                titulos = titulos,
                episodios = n.optInt("num_episodes").takeIf { it > 0 },
                anio = n.optJSONObject("start_season")?.optInt("year")?.takeIf { it > 0 },
                formato = n.optString("media_type").takeIf { it.isNotBlank() }?.uppercase(),
            )
        }
    }

    override fun estado(context: Context, animeId: Long): EstadoEnLista? {
        val j = JSONObject(api(context, "$API/anime/$animeId?fields=my_list_status"))
        val s = j.optJSONObject("my_list_status") ?: return null
        return EstadoEnLista(s.optInt("num_episodes_watched"), s.optString("status"))
    }

    override fun actualizar(context: Context, animeId: Long, episodios: Int, total: Int?) {
        val estado = if (total != null && episodios >= total) "completed" else "watching"
        api(context, "$API/anime/$animeId/my_list_status", "PUT",
            Http.formulario("status" to estado, "num_watched_episodes" to episodios.toString()))
    }
}
