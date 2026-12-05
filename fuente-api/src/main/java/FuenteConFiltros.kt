package com.duwongsoftware.nyanime.api

/**
 * Filtros propios de cada web (OPCIONAL).
 *
 * Una extensión que quiera que Explorar muestre los filtros reales de su web implementa esta
 * interfaz además de [Fuente]:
 *
 *     object FuenteMiWeb : Fuente, FuenteConFiltros { ... }
 *
 * Las extensiones que no la implementan siguen funcionando igual que antes (Explorar usa sus
 * filtros de siempre). Por eso NO hace falta subir ApiFuentes.VERSION.
 *
 * Cómo lo usa la app:
 *  1. Pide [filtros] una vez y arma la ventana de filtros con esas secciones.
 *  2. Cada vez que el usuario busca, cambia un filtro o de página, llama a [buscarConFiltros]
 *     con el texto (puede venir vacío: ahí se espera el catálogo filtrado), los valores elegidos
 *     y la página. La web es la que filtra: la app no descarta nada por su cuenta.
 */
interface FuenteConFiltros {

    /** Las secciones de filtros de la web, en el orden en que se muestran. */
    fun filtros(): List<FiltroFuente>

    /**
     * Busca en la web con los filtros elegidos.
     * @param texto lo que escribió el usuario ("" = sin texto: catálogo filtrado)
     * @param filtros clave del filtro -> valores elegidos (varios solo si [FiltroFuente.multiple]).
     *                Los filtros sin elegir no vienen en el mapa.
     * @param pagina desde 1
     */
    fun buscarConFiltros(texto: String, filtros: Map<String, List<String>>, pagina: Int): PaginaResultados
}

/**
 * Una sección de la ventana de filtros (ej. "Género").
 * @param clave cómo lo llama la web (ej. "genre"); es la que llega en [FuenteConFiltros.buscarConFiltros]
 * @param titulo lo que ve el usuario (ej. "Género")
 * @param opciones las opciones posibles
 * @param multiple true si se pueden elegir varias a la vez (ej. varios géneros)
 * @param porDefecto valor que se considera "sin filtro" para las de opción única (ej. orden "default");
 *                   "" = ninguno elegido. No cuenta como filtro puesto.
 * @param enUnaLinea true para mostrar las opciones en una fila que se desliza (ej. años, letras)
 */
data class FiltroFuente(
    val clave: String,
    val titulo: String,
    val opciones: List<OpcionFiltro>,
    val multiple: Boolean = false,
    val porDefecto: String = "",
    val enUnaLinea: Boolean = false
)

/** Una opción de un filtro: [valor] es lo que va a la web, [nombre] lo que ve el usuario. */
data class OpcionFiltro(val valor: String, val nombre: String)
