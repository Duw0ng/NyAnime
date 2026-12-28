package com.duwongsoftware.NyAnime.Utiles

import android.content.Context
import com.duwongsoftware.NyAnime.Clases.Persistencia.Notificaciones.AnimeNewEpisodeDatabase
import com.duwongsoftware.NyAnime.Utiles.Fuentes.Fuentes
import com.duwongsoftware.NyAnime.inicio.RoomInicio
import com.duwongsoftware.nyanime.api.ResultadoBusqueda
import com.duwongsoftware.nyanime.sincro.Fichas
import com.duwongsoftware.nyanime.sincro.Listas
import com.duwongsoftware.nyanime.sugerir.PorTitulo
import com.duwongsoftware.nyanime.sugerir.Titulos
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Qué estrenos del calendario son de animes que se siguen: con aviso, en favoritos o vistos hace poco (y no abandonados). */
object LoQueSigo {
    /** Estreno -> link de la ficha. */
    suspend fun en(c: Context, estrenos: List<AnimeProgramacion>): Map<AnimeProgramacion, String> = withContext(Dispatchers.IO) {
        val todos = ArrayList<Pair<String, String>>() // título, ficha
        runCatching { AnimeNewEpisodeDatabase.getInstance(c).animeDao().getAllAnime().forEach { todos += it.nombreAnime to it.animeUrl } }
        runCatching {
            RoomInicio.database_historial.HistorialDao().getAllTasks().sortedByDescending { it.id }.distinctBy { IndiceAnimes.slugDe(it.url) }.take(60).forEach { h ->
                val ficha = IndiceAnimes.fichaDeSlug(IndiceAnimes.slugDe(h.url)) ?: Fichas.deEpisodio(h.url)
                if (ficha != null && h.NombreAnime.isNotBlank()) todos += h.NombreAnime to ficha
            }
        }
        runCatching { RoomInicio.database.FavoritosDao().getAllTasks().forEach { todos += it.name to it.url } }
        val indice = PorTitulo(todos.filter { Fuentes.sePuedeAbrir(it.second) && Listas.ABANDONADOS !in SincroAndroid.listas.de(it.second) })
        estrenos.mapNotNull { e -> indice.buscar(e.Titulo, e.OtroTitulo)?.let { e to it } }.toMap()
    }

    /** El anime en la web elegida, o null si no está. */
    suspend fun buscar(e: AnimeProgramacion): ResultadoBusqueda? = Fuentes.principal()?.let { buscar(it, e.Titulo, e.OtroTitulo) }

    /** [titulos]: los nombres del mismo anime. */
    suspend fun buscar(f: com.duwongsoftware.nyanime.api.Fuente, vararg titulos: String): ResultadoBusqueda? = withContext(Dispatchers.IO) {
        val nombres = titulos.filter { it.isNotBlank() }
        val claves = nombres.map { Titulos.clave(it) }
        for (t in nombres.map { PorTitulo.consulta(it) }.filter { it.isNotBlank() }.distinct()) {
            val r = f.buscar(t).firstOrNull { x ->
                listOf(x.titulo, x.tituloCorto).filter { it.isNotBlank() }.map { Titulos.clave(it) }.any { k -> claves.any { Titulos.mismo(it, k) } }
            }
            if (r != null) return@withContext r
        }
        null
    }
}
