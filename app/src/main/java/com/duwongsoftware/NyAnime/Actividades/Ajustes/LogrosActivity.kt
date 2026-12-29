package com.duwongsoftware.NyAnime.Actividades.Ajustes

import com.duwongsoftware.nyanime.idioma.tr
import android.graphics.Color
import android.os.Bundle
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.duwongsoftware.NyAnime.Utiles.Logros
import com.duwongsoftware.NyAnime.Utiles.Salas.EstiloSala
import com.duwongsoftware.NyAnime.Utiles.Salas.EstiloSala.dp
import com.duwongsoftware.nyanime.logros.EstadoLogro
import com.duwongsoftware.nyanime.sincro.Dias
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Ajustes → Logros. */
class LogrosActivity : AppCompatActivity() {
    private lateinit var contenido: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        supportActionBar?.hide()
        contenido = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(context, 18), dp(context, 24), dp(context, 18), dp(context, 24))
        }
        setContentView(ScrollView(this).apply { setBackgroundColor(EstiloSala.FONDO); isFillViewport = true; addView(contenido) })
        contenido.addView(EstiloSala.texto(this, tr("Logros"), 28f, negrita = true))
        lifecycleScope.launch {
            val l = withContext(Dispatchers.IO) { runCatching { Logros.estado() }.onFailure { Log.w("Logros", "No se pudieron leer", it) }.getOrNull() }
            if (l == null) contenido.addView(EstiloSala.texto(this@LogrosActivity, tr("No se pudieron leer los logros."), 15f, EstiloSala.SUAVE)) else armar(l)
        }
    }

    private fun icono(grupo: String) = when (grupo) {
        "episodios" -> "🎬"; "horas" -> "⏱"; "aldia" -> "✅"; "racha" -> "🔥"; "maraton" -> "⚡"; "generos" -> "🎭"
        "favoritos" -> "❤"; "listas" -> "🔖"; "sala" -> "👥"; "buho" -> "🦉"; else -> "🏆"
    }

    private fun armar(l: List<EstadoLogro>) {
        val listos = l.count { it.conseguido }
        contenido.addView(EstiloSala.texto(this, tr("{0} de {1} conseguidos", listos, l.size), 15f, EstiloSala.SUAVE))
        contenido.addView(barra(listos.toFloat() / l.size), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(this, 7)).apply { topMargin = dp(this@LogrosActivity, 8); bottomMargin = dp(this@LogrosActivity, 18) })
        // Primero los conseguidos, del más nuevo al más viejo; después los que están más cerca
        (l.filter { it.conseguido }.sortedByDescending { it.fecha } + l.filter { !it.conseguido }.sortedByDescending { it.parte })
            .forEach { contenido.addView(tarjeta(it), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(this@LogrosActivity, 10) }) }
    }

    private fun barra(parte: Float) = LinearLayout(this).apply {
        background = EstiloSala.fondo(EstiloSala.SUPERFICIE2, 4, context)
        if (parte > 0) {
            val p = parte.coerceIn(0.02f, 1f)
            addView(View(context).apply { background = EstiloSala.fondo(EstiloSala.NARANJA, 4, context) }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, p))
            addView(View(context), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f - p))
        }
    }

    private fun tarjeta(e: EstadoLogro) = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL
        background = EstiloSala.fondo(EstiloSala.SUPERFICIE, 16, context)
        setPadding(dp(context, 14), dp(context, 14), dp(context, 14), dp(context, 14))
        addView(TextView(context).apply {
            text = icono(e.logro.grupo)
            textSize = 20f
            setTextColor(Color.BLACK)
            gravity = Gravity.CENTER
            background = EstiloSala.fondo(if (e.conseguido) EstiloSala.NARANJA else EstiloSala.SUPERFICIE2, 24, context)
            alpha = if (e.conseguido) 1f else 0.5f
        }, LinearLayout.LayoutParams(dp(context, 48), dp(context, 48)))
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(EstiloSala.texto(context, e.logro.nombre, 16f, if (e.conseguido) EstiloSala.TEXTO else EstiloSala.SUAVE, true))
            addView(EstiloSala.texto(context, e.logro.detalle, 13f, EstiloSala.SUAVE))
            val fecha = e.fecha
            if (fecha != null) addView(EstiloSala.texto(context, Dias.de(fecha).let { Dias.conAnio(it) }, 12f, EstiloSala.NARANJA))
            else if (e.logro.meta > 1) addView(LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(context, 5), 0, 0)
                addView(barra(e.parte), LinearLayout.LayoutParams(0, dp(context, 6), 1f))
                addView(EstiloSala.texto(context, "${minOf(e.valor, e.logro.meta)} / ${e.logro.meta}", 12f, EstiloSala.SUAVE).apply { setPadding(dp(context, 10), 0, 0, 0) })
            })
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = dp(context, 14) })
    }
}
