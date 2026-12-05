package com.duwongsoftware.nyanime.api

/**
 * Contrato que cumple cada web de la que NyAnime saca animes, ya sea integrada en la app
 * o instalada como extensión (un APK aparte, al estilo Tachiyomi/Mihon).
 *
 * Todas las funciones se llaman desde un hilo de fondo (pueden usar Jsoup/red sin problema)
 * y deberían tirar una excepción con un mensaje claro si algo falla, en vez de devolver datos a medias.
 */
interface Fuente {
    /** Identificador corto y fijo (se guarda en favoritos/historial). Ej: "miweb". Único entre todas las fuentes. */
    val id: String
    /** Nombre para mostrar al usuario. */
    val nombre: String
    /** Dominio sin "https://", para reconocer links de esta fuente. Ej: "miweb.com". */
    val dominio: String
    /** Idioma del contenido (código corto: "es", "en", ...). */
    val idioma: String get() = "es"

    /** Busca animes por texto. */
    fun buscar(texto: String): List<ResultadoBusqueda>

    // ---------------- Opcionales ----------------
    // Si una fuente no las implementa, devuelven vacío y la app oculta esa sección.

    /**
     * Se llama una vez en la pantalla de carga, con la fuente principal. Sirve para "calentar"
     * la conexión (por ejemplo, abrir la portada en el navegador interno para que queden las cookies).
     */
    fun preparar() {}

    /** Últimos animes agregados o actualizados (inicio). */
    fun recientes(): List<ResultadoBusqueda> = emptyList()

    /** Animes destacados / top de la web (inicio). */
    fun destacados(): List<ResultadoBusqueda> = emptyList()

    /** Los más populares, por páginas (empieza en 1). */
    fun populares(pagina: Int = 1): List<ResultadoBusqueda> = emptyList()

    /** Horario de emisión: qué sale y cuándo (inicio). */
    fun horario(): List<EmisionProgramada> = emptyList()

    /** Géneros que la web permite filtrar (Explorar). */
    fun generos(): List<Genero> = emptyList()

    /** Animes de un género (id de [generos]), por páginas (empieza en 1). */
    fun porGenero(genero: String, pagina: Int = 1): List<ResultadoBusqueda> = emptyList()

    /**
     * Directorio completo, con filtros y por páginas (empieza en 1). Lo usa Explorar y el índice
     * local de la app para buscar al instante. Las claves de [filtros] las define la fuente
     * (ej. "genero", "tipo", "estado", "orden"); las que no conozca, que las ignore.
     */
    fun directorio(filtros: Map<String, String> = emptyMap(), pagina: Int = 1): PaginaResultados =
        PaginaResultados(emptyList(), 0)

    /**
     * Servidores alternativos de un episodio, para cuando [video] no encuentra el link directo.
     * Cada uno es una página (normalmente un reproductor embebido) que la app abre en su navegador.
     */
    fun servidores(urlEpisodio: String): List<Servidor> = emptyList()

    /** Datos de la ficha a partir del link del anime. */
    fun ficha(urlAnime: String): FichaAnime

    /** Lista de episodios del anime, ordenada del 1 en adelante. */
    fun episodios(urlAnime: String): List<EpisodioFuente>

    /** Link directo del video (.m3u8 o .mp4) de un episodio, o null si no se encontró. */
    fun video(urlEpisodio: String): String?

    /** Encabezados que el reproductor tiene que mandar al pedir el video (ej. Referer). */
    fun encabezadosVideo(urlEpisodio: String): Map<String, String> = emptyMap()

    fun esDeEstaFuente(url: String): Boolean = url.contains(dominio, ignoreCase = true)
}

/** Para una extensión que trae varias fuentes juntas (ej. la misma web en varios idiomas). */
interface FabricaFuentes {
    fun crear(): List<Fuente>
}

data class ResultadoBusqueda(
    val titulo: String,
    val urlAnime: String,
    val imagen: String = "",
    val tipo: String = "",
    val estado: String = "",
    val fuente: String = "",
    /** Id del anime en la web, si tiene (sirve para el índice local). */
    val idFuente: String = "",
    val tituloCorto: String = "",
    val sinopsis: String = "",
    val estudio: String = ""
)

/** Una página de [Fuente.directorio]. [ultimaPagina] = 0 si la fuente no tiene directorio. */
data class PaginaResultados(val animes: List<ResultadoBusqueda>, val ultimaPagina: Int)

/** Un servidor alternativo para ver un episodio. */
data class Servidor(val nombre: String, val url: String)

data class FichaAnime(
    val titulo: String,
    val urlAnime: String,
    val imagen: String = "",
    val sinopsis: String = "",
    val generos: List<String> = emptyList(),
    val estado: String = "",
    val totalEpisodios: Int? = null,
    val fuente: String = "",
    /** Datos extra para mostrar tal cual, en orden (ej. "Tipo" -> "Serie", "Estudio" -> "MAPPA"). */
    val datos: Map<String, String> = emptyMap(),
    /** Otros animes relacionados (temporadas, películas, spin-offs). */
    val relacionados: List<ResultadoBusqueda> = emptyList()
)

/** Un anime en el horario de emisión. [url] puede ser la ficha o el episodio. */
data class EmisionProgramada(
    val titulo: String,
    val url: String,
    val imagen: String = "",
    val episodio: String = "",
    val cuando: String = ""
)

data class Genero(val id: String, val nombre: String)

data class EpisodioFuente(
    val numero: Int,
    val urlEpisodio: String,
    val titulo: String = "Capitulo $numero"
)

/** Constantes que comparten la app y las extensiones. */
object ApiFuentes {
    /**
     * Versión del contrato. Una extensión declara con cuál fue hecha; si no coincide, no se carga.
     * 2: funciones opcionales como métodos por defecto reales (-Xjvm-default=all). Desde esta
     *    versión, sumar funciones opcionales nuevas NO rompe las extensiones ya compiladas.
     */
    const val VERSION = 2

    /** Acción del receptor que identifica a un APK como extensión de NyAnime. */
    const val ACCION_EXTENSION = "com.duwongsoftware.NyAnime.EXTENSION"

    /** meta-data con la clase (o clases separadas por ';') que implementan Fuente o FabricaFuentes. */
    const val META_CLASE = "nyanime.extension.clase"

    /** meta-data con la versión de la API con que se compiló la extensión. */
    const val META_API = "nyanime.extension.api"
}
