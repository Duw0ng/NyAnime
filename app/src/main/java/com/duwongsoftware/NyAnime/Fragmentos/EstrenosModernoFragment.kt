package com.duwongsoftware.NyAnime.Fragmentos

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.duwongsoftware.NyAnime.Adaptadores.Recyclers.DiaCalendario
import com.duwongsoftware.NyAnime.Adaptadores.Recyclers.RecyclerView_DiasEstreno
import com.duwongsoftware.NyAnime.Adaptadores.Recyclers.RecyclerView_EstrenosModerno
import com.duwongsoftware.NyAnime.R
import com.duwongsoftware.NyAnime.Utiles.AnimeProgramacion
import com.duwongsoftware.NyAnime.Utiles.Diseno
import com.duwongsoftware.NyAnime.Utiles.HorarioAnime
import com.facebook.shimmer.ShimmerFrameLayout
import com.google.android.material.button.MaterialButton
import kotlinx.coroutines.launch
import java.util.Calendar

/**
 * Diseño moderno de la pestaña Estrenos.
 *
 * - Selector de días arriba (hoy marcado, con la cantidad de estrenos de cada día).
 * - Lista de tarjetas con portada, episodio, hora y cuánto falta.
 * - Esqueleto animado mientras carga y botón "Reintentar" si falla.
 *
 * El diseño original sigue completo en NewEstrenosFragment2 (se elige en Menu_Adapter).
 */
class EstrenosModernoFragment : Fragment() {

    private val SEMANAS = 2
    private val DIAS_CORTOS = arrayOf("DOM", "LUN", "MAR", "MIÉ", "JUE", "VIE", "SÁB")
    private val DIAS_LARGOS = arrayOf("Domingo", "Lunes", "Martes", "Miércoles", "Jueves", "Viernes", "Sábado")

    private lateinit var recyclerDias: RecyclerView
    private lateinit var recyclerEstrenos: RecyclerView
    private lateinit var shimmer: ShimmerFrameLayout
    private lateinit var estadoVacio: LinearLayout
    private lateinit var textoVacio: TextView
    private lateinit var botonReintentar: MaterialButton
    private lateinit var tituloDia: TextView
    private lateinit var cantidadDia: TextView

    private var porDia: Map<Long, List<AnimeProgramacion>> = emptyMap()
    private var dias: List<DiaCalendario> = emptyList()

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        inflater.inflate(R.layout.fragment_estrenos_moderno, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        recyclerDias = view.findViewById(R.id.RecyclerDias)
        recyclerEstrenos = view.findViewById(R.id.RecyclerEstrenos)
        shimmer = view.findViewById(R.id.ShimmerEstrenos)
        estadoVacio = view.findViewById(R.id.EstadoVacio)
        textoVacio = view.findViewById(R.id.TextoVacio)
        botonReintentar = view.findViewById(R.id.BotonReintentar)
        tituloDia = view.findViewById(R.id.TituloDia)
        cantidadDia = view.findViewById(R.id.CantidadDia)

        recyclerDias.layoutManager = LinearLayoutManager(requireContext(), LinearLayoutManager.HORIZONTAL, false)
        recyclerEstrenos.layoutManager = LinearLayoutManager(requireContext())
        botonReintentar.setOnClickListener { cargar() }

        cargar()
    }

    private fun cargar() {
        mostrarCargando(true)
        estadoVacio.isVisible = false

        viewLifecycleOwner.lifecycleScope.launch {
            val lista = try {
                HorarioAnime.obtenerProgramacion(semanas = SEMANAS)
            } catch (e: Exception) {
                e.printStackTrace()
                emptyList()
            }
            if (!isAdded) return@launch
            mostrarCargando(false)

            if (lista.isEmpty()) {
                tituloDia.text = ""
                cantidadDia.text = ""
                mostrarVacio("No se pudo cargar la programación.\nRevisá tu conexión e intentá de nuevo.", reintentar = true)
                return@launch
            }

            porDia = lista.groupBy { inicioDelDia(it.timestamp) }
            dias = armarDias()
            val hoy = dias.indexOfFirst { it.esHoy }.coerceAtLeast(0)

            recyclerDias.adapter = RecyclerView_DiasEstreno(requireContext(), dias, hoy) { mostrarDia(it) }
            recyclerDias.scrollToPosition(hoy)
            mostrarDia(hoy)
        }
    }

    private fun mostrarDia(posicion: Int) {
        val dia = dias.getOrNull(posicion) ?: return
        val estrenos = porDia[dia.inicioMs].orEmpty().sortedBy { it.timestamp }

        tituloDia.text = if (dia.esHoy) "Hoy · ${dia.largo}" else dia.largo
        cantidadDia.text = when (estrenos.size) {
            0 -> ""
            1 -> "1 estreno"
            else -> "${estrenos.size} estrenos"
        }

        recyclerEstrenos.adapter = RecyclerView_EstrenosModerno(requireContext(), estrenos)
        if (estrenos.isEmpty()) {
            mostrarVacio("No hay estrenos para este día", reintentar = false)
        } else {
            estadoVacio.isVisible = false
            recyclerEstrenos.isVisible = true
            // En "Hoy", saltar al próximo episodio que todavía no salió
            if (dia.esHoy) {
                val proximo = estrenos.indexOfFirst { it.timestamp > System.currentTimeMillis() - 30 * 60_000 }
                if (proximo > 0) (recyclerEstrenos.layoutManager as LinearLayoutManager)
                    .scrollToPositionWithOffset(proximo, 0)
            }
        }
    }

    /** Hoy y los días siguientes hasta completar las semanas pedidas. */
    private fun armarDias(): List<DiaCalendario> {
        val hoy = inicioDelDia(System.currentTimeMillis())
        val cal = Calendar.getInstance()
        return (0 until SEMANAS * 7).map { i ->
            cal.timeInMillis = hoy
            cal.add(Calendar.DAY_OF_MONTH, i)
            val inicio = cal.timeInMillis
            val diaSemana = cal.get(Calendar.DAY_OF_WEEK) - 1
            val numero = cal.get(Calendar.DAY_OF_MONTH)
            val mes = cal.get(Calendar.MONTH) + 1
            DiaCalendario(
                inicioMs = inicio,
                corto = DIAS_CORTOS[diaSemana],
                numero = numero.toString(),
                largo = "${DIAS_LARGOS[diaSemana]} %02d/%02d".format(numero, mes),
                esHoy = i == 0,
                cantidad = porDia[inicio]?.size ?: 0
            )
        }
    }

    private fun inicioDelDia(ms: Long): Long = Calendar.getInstance().apply {
        timeInMillis = ms
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    private fun mostrarCargando(cargando: Boolean) {
        shimmer.isVisible = cargando
        recyclerEstrenos.isVisible = !cargando
        if (cargando) shimmer.startShimmer() else shimmer.stopShimmer()
    }

    private fun mostrarVacio(texto: String, reintentar: Boolean) {
        recyclerEstrenos.isVisible = false
        estadoVacio.isVisible = true
        textoVacio.text = texto
        botonReintentar.isVisible = reintentar
    }
}
