package com.duwongsoftware.nyanime.ext.tioanime

import com.duwongsoftware.nyanime.api.EpisodioFuente
import com.duwongsoftware.nyanime.api.FichaAnime
import com.duwongsoftware.nyanime.api.Fuente
import com.duwongsoftware.nyanime.api.RedFuente
import com.duwongsoftware.nyanime.api.ResultadoBusqueda

/**
 * Fuente: TioAnime (tioanime.com)
 *
 * BASE SIN PROGRAMAR: cada función tira "Falta programar" hasta que la completes.
 * Así, en NyAnime > Ajustes > Extensiones > Probar, se ve claro qué paso falta.
 *
 * Guía rápida:
 *  - Abrí la página en Chrome (PC), clic derecho -> Inspeccionar, y buscá los selectores CSS.
 *  - Si los datos no están en "Ver código fuente", la página los carga con JavaScript:
 *    buscá en la pestaña Red (Network) el pedido que los trae (suele ser JSON) y leelo directo.
 *    Si no hay un pedido así, usá el navegador interno de la app (WebView con JavaScript):
 *      val html = Herramientas.navegador?.html(url, esperarA = ".selector-que-aparece")
 *      val doc = org.jsoup.Jsoup.parse(html, url)
 *  - RedFuente.conectar(url) ya pone user agent y timeout. Con Referer:
 *      RedFuente.conectar(url).referrer("https://tioanime.com/").get()
 *  - Como ejemplo completo y funcionando, mirá extension-jkanime/FuenteJkanime.kt.
 */
object FuenteTioanime : Fuente {
    override val id = "tioanime"
    override val nombre = "TioAnime"
    override val dominio = "tioanime.com"
    private const val BASE = "https://tioanime.com"

    override fun buscar(texto: String): List<ResultadoBusqueda> {
        // TODO: pedir la página de búsqueda y armar un ResultadoBusqueda por cada anime
        throw NotImplementedError("Falta programar buscar()")
    }

    override fun recientes(): List<ResultadoBusqueda> {
        // TODO (opcional): últimos animes/episodios de la portada de la web
        return emptyList()
    }

    override fun ficha(urlAnime: String): FichaAnime {
        // TODO: título, portada, sinopsis, géneros, estado y cantidad de episodios
        throw NotImplementedError("Falta programar ficha()")
    }

    override fun episodios(urlAnime: String): List<EpisodioFuente> {
        // TODO: lista de episodios ordenada del 1 en adelante
        throw NotImplementedError("Falta programar episodios()")
    }

    override fun video(urlEpisodio: String): String? {
        // TODO: link directo .m3u8 o .mp4 del episodio (o null si no se encuentra)
        throw NotImplementedError("Falta programar video()")
    }

    override fun encabezadosVideo(urlEpisodio: String): Map<String, String> =
        mapOf("User-Agent" to RedFuente.USER_AGENT, "Referer" to "$BASE/") // TODO: ajustar si el video lo pide
}
