package com.duwongsoftware.NyAnime.Utiles.Seguimiento

import android.content.Context
import com.duwongsoftware.NyAnime.R

/**
 * Los Client ID con los que NyAnime se presenta ante AniList y MyAnimeList. Identifican a la app, no a la persona:
 * por eso cada uno solo tiene que iniciar sesión. En la PC se usan los mismos (Seguimiento.kt).
 *
 *  AniList:      https://anilist.co/settings/developer  · Redirect URL: nyanime://anilist
 *  MyAnimeList:  https://myanimelist.net/apiconfig      · App Type: android · App Redirect URL: nyanime://mal
 *
 * El de MyAnimeList no se publica: sale de local.properties al compilar (ver app/build.gradle). También se puede usar uno propio, desde Ajustes → Seguimiento.
 */
object ClavesSeguimiento {
    const val ANILIST = "59202"

    /** El de NyAnime. Si está vacío, cada usuario tiene que cargar el suyo. */
    fun malDeNyAnime(context: Context): String = context.getString(R.string.mal_client_id)

    private const val PREFS = "seguimiento_claves"
    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun mal(context: Context): String = propio(context, MyAnimeList.id).ifBlank { malDeNyAnime(context) }

    /** Lo que cargó el usuario (vacío = el de NyAnime). */
    fun propio(context: Context, rastreadorId: String): String = prefs(context).getString(rastreadorId, null).orEmpty()

    fun guardar(context: Context, rastreadorId: String, clientId: String) {
        prefs(context).edit().putString(rastreadorId, clientId.trim()).apply()
    }

    /** Si ya se mostró la pantalla del primer inicio (se haya conectado o no). */
    fun bienvenidaVista(context: Context) = prefs(context).getBoolean("bienvenida_vista", false)
    fun marcarBienvenidaVista(context: Context) { prefs(context).edit().putBoolean("bienvenida_vista", true).apply() }
}
