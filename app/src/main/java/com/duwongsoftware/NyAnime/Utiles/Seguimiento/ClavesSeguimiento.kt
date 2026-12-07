package com.duwongsoftware.NyAnime.Utiles.Seguimiento

import android.content.Context

/**
 * Client ID de AniList y MyAnimeList. Cada usuario carga el suyo (al primer inicio o en
 * Ajustes → Seguimiento) y queda guardado en el celular: el APK publicado no lleva el de nadie.
 *
 *  AniList:      https://anilist.co/settings/developer  → "Create New Client"
 *                Name: NyAnime · Redirect URL: nyanime://anilist        → copiar el "ID" (número)
 *                (AniList permite que sea público: trae uno por defecto, que se puede cambiar)
 *  MyAnimeList:  https://myanimelist.net/apiconfig      → "Create ID"
 *                App Type: android · App Redirect URL: nyanime://mal   → copiar el "Client ID"
 */
object ClavesSeguimiento {
    /** Client ID de AniList de NyAnime (AniList no pide ocultarlo). */
    const val ANILIST_POR_DEFECTO = "59202"

    private const val PREFS = "seguimiento_claves"
    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun anilist(context: Context): String = prefs(context).getString("anilist", null)?.takeIf { it.isNotBlank() } ?: ANILIST_POR_DEFECTO
    fun mal(context: Context): String = prefs(context).getString("mal", null).orEmpty()

    /** Lo que cargó el usuario (vacío = el de por defecto / ninguno). */
    fun propio(context: Context, rastreadorId: String): String = prefs(context).getString(rastreadorId, null).orEmpty()

    fun guardar(context: Context, rastreadorId: String, clientId: String) {
        prefs(context).edit().putString(rastreadorId, clientId.trim()).apply()
    }

    /** Si ya se mostró la pantalla del primer inicio (se haya guardado u omitido). */
    fun bienvenidaVista(context: Context) = prefs(context).getBoolean("bienvenida_vista", false)
    fun marcarBienvenidaVista(context: Context) { prefs(context).edit().putBoolean("bienvenida_vista", true).apply() }
}
