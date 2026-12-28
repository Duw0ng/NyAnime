package com.duwongsoftware.NyAnime.Fragmentos

import com.duwongsoftware.NyAnime.Clases.Persistencia.Historial.HistorialEntity
import com.duwongsoftware.NyAnime.Actividades.Animes_Info_Activity
import com.duwongsoftware.NyAnime.Actividades.VideoExtractor
import com.duwongsoftware.NyAnime.Utiles.Fuentes.EstadoWebs
import com.duwongsoftware.NyAnime.Utiles.Fuentes.Fuentes
import com.duwongsoftware.nyanime.api.EstadoWeb
import com.duwongsoftware.NyAnime.Utiles.Diseno
import android.os.Bundle
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.PagerSnapHelper
import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.RecyclerView.SCROLL_STATE_DRAGGING
import androidx.recyclerview.widget.RecyclerView.SCROLL_STATE_IDLE
import com.duwongsoftware.NyAnime.Adaptadores.Recyclers.RecyclerView_Agregados
import com.duwongsoftware.NyAnime.Adaptadores.Recyclers.RecyclerView_Destacados
import com.duwongsoftware.NyAnime.Adaptadores.Recyclers.RecyclerView_Programacion
import com.duwongsoftware.NyAnime.Clases.Animes_Agregados
import com.duwongsoftware.NyAnime.Clases.Animes_Programados
import com.duwongsoftware.NyAnime.MainActivity
import com.duwongsoftware.NyAnime.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jsoup.Jsoup
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.viewpager2.widget.ViewPager2
import com.duwongsoftware.NyAnime.Adaptadores.Recyclers.RecyclerView_Tarjetas
import com.duwongsoftware.NyAnime.Adaptadores.Recyclers.Tarjeta
import com.duwongsoftware.NyAnime.Utiles.Catalogo
import com.duwongsoftware.NyAnime.Utiles.FiltrosBusqueda
import com.duwongsoftware.NyAnime.Utiles.IndiceAnimes
import com.duwongsoftware.NyAnime.Utiles.IndiceGeneros
import com.duwongsoftware.NyAnime.Utiles.PerfilUsuario
import com.duwongsoftware.NyAnime.Utiles.Recomendador
import com.duwongsoftware.NyAnime.inicio.RoomInicio
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

class HomeFragment : Fragment() {

    companion object{
        var Status =""
        /** Archivo donde ExoPlayerActivity guarda el minuto visto (Activity.getPreferences usa este nombre). */
        private const val PREFS_REPRODUCTOR = "Actividades.ExoPlayerActivity"
    }
    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        // Inflate the layout for this fragment
        return inflater.inflate(Diseno.layout(R.layout.new_home_menu, R.layout.new_home_menu_moderno), container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val RecyclerView_Programacion = view.findViewById<RecyclerView>(R.id.Recycler_Programados)
        RecyclerView_Programacion.layoutManager = GridLayoutManager(context,1,
            GridLayoutManager.HORIZONTAL,false)
        var Lista_Programados = listOf<Animes_Programados>()


        val RecyclerView_Destacados = view.findViewById<RecyclerView>(R.id.Recycler_Destacados)
        RecyclerView_Destacados.layoutManager = GridLayoutManager(context,1,
            GridLayoutManager.HORIZONTAL,false)
        var Lista_Destacados = listOf<Animes_Programados>()

        val RecyclerView_Agregados = view.findViewById<RecyclerView>(R.id.Recycler_Agregados)
        RecyclerView_Agregados.layoutManager = GridLayoutManager(context,2,
            GridLayoutManager.VERTICAL,false)
        var Lista_Agregados = listOf<Animes_Agregados>()
        lifecycleScope.launch(Dispatchers.Default) {

            // Programación, destacados y agregados salen de la extensión principal
            val fuente = Fuentes.principal()
            if (fuente == null) {
                withContext(Dispatchers.Main) {
                    context?.let { Toast.makeText(it, "No hay ninguna extensión activa.", Toast.LENGTH_LONG).show() }
                }
                return@launch
            }
            fun <T> seccion(nombre: String, pedido: () -> List<T>): List<T> = try {
                pedido()
            } catch (e: Throwable) {
                Log.e("HomeFragment", "No se pudo cargar $nombre de ${fuente.nombre}", e)
                emptyList()
            }
            val horario = seccion("el horario") { fuente.horario() }
            val destacados = seccion("los destacados") { fuente.destacados() }
            val recientes = seccion("los recientes") { fuente.recientes() }
            if (horario.isEmpty() && destacados.isEmpty() && recientes.isEmpty()) {
                // Sin internet o con la web caída: antes la app se cerraba, ahora avisa
                withContext(Dispatchers.Main) {
                    context?.let { Toast.makeText(it, "No se pudo cargar ${fuente.nombre}. Averiguando qué pasa…", Toast.LENGTH_LONG).show() }
                }
                explicarFalla(fuente)
            }
            Lista_Programados = horario.map { e ->
                Animes_Programados().apply {
                    Titulo = e.titulo; Imagen = e.imagen; Episodio = e.episodio; Estreno = e.cuando; Link = e.url
                }
            }
            Lista_Destacados = destacados.map { r ->
                Animes_Programados().apply { Titulo = r.titulo; Imagen = r.imagen; Link = r.urlAnime }
            }
            Lista_Agregados = recientes.map { r ->
                Animes_Agregados().apply {
                    Titulo = r.titulo; Imagen = r.imagen; Estado = r.estado; Tipo = r.tipo; Link = r.urlAnime
                }
            }
            launch(Dispatchers.Main){
                // Log.i("PROGRAMADOS_LISTA_TOTAL",Lista_Programados.size.toString())
                RecyclerView_Destacados.adapter = RecyclerView_Destacados(requireContext(),Lista_Destacados)
                // En el diseño moderno las tarjetas son angostas: deslizamiento libre (el centrado
                // no dejaba ver bien el primero ni el último). En el clásico se mantiene.
                if (!Diseno.moderno) PagerSnapHelper().attachToRecyclerView(RecyclerView_Destacados)

                RecyclerView_Programacion.adapter = RecyclerView_Programacion(requireContext(),Lista_Programados)
                if (!Diseno.moderno) PagerSnapHelper().attachToRecyclerView(RecyclerView_Programacion)

                RecyclerView_Agregados.adapter = RecyclerView_Agregados(requireContext(),
                    Lista_Agregados
                )
            }
        }

        // Secciones nuevas (solo existen en el diseño moderno)
        if (view.findViewById<View>(R.id.SeccionParaVos) != null) iniciarSeccionesPersonales(view)
    }

    /** Prueba la web en segundo plano y cuenta qué le pasa: si es la conexión, la web o la extensión. */
    private fun explicarFalla(fuente: com.duwongsoftware.nyanime.api.Fuente) {
        val antes = EstadoWebs.estados.value[fuente.id]
        EstadoWebs.sospecha(fuente)
        lifecycleScope.launch {
            // Si se probó hace poco, sirve ese resultado
            val d = EstadoWebs.problema(fuente.id) ?: withTimeoutOrNull(120_000) {
                EstadoWebs.estados.first { it[fuente.id] != null && it[fuente.id] !== antes }[fuente.id]
            } ?: return@launch
            val actividad = activity as? androidx.appcompat.app.AppCompatActivity ?: return@launch
            if (actividad.isFinishing || d.estado == EstadoWeb.ANDA) return@launch
            androidx.appcompat.app.AlertDialog.Builder(actividad, R.style.CustomAlertDialogStyle)
                .setTitle(fuente.nombre)
                .setMessage(d.explicacion(fuente.nombre))
                .setPositiveButton("Aceptar", null)
                .setNeutralButton("Elegir otra web") { _, _ ->
                    startActivity(android.content.Intent(actividad, com.duwongsoftware.NyAnime.Actividades.Ajustes.ExtensionesActivity::class.java))
                }
                .show()
            if (d.estado == EstadoWeb.CAMBIO) com.duwongsoftware.NyAnime.Utiles.Actualizaciones.revisarExtension(actividad,
                com.duwongsoftware.NyAnime.Utiles.Fuentes.Extensiones.instaladas.firstOrNull { e -> e.fuentes.any { it.id == fuente.id } }?.paquete)
        }
    }

    // ======================================================================
    // Continuar viendo · Recomendados · Porque viste · Géneros · Populares
    // ======================================================================
    private var trabajoRecomendaciones: Job? = null
    private var primeraVez = true

    override fun onResume() {
        super.onResume()
        view?.findViewById<View>(R.id.BotonControlPC)?.let { b ->
            b.isVisible = com.duwongsoftware.NyAnime.Actividades.ControlRemotoActivity.vinculado(requireContext())
            b.setOnClickListener { startActivity(android.content.Intent(requireContext(), com.duwongsoftware.NyAnime.Actividades.ControlRemotoActivity::class.java)) }
        }
        // Al volver de ver algo, las recomendaciones y "Continuar viendo" se actualizan
        if (!primeraVez && view?.findViewById<View>(R.id.SeccionParaVos) != null) {
            cargarContinuarViendo()
            recalcularRecomendaciones()
        }
        primeraVez = false
    }

    private fun iniciarSeccionesPersonales(view: View) {
        listOf(R.id.Recycler_Continuar, R.id.Recycler_ParaVos, R.id.Recycler_PorqueViste,
            R.id.Recycler_LoMejor, R.id.Recycler_Populares).forEach { id ->
            view.findViewById<RecyclerView>(id)?.layoutManager =
                LinearLayoutManager(requireContext(), LinearLayoutManager.HORIZONTAL, false)
        }
        view.findViewById<View>(R.id.BotonQueMiro)?.setOnClickListener {
            startActivity(android.content.Intent(requireContext(), com.duwongsoftware.NyAnime.Actividades.QueMiroActivity::class.java))
        }
        mostrarGeneros(emptyList())
        IndiceAnimes.preparar(requireContext())
        cargarContinuarViendo()

        // Llegó algo de la PC: se actualiza "Continuar viendo"
        viewLifecycleOwner.lifecycleScope.launch {
            com.duwongsoftware.NyAnime.Utiles.SincroAndroid.recibidos.collect { if (it > 0) cargarContinuarViendo() }
        }

        // Cuando el índice o los géneros cambian, se recalculan las recomendaciones
        viewLifecycleOwner.lifecycleScope.launch {
            IndiceAnimes.estado.combine(IndiceGeneros.estado) { a, g -> a.listo to g.progreso }
                .collectLatest { (listo, _) ->
                    delay(800)   // espera a que se calme (los géneros avisan seguido mientras se descargan)
                    if (listo) recalcularRecomendaciones()
                }
        }
    }

    /** "Continuar viendo": lo último del historial, un anime por tarjeta. */
    private fun cargarContinuarViendo() {
        val v = view ?: return
        viewLifecycleOwner.lifecycleScope.launch {
            val tarjetas = withContext(Dispatchers.IO) {
                try {
                    val ctx = requireContext().applicationContext
                    val historial = RoomInicio.database_historial.HistorialDao().getAllTasks()
                    val favoritos = RoomInicio.database.FavoritosDao().getAllTasks()
                    // La primera vez se arma el perfil de gustos con lo que ya había en la app
                    PerfilUsuario.importarSiHaceFalta(ctx,
                        favoritos.map { Triple(it.name, it.url, it.img) },
                        historial.sortedBy { it.id }.map { (it.NombreAnime.ifBlank { it.name }) to it.url })
                    val perfil = PerfilUsuario.interacciones(ctx).associateBy { it.slug }
                    // Minuto guardado por el reproductor (getPreferences de ExoPlayerActivity)
                    val minutos = ctx.getSharedPreferences(PREFS_REPRODUCTOR, android.content.Context.MODE_PRIVATE)
                    historial.sortedByDescending { it.id }
                        // Solo episodios de webs con una extensión activa (ej. sin la de jkanime,
                        // lo visto en jkanime no se puede abrir ni reproducir)
                        .filter { Fuentes.sePuedeAbrir(it.url) }
                        .distinctBy { IndiceAnimes.slugDe(it.url) }
                        .take(15)
                        .mapNotNull { h ->
                            val slug = IndiceAnimes.slugDe(h.url)
                            if (slug.isEmpty()) return@mapNotNull null
                            val anime = IndiceAnimes.porUrl(h.url)
                            val nombre = h.NombreAnime.ifBlank { anime?.titulo ?: h.name }
                            val cap = Regex("\\d+").find(h.CapAnime)?.value?.toIntOrNull()
                            val max = h.CapMax.toIntOrNull()
                            val visto = minutos.getLong(h.url, 0L)
                            val duracion = minutos.getLong(h.url + "_dur", 0L)
                            val imagen = perfil[slug]?.imagen?.takeIf { it.isNotBlank() } ?: anime?.imagen.orEmpty()
                            // Link de la ficha: en jkanime se arma con el slug; en otras webs es el que
                            // se guardó al abrir la ficha (perfil). El del episodio NO sirve como ficha.
                            val esJk = h.url.contains("jkanime.net")
                            val ficha = IndiceAnimes.fichaDeSlug(slug)
                                ?: perfil[slug]?.url?.takeIf { Fuentes.sePuedeAbrir(it) }
                                ?: ""

                            when {
                                // Otra web y lo terminó: el link del siguiente no se puede adivinar
                                // (ej. AnimeFLV pone la fecha en el link) -> se abre la ficha para elegirlo
                                !esJk && duracion > 0 && visto == 0L && cap != null -> {
                                    if (max != null && cap >= max) return@mapNotNull null  // serie terminada
                                    if (ficha.isEmpty()) return@mapNotNull null
                                    Tarjeta(nombre, imagen, ficha,
                                        subtitulo = "Siguiente: episodio ${cap + 1}",
                                        etiqueta = "Ep ${cap + 1}", progreso = 0)
                                }
                                // Lo terminó (el reproductor pone 0 al llegar al final) -> ofrecer el siguiente
                                duracion > 0 && visto == 0L && cap != null -> {
                                    if (max != null && cap >= max) return@mapNotNull null  // serie terminada
                                    val siguiente = cap + 1
                                    fun linkDel(n: Int) = "https://jkanime.net/$slug/$n/"
                                    Tarjeta(nombre, imagen, ficha,
                                        subtitulo = "Siguiente: episodio $siguiente",
                                        etiqueta = "Ep $siguiente", progreso = 0,
                                        alTocar = { verEpisodio(nombre, linkDel(siguiente), siguiente, h.CapMax, nuevo = true) })
                                }
                                // A medio ver -> retomar en el minuto exacto
                                visto > 0 -> {
                                    val resta = if (duracion > visto) (duracion - visto) / 60000 else -1
                                    Tarjeta(nombre, imagen, ficha,
                                        subtitulo = when {
                                            resta > 0 -> "Ep ${cap ?: "?"} · quedan $resta min"
                                            resta == 0L -> "Ep ${cap ?: "?"} · menos de 1 min"
                                            else -> "Ep ${cap ?: "?"} · ${visto / 60000} min vistos"
                                        },
                                        etiqueta = cap?.let { "Ep $it" } ?: "",
                                        progreso = if (duracion > 0) (visto * 100 / duracion).toInt().coerceIn(1, 100) else -1,
                                        alTocar = { verEpisodio(nombre, h.url, cap, h.CapMax, nuevo = false) })
                                }
                                // Sin datos de minuto (historial viejo) -> abrir ese episodio desde el principio
                                else -> Tarjeta(nombre, imagen, ficha,
                                    subtitulo = if (cap != null && max != null && max > 0) "Ep $cap de $max" else h.CapAnime,
                                    etiqueta = cap?.let { "Ep $it" } ?: "",
                                    progreso = -1,
                                    alTocar = { verEpisodio(nombre, h.url, cap, h.CapMax, nuevo = false) })
                            }
                        }
                        // El mismo anime visto en dos webs va una sola vez: lo último que se vio
                        .distinctBy { t -> if (t.url.isBlank()) t.titulo else com.duwongsoftware.NyAnime.Utiles.Fuentes.WebPreferida.clave(t.url) }
                        .let { l -> com.duwongsoftware.nyanime.sugerir.Titulos.sinRepetir(l) { it.titulo } }
                } catch (e: Exception) {
                    Log.e("Inicio", "No se pudo leer el historial", e)
                    emptyList()
                }
            }
            if (!isAdded) return@launch
            v.findViewById<View>(R.id.SeccionContinuar)?.isVisible = tarjetas.isNotEmpty()
            v.findViewById<RecyclerView>(R.id.Recycler_Continuar)?.adapter = RecyclerView_Tarjetas(requireContext(), tarjetas)
        }
    }

    /** Abre un episodio directo en el reproductor (el reproductor ofrece seguir desde el minuto guardado). */
    private fun verEpisodio(anime: String, linkEpisodio: String, cap: Int?, capMax: String, nuevo: Boolean) {
        val capTexto = cap?.let { "Capitulo $it" } ?: ""
        if (nuevo) {
            // Se agrega al historial para que la próxima vez "Continuar viendo" siga desde este
            RoomInicio.appScope.launch {
                RoomInicio.database_historial.HistorialDao().addTask(HistorialEntity(
                    name = "$anime $capTexto", url = linkEpisodio, NombreAnime = anime,
                    CapAnime = capTexto, CapMax = capMax))
            }
        }
        VideoExtractor.Descargar = "No"
        VideoExtractor.url = linkEpisodio
        VideoExtractor.CapsMax = capMax
        VideoExtractor.NombreAnime = anime
        VideoExtractor.CapActual = capTexto
        Animes_Info_Activity.TituloSecundario = "$anime $capTexto"
        startActivity(android.content.Intent(requireContext(), VideoExtractor::class.java))
    }

    private fun recalcularRecomendaciones() {
        val v = view ?: return
        val indice = IndiceAnimes.estado.value
        if (!indice.listo) return
        trabajoRecomendaciones?.cancel()
        trabajoRecomendaciones = viewLifecycleOwner.lifecycleScope.launch {
            val r = withContext(Dispatchers.Default) {
                try { Recomendador.calcular(requireContext().applicationContext, indice.animes) }
                catch (e: Exception) { Log.e("Recomendador", "Error calculando", e); null }
            } ?: return@launch
            if (!isAdded) return@launch

            fun fila(seccion: Int, recycler: Int, lista: List<Recomendador.Recomendacion>, ocultable: Boolean) {
                v.findViewById<View>(seccion)?.isVisible = lista.isNotEmpty()
                v.findViewById<RecyclerView>(recycler)?.adapter = RecyclerView_Tarjetas(requireContext(),
                    lista.map { Tarjeta(it.anime.titulo, it.anime.imagen, it.anime.url, subtitulo = it.motivo,
                        etiqueta = tipoCorto(it.anime.tipo), ocultable = ocultable) }
                ) { recalcularRecomendaciones() }
            }

            v.findViewById<TextView>(R.id.TituloParaVos)?.text =
                if (r.personalizado) "Recomendados para vos" else "Para empezar"
            v.findViewById<TextView>(R.id.SubtituloParaVos)?.text =
                if (r.personalizado) "Según lo que ves y tus favoritos · mantené apretado para descartar"
                else "Mirá algo y las recomendaciones se van a ajustar a vos"
            fila(R.id.SeccionParaVos, R.id.Recycler_ParaVos, r.paraVos, ocultable = true)

            v.findViewById<TextView>(R.id.TituloPorqueViste)?.text = "Porque viste ${r.porqueViste?.first ?: ""}"
            fila(R.id.SeccionPorqueViste, R.id.Recycler_PorqueViste, r.porqueViste?.second ?: emptyList(), ocultable = true)

            v.findViewById<TextView>(R.id.TituloLoMejor)?.text = "Lo mejor de ${r.loMejorDe?.first ?: ""}"
            fila(R.id.SeccionLoMejor, R.id.Recycler_LoMejor, r.loMejorDe?.second ?: emptyList(), ocultable = true)

            // El título decía "Populares en JKAnime" fijo: ahora usa la extensión activa
            v.findViewById<TextView>(R.id.TituloPopulares)?.text =
                "Populares en ${Fuentes.principal()?.nombre ?: "la web"}"
            // Si "Para vos" ya son los populares, no se repite la fila
            fila(R.id.SeccionPopulares, R.id.Recycler_Populares, if (r.personalizado) r.populares else emptyList(), ocultable = false)

            mostrarGeneros(r.generosFavoritos)
        }
    }

    private fun tipoCorto(tipo: String) = when {
        tipo.startsWith("Pel", true) -> "Película"
        tipo.equals("Serie", true) -> ""
        else -> tipo
    }

    /** Accesos por género: primero tus favoritos, después los más comunes. */
    private fun mostrarGeneros(favoritos: List<String>) {
        val grupo = view?.findViewById<ChipGroup>(R.id.ChipsGenerosInicio) ?: return
        val base = listOf("accion", "romance", "comedia", "fantasia", "isekai", "sobrenatural",
            "misterio", "deportes", "sci-fi", "drama", "terror", "cosas-de-la-vida")
        val lista = (favoritos + base).distinct().take(14)
        grupo.removeAllViews()
        lista.forEach { slug ->
            grupo.addView(Chip(requireContext()).apply {
                text = Catalogo.nombreGenero(slug)
                chipBackgroundColor = android.content.res.ColorStateList.valueOf(
                    if (slug in favoritos) com.duwongsoftware.NyAnime.Utiles.Tema.acento(context) else com.duwongsoftware.NyAnime.Utiles.Tema.superficie(context))
                setTextColor(ContextCompat.getColor(context, if (slug in favoritos) R.color.white else R.color.color_text_primary))
                chipStrokeWidth = 0f
                setOnClickListener { abrirExplorar(slug) }
            })
        }
    }

    private fun abrirExplorar(slug: String) {
        val demografias = setOf("shounen", "seinen", "shoujo", "josei", "nios")
        ExploreFragment.filtrosPendientes = when (slug) {
            in demografias -> FiltrosBusqueda(demografia = slug, orden = "populares")
            "latino" -> FiltrosBusqueda(categoria = "latino", orden = "populares")
            else -> FiltrosBusqueda(genero = slug, orden = "populares")
        }
        activity?.findViewById<ViewPager2>(R.id.tabs_viewpager)?.currentItem = 1
    }
}