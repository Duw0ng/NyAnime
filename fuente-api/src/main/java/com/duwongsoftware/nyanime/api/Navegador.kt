package com.duwongsoftware.nyanime.api

/**
 * Navegador interno de NyAnime (un WebView con JavaScript), prestado a las extensiones.
 *
 * Sirve para páginas que arman su contenido con JavaScript y que con Jsoup solo se ven vacías
 * (por ejemplo, la lista de episodios de jkanime). Uso desde una extensión:
 *
 *   val html = Herramientas.navegador?.html(url, esperarA = ".epcontent")
 *
 * Es lento comparado con Jsoup (carga la página entera con imágenes y scripts):
 * usalo solo cuando Jsoup no alcanza.
 */
interface Navegador {
    /**
     * Abre [url], espera a que termine de cargar y devuelve el HTML ya armado por JavaScript.
     *
     * @param esperarA selector CSS: después de cargar, espera hasta que aparezca (o hasta [tiempoMaxMs]).
     *                 Si es null, espera [esperaMs] fijos después de cargar.
     * @param esperaMs espera extra después de que la página terminó de cargar (o de que apareció [esperarA]).
     * @param tiempoMaxMs tiempo máximo total; si se pasa, devuelve lo que haya cargado hasta ese momento.
     *
     * Tira IllegalStateException si se llama desde el hilo principal (las fuentes ya corren en segundo plano).
     */
    fun html(
        url: String,
        esperarA: String? = null,
        esperaMs: Long = 2000,
        tiempoMaxMs: Long = 25_000
    ): String
}

/** Herramientas que la app le presta a las extensiones. Las completa NyAnime al iniciar. */
object Herramientas {
    /** El navegador interno, o null si la app todavía no lo preparó. */
    @Volatile
    @JvmStatic
    var navegador: Navegador? = null
}
