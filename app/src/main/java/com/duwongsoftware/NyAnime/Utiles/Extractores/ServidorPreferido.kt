package com.duwongsoftware.NyAnime.Utiles.Extractores

import android.content.Context

/**
 * Recuerda, por cada fuente (extensión), qué servidor anduvo la última vez,
 * para probarlo primero en el próximo episodio y que abra más rápido.
 * Si ese servidor falla en el reproductor se olvida, y queda el que funcione después.
 */
object ServidorPreferido {
    private const val PREFS = "servidor_preferido"
    /** Se guarda así cuando anduvo el link directo de la extensión. */
    const val EXTENSION = "@extension"

    @Volatile private var app: Context? = null

    fun iniciar(context: Context) { app = context.applicationContext }

    private fun prefs() = app?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun normal(nombre: String) = ResolverEpisodio.nombreLindo(nombre).lowercase().trim()

    /** Nombre (normalizado) del servidor que anduvo la última vez en [fuenteId], o null. */
    fun de(fuenteId: String): String? = prefs()?.getString(fuenteId, null)

    fun recordar(fuenteId: String, nombreServidor: String) {
        prefs()?.edit()?.putString(fuenteId, if (nombreServidor == EXTENSION) EXTENSION else normal(nombreServidor))?.apply()
    }

    fun olvidar(fuenteId: String) {
        prefs()?.edit()?.remove(fuenteId)?.apply()
    }
}
