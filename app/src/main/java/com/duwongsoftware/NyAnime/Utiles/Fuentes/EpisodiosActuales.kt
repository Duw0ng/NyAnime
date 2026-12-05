package com.duwongsoftware.NyAnime.Utiles.Fuentes

import com.duwongsoftware.NyAnime.Clases.Anime_Episodes

/**
 * La lista de episodios del último anime abierto (la arma la extensión en la ficha).
 * El reproductor y las descargas la usan para saber cuál es el siguiente episodio y sus links,
 * en vez de adivinar el link cambiando el número (eso solo servía para jkanime).
 */
object EpisodiosActuales {
    @Volatile var urlAnime: String = ""
        private set
    @Volatile var lista: List<Anime_Episodes> = emptyList()
        private set

    fun guardar(urlAnime: String, lista: List<Anime_Episodes>) {
        this.urlAnime = urlAnime
        this.lista = lista
    }

    private fun normal(link: String) = link.trim().trimEnd('/')

    /** Posición de [link] en la lista, o -1 si no es de este anime. */
    fun indiceDe(link: String): Int {
        val buscado = normal(link)
        return lista.indexOfFirst { normal(it.Link) == buscado }
    }

    fun contiene(link: String) = indiceDe(link) >= 0

    /** El episodio que sigue a [link], o null si es el último o no se conoce. */
    fun siguiente(link: String): Anime_Episodes? {
        val i = indiceDe(link)
        return if (i >= 0) lista.getOrNull(i + 1) else null
    }

    /** El episodio número [numero] (según el texto "Capitulo N"), o null. */
    fun numero(numero: Int): Anime_Episodes? =
        lista.firstOrNull { Regex("\\d+").findAll(it.Cap).lastOrNull()?.value?.toIntOrNull() == numero }
}
