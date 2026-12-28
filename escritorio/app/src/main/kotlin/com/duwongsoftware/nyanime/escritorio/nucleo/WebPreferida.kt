package com.duwongsoftware.nyanime.escritorio.nucleo

import com.duwongsoftware.nyanime.sugerir.LibroWebs

object WebPreferida {
    private val libro by lazy { LibroWebs({ Datos.leerLista("webs_preferidas.json") }) { Datos.guardarTexto("webs_preferidas.json", it.toString()) } }

    /** La ficha que hay que abrir en lugar de [url], si se eligió otra web y su extensión sigue puesta. */
    fun para(url: String): LibroWebs.Lugar? = libro.elegida(url)?.takeIf { Fuentes.porUrl(it.url) != null }
    fun conocidas(url: String) = libro.conocidas(url)
    fun clave(url: String) = libro.clave(url)

    fun elegir(desde: LibroWebs.Lugar, hasta: LibroWebs.Lugar) {
        // Lo ya visto se pasa solo si se sabe que los episodios coinciden. Sin título no se anota en AniList / MyAnimeList
        if (hasta.seguro) Biblioteca.vistos(desde.url).let { v -> if (v.isNotEmpty()) Biblioteca.marcar(hasta.url, v, true) }
        libro.elegir(desde, hasta)
    }
}
