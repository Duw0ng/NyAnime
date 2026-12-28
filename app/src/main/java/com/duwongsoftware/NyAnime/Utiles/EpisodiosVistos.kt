package com.duwongsoftware.NyAnime.Utiles

import android.content.Context

/**
 * Qué episodios de cada anime ya se vieron, uno por uno (como Mihon con los capítulos leídos).
 *
 * Antes la app solo guardaba "el último visto" y pintaba como vistos todos los anteriores.
 * Ese dato viejo se sigue actualizando (lo usa "Último episodio visto" de la ficha) y,
 * la primera vez que se abre un anime con la versión nueva, se toma de ahí:
 * si el último visto era el 7, se marcan del 1 al 7.
 */
object EpisodiosVistos {
    private const val PREFS = "episodios_vistos"

    private fun clave(urlAnime: String) = urlAnime.trim().trimEnd('/')

    /** Nombre del archivo de preferencias viejo (uno por anime, con el título "limpio"). */
    fun prefsViejas(context: Context, tituloAnime: String) =
        context.applicationContext.getSharedPreferences(
            tituloAnime.replace(".", "").replace("//", " ").replace("/", " "), Context.MODE_PRIVATE
        )

    /** Números de los episodios vistos de este anime. */
    fun vistos(context: Context, urlAnime: String, tituloAnime: String): Set<Int> {
        val sp = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val k = clave(urlAnime)
        sp.getStringSet(k, null)?.let { guardados -> return guardados.mapNotNull { it.toIntOrNull() }.toSet() }
        // Primera vez: se pasa el dato viejo ("último visto" = índice, empieza en 0)
        val ultimoIndice = prefsViejas(context, tituloAnime).getInt(urlAnime, -1)
        val iniciales = if (ultimoIndice >= 0) (1..ultimoIndice + 1).toSet() else emptySet()
        sp.edit().putStringSet(k, iniciales.map { it.toString() }.toSet()).apply()
        return iniciales
    }

    /** Marca o desmarca episodios. Devuelve cómo quedó el conjunto. */
    fun marcar(context: Context, urlAnime: String, tituloAnime: String, numeros: Collection<Int>, visto: Boolean, seguimiento: Boolean = true): Set<Int> {
        val actuales = vistos(context, urlAnime, tituloAnime).toMutableSet()
        if (visto) actuales.addAll(numeros) else actuales.removeAll(numeros.toSet())
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putStringSet(clave(urlAnime), actuales.map { it.toString() }.toSet()).apply()
        // Dato viejo: el número más alto visto (índice desde 0), o -1 si no queda ninguno
        prefsViejas(context, tituloAnime).edit().putInt(urlAnime, (actuales.maxOrNull() ?: 0) - 1).apply()
        // AniList / MyAnimeList: se sube el progreso (en segundo plano, solo si hay cuenta conectada)
        if (visto && seguimiento) com.duwongsoftware.NyAnime.Utiles.Seguimiento.Seguimiento.alVer(context, urlAnime, tituloAnime, actuales)
        return actuales
    }

    /** "Capitulo 12" / "Episodio 12" -> 12 (el último número del texto). */
    fun numeroDe(texto: String): Int? = Regex("\\d+").findAll(texto).lastOrNull()?.value?.toIntOrNull()
}
