package com.duwongsoftware.NyAnime.Utiles

import com.duwongsoftware.nyanime.idioma.tr
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import com.duwongsoftware.NyAnime.Clases.Persistencia.Notificaciones.AnimeNewEpisodeEntity
import com.duwongsoftware.NyAnime.R
import com.duwongsoftware.nyanime.api.EpisodioFuente

/** Los animes con aviso cuyos episodios nuevos se descargan solos. Se elige en cada equipo: no se sincroniza. */
object DescargaAutomatica {
    const val NO = 0
    const val SOLO_WIFI = 1
    const val SIEMPRE = 2
    private const val MAXIMO = 5

    private fun prefs(c: Context) = c.getSharedPreferences("descarga_automatica", Context.MODE_PRIVATE)
    private fun clave(url: String) = url.trim().trimEnd('/')

    fun modo(c: Context, url: String): Int = prefs(c).getInt(clave(url), NO)
    fun quitar(c: Context, url: String) = prefs(c).edit().remove(clave(url)).remove(clave(url) + "|titulo").apply()

    /** Se acaba de activar el aviso de un anime. */
    fun preguntar(a: Activity, url: String, titulo: String) {
        if (a.isFinishing) return
        fun poner(modo: Int) = prefs(a).edit().putInt(clave(url), modo).putString(clave(url) + "|titulo", titulo).apply()
        AlertDialog.Builder(a, R.style.CustomAlertDialogStyle)
            .setTitle(tr("¿Querés que los episodios nuevos se descarguen solos?"))
            .setItems(arrayOf<CharSequence>(tr("Sí, solo con wifi"), tr("Sí, también con datos móviles"), tr("No, solo avisarme"))) { _, i ->
                when (i) { 0 -> poner(SOLO_WIFI); 1 -> poner(SIEMPRE); else -> quitar(a, url) }
            }
            .show()
    }

    /** Pone a descargar lo que salió después del último conocido y no se vio. true si había algo. */
    fun encolar(c: Context, anime: AnimeNewEpisodeEntity, episodios: List<EpisodioFuente>): Boolean {
        val modo = modo(c, anime.animeUrl)
        if (modo == NO) return false
        val vistos = c.getSharedPreferences("episodios_vistos", Context.MODE_PRIVATE).getStringSet(clave(anime.animeUrl), null).orEmpty()
        val nuevos = episodios.filter { it.numero > anime.ultimoEpisodio && it.numero.toString() !in vistos }.distinctBy { it.numero }.sortedBy { it.numero }
        // Sin saber cuál era el último, bajar todo sería demasiado
        val faltan = if (anime.ultimoEpisodio <= 0) nuevos.takeLast(1) else nuevos.takeLast(MAXIMO)
        // El título tal cual lo da la web: es el nombre de la carpeta, y con él la app sabe que ya está descargado
        val titulo = prefs(c).getString(clave(anime.animeUrl) + "|titulo", null)?.ifBlank { null } ?: anime.nombreAnime
        val bajados = DescargaWorker.descargadosDe(c, titulo)
        val pedir = faltan.filter { DescargaWorker.nombreArchivo("Capitulo ${it.numero}") !in bajados }
        pedir.forEach { DescargaWorker.encolar(c, it.urlEpisodio, titulo, "Capitulo ${it.numero}", soloWifi = modo == SOLO_WIFI) }
        return pedir.isNotEmpty()
    }
}
