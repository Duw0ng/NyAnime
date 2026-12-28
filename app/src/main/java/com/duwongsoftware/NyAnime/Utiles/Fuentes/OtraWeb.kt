package com.duwongsoftware.NyAnime.Utiles.Fuentes

import android.content.Context
import com.duwongsoftware.NyAnime.Utiles.EpisodiosVistos
import com.duwongsoftware.NyAnime.Utiles.IndiceAnimes
import com.duwongsoftware.nyanime.api.Fuente
import com.duwongsoftware.nyanime.api.ResultadoBusqueda
import com.duwongsoftware.nyanime.sugerir.LibroWebs
import com.duwongsoftware.nyanime.sugerir.Titulos
import org.json.JSONArray
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * El mismo anime en otra de las webs con extensión. Igual que en la PC (nucleo/OtraWeb.kt): se busca por título
 * ([Titulos], que no confunde temporadas) y se comprueba que la cantidad de episodios sea parecida.
 */
object OtraWeb {
    private const val VALE_MS = 30 * 60_000L

    class Encontrado(val fuente: Fuente, val urlAnime: String, val titulo: String, val imagen: String, val episodios: Int)

    private val guardados = ConcurrentHashMap<String, Pair<Long, Encontrado?>>()

    /** Usa la red. [cuantos]: episodios que tiene en la web actual (0 = no se sabe). null si no está. */
    fun buscar(f: Fuente, urlAnime: String, titulo: String, cuantos: Int): Encontrado? {
        val clave = f.id + "|" + titulo
        guardados[clave]?.let { (cuando, e) -> if (System.currentTimeMillis() - cuando < VALE_MS) return e?.takeIf { parecidos(cuantos, it.episodios) } }
        val nombres = listOfNotNull(titulo, IndiceAnimes.porUrl(urlAnime)?.titulo).filter { it.isNotBlank() }.distinct()
        val claves = nombres.map(Titulos::clave)
        var encontrado: Encontrado? = null
        for (texto in claves.map { it.base.split(" ").take(4).joinToString(" ") }.filter { it.isNotBlank() }.distinct()) {
            val r = elegir(claves, titulo, f.buscar(texto)) ?: continue
            encontrado = Encontrado(f, r.urlAnime, r.titulo, r.imagen, f.episodios(r.urlAnime).size)
            break
        }
        guardados[clave] = System.currentTimeMillis() to encontrado
        return encontrado?.takeIf { parecidos(cuantos, it.episodios) }
    }

    private fun elegir(claves: List<Titulos.Clave>, titulo: String, resultados: List<ResultadoBusqueda>): ResultadoBusqueda? {
        fun doblado(t: String) = Titulos.palabras(t).any { it == "latino" || it == "castellano" }
        return resultados.filter { r ->
            listOf(r.titulo, r.tituloCorto).filter { it.isNotBlank() }.map(Titulos::clave).any { c -> claves.any { Titulos.mismo(it, c) } }
        }.minByOrNull { r ->
            (if (doblado(r.titulo) == doblado(titulo)) 0 else 2) + (if (claves.any { it.junto == Titulos.clave(r.titulo).junto }) 0 else 1)
        }
    }

    /** Una web puede ir algún episodio atrás, pero 12 y 60 no son lo mismo. */
    private fun parecidos(a: Int, b: Int): Boolean =
        b > 0 && (a <= 0 || kotlin.math.abs(a - b) <= 3 || maxOf(a, b) <= minOf(a, b) * 1.25)
}

/** En qué web prefiere ver el usuario cada anime: al abrir cualquiera de sus fichas se va a la elegida. */
object WebPreferida {
    private lateinit var archivo: File
    private val libro by lazy {
        LibroWebs({ if (archivo.exists()) JSONArray(archivo.readText()) else JSONArray() }) { datos ->
            runCatching { archivo.writeText(datos.toString()) }.onFailure { android.util.Log.w("VerEn", "No se pudo guardar", it) }
        }
    }

    fun iniciar(context: Context) { archivo = File(context.filesDir, "webs_preferidas.json") }

    /** La ficha que hay que abrir en lugar de [url], si se eligió otra web y su extensión sigue puesta. */
    fun para(url: String): LibroWebs.Lugar? = libro.elegida(url)?.takeIf { Fuentes.sePuedeAbrir(it.url) }
    /** Igual para todas las fichas del mismo anime. */
    fun clave(url: String) = libro.clave(url)
    fun conocidas(url: String) = libro.conocidas(url)

    fun elegir(context: Context, desde: LibroWebs.Lugar, hasta: LibroWebs.Lugar) {
        // Lo ya visto se pasa solo si se sabe que los episodios coinciden (y ya está anotado en AniList / MyAnimeList)
        if (hasta.seguro) EpisodiosVistos.vistos(context, desde.url, desde.titulo).let { v ->
            if (v.isNotEmpty()) EpisodiosVistos.marcar(context, hasta.url, hasta.titulo, v, true, seguimiento = false)
        }
        libro.elegir(desde, hasta)
    }
}
