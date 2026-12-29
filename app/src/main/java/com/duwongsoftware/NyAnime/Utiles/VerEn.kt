package com.duwongsoftware.NyAnime.Utiles

import com.duwongsoftware.nyanime.idioma.tr
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.Log
import android.view.Gravity
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.duwongsoftware.NyAnime.Actividades.Animes_Info_Activity
import com.duwongsoftware.NyAnime.R
import com.duwongsoftware.NyAnime.Utiles.Fuentes.Fuentes
import com.duwongsoftware.NyAnime.Utiles.Fuentes.OtraWeb
import com.duwongsoftware.NyAnime.Utiles.Fuentes.WebPreferida
import com.duwongsoftware.NyAnime.Utiles.Salas.EstiloSala.dp
import com.duwongsoftware.nyanime.api.Fuente
import com.duwongsoftware.nyanime.sugerir.LibroWebs
import com.duwongsoftware.nyanime.sugerir.PorTitulo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * "Ver en:" de la ficha. Busca el anime recién al tocar otra web, y desde ahí esa queda como la preferida para él.
 * La ficha pone el anime en [anime]; las dos pestañas muestran la fila.
 */
object VerEn {
    /** [cuantos]: episodios que tiene acá (0 = no se sabe). */
    data class Anime(val web: String, val url: String, val titulo: String, val imagen: String, val cuantos: Int = 0)

    val anime = MutableStateFlow<Anime?>(null)
    /** Id de la web donde se está buscando. */
    private val buscando = MutableStateFlow<String?>(null)
    private var trabajo: Job? = null

    /** Se abrió otra ficha. */
    fun reiniciar() {
        trabajo?.cancel()
        anime.value = null
        buscando.value = null
    }

    /** Muestra la fila en [lugar] mientras viva la vista de [pestana]. */
    fun enlazar(pestana: Fragment, lugar: LinearLayout) {
        pestana.viewLifecycleOwner.lifecycleScope.launch {
            combine(anime, buscando) { a, b -> a to b }.collect { (a, b) -> armar(pestana, lugar, a, b) }
        }
    }

    private fun armar(pestana: Fragment, lugar: LinearLayout, a: Anime?, enBusca: String?) {
        val c = lugar.context
        val webs = Fuentes.todas
        lugar.removeAllViews()
        lugar.isVisible = a != null && webs.size > 1 && a.titulo.isNotBlank()
        if (a == null || !lugar.isVisible) return
        val texto = ContextCompat.getColor(c, R.color.color_text_primary)
        val fila = LinearLayout(c).apply { gravity = Gravity.CENTER_VERTICAL }
        fila.addView(TextView(c).apply { text = tr("Ver en:"); textSize = 14f; alpha = 0.7f; setTextColor(texto) })
        // Siempre en el mismo orden, para que no salten al cambiar
        for (f in webs) fila.addView(TextView(c).apply {
            val elegida = f.id == a.web
            text = if (f.id == enBusca) tr("Buscando…") else f.nombre
            textSize = 13f
            setTextColor(if (elegida) ContextCompat.getColor(c, R.color.white) else texto)
            if (elegida) typeface = Typeface.DEFAULT_BOLD
            background = GradientDrawable().apply { cornerRadius = dp(c, 16).toFloat(); setColor(if (elegida) Tema.acento(c) else Tema.superficie(c)) }
            setPadding(dp(c, 14), dp(c, 7), dp(c, 14), dp(c, 7))
            if (!elegida) setOnClickListener { tocar(pestana, a, f) }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { leftMargin = dp(c, 8) })
        lugar.addView(HorizontalScrollView(c).apply {
            isHorizontalScrollBarEnabled = false
            clipToPadding = false
            setPadding(dp(c, 16), dp(c, 10), dp(c, 16), dp(c, 6))
            addView(fila)
        })
    }

    private fun tocar(pestana: Fragment, a: Anime, f: Fuente) {
        val actividad = pestana.activity as? Animes_Info_Activity ?: return
        if (buscando.value == f.id) return
        trabajo?.cancel()
        WebPreferida.conocidas(a.url)[f.id]?.let { return pasar(actividad, a, it) }
        buscando.value = f.id
        trabajo = actividad.lifecycleScope.launch {
            try {
                val e = withContext(Dispatchers.IO) { OtraWeb.buscar(f, a.url, a.titulo, a.cuantos) }
                if (e != null) {
                    buscando.value = null
                    pasar(actividad, a, LibroWebs.Lugar(f.id, e.urlAnime, e.titulo, e.imagen, a.cuantos > 0))
                    return@launch
                }
                // No es seguro que sea el mismo: que elija el usuario
                val parecidos = withContext(Dispatchers.IO) { f.buscar(PorTitulo.consulta(a.titulo)) }.distinctBy { it.urlAnime }.take(8)
                buscando.value = null
                if (actividad.isFinishing) return@launch
                if (parecidos.isEmpty()) avisar(actividad, tr("No está en {0}", f.nombre))
                else AlertDialog.Builder(actividad, R.style.CustomAlertDialogStyle)
                    .setTitle(tr("En {0} no hay uno igual. ¿Es alguno de estos?", f.nombre))
                    .setItems(parecidos.map { it.titulo }.toTypedArray()) { _, i ->
                        val r = parecidos[i]
                        pasar(actividad, a, LibroWebs.Lugar(f.id, r.urlAnime, r.titulo, r.imagen, false))
                    }
                    .setNegativeButton(tr("Ninguno"), null)
                    .show()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Log.w("VerEn", "No se pudo buscar ${a.titulo} en ${f.nombre}: ${e.message}")
                buscando.value = null
                avisar(actividad, tr("{0} no responde. Probá más tarde", f.nombre))
            }
        }
    }

    private fun avisar(actividad: Animes_Info_Activity, texto: String) = Toast.makeText(actividad, texto, Toast.LENGTH_SHORT).show()

    private fun pasar(actividad: Animes_Info_Activity, a: Anime, hasta: LibroWebs.Lugar) {
        WebPreferida.elegir(actividad.applicationContext, LibroWebs.Lugar(a.web, a.url, a.titulo, a.imagen, hasta.seguro), hasta)
        Animes_Info_Activity.url = hasta.url
        Animes_Info_Activity.TituloSecundario = hasta.titulo
        actividad.intent.removeExtra("url") // si se abrió desde una notificación, ese link manda sobre el nuevo
        actividad.recreate()
    }
}
