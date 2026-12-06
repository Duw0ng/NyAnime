package com.duwongsoftware.NyAnime.Utiles.Seguimiento

/**
 * Identificadores públicos de NyAnime en AniList y MyAnimeList (no son secretos: Mihon y otras
 * apps abiertas también los publican). Cada uno se crea gratis, una sola vez:
 *
 *  AniList:      https://anilist.co/settings/developer  → "Create New Client"
 *                Name: NyAnime · Redirect URL: nyanime://anilist        → copiar el "Client ID" (número)
 *  MyAnimeList:  https://myanimelist.net/apiconfig      → "Create ID"
 *                App Type: android · App Redirect URL: nyanime://mal   → copiar el "Client ID"
 *                MAL pide no publicarlo: va en local.properties (que no se sube) como
 *                MAL_CLIENT_ID=el_client_id   y llega acá por BuildConfig al compilar.
 *
 * Si quedan vacíos, la app muestra "Falta configurar" y no deja conectar esa cuenta.
 */
object ClavesSeguimiento {
    const val ANILIST_CLIENT_ID = "59202"
    val MAL_CLIENT_ID: String = com.duwongsoftware.NyAnime.BuildConfig.MAL_CLIENT_ID
}
