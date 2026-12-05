package com.duwongsoftware.NyAnime.Utiles

import java.net.URLEncoder

/**
 * Todos los filtros del directorio de jkanime (los mismos que tiene la web).
 * "" = sin filtro.
 */
data class FiltrosBusqueda(
    val orden: String = "recientes",   // recientes, antiguos, az, za, populares
    val tipo: String = "",             // animes, peliculas, especiales, ovas, onas
    val estado: String = "",           // emision, finalizados
    val genero: String = "",           // slug de jkanime (accion, comedia, ...)
    val demografia: String = "",       // nios, shoujo, shounen, seinen, josei
    val categoria: String = "",        // donghua, latino
    val anio: String = "",             // 2026 ... 1981
    val temporada: String = ""         // invierno, primavera, verano, otoño
) {
    /** Cuántos filtros están puestos (para el botón "Filtros (n)"). */
    fun activos(): Int = listOf(
        orden != "recientes", tipo.isNotEmpty(), estado.isNotEmpty(), genero.isNotEmpty(),
        demografia.isNotEmpty(), categoria.isNotEmpty(), anio.isNotEmpty(), temporada.isNotEmpty()
    ).count { it }

    /** Filtros que solo sabe resolver jkanime (el índice propio no tiene año ni temporada). */
    fun soloServidor(): Boolean = anio.isNotEmpty() || temporada.isNotEmpty()

    /** Filtros que el índice propio resuelve con los géneros descargados. */
    fun usaGeneros(): Boolean = genero.isNotEmpty() || demografia.isNotEmpty() || categoria.isNotEmpty()

    /** Parámetros para https://jkanime.net/directorio?... */
    fun parametrosServidor(pagina: Int, letra: String = ""): String {
        val p = mutableListOf<String>()
        when (orden) {
            "antiguos" -> p += "orden=asc"
            "az" -> { p += "filtro=nombre"; p += "orden=asc" }
            "za" -> p += "filtro=nombre"
            "populares" -> p += "filtro=popularidad"
            else -> if (letra.isNotEmpty()) { p += "filtro=nombre"; p += "orden=asc" }
        }
        fun agregar(clave: String, valor: String) {
            if (valor.isNotEmpty()) p += clave + "=" + URLEncoder.encode(valor, "UTF-8")
        }
        agregar("letra", letra)
        agregar("genero", genero)
        agregar("demografia", demografia)
        agregar("categoria", categoria)
        agregar("tipo", tipo)
        agregar("estado", estado)
        agregar("fecha", anio)
        agregar("temporada", temporada)
        p += "p=$pagina"
        return p.joinToString("&")
    }

    /** Textos cortos de los filtros puestos, para mostrarlos como chips en Explorar. */
    fun resumen(): List<Pair<String, String>> {
        val r = mutableListOf<Pair<String, String>>()
        if (orden != "recientes") r += "orden" to (Catalogo.ORDENES.firstOrNull { it.first == orden }?.second ?: orden)
        if (tipo.isNotEmpty()) r += "tipo" to Catalogo.nombre(Catalogo.TIPOS, tipo)
        if (estado.isNotEmpty()) r += "estado" to Catalogo.nombre(Catalogo.ESTADOS, estado)
        if (genero.isNotEmpty()) r += "genero" to Catalogo.nombre(Catalogo.GENEROS, genero)
        if (demografia.isNotEmpty()) r += "demografia" to Catalogo.nombre(Catalogo.DEMOGRAFIAS, demografia)
        if (categoria.isNotEmpty()) r += "categoria" to Catalogo.nombre(Catalogo.CATEGORIAS, categoria)
        if (anio.isNotEmpty()) r += "anio" to anio
        if (temporada.isNotEmpty()) r += "temporada" to Catalogo.nombre(Catalogo.TEMPORADAS, temporada)
        return r
    }

    /** Saca un filtro (cuando se toca la X de su chip). */
    fun sin(clave: String): FiltrosBusqueda = when (clave) {
        "orden" -> copy(orden = "recientes")
        "tipo" -> copy(tipo = "")
        "estado" -> copy(estado = "")
        "genero" -> copy(genero = "")
        "demografia" -> copy(demografia = "")
        "categoria" -> copy(categoria = "")
        "anio" -> copy(anio = "")
        "temporada" -> copy(temporada = "")
        else -> this
    }
}

/** Opciones de cada filtro: (valor que entiende jkanime, texto para mostrar). */
object Catalogo {
    val ORDENES = listOf(
        "recientes" to "Más recientes", "populares" to "Populares", "az" to "A → Z",
        "za" to "Z → A", "antiguos" to "Más antiguos"
    )
    val TIPOS = listOf(
        "" to "Todos", "animes" to "Series", "peliculas" to "Películas",
        "ovas" to "OVA", "onas" to "ONA", "especiales" to "Especiales"
    )
    val ESTADOS = listOf("" to "Todos", "emision" to "En emisión", "finalizados" to "Finalizados")
    val DEMOGRAFIAS = listOf(
        "" to "Todas", "shounen" to "Shounen", "seinen" to "Seinen",
        "shoujo" to "Shoujo", "josei" to "Josei", "nios" to "Niños"
    )
    val CATEGORIAS = listOf("" to "Todas", "donghua" to "Donghua (chino)", "latino" to "Español Latino")
    val TEMPORADAS = listOf(
        "" to "Todas", "invierno" to "Invierno", "primavera" to "Primavera",
        "verano" to "Verano", "otoño" to "Otoño"
    )
    val GENEROS = listOf(
        "accion" to "Acción", "aventura" to "Aventura", "comedia" to "Comedia", "drama" to "Drama",
        "fantasia" to "Fantasía", "romance" to "Romance", "sci-fi" to "Sci-Fi", "sobrenatural" to "Sobrenatural",
        "misterio" to "Misterio", "colegial" to "Colegial", "cosas-de-la-vida" to "Cosas de la vida",
        "isekai" to "Isekai", "psicologico" to "Psicológico", "thriller" to "Thriller", "terror" to "Terror",
        "deportes" to "Deportes", "mecha" to "Mecha", "magia" to "Magia", "musica" to "Música",
        "super-poderes" to "Super poderes", "harem" to "Harem", "ecchi" to "Ecchi", "historico" to "Histórico",
        "militar" to "Militar", "artes-marciales" to "Artes marciales", "demonios" to "Demonios",
        "vampiros" to "Vampiros", "samurai" to "Samurái", "space" to "Espacio", "juegos" to "Juegos",
        "parodia" to "Parodia", "policial" to "Policial", "autos" to "Autos", "dementia" to "Dementia",
        "shounen" to "Shounen", "seinen" to "Seinen", "shoujo" to "Shoujo", "josei" to "Josei",
        "nios" to "Niños", "shoujo-ai" to "Shoujo Ai", "shounen-ai" to "Shounen Ai", "yuri" to "Yuri",
        "yaoi" to "Yaoi", "latino" to "Español Latino", "hentai" to "Hentai"
    )

    /** Años que ofrece el directorio (del más nuevo al 1981). */
    fun anios(): List<String> {
        val actual = java.util.Calendar.getInstance().get(java.util.Calendar.YEAR)
        return (actual downTo 1981).map { it.toString() }
    }

    fun nombre(lista: List<Pair<String, String>>, valor: String): String =
        lista.firstOrNull { it.first == valor }?.second ?: valor

    fun nombreGenero(slug: String): String = nombre(GENEROS, slug)
}
