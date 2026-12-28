package com.duwongsoftware.nyanime.escritorio.nucleo

import android.util.Log
import com.duwongsoftware.nyanime.api.EpisodioFuente
import com.duwongsoftware.nyanime.api.Fuente
import com.duwongsoftware.nyanime.api.ResultadoBusqueda
import com.duwongsoftware.nyanime.sugerir.Titulos
import java.util.concurrent.ConcurrentHashMap

/**
 * El mismo anime en otra de las webs con extensión, para seguir viéndolo cuando una falla.
 * Se busca por título ([Titulos], que no confunde temporadas) y se comprueba que la cantidad de episodios sea parecida:
 * hay webs que numeran seguido todas las temporadas, y ahí el "episodio 3" sería otro.
 */
object OtraWeb {
    private const val TAG = "OtraWeb"
    private const val VALE_MS = 30 * 60_000L

    class Encontrado(val fuente: Fuente, val urlAnime: String, val titulo: String, val imagen: String, val episodios: List<EpisodioFuente>)

    val activa: Boolean get() = Ajustes.booleano("otra_web", true)

    private val guardados = ConcurrentHashMap<String, Pair<Long, Encontrado?>>()

    /** Las demás webs, primero [primera] si se indica. */
    fun otras(actual: Fuente, primera: String? = null): List<Fuente> =
        Fuentes.todas.filter { it.id != actual.id }.sortedBy { if (it.id == primera) 0 else 1 }

    /** Usa la red. [cuantos]: episodios que tiene en la web de siempre (0 = no se sabe). null si no está. */
    fun buscar(f: Fuente, urlAnime: String, titulo: String, cuantos: Int): Encontrado? {
        val clave = f.id + "|" + titulo
        guardados[clave]?.let { (cuando, e) -> if (System.currentTimeMillis() - cuando < VALE_MS) return e?.takeIf { parecidos(cuantos, it.episodios.size) } }
        // El catálogo de JKAnime, si está bajado, sabe con qué otro nombre se conoce
        val nombres = listOfNotNull(titulo, CatalogoJk.catalogo?.buscar(urlAnime, titulo)?.let { if (it.corto.isBlank()) it.titulo else it.corto })
            .filter { it.isNotBlank() }.distinct()
        val claves = nombres.map(Titulos::clave)
        var encontrado: Encontrado? = null
        for (texto in claves.map { it.base.split(" ").take(4).joinToString(" ") }.filter { it.isNotBlank() }.distinct()) {
            val r = elegir(claves, titulo, f.buscar(texto)) ?: continue
            encontrado = Encontrado(f, r.urlAnime, r.titulo, r.imagen, f.episodios(r.urlAnime))
            break
        }
        guardados[clave] = System.currentTimeMillis() to encontrado
        return encontrado?.takeIf { parecidos(cuantos, it.episodios.size) }
    }

    /** El video de ese episodio en la primera de las otras webs que lo tenga y funcione. */
    fun video(
        actual: Fuente, urlAnime: String, titulo: String, numero: Int, cuantos: Int, saltear: Set<String>,
        webs: List<Fuente> = otras(actual), alProbar: (String) -> Unit = {}
    ): Pair<Fuente, VideoExtraido>? {
        for (f in webs) {
            try {
                alProbar(f.nombre)
                val ep = buscar(f, urlAnime, titulo, cuantos)?.episodios?.firstOrNull { it.numero == numero } ?: continue
                val v = ResolverEpisodio.resolver(f, ep.urlEpisodio, saltear) { alProbar("${f.nombre} · $it") } ?: continue
                Log.i(TAG, "$titulo $numero: se sigue en ${f.nombre}")
                return f to v.copy(servidor = if (v.servidor == f.nombre) f.nombre else "${f.nombre} · ${v.servidor}")
            } catch (e: Throwable) {
                Log.w(TAG, "No se pudo buscar $titulo en ${f.nombre}: ${e.message}")
            }
        }
        return null
    }

    internal fun elegir(claves: List<Titulos.Clave>, titulo: String, resultados: List<ResultadoBusqueda>): ResultadoBusqueda? {
        fun doblado(t: String) = Titulos.palabras(t).any { it == "latino" || it == "castellano" }
        return resultados.filter { r ->
            listOf(r.titulo, r.tituloCorto).filter { it.isNotBlank() }.map(Titulos::clave).any { c -> claves.any { Titulos.mismo(it, c) } }
        }.minByOrNull { r ->
            (if (doblado(r.titulo) == doblado(titulo)) 0 else 2) + (if (claves.any { it.junto == Titulos.clave(r.titulo).junto }) 0 else 1)
        }
    }

    /** Una web puede ir algún episodio atrás, pero 12 y 60 no son lo mismo. */
    internal fun parecidos(a: Int, b: Int): Boolean =
        b > 0 && (a <= 0 || kotlin.math.abs(a - b) <= 3 || maxOf(a, b) <= minOf(a, b) * 1.25)
}
