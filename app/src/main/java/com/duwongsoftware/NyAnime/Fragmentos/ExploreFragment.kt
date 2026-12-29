package com.duwongsoftware.NyAnime.Fragmentos

import com.duwongsoftware.nyanime.idioma.tr
import com.duwongsoftware.NyAnime.Utiles.Diseno
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.os.Bundle
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.*
import androidx.appcompat.widget.AppCompatButton
import androidx.core.content.ContextCompat
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.duwongsoftware.NyAnime.Adaptadores.Recyclers.RecyclerView_Agregados
import com.duwongsoftware.NyAnime.Clases.Animes_Agregados
import com.duwongsoftware.NyAnime.R
import com.duwongsoftware.NyAnime.Utiles.Catalogo
import com.duwongsoftware.NyAnime.Utiles.FiltrosBusqueda
import com.duwongsoftware.NyAnime.Utiles.IndiceAnimes
import com.duwongsoftware.NyAnime.Utiles.Fuentes.Fuentes
import com.duwongsoftware.NyAnime.Utiles.IndiceGeneros
import com.duwongsoftware.nyanime.api.FiltroFuente
import com.duwongsoftware.nyanime.api.FuenteConFiltros
import com.duwongsoftware.nyanime.api.ResultadoBusqueda
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.snackbar.Snackbar
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jsoup.HttpStatusException
import org.jsoup.Jsoup
import java.net.URLEncoder

/**
 * Explorar con búsqueda dinámica y TODOS los filtros del directorio de jkanime.
 *
 * - Sin texto: el directorio de jkanime con los filtros y sus páginas (siempre actualizado).
 * - Con texto: se busca en el índice propio (IndiceAnimes) mientras escribís, con páginas
 *   propias de 30. Género, demografía y categoría se combinan con el texto gracias a
 *   IndiceGeneros. Año y temporada (que el índice no tiene) se resuelven pidiendo a jkanime
 *   las páginas con ese filtro y buscando el texto dentro.
 * - Mientras el índice se arma la primera vez: 1 letra usa el directorio por letra,
 *   y más texto usa la búsqueda básica de jkanime (máximo 30 resultados).
 *
 * FILTROS DE LA WEB: si la extensión activa implementa FuenteConFiltros (ej. AnimeAV1), la
 * ventana de filtros se arma con los filtros reales de esa web y la búsqueda (con o sin texto)
 * se le pide a la web con esos filtros y sus páginas. Todo lo de arriba queda para las demás.
 */
class ExploreFragment : Fragment() {

    companion object{
        lateinit var recyclerView: RecyclerView
        private const val POR_PAGINA = 30
        private const val MAX_PAGINAS_SERVIDOR = 15

        /** Filtros que manda el Inicio (accesos por género). Se aplican al abrir Explorar. */
        var filtrosPendientes: FiltrosBusqueda? = null
    }

    var Pagina = 1
    private var UltimaPagina = 1
    private var BusquedaGeneral = ""          // texto buscado ("" = directorio)
    private var filtros = FiltrosBusqueda()

    private var indice: IndiceAnimes.Estado = IndiceAnimes.estado.value
    private var resultadosLocales: List<IndiceAnimes.Anime> = emptyList()
    private var totalServidor = -1
    private var busquedaEnVivo: Job? = null
    private var cargaActual: Job? = null
    private var otrasWebs: Job? = null        // búsqueda en las demás webs cuando en la principal no está
    // Resultados de jkanime con año/temporada, para no pedirlos otra vez al cambiar el texto
    private val cacheServidor = HashMap<String, List<IndiceAnimes.Anime>>()

    private val userAgent = com.duwongsoftware.NyAnime.Utiles.Red.USER_AGENT

    private lateinit var PaginaActualExplorar: TextView
    private lateinit var BotonSiguienteExplorar: AppCompatButton
    private lateinit var BotonAnteriorExplorar: AppCompatButton
    private lateinit var Filtros: Button
    private var ChipsActivos: ChipGroup? = null   // solo en el diseño moderno

    // Filtros propios de la web (extensiones con FuenteConFiltros)
    private var defFiltrosWeb: List<FiltroFuente> = emptyList()   // las secciones que declara la extensión
    private var filtrosWeb: Map<String, List<String>> = emptyMap() // lo elegido: clave -> valores
    private var fuenteDeLosFiltros: String? = null                  // id de la extensión de esos filtros

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        return inflater.inflate(Diseno.layout(R.layout.new_explore_anime, R.layout.new_explore_anime_moderno), container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?){
        super.onViewCreated(view, savedInstanceState)
        val search = view.findViewById<androidx.appcompat.widget.SearchView>(R.id.searchView)
        search.setIconifiedByDefault(false)
        PaginaActualExplorar = view.findViewById(R.id.PaginaExplorar)
        BotonSiguienteExplorar = view.findViewById(R.id.SiguientePagina)
        BotonAnteriorExplorar = view.findViewById(R.id.AnteriorPagina)
        Filtros = view.findViewById(R.id.Filtros)
        ChipsActivos = view.findViewById(R.id.ChipsFiltrosActivos)

        recyclerView = view.findViewById(R.id.ExplorarRecyclerView)
        recyclerView.layoutManager = GridLayoutManager(context,2)

        search.setOnQueryTextListener(object : androidx.appcompat.widget.SearchView.OnQueryTextListener {
            override fun onQueryTextSubmit(p0: String?): Boolean {
                busquedaEnVivo?.cancel()
                val texto = p0?.trim().orEmpty()
                if (texto.isEmpty()) {
                    Toast.makeText(context, tr("Coloca un caracter valido para la busqueda"), Toast.LENGTH_SHORT).show()
                } else {
                    hideKeyboard()
                    buscarTexto(texto)
                }
                return true
            }

            override fun onQueryTextChange(p0: String?): Boolean {
                val texto = p0?.trim().orEmpty()
                busquedaEnVivo?.cancel()
                if (texto.isEmpty()) {
                    if (BusquedaGeneral.isNotEmpty()) buscarTexto("")
                } else if (modoWeb()) {
                    // Filtros de la web: se le pregunta cuando se deja de escribir un momento
                    if (texto.length >= 2) busquedaEnVivo = viewLifecycleOwner.lifecycleScope.launch {
                        delay(700)
                        buscarTexto(texto)
                    }
                } else if (indice.listo && sePuedeLocal()) {
                    // Búsqueda en vivo (solo cuando es instantánea, sin internet)
                    busquedaEnVivo = viewLifecycleOwner.lifecycleScope.launch {
                        delay(300)
                        buscarTexto(texto)
                    }
                } else if (!indice.listo && texto.length >= 3) {
                    // Webs sin índice (ej. AnimeFLV): se le pregunta a la extensión cuando se deja
                    // de escribir un momento, así no hace falta apretar "buscar"
                    busquedaEnVivo = viewLifecycleOwner.lifecycleScope.launch {
                        delay(800)
                        buscarTexto(texto)
                    }
                }
                return true
            }
        })

        BotonSiguienteExplorar.setOnClickListener {
            if (Pagina < UltimaPagina) { Pagina++; cargar() }
        }
        BotonAnteriorExplorar.setOnClickListener {
            if (Pagina > 1) { Pagina--; cargar() }
        }
        Filtros.setOnClickListener {
            when {
                modoWeb() -> mostrarFiltrosDeLaWeb()
                Diseno.moderno -> mostrarFiltrosModernos()
                else -> mostrarFiltrosClasicos()
            }
        }

        // Índice de búsqueda: se arma en segundo plano (la primera vez tarda unos minutos)
        IndiceAnimes.preparar(requireContext())
        viewLifecycleOwner.lifecycleScope.launch {
            IndiceAnimes.estado.collect { nuevo ->
                val recienListo = nuevo.listo && !indice.listo
                val cambioLista = nuevo.listo && nuevo.animes !== indice.animes
                indice = nuevo
                when {
                    // Si se estaba buscando con el método provisorio, rehacer con el índice completo
                    BusquedaGeneral.isNotEmpty() && (recienListo || cambioLista) -> { Pagina = 1; cargar() }
                    BusquedaGeneral.isNotEmpty() && !nuevo.listo -> actualizarTextoPagina()
                }
            }
        }

        filtrosPendientes?.let { filtros = it; filtrosPendientes = null }
        actualizarBotonFiltros()
        // Primero se averigua si la extensión tiene filtros propios (así la primera carga ya los usa)
        prepararFiltrosDeLaWeb { cargar() }
    }

    override fun onResume() {
        super.onResume()
        // Se cambió la extensión principal mientras Explorar estaba abierto: otros filtros
        val actual = Fuentes.principal()?.id
        if (fuenteDeLosFiltros != null && actual != fuenteDeLosFiltros) {
            fuenteDeLosFiltros = null
            defFiltrosWeb = emptyList()
            filtrosWeb = emptyMap()
            prepararFiltrosDeLaWeb { Pagina = 1; actualizarBotonFiltros(); cargar() }
        }
        // Llegó desde un acceso del Inicio (ej. "Acción")
        filtrosPendientes?.let {
            filtrosPendientes = null
            aplicarFiltros(it)
        }
    }

    private fun buscarTexto(texto: String) {
        if (texto == BusquedaGeneral && texto.isNotEmpty() && indice.listo) return
        BusquedaGeneral = texto
        Pagina = 1
        cargar()
    }

    /** ¿El índice propio puede resolver estos filtros sin preguntarle a jkanime? */
    private fun sePuedeLocal(f: FiltrosBusqueda = filtros): Boolean {
        if (f.soloServidor()) return false
        return listOf(f.genero, f.demografia, f.categoria).filter { it.isNotEmpty() }.all { IndiceGeneros.cubre(it) }
    }

    // ----------------------------------------------------------------------
    // Carga
    // ----------------------------------------------------------------------
    private fun cargar() {
        cargaActual?.cancel()
        otrasWebs?.cancel()
        val busqueda = BusquedaGeneral
        val pagina = Pagina
        val f = filtros

        // 0) La extensión tiene filtros propios: la web busca y filtra (con o sin texto)
        if (modoWeb()) {
            cargarDesdeLaWeb(busqueda, pagina)
            return
        }

        // 1) Búsqueda en el índice propio: instantánea, sin internet
        if (busqueda.isNotEmpty() && indice.listo && sePuedeLocal(f)) {
            mostrarLocales(IndiceAnimes.buscar(indice.animes, busqueda, f), busqueda)
            return
        }

        PaginaActualExplorar.text = tr("Cargando...")
        BotonSiguienteExplorar.isInvisible = true
        BotonAnteriorExplorar.isInvisible = true

        cargaActual = viewLifecycleOwner.lifecycleScope.launch {
            try {
                when {
                    // 2) Directorio de jkanime (sin texto, o una sola letra)
                    busqueda.isEmpty() || busqueda.length == 1 -> {
                        val letra = if (busqueda.length == 1) busqueda.uppercase() else ""
                        val parametros = f.parametrosServidor(pagina, letra)
                        Log.i("EXPLORAR", "directorio?$parametros")
                        val (lista, ultima) = withContext(Dispatchers.IO) { IndiceAnimes.paginaFiltrada(parametros, paciente = false) }
                        if (!isAdded) return@launch
                        // Webs sin directorio (ej. AnimeFLV): sin texto ni filtros se muestran sus recientes
                        if (lista.isEmpty() && busqueda.isEmpty() && f.activos() == 0) {
                            val recientes = withContext(Dispatchers.IO) {
                                try { Fuentes.principal()?.recientes().orEmpty() } catch (e: Throwable) { emptyList() }
                            }
                            if (!isAdded) return@launch
                            UltimaPagina = 1
                            totalServidor = recientes.size
                            resultadosLocales = emptyList()
                            mostrar(recientes.map { r ->
                                Animes_Agregados().apply {
                                    Titulo = r.titulo; Imagen = r.imagen; Estado = estadoLegible(r.estado)
                                    Tipo = r.tipo; Link = r.urlAnime
                                }
                            })
                            if (recientes.isEmpty()) aviso(tr("Escribí el nombre de un anime para buscarlo"))
                            return@launch
                        }
                        UltimaPagina = ultima
                        totalServidor = if (ultima == 1) lista.size else -1
                        resultadosLocales = emptyList()
                        mostrar(lista.map { aAgregado(it) })
                        if (lista.isEmpty()) aviso(tr("No se encontraron animes con esos filtros"))
                    }
                    // 3) Texto + año/temporada (o géneros todavía sin descargar): páginas filtradas de jkanime
                    indice.listo -> {
                        val lista = withContext(Dispatchers.IO) { paginasFiltradas(f) }
                        if (!isAdded) return@launch
                        val sinServidor = f.copy(genero = "", demografia = "", categoria = "", anio = "", temporada = "")
                        mostrarLocales(IndiceAnimes.buscar(lista, busqueda, sinServidor), busqueda)
                    }
                    // 4) Índice todavía armándose: búsqueda básica de jkanime
                    else -> {
                        val lista = withContext(Dispatchers.IO) { busquedaBasica(busqueda) }
                        if (!isAdded) return@launch
                        UltimaPagina = 1
                        totalServidor = -1
                        resultadosLocales = emptyList()
                        mostrar(lista)
                        if (lista.isEmpty() && !buscarEnOtrasWebs(busqueda)) aviso(tr("No se encontraron animes"))
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Log.e("EXPLORAR", "Error cargando animes", e)
                if (!isAdded) return@launch
                val limitado = e is HttpStatusException && e.statusCode == 429
                PaginaActualExplorar.text = if (limitado) tr("Esperá un momento") else tr("Sin conexión")
                aviso(if (limitado) tr("La web está limitando los pedidos. Probá de nuevo en un minuto.")
                      else tr("No se pudo cargar. Revisá tu conexión e intentá de nuevo."), largo = true)
            }
        }
    }

    private fun mostrarLocales(lista: List<IndiceAnimes.Anime>, busqueda: String) {
        resultadosLocales = lista
        totalServidor = -1
        UltimaPagina = ((lista.size + POR_PAGINA - 1) / POR_PAGINA).coerceAtLeast(1)
        if (Pagina > UltimaPagina) Pagina = UltimaPagina
        val desde = ((Pagina - 1) * POR_PAGINA).coerceAtMost(lista.size)
        val pag = lista.subList(desde, (desde + POR_PAGINA).coerceAtMost(lista.size))
        mostrar(pag.map { aAgregado(it) })
        if (lista.isEmpty() && !buscarEnOtrasWebs(busqueda)) aviso(tr("No hay animes que coincidan con \"{0}\"", busqueda))
    }

    /**
     * No está en la web principal: se busca en las otras con extensión y se muestra dónde está.
     * Devuelve false si no hay dónde buscar (o si hay filtros puestos: ahí puede estar, pero no con esos filtros).
     */
    private fun buscarEnOtrasWebs(texto: String): Boolean {
        val principal = Fuentes.principal() ?: return false
        val otras = Fuentes.todas.filter { it.id != principal.id }
        val conFiltros = if (modoWeb()) filtrosWeb.isNotEmpty() else filtros.activos() > 0
        if (otras.isEmpty() || conFiltros || texto.length < 3 || view == null) return false
        otrasWebs?.cancel()
        otrasWebs = viewLifecycleOwner.lifecycleScope.launch {
            PaginaActualExplorar.text = tr("No está en {0}. Buscando en otras webs…", principal.nombre)
            val porWeb = coroutineScope {
                otras.map { f -> async(Dispatchers.IO) {
                    f to try { f.buscar(texto) } catch (e: Throwable) {
                        Log.w("EXPLORAR", "No se pudo buscar en ${f.nombre}: ${e.message}")
                        emptyList<ResultadoBusqueda>()
                    }
                } }.awaitAll()
            }.filter { it.second.isNotEmpty() }
            if (!isAdded || BusquedaGeneral != texto) return@launch
            if (porWeb.isEmpty()) {
                PaginaActualExplorar.text = tr("Sin resultados")
                aviso(tr("No está en ninguna de tus webs"))
                return@launch
            }
            UltimaPagina = 1
            Pagina = 1
            mostrar(porWeb.flatMap { (f, l) -> l.take(12).map { r -> aAgregadoDe(r).apply { Estado = "En ${f.nombre}" } } })
            PaginaActualExplorar.text = "En ${porWeb.joinToString(", ") { it.first.nombre }}"
            aviso(tr("No está en {0}, pero sí en {1}", principal.nombre, porWeb.joinToString(tr(" y en ")) { it.first.nombre }), largo = true)
        }
        return true
    }

    private fun aviso(texto: String, largo: Boolean = false) {
        view?.let { Snackbar.make(it, texto, if (largo) Snackbar.LENGTH_LONG else Snackbar.LENGTH_SHORT).show() }
    }

    private fun mostrar(lista: List<Animes_Agregados>) {
        recyclerView.adapter = RecyclerView_Agregados(requireContext(), lista)
        recyclerView.scrollToPosition(0)
        // INVISIBLE (no GONE) para que el texto quede siempre centrado
        BotonAnteriorExplorar.isInvisible = Pagina <= 1
        BotonSiguienteExplorar.isInvisible = Pagina >= UltimaPagina
        actualizarTextoPagina()
    }

    private fun actualizarTextoPagina() {
        val base = tr("Página {0} de {1}", Pagina, UltimaPagina)
        fun conTotal(n: Int) = tr("{0} · {1} resultado{2}", base, n, if (n == 1) "" else "s")
        PaginaActualExplorar.text = when {
            modoWeb() -> base
            BusquedaGeneral.length > 1 && !indice.listo ->
                if (indice.error) tr("Búsqueda básica") else tr("Preparando búsqueda completa {0}%", indice.progreso)
            BusquedaGeneral.isNotEmpty() && indice.listo -> conTotal(resultadosLocales.size)
            totalServidor >= 0 -> conTotal(totalServidor)
            else -> base
        }
    }

    /**
     * Todas las páginas de jkanime con los filtros (hasta 15), para buscar el texto dentro.
     * Se usa con año/temporada, o con un género que todavía no se descargó.
     */
    private suspend fun paginasFiltradas(f: FiltrosBusqueda): List<IndiceAnimes.Anime> {
        val base = f.copy(orden = "recientes")
        val clave = base.parametrosServidor(0)
        cacheServidor[clave]?.let { return it }
        val todo = mutableListOf<IndiceAnimes.Anime>()
        var p = 1
        var ultima: Int
        do {
            val (lista, u) = IndiceAnimes.paginaFiltrada(base.parametrosServidor(p), paciente = false)
            todo += lista
            ultima = u
            val pagActual = p
            withContext(Dispatchers.Main) {
                if (isAdded) PaginaActualExplorar.text = tr("Buscando… {0} de {1}", pagActual, minOf(ultima, MAX_PAGINAS_SERVIDOR))
            }
            p++
            if (p <= ultima && p <= MAX_PAGINAS_SERVIDOR) delay(1200)
        } while (p <= ultima && p <= MAX_PAGINAS_SERVIDOR)
        cacheServidor[clave] = todo
        return todo
    }

    /** Búsqueda de la extensión principal (Fuente.buscar). Se usa mientras se arma el índice. */
    private fun busquedaBasica(texto: String): List<Animes_Agregados> {
        val fuente = Fuentes.principal() ?: return emptyList()
        return fuente.buscar(texto).map { r ->
            Animes_Agregados().apply {
                Titulo = r.titulo
                Imagen = r.imagen
                Estado = estadoLegible(r.estado)
                Tipo = r.tipo
                Link = r.urlAnime
            }
        }.filter { cumpleFiltros(it) }
    }

    private fun cumpleFiltros(a: Animes_Agregados): Boolean {
        val tipoOk = when (filtros.tipo) {
            "animes" -> a.Tipo.equals("Serie", true)
            "peliculas" -> a.Tipo.startsWith("Pel", true)
            "ovas" -> a.Tipo.equals("OVA", true)
            "onas" -> a.Tipo.equals("ONA", true)
            "especiales" -> a.Tipo.startsWith("Especial", true)
            else -> true
        }
        val estadoOk = when (filtros.estado) {
            "emision" -> a.Estado.contains("emisi", true)
            "finalizados" -> a.Estado.contains("Finalizado", true)
            else -> true
        }
        return tipoOk && estadoOk
    }

    private fun aAgregado(a: IndiceAnimes.Anime) = Animes_Agregados().apply {
        Titulo = a.titulo
        Imagen = a.imagen
        Estado = estadoLegible(a.estado)
        Tipo = a.tipo
        Link = a.url
    }

    private fun estadoLegible(estado: String): String = when {
        estado.contains("Concluido", ignoreCase = true) -> tr("Finalizado")
        estado.contains("emision", ignoreCase = true) -> tr("En emisión")
        estado.contains("Por estrenar", ignoreCase = true) -> tr("Por estrenar")
        else -> estado
    }

    // ----------------------------------------------------------------------
    // Filtros
    // ----------------------------------------------------------------------
    private fun aplicarFiltros(nuevos: FiltrosBusqueda) {
        filtros = nuevos
        // Con filtros de la web, los de siempre (ej. el acceso "Acción" del Inicio) se traducen
        if (modoWeb()) filtrosWeb = traducirAFiltrosWeb(nuevos)
        Pagina = 1
        if (view == null) return
        actualizarBotonFiltros()
        cargar()
    }

    private fun actualizarBotonFiltros() {
        if (modoWeb()) { actualizarBotonFiltrosWeb(); return }
        val activos = filtros.activos()
        Filtros.text = if (activos == 0) tr("Filtros") else tr("Filtros ({0})", activos)

        // Chips con los filtros puestos; la X saca ese filtro
        val grupo = ChipsActivos ?: return
        grupo.removeAllViews()
        filtros.resumen().forEach { (clave, texto) ->
            grupo.addView(Chip(requireContext()).apply {
                text = texto
                isCloseIconVisible = true
                chipBackgroundColor = android.content.res.ColorStateList.valueOf(com.duwongsoftware.NyAnime.Utiles.Tema.acento(context))
                setTextColor(ContextCompat.getColor(context, R.color.white))
                closeIconTint = ContextCompat.getColorStateList(context, R.color.white)
                chipStrokeWidth = 0f
                setOnCloseIconClickListener { aplicarFiltros(filtros.sin(clave)) }
                setOnClickListener { mostrarFiltrosModernos() }
            })
        }
    }

    /** Diseño moderno: panel desde abajo con todas las opciones del directorio. */
    private fun mostrarFiltrosModernos() {
        val ctx = requireContext()
        val densidad = resources.displayMetrics.density
        val panel = BottomSheetDialog(ctx)
        val vista = layoutInflater.inflate(R.layout.bottom_sheet_filtros_moderno, null)
        panel.setContentView(vista)
        // Fondo transparente para que se vean las esquinas redondeadas; ocupa el 85 % de la pantalla
        (vista.parent as? View)?.setBackgroundColor(android.graphics.Color.TRANSPARENT)
        vista.layoutParams?.let {
            it.height = (resources.displayMetrics.heightPixels * 0.85).toInt()
            vista.layoutParams = it
        }
        panel.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        panel.behavior.skipCollapsed = true

        val contenedor = vista.findViewById<LinearLayout>(R.id.ContenedorFiltros)
        val botonAplicar = vista.findViewById<MaterialButton>(R.id.AplicarFiltros)
        val aviso = vista.findViewById<TextView>(R.id.AvisoFiltros)
        var borrador = filtros

        // Cuántos resultados va a haber (solo si se puede calcular al instante)
        fun actualizarConteo() {
            botonAplicar.text = if (BusquedaGeneral.isNotEmpty() && indice.listo && sePuedeLocal(borrador)) {
                val n = IndiceAnimes.buscar(indice.animes, BusquedaGeneral, borrador).size
                if (n == 0) tr("Sin resultados") else tr("Ver {0} resultado{1}", n, if (n == 1) "" else "s")
            } else tr("Ver resultados")
        }

        val generos = IndiceGeneros.estado.value
        if (BusquedaGeneral.isNotEmpty() && !generos.completo) {
            aviso.isVisible = true
            aviso.text = tr("Preparando los géneros para combinarlos al instante con tu búsqueda ") +
                tr("({0}%, solo con Wi-Fi). Mientras tanto se buscan en las páginas de jkanime.", generos.progreso)
        }

        /** Una sección: título + chips de opción única. */
        fun seccion(titulo: String, opciones: List<Pair<String, String>>, actual: String,
                    unaLinea: Boolean = false, alElegir: (String) -> FiltrosBusqueda) {
            contenedor.addView(TextView(ctx).apply {
                text = titulo.uppercase()
                alpha = 0.6f
                letterSpacing = 0.08f
                textSize = 12f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setTextColor(ContextCompat.getColor(ctx, R.color.color_text_primary))
                setPadding(0, (20 * densidad).toInt(), 0, (8 * densidad).toInt())
            })
            val grupo = ChipGroup(ctx).apply {
                isSingleSelection = true
                isSelectionRequired = opciones.any { it.first.isEmpty() }
                chipSpacingHorizontal = (8 * densidad).toInt()
                isSingleLine = unaLinea
            }
            val valores = HashMap<Int, String>()
            opciones.forEach { (valor, texto) ->
                val chip = Chip(ctx).apply {
                    id = View.generateViewId()
                    text = texto
                    isCheckable = true
                    isCheckedIconVisible = false
                    chipBackgroundColor = ContextCompat.getColorStateList(ctx, R.color.chip_fondo_moderno)
                    setTextColor(ContextCompat.getColorStateList(ctx, R.color.chip_texto_moderno))
                    chipStrokeWidth = 0f
                }
                valores[chip.id] = valor
                grupo.addView(chip)
                if (valor == actual) chip.isChecked = true
            }
            grupo.setOnCheckedStateChangeListener { g, _ ->
                borrador = alElegir(valores[g.checkedChipId] ?: "")
                actualizarConteo()
            }
            if (unaLinea) {
                contenedor.addView(HorizontalScrollView(ctx).apply {
                    isHorizontalScrollBarEnabled = false
                    addView(grupo)
                })
            } else contenedor.addView(grupo)
        }

        // Demografías y "Latino" tienen su propia sección, no se repiten en Géneros
        val aparte = setOf("shounen", "seinen", "shoujo", "josei", "nios", "latino")

        fun armar() {
            contenedor.removeAllViews()
            val f = borrador
            seccion(tr("Ordenar por"), Catalogo.ORDENES, f.orden) { borrador.copy(orden = it.ifEmpty { "recientes" }) }
            seccion(tr("Tipo"), Catalogo.TIPOS, f.tipo) { borrador.copy(tipo = it) }
            seccion(tr("Estado"), Catalogo.ESTADOS, f.estado) { borrador.copy(estado = it) }
            seccion(tr("Género"), Catalogo.GENEROS.filter { it.first !in aparte }, f.genero) { borrador.copy(genero = it) }
            seccion(tr("Demografía"), Catalogo.DEMOGRAFIAS, f.demografia) { borrador.copy(demografia = it) }
            seccion(tr("Idioma / origen"), Catalogo.CATEGORIAS, f.categoria) { borrador.copy(categoria = it) }
            seccion(tr("Año"), listOf("" to tr("Todos")) + Catalogo.anios().map { it to it }, f.anio, unaLinea = true) { borrador.copy(anio = it) }
            seccion(tr("Temporada"), Catalogo.TEMPORADAS, f.temporada) { borrador.copy(temporada = it) }
            actualizarConteo()
        }
        armar()

        vista.findViewById<MaterialButton>(R.id.LimpiarFiltros).setOnClickListener {
            borrador = FiltrosBusqueda()
            armar()
        }
        botonAplicar.setOnClickListener {
            aplicarFiltros(borrador)
            panel.dismiss()
        }
        panel.show()
    }

    /** Diseño clásico: el diálogo original (custom_alert_dialog.xml), con sus opciones de siempre. */
    private fun mostrarFiltrosClasicos() {
        val builder = AlertDialog.Builder(requireContext()).create()
        val customview = layoutInflater.inflate(R.layout.custom_alert_dialog,null)

        val OrdenarNombres = customview.findViewById<RadioButton>(R.id.NombreOrdenar)
        val OrdenarFechas = customview.findViewById<RadioButton>(R.id.FechaOrdenar)
        val TodoTipo = customview.findViewById<RadioButton>(R.id.TodoTipo)
        val AnimesTipo = customview.findViewById<RadioButton>(R.id.AnimesTipo)
        val PeliculasTipo = customview.findViewById<RadioButton>(R.id.PeliculasTipo)
        val EspecialesTipo = customview.findViewById<RadioButton>(R.id.EspecialesTipo)
        val OvasTipo = customview.findViewById<RadioButton>(R.id.OvasTipo)
        val OnasTipo = customview.findViewById<RadioButton>(R.id.OnasTipo)
        val AmbosEmisionConcluidos = customview.findViewById<RadioButton>(R.id.AmbosEmisionConcluidos)
        val Emision = customview.findViewById<RadioButton>(R.id.Emision)
        val Concluidos = customview.findViewById<RadioButton>(R.id.Concluidos)
        val buscar = customview.findViewById<Button>(R.id.BuscarButton)

        if (filtros.orden == "az") OrdenarNombres.isChecked = true else OrdenarFechas.isChecked = true
        when (filtros.tipo) {
            "animes" -> AnimesTipo.isChecked = true
            "peliculas" -> PeliculasTipo.isChecked = true
            "especiales" -> EspecialesTipo.isChecked = true
            "ovas" -> OvasTipo.isChecked = true
            "onas" -> OnasTipo.isChecked = true
            else -> TodoTipo.isChecked = true
        }
        when (filtros.estado) {
            "emision" -> Emision.isChecked = true
            "finalizados" -> Concluidos.isChecked = true
            else -> AmbosEmisionConcluidos.isChecked = true
        }

        buscar.setOnClickListener {
            aplicarFiltros(filtros.copy(
                orden = if (OrdenarNombres.isChecked) "az" else "recientes",
                tipo = when {
                    AnimesTipo.isChecked -> "animes"
                    PeliculasTipo.isChecked -> "peliculas"
                    EspecialesTipo.isChecked -> "especiales"
                    OvasTipo.isChecked -> "ovas"
                    OnasTipo.isChecked -> "onas"
                    else -> ""
                },
                estado = when {
                    Emision.isChecked -> "emision"
                    Concluidos.isChecked -> "finalizados"
                    else -> ""
                }
            ))
            builder.dismiss()
        }
        builder.setView(customview)
        builder.setCanceledOnTouchOutside(true)
        builder.show()
    }

    // ----------------------------------------------------------------------
    // Filtros propios de la web (extensiones con FuenteConFiltros)
    // ----------------------------------------------------------------------

    /** ¿La extensión activa tiene filtros propios (y ya se cargaron)? */
    private fun modoWeb(): Boolean =
        defFiltrosWeb.isNotEmpty() && Fuentes.principal() is FuenteConFiltros

    /** Pide a la extensión sus filtros (una vez por extensión) y después sigue con [despues]. */
    private fun prepararFiltrosDeLaWeb(despues: () -> Unit) {
        val fuente = Fuentes.principal()
        val conFiltros = fuente as? FuenteConFiltros
        if (fuente == null || conFiltros == null) {
            defFiltrosWeb = emptyList()
            fuenteDeLosFiltros = fuente?.id
            despues()
            return
        }
        if (fuente.id == fuenteDeLosFiltros && defFiltrosWeb.isNotEmpty()) { despues(); return }
        viewLifecycleOwner.lifecycleScope.launch {
            val def = withContext(Dispatchers.IO) {
                try { conFiltros.filtros() } catch (e: Throwable) {
                    Log.e("EXPLORAR", "${fuente.nombre} no pudo dar sus filtros", e); emptyList()
                }
            }
            if (!isAdded) return@launch
            defFiltrosWeb = def
            fuenteDeLosFiltros = fuente.id
            // Si llegó con un filtro del Inicio (ej. "Acción"), se traduce a los de la web
            filtrosWeb = if (def.isNotEmpty() && filtros.activos() > 0) traducirAFiltrosWeb(filtros) else emptyMap()
            actualizarBotonFiltros()
            despues()
        }
    }

    /** Busca en la web con el texto, los filtros elegidos y la página. */
    private fun cargarDesdeLaWeb(busqueda: String, pagina: Int) {
        val fuente = Fuentes.principal() as? FuenteConFiltros ?: return
        val elegidos = filtrosWeb
        PaginaActualExplorar.text = tr("Cargando...")
        BotonSiguienteExplorar.isInvisible = true
        BotonAnteriorExplorar.isInvisible = true
        cargaActual = viewLifecycleOwner.lifecycleScope.launch {
            try {
                Log.i("EXPLORAR", "web: \"$busqueda\" $elegidos página $pagina")
                val r = withContext(Dispatchers.IO) { fuente.buscarConFiltros(busqueda, elegidos, pagina) }
                if (!isAdded) return@launch
                UltimaPagina = r.ultimaPagina.coerceAtLeast(pagina)
                totalServidor = -1
                resultadosLocales = emptyList()
                mostrar(r.animes.map { aAgregadoDe(it) })
                if (r.animes.isEmpty() && !(pagina == 1 && buscarEnOtrasWebs(busqueda))) aviso(
                    if (busqueda.isEmpty() && elegidos.isEmpty()) tr("La web no devolvió animes")
                    else tr("No se encontraron animes con esa búsqueda y filtros"))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Log.e("EXPLORAR", "Error buscando en la web", e)
                if (!isAdded) return@launch
                val limitado = e is HttpStatusException && e.statusCode == 429
                PaginaActualExplorar.text = if (limitado) tr("Esperá un momento") else tr("Sin conexión")
                aviso(if (limitado) tr("La web está limitando los pedidos. Probá de nuevo en un minuto.")
                      else tr("No se pudo cargar. Revisá tu conexión e intentá de nuevo."), largo = true)
            }
        }
    }

    private fun aAgregadoDe(r: ResultadoBusqueda) = Animes_Agregados().apply {
        Titulo = r.titulo
        Imagen = r.imagen
        Estado = estadoLegible(r.estado)
        Tipo = r.tipo
        Link = r.urlAnime
    }

    /**
     * Los filtros de siempre (los del Inicio, ej. género "accion") a los de la web:
     * se busca una opción con el mismo valor o el mismo nombre.
     */
    private fun traducirAFiltrosWeb(f: FiltrosBusqueda): Map<String, List<String>> {
        fun normal(t: String) = java.text.Normalizer.normalize(t, java.text.Normalizer.Form.NFD)
            .replace(Regex("\\p{M}"), "").lowercase().trim()
        val buscados = listOf(f.genero, f.demografia).filter { it.isNotEmpty() }
            .flatMap { listOf(normal(it), normal(it.replace('-', ' ')), normal(Catalogo.nombre(Catalogo.GENEROS, it))) }
        val r = mutableMapOf<String, List<String>>()
        for (def in defFiltrosWeb) {
            val elegidas = def.opciones.filter { o -> normal(o.valor) in buscados || normal(o.nombre) in buscados }
                .map { it.valor }
            if (elegidas.isNotEmpty()) r[def.clave] = if (def.multiple) elegidas else elegidas.take(1)
        }
        return r
    }

    /** Valores elegidos que cuentan como filtro (el valor por defecto de un orden no cuenta). */
    private fun elegidosVisibles(): List<Triple<FiltroFuente, String, String>> =
        defFiltrosWeb.flatMap { def ->
            filtrosWeb[def.clave].orEmpty().filter { it.isNotEmpty() && it != def.porDefecto }.map { valor ->
                Triple(def, valor, def.opciones.firstOrNull { it.valor == valor }?.nombre ?: valor)
            }
        }

    private fun actualizarBotonFiltrosWeb() {
        val elegidos = elegidosVisibles()
        Filtros.text = if (elegidos.isEmpty()) tr("Filtros") else tr("Filtros ({0})", elegidos.size)
        val grupo = ChipsActivos ?: return
        grupo.removeAllViews()
        elegidos.forEach { (def, valor, nombre) ->
            grupo.addView(Chip(requireContext()).apply {
                text = nombre
                isCloseIconVisible = true
                chipBackgroundColor = android.content.res.ColorStateList.valueOf(com.duwongsoftware.NyAnime.Utiles.Tema.acento(context))
                setTextColor(ContextCompat.getColor(context, R.color.white))
                closeIconTint = ContextCompat.getColorStateList(context, R.color.white)
                chipStrokeWidth = 0f
                setOnCloseIconClickListener {
                    val resto = filtrosWeb[def.clave].orEmpty() - valor
                    filtrosWeb = if (resto.isEmpty()) filtrosWeb - def.clave else filtrosWeb + (def.clave to resto)
                    Pagina = 1
                    actualizarBotonFiltros()
                    cargar()
                }
                setOnClickListener { mostrarFiltrosDeLaWeb() }
            })
        }
    }

    /** Panel desde abajo armado con los filtros que declara la extensión. */
    private fun mostrarFiltrosDeLaWeb() {
        val ctx = requireContext()
        val densidad = resources.displayMetrics.density
        val panel = BottomSheetDialog(ctx)
        val vista = layoutInflater.inflate(R.layout.bottom_sheet_filtros_moderno, null)
        panel.setContentView(vista)
        (vista.parent as? View)?.setBackgroundColor(android.graphics.Color.TRANSPARENT)
        vista.layoutParams?.let {
            it.height = (resources.displayMetrics.heightPixels * 0.85).toInt()
            vista.layoutParams = it
        }
        panel.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        panel.behavior.skipCollapsed = true

        val contenedor = vista.findViewById<LinearLayout>(R.id.ContenedorFiltros)
        val botonAplicar = vista.findViewById<MaterialButton>(R.id.AplicarFiltros)
        vista.findViewById<TextView>(R.id.AvisoFiltros)?.apply {
            isVisible = true
            text = tr("Filtros de {0}: se combinan con lo que escribas.", Fuentes.principal()?.nombre ?: tr("la web"))
        }
        botonAplicar.text = tr("Ver resultados")
        val borrador = filtrosWeb.toMutableMap()

        fun seccion(def: FiltroFuente) {
            contenedor.addView(TextView(ctx).apply {
                text = (def.titulo + if (def.multiple) tr(" (podés elegir varios)") else "").uppercase()
                alpha = 0.6f
                letterSpacing = 0.08f
                textSize = 12f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setTextColor(ContextCompat.getColor(ctx, R.color.color_text_primary))
                setPadding(0, (20 * densidad).toInt(), 0, (8 * densidad).toInt())
            })
            // Las de opción única sin valor por defecto llevan "Todos" para poder sacarlas
            val opciones = if (!def.multiple && def.porDefecto.isEmpty())
                listOf("" to tr("Todos")) + def.opciones.map { it.valor to it.nombre }
            else def.opciones.map { it.valor to it.nombre }
            val actuales = borrador[def.clave].orEmpty().ifEmpty {
                if (def.multiple) emptyList() else listOf(def.porDefecto)
            }
            val grupo = ChipGroup(ctx).apply {
                isSingleSelection = !def.multiple
                isSelectionRequired = !def.multiple
                chipSpacingHorizontal = (8 * densidad).toInt()
                isSingleLine = def.enUnaLinea
            }
            val valores = HashMap<Int, String>()
            opciones.forEach { (valor, nombre) ->
                val chip = Chip(ctx).apply {
                    id = View.generateViewId()
                    text = nombre
                    isCheckable = true
                    isCheckedIconVisible = def.multiple
                    chipBackgroundColor = ContextCompat.getColorStateList(ctx, R.color.chip_fondo_moderno)
                    setTextColor(ContextCompat.getColorStateList(ctx, R.color.chip_texto_moderno))
                    chipStrokeWidth = 0f
                }
                valores[chip.id] = valor
                grupo.addView(chip)
                if (valor in actuales) chip.isChecked = true
            }
            grupo.setOnCheckedStateChangeListener { _, ids ->
                val elegidos = ids.mapNotNull { valores[it] }.filter { it.isNotEmpty() && it != def.porDefecto }
                if (elegidos.isEmpty()) borrador.remove(def.clave) else borrador[def.clave] = elegidos
            }
            if (def.enUnaLinea) {
                contenedor.addView(HorizontalScrollView(ctx).apply {
                    isHorizontalScrollBarEnabled = false
                    addView(grupo)
                })
            } else contenedor.addView(grupo)
        }

        fun armar() {
            contenedor.removeAllViews()
            defFiltrosWeb.forEach { seccion(it) }
        }
        armar()

        vista.findViewById<MaterialButton>(R.id.LimpiarFiltros).setOnClickListener {
            borrador.clear()
            armar()
        }
        botonAplicar.setOnClickListener {
            filtrosWeb = borrador.toMap()
            Pagina = 1
            actualizarBotonFiltros()
            cargar()
            panel.dismiss()
        }
        panel.show()
    }

    fun Context.hideKeyboard(view: View) {
        val inputMethodManager = getSystemService(Activity.INPUT_METHOD_SERVICE) as InputMethodManager
        inputMethodManager.hideSoftInputFromWindow(view.windowToken, 0)
    }
    fun ExploreFragment.hideKeyboard() {
        view.let {
            if (it != null) {
                activity?.hideKeyboard(it)
            }
        }
    }
}
