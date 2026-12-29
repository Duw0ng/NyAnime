package com.duwongsoftware.NyAnime.Utiles.Fuentes

import android.content.Context
import android.util.Log
import com.duwongsoftware.NyAnime.Utiles.EpisodiosVistos
import com.duwongsoftware.NyAnime.Utiles.Extractores.ResolverEpisodio
import com.duwongsoftware.NyAnime.Utiles.Extractores.VideoExtraido
import com.duwongsoftware.nyanime.api.Fuente

/**
 * Cuando ningún servidor de una web anda, busca el mismo episodio en las otras webs con extensión.
 * Solo cambia de dónde sale el video: el episodio sigue siendo el de la web elegida, así el minuto, el siguiente episodio,
 * lo visto y las salas siguen igual.
 */
object SeguirEnOtraWeb {
    private const val TAG = "SeguirEnOtraWeb"
    const val CLAVE = "SeguirEnOtraWeb"

    class Encontrado(val fuente: Fuente, val video: VideoExtraido)

    fun activo(c: Context) = c.getSharedPreferences("Configuracion General", Context.MODE_PRIVATE).getBoolean(CLAVE, true)

    /**
     * Usa la red (puede tardar). [capitulo]: "Capitulo 5". [cuantos]: episodios que tiene en su web (0 = no se sabe).
     * [seguir] se consulta entre web y web, para poder cortar.
     */
    fun buscar(episodio: String, titulo: String, capitulo: String, cuantos: Int, saltear: Set<String> = emptySet(),
               seguir: () -> Boolean = { true }, alProbar: (String) -> Unit = {}): Encontrado? {
        val enLista = EpisodiosActuales.lista.getOrNull(EpisodiosActuales.indiceDe(episodio))
        val numero = EpisodiosVistos.numeroDe(enLista?.Cap ?: capitulo) ?: return null
        val nombre = enLista?.Titulo_Anime.orEmpty().ifBlank { titulo }
        if (nombre.isBlank()) return null
        val urlAnime = if (enLista != null) EpisodiosActuales.urlAnime else ""
        val total = if (enLista != null) EpisodiosActuales.lista.size else cuantos
        val actual = Fuentes.paraFicha(episodio)?.id
        val conocidas = if (urlAnime.isBlank()) emptyMap() else WebPreferida.conocidas(urlAnime)

        for (f in Fuentes.todas) {
            if (f.id == actual) continue
            if (!seguir()) return null
            try {
                alProbar(f.nombre)
                val ficha = conocidas[f.id]?.url ?: OtraWeb.buscar(f, urlAnime, nombre, total)?.urlAnime ?: continue
                val ep = f.episodios(ficha).firstOrNull { it.numero == numero } ?: continue
                if (!seguir()) return null
                val video = ResolverEpisodio.resolver(f, ep.urlEpisodio, saltear) { alProbar("${f.nombre} ($it)") } ?: continue
                Log.i(TAG, "$nombre $numero sigue en ${f.nombre}")
                return Encontrado(f, video)
            } catch (e: Throwable) {
                Log.w(TAG, "No se pudo seguir $nombre $numero en ${f.nombre}: ${e.message}")
            }
        }
        return null
    }
}
