package com.duwongsoftware.NyAnime.Utiles.Seguimiento

import android.app.AlertDialog
import android.text.InputType
import android.widget.EditText
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.duwongsoftware.NyAnime.R
import com.duwongsoftware.NyAnime.Utiles.EpisodiosVistos
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Desde la ficha de un anime: con qué anime de AniList / MyAnimeList está vinculado,
 * cambiarlo a mano (búsqueda) o desvincularlo.
 */
class DialogoSeguimiento(
    private val actividad: AppCompatActivity,
    private val urlAnime: String,
    private val tituloAnime: String,
) {
    private val estilo = R.style.CustomAlertDialogStyle

    fun mostrar() {
        val conectados = Seguimiento.conectados(actividad)
        if (conectados.isEmpty()) {
            AlertDialog.Builder(actividad, estilo)
                .setTitle("Seguimiento")
                .setMessage("Conectá tu cuenta de AniList o MyAnimeList en Ajustes → Seguimiento, y los episodios que veas se anotan solos en tu lista.")
                .setPositiveButton("Entendido", null)
                .show()
            return
        }
        val textos = conectados.map { r ->
            val v = Seguimiento.vinculo(actividad, r, urlAnime)
            if (v != null) "${r.nombre}: ${v.titulo}" else "${r.nombre}: sin vincular (tocá para elegir)"
        }.toTypedArray()
        AlertDialog.Builder(actividad, estilo)
            .setTitle("Seguimiento de este anime")
            .setItems(textos) { _, i -> opciones(conectados[i]) }
            .setNegativeButton("Cerrar", null)
            .show()
    }

    private fun opciones(r: Rastreador) {
        val v = Seguimiento.vinculo(actividad, r, urlAnime)
        if (v == null) { pedirBusqueda(r); return }
        AlertDialog.Builder(actividad, estilo)
            .setTitle("${r.nombre}: ${v.titulo}")
            .setItems(arrayOf("Actualizar progreso ahora", "Cambiar por otro anime", "Desvincular")) { _, i ->
                when (i) {
                    0 -> sincronizarAhora(r)
                    1 -> pedirBusqueda(r)
                    2 -> {
                        Seguimiento.desvincular(actividad, r, urlAnime)
                        Toast.makeText(actividad, "Desvinculado de ${r.nombre}", Toast.LENGTH_SHORT).show()
                    }
                }
            }
            .show()
    }

    private fun pedirBusqueda(r: Rastreador) {
        val campo = EditText(actividad).apply {
            setText(tituloAnime)
            inputType = InputType.TYPE_CLASS_TEXT
            setSelection(text.length)
        }
        AlertDialog.Builder(actividad, estilo)
            .setTitle("Buscar en ${r.nombre}")
            .setView(campo)
            .setPositiveButton("Buscar") { _, _ -> buscar(r, campo.text.toString().trim()) }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun buscar(r: Rastreador, texto: String) {
        if (texto.isBlank()) return
        Toast.makeText(actividad, "Buscando en ${r.nombre}…", Toast.LENGTH_SHORT).show()
        actividad.lifecycleScope.launch {
            val resultados = try { withContext(Dispatchers.IO) { r.buscar(actividad, texto) } } catch (e: Exception) {
                Toast.makeText(actividad, "No se pudo buscar: ${e.message}", Toast.LENGTH_LONG).show(); return@launch
            }
            if (resultados.isEmpty()) {
                Toast.makeText(actividad, "No apareció nada con ese nombre", Toast.LENGTH_SHORT).show(); return@launch
            }
            val textos = resultados.map { a ->
                listOfNotNull(a.titulo, listOfNotNull(a.formato, a.anio?.toString(), a.episodios?.let { "$it eps" })
                    .joinToString(" · ").takeIf { it.isNotBlank() }).joinToString("\n")
            }.toTypedArray()
            AlertDialog.Builder(actividad, estilo)
                .setTitle("¿Cuál es?")
                .setItems(textos) { _, i ->
                    Seguimiento.vincular(actividad, r, urlAnime, resultados[i])
                    sincronizarAhora(r)
                }
                .setNegativeButton("Cancelar", null)
                .show()
        }
    }

    private fun sincronizarAhora(r: Rastreador) {
        val vistos = EpisodiosVistos.vistos(actividad, urlAnime, tituloAnime)
        val maximo = vistos.maxOrNull()
        actividad.lifecycleScope.launch {
            val mensaje = try {
                val v = withContext(Dispatchers.IO) {
                    if (maximo != null) Seguimiento.sincronizar(actividad, r, urlAnime, tituloAnime, maximo, forzar = true)
                    else Seguimiento.vinculo(actividad, r, urlAnime)
                }
                when {
                    v == null -> "No se pudo vincular"
                    maximo == null -> "Vinculado con ${v.titulo}. Se va a actualizar cuando veas un episodio."
                    else -> "${r.nombre}: ${v.titulo} con $maximo episodios vistos"
                }
            } catch (e: Exception) { "${r.nombre} no respondió: ${e.message}" }
            Toast.makeText(actividad, mensaje, Toast.LENGTH_LONG).show()
        }
    }
}
