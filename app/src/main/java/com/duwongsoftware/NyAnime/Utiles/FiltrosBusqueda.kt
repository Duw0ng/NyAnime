package com.duwongsoftware.NyAnime.Utiles

import com.duwongsoftware.nyanime.idioma.tr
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
        "recientes" to tr("Más recientes"), "populares" to tr("Populares"), "az" to "A → Z",
        "za" to "Z → A", "antiguos" to tr("Más antiguos")
    )
    val TIPOS = listOf(
        "" to tr("Todos"), "animes" to tr("Series"), "peliculas" to tr("Películas"),
        "ovas" to "OVA", "onas" to "ONA", "especiales" to tr("Especiales")
    )
    val ESTADOS = listOf("" to tr("Todos"), "emision" to tr("En emisión"), "finalizados" to tr("Finalizados"))
    val DEMOGRAFIAS = listOf(
        "" to tr("Todas"), "shounen" to "Shounen", "seinen" to "Seinen",
        "shoujo" to "Shoujo", "josei" to "Josei", "nios" to tr("Niños")
    )
    val CATEGORIAS = listOf("" to tr("Todas"), "donghua" to tr("Donghua (chino)"), "latino" to tr("Español Latino"))
    val TEMPORADAS = listOf(
        "" to tr("Todas"), "invierno" to tr("Invierno"), "primavera" to tr("Primavera"),
        "verano" to tr("Verano"), "otoño" to tr("Otoño")
    )
    val GENEROS = listOf(
        "accion" to tr("Acción"), "aventura" to tr("Aventura"), "comedia" to tr("Comedia"), "drama" to tr("Drama"),
        "fantasia" to tr("Fantasía"), "romance" to "Romance", "sci-fi" to "Sci-Fi", "sobrenatural" to tr("Sobrenatural"),
        "misterio" to tr("Misterio"), "colegial" to tr("Colegial"), "cosas-de-la-vida" to tr("Cosas de la vida"),
        "isekai" to "Isekai", "psicologico" to tr("Psicológico"), "thriller" to "Thriller", "terror" to tr("Terror"),
        "deportes" to tr("Deportes"), "mecha" to "Mecha", "magia" to tr("Magia"), "musica" to tr("Música"),
        "super-poderes" to tr("Super poderes"), "harem" to "Harem", "ecchi" to "Ecchi", "historico" to tr("Histórico"),
        "militar" to tr("Militar"), "artes-marciales" to tr("Artes marciales"), "demonios" to tr("Demonios"),
        "vampiros" to tr("Vampiros"), "samurai" to tr("Samurái"), "space" to tr("Espacio"), "juegos" to tr("Juegos"),
        "parodia" to tr("Parodia"), "policial" to tr("Policial"), "autos" to tr("Autos"), "dementia" to "Dementia",
        "shounen" to "Shounen", "seinen" to "Seinen", "shoujo" to "Shoujo", "josei" to "Josei",
        "nios" to tr("Niños"), "shoujo-ai" to "Shoujo Ai", "shounen-ai" to "Shounen Ai", "yuri" to "Yuri",
        "yaoi" to "Yaoi", "latino" to tr("Español Latino"), "hentai" to "Hentai"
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
