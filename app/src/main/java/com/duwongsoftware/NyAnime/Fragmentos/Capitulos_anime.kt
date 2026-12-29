package com.duwongsoftware.NyAnime.Fragmentos

import com.duwongsoftware.nyanime.idioma.tr
import android.app.AlertDialog
import android.content.Context
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.duwongsoftware.NyAnime.Adaptadores.Recyclers.RecyclerView_Capitulos_Anime
import com.duwongsoftware.NyAnime.Clases.Anime_Episodes
import com.duwongsoftware.NyAnime.R
import com.duwongsoftware.NyAnime.Utiles.EpisodiosVistos
import com.google.android.material.floatingactionbutton.ExtendedFloatingActionButton
import java.lang.ref.WeakReference

/**
 * Pestaña "Capítulos" de la ficha, al estilo Mihon: todos los episodios juntos, con buscar por número,
 * ordenar, filtrar, selección múltiple y el botón Continuar.
 *
 * La ficha le pasa la lista con [mostrar] cuando la extensión termina de traerla. Puede llegar antes
 * de que esta pestaña tenga su vista armada: en ese caso queda guardada y se muestra al crearla.
 */
class Capitulos_anime : Fragment() {

    companion object {
        private const val PREFS = "Configuracion General"
        private const val K_DESC = "EpisodiosDescendente"
        private const val K_OCULTAR_VISTOS = "EpisodiosOcultarVistos"
        private const val K_SOLO_DESCARGADOS = "EpisodiosSoloDescargados"

        @Volatile private var pendiente: List<Anime_Episodes>? = null
        private var actual: WeakReference<Capitulos_anime>? = null

        /** La ficha manda la lista de episodios (desde el hilo principal). */
        fun mostrar(lista: List<Anime_Episodes>) {
            pendiente = lista
            actual?.get()?.takeIf { it.view != null }?.mostrarLista(lista)
        }

        /** Se abre otro anime: que no se muestre la lista del anterior. */
        fun reiniciar() {
            pendiente = null
        }
    }

    private var adaptador: RecyclerView_Capitulos_Anime? = null

    private lateinit var recyclerView: RecyclerView
    private lateinit var titulo: TextView
    private lateinit var barraNormal: LinearLayout
    private lateinit var barraSeleccion: LinearLayout
    private lateinit var cantidadSeleccion: TextView
    private lateinit var campoBuscar: EditText
    private lateinit var vacio: TextView
    private lateinit var continuar: ExtendedFloatingActionButton

    private val salirDeSeleccion = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() { adaptador?.limpiarSeleccion() }
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        inflater.inflate(R.layout.fragment_episodios, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        actual = WeakReference(this)
        recyclerView = view.findViewById(R.id.recyclerView)
        titulo = view.findViewById(R.id.EpTitulo)
        barraNormal = view.findViewById(R.id.EpBarraNormal)
        barraSeleccion = view.findViewById(R.id.EpBarraSeleccion)
        cantidadSeleccion = view.findViewById(R.id.EpCantidadSeleccion)
        campoBuscar = view.findViewById(R.id.EpCampoBuscar)
        vacio = view.findViewById(R.id.EpVacio)
        continuar = view.findViewById(R.id.EpContinuar)

        recyclerView.layoutManager = LinearLayoutManager(requireContext())
        // El botón Continuar se achica al bajar y se agranda al subir (como en Mihon)
        recyclerView.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                if (dy > 6 && continuar.isExtended) continuar.shrink()
                else if (dy < -6 && !continuar.isExtended) continuar.extend()
            }
        })

        requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner, salirDeSeleccion)
        com.duwongsoftware.NyAnime.Utiles.VerEn.enlazar(this, view.findViewById(R.id.VerEnEpisodios))
        prepararBotones(view)
        pendiente?.let { mostrarLista(it) }
    }

    override fun onResume() {
        super.onResume()
        // Al volver del reproductor: actualizar qué se vio y qué se descargó
        adaptador?.recargarVistos()
        adaptador?.cargarDescargados()
    }

    override fun onDestroyView() {
        if (actual?.get() === this) actual = null
        adaptador = null
        super.onDestroyView()
    }

    private fun prefs() = requireContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun mostrarLista(lista: List<Anime_Episodes>) {
        if (!isAdded) return
        val capMax = lista.mapNotNull { EpisodiosVistos.numeroDe(it.Cap) }.maxOrNull() ?: lista.size
        val nuevo = RecyclerView_Capitulos_Anime(
            requireActivity(), lista, capMax,
            alCambiarSeleccion = { n -> mostrarSeleccion(n) },
            alCambiar = { actualizarCabecera() }
        )
        val p = prefs()
        nuevo.descendente = p.getBoolean(K_DESC, false)
        nuevo.ocultarVistos = p.getBoolean(K_OCULTAR_VISTOS, false)
        nuevo.soloDescargados = p.getBoolean(K_SOLO_DESCARGADOS, false)
        nuevo.busqueda = campoBuscar.text?.toString().orEmpty()
        adaptador = nuevo
        recyclerView.adapter = nuevo
        actualizarCabecera()
    }

    private fun prepararBotones(view: View) {
        view.findViewById<ImageButton>(R.id.EpBuscar).setOnClickListener {
            val mostrar = !campoBuscar.isVisible
            campoBuscar.isVisible = mostrar
            val teclado = requireContext().getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            if (mostrar) {
                campoBuscar.requestFocus()
                teclado.showSoftInput(campoBuscar, InputMethodManager.SHOW_IMPLICIT)
            } else {
                campoBuscar.setText("")
                teclado.hideSoftInputFromWindow(campoBuscar.windowToken, 0)
            }
        }
        campoBuscar.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) { adaptador?.busqueda = s?.toString().orEmpty() }
        })

        view.findViewById<ImageButton>(R.id.EpOrdenar).setOnClickListener {
            val a = adaptador ?: return@setOnClickListener
            a.descendente = !a.descendente
            prefs().edit().putBoolean(K_DESC, a.descendente).apply()
            recyclerView.scrollToPosition(0)
            Toast.makeText(requireContext(),
                if (a.descendente) tr("Del último al primero") else tr("Del primero al último"), Toast.LENGTH_SHORT).show()
        }

        view.findViewById<ImageButton>(R.id.EpFiltro).setOnClickListener {
            val a = adaptador ?: return@setOnClickListener
            val marcados = booleanArrayOf(a.ocultarVistos, a.soloDescargados)
            AlertDialog.Builder(requireContext(), R.style.CustomAlertDialogStyle)
                .setTitle(tr("Filtrar episodios"))
                .setMultiChoiceItems(arrayOf(tr("Ocultar los vistos"), tr("Solo los descargados")), marcados) { _, i, valor -> marcados[i] = valor }
                .setPositiveButton(tr("Aplicar")) { _, _ ->
                    a.ocultarVistos = marcados[0]
                    a.soloDescargados = marcados[1]
                    prefs().edit().putBoolean(K_OCULTAR_VISTOS, marcados[0]).putBoolean(K_SOLO_DESCARGADOS, marcados[1]).apply()
                }
                .setNegativeButton(tr("Cancelar"), null)
                .show()
        }

        view.findViewById<ImageButton>(R.id.EpCerrarSeleccion).setOnClickListener { adaptador?.limpiarSeleccion() }
        view.findViewById<ImageButton>(R.id.EpSelTodos).setOnClickListener { adaptador?.seleccionarTodos() }
        view.findViewById<ImageButton>(R.id.EpSelVisto).setOnClickListener { adaptador?.marcarSeleccion(true) }
        view.findViewById<ImageButton>(R.id.EpSelNoVisto).setOnClickListener { adaptador?.marcarSeleccion(false) }
        view.findViewById<ImageButton>(R.id.EpSelAnteriores).setOnClickListener { adaptador?.marcarAnteriores() }
        view.findViewById<ImageButton>(R.id.EpSelDescargar).setOnClickListener { adaptador?.descargarSeleccion() }

        continuar.setOnClickListener {
            val a = adaptador ?: return@setOnClickListener
            a.siguienteParaVer()?.let { a.ver(it) }
        }
    }

    private fun mostrarSeleccion(cantidad: Int) {
        barraSeleccion.isVisible = cantidad > 0
        barraNormal.isVisible = cantidad == 0
        cantidadSeleccion.text = if (cantidad == 1) tr("1 seleccionado") else tr("{0} seleccionados", cantidad)
        salirDeSeleccion.isEnabled = cantidad > 0
        actualizarCabecera()
    }

    private fun actualizarCabecera() {
        val a = adaptador ?: return
        val total = a.list.size
        val visibles = a.cantidadVisibles
        titulo.text = when {
            visibles == total -> if (total == 1) tr("1 episodio") else tr("{0} episodios", total)
            else -> tr("{0} de {1} episodios", visibles, total)
        }
        vacio.isVisible = visibles == 0
        vacio.text = if (total == 0) tr("Este anime todavía no tiene episodios") else tr("No hay episodios con ese filtro")

        val siguiente = a.siguienteParaVer()
        continuar.isVisible = siguiente != null && !a.enSeleccion
        if (siguiente != null) {
            val numero = EpisodiosVistos.numeroDe(siguiente.Cap)
            continuar.text = when {
                !a.hayVistos -> tr("Empezar")
                numero != null -> tr("Continuar · Ep. {0}", numero)
                else -> tr("Continuar")
            }
        }
    }
}
