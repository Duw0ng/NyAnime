package com.duwongsoftware.NyAnime.Utiles.Seguimiento

import com.duwongsoftware.nyanime.idioma.tr
import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject

/** AniList por su API GraphQL. Login "implícito": el token vuelve en nyanime://anilist#access_token=… */
object AniList : Rastreador {
    override val id = "anilist"
    override val nombre = "AniList"
    override fun configurado(context: Context) = ClavesSeguimiento.anilist(context).isNotBlank()
    override val paginaClientId = "https://anilist.co/settings/developer"
    override val redireccion = "nyanime://anilist"

    private const val API = "https://graphql.anilist.co"
    private fun prefs(c: Context) = c.getSharedPreferences("seguimiento_anilist", Context.MODE_PRIVATE)
    private fun token(c: Context) = prefs(c).getString("token", null)

    override fun conectado(context: Context) = token(context) != null
    override fun usuario(context: Context) = prefs(context).getString("usuario", null)

    override fun urlLogin(context: Context) =
        "https://anilist.co/api/v2/oauth/authorize?client_id=${ClavesSeguimiento.anilist(context)}&response_type=token"

    override fun completarLogin(context: Context, uri: Uri) {
        val fragmento = uri.fragment ?: uri.query ?: throw IllegalStateException(tr("AniList no devolvió el acceso"))
        val token = fragmento.split('&').map { it.substringBefore('=') to Uri.decode(it.substringAfter('=')) }
            .firstOrNull { it.first == "access_token" }?.second ?: throw IllegalStateException(tr("AniList no devolvió el acceso"))
        prefs(context).edit().putString("token", token).apply()
        val nombre = runCatching {
            consulta(context, "query { Viewer { name } }").optJSONObject("Viewer")?.optString("name")
        }.getOrNull()
        prefs(context).edit().putString("usuario", nombre).apply()
    }

    override fun desconectar(context: Context) { prefs(context).edit().clear().apply() }

    private fun consulta(context: Context, query: String, variables: JSONObject = JSONObject()): JSONObject {
        val enc = mutableMapOf<String, String>()
        token(context)?.let { enc["Authorization"] = "Bearer $it" }
        val respuesta = try {
            Http.pedir(API, "POST", JSONObject().put("query", query).put("variables", variables).toString(), encabezados = enc)
        } catch (e: Http.Error) {
            if (e.codigo == 401 || e.codigo == 400 && e.message.orEmpty().contains("Invalid token")) desconectar(context)
            throw e
        }
        val json = JSONObject(respuesta)
        json.optJSONArray("errors")?.optJSONObject(0)?.let { throw IllegalStateException(it.optString("message")) }
        return json.optJSONObject("data") ?: JSONObject()
    }

    override fun buscar(context: Context, texto: String): List<AnimeRemoto> {
        val q = """query (${'$'}q: String) { Page(perPage: 15) { media(search: ${'$'}q, type: ANIME) {
            id title { romaji english native } synonyms episodes seasonYear format } } }"""
        val lista = consulta(context, q, JSONObject().put("q", texto))
            .optJSONObject("Page")?.optJSONArray("media") ?: JSONArray()
        return (0 until lista.length()).mapNotNull { lista.optJSONObject(it) }.map { m ->
            val t = m.optJSONObject("title") ?: JSONObject()
            val titulos = listOf("romaji", "english", "native").mapNotNull { t.optString(it).takeIf { s -> s.isNotBlank() && s != "null" } } +
                (m.optJSONArray("synonyms")?.let { s -> (0 until s.length()).map { s.optString(it) } } ?: emptyList())
            AnimeRemoto(
                id = m.optLong("id"),
                titulo = titulos.firstOrNull() ?: "?",
                titulos = titulos,
                episodios = m.optInt("episodes").takeIf { it > 0 },
                anio = m.optInt("seasonYear").takeIf { it > 0 },
                formato = m.optString("format").takeIf { it.isNotBlank() && it != "null" },
            )
        }
    }

    override fun estado(context: Context, animeId: Long): EstadoEnLista? {
        val q = """query (${'$'}id: Int) { Media(id: ${'$'}id) { mediaListEntry { progress status } } }"""
        val e = consulta(context, q, JSONObject().put("id", animeId))
            .optJSONObject("Media")?.optJSONObject("mediaListEntry") ?: return null
        return EstadoEnLista(e.optInt("progress"), e.optString("status"))
    }

    override fun actualizar(context: Context, animeId: Long, episodios: Int, total: Int?) {
        val estado = if (total != null && episodios >= total) "COMPLETED" else "CURRENT"
        val q = """mutation (${'$'}id: Int, ${'$'}p: Int, ${'$'}s: MediaListStatus) {
            SaveMediaListEntry(mediaId: ${'$'}id, progress: ${'$'}p, status: ${'$'}s) { id } }"""
        consulta(context, q, JSONObject().put("id", animeId).put("p", episodios).put("s", estado))
    }
}
