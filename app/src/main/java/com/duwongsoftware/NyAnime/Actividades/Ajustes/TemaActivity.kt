package com.duwongsoftware.NyAnime.Actividades.Ajustes

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import com.duwongsoftware.NyAnime.Utiles.Diseno
import com.duwongsoftware.NyAnime.Utiles.Salas.EstiloSala
import com.duwongsoftware.NyAnime.Utiles.Salas.EstiloSala.dp
import com.duwongsoftware.NyAnime.Utiles.Tema

/** Ajustes → Personalización: el diseño, el color que resalta y el fondo. Al salir se aplica a toda la app. */
class TemaActivity : AppCompatActivity() {
    private lateinit var fondo: ScrollView
    private lateinit var contenido: LinearLayout
    private var alEntrar = ""
    private var moderno = Diseno.moderno

    private fun elegido() = "$moderno ${Tema.acento} ${Tema.fondo}"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        supportActionBar?.hide()
        moderno = savedInstanceState?.getBoolean("moderno") ?: Diseno.moderno
        alEntrar = savedInstanceState?.getString("alEntrar") ?: elegido()
        contenido = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(context, 18), dp(context, 24), dp(context, 18), dp(context, 24))
        }
        fondo = ScrollView(this).apply { isFillViewport = true; addView(contenido) }
        setContentView(fondo)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = salir()
        })
        armar()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean("moderno", moderno)
        outState.putString("alEntrar", alEntrar)
    }

    /** Si cambió algo, la app vuelve al inicio con todas las pantallas nuevas. */
    private fun salir() { if (elegido() == alEntrar) finish() else Diseno.cambiar(this, moderno) }

    private fun LinearLayout.espacio(alto: Int) = addView(View(context), LinearLayout.LayoutParams(1, dp(context, alto)))
    private fun titulo(t: String, detalle: String) {
        contenido.espacio(24)
        contenido.addView(EstiloSala.texto(this, t, 18f, negrita = true))
        contenido.addView(EstiloSala.texto(this, detalle, 13f, EstiloSala.SUAVE))
        contenido.espacio(12)
    }

    private fun armar() {
        fondo.setBackgroundColor(EstiloSala.FONDO)
        contenido.removeAllViews()
        contenido.addView(EstiloSala.texto(this, "Personalización", 28f, negrita = true))

        titulo("Color", "El que resalta en botones, barras y lo que está elegido")
        // El de la app cambia según el modo: naranja en claro y violeta en oscuro
        grilla(Tema.Acento.values().toList(), { it.nombre }, { it == Tema.acento }, { a -> if (a == Tema.Acento.ORIGINAL) intArrayOf(0xFFFF9D00.toInt(), 0xFF7F00CF.toInt()) else intArrayOf(a.claro, a.claro) }) { Tema.elegir(this, it); armar() }
        titulo("Fondo", "Se nota en modo oscuro")
        grilla(Tema.Fondo.values().toList(), { it.nombre }, { it == Tema.fondo }, { intArrayOf(it.fondo, it.superficie2) }) { Tema.elegir(this, it); armar() }

        titulo("Diseño", "El clásico es el original de NyAnime")
        contenido.addView(LinearLayout(this).apply {
            listOf(true to "Moderno", false to "Clásico").forEachIndexed { i, (cual, nombre) ->
                addView(EstiloSala.boton(context, nombre, lleno = moderno == cual) { moderno = cual; armar() },
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { if (i > 0) leftMargin = dp(context, 10) })
            }
        })
        contenido.espacio(28)
        contenido.addView(EstiloSala.boton(this, if (elegido() == alEntrar) "Listo" else "Aplicar") { salir() })
        contenido.espacio(10)
        contenido.addView(EstiloSala.texto(this, "Claro u oscuro se elige en Ajustes → Configuración general.", 13f, EstiloSala.SUAVE).apply { gravity = Gravity.CENTER })
    }

    /** Círculos de a cuatro por renglón. */
    private fun <T> grilla(opciones: List<T>, nombre: (T) -> String, esta: (T) -> Boolean, colores: (T) -> IntArray, alTocar: (T) -> Unit) {
        opciones.chunked(4).forEach { tanda ->
            contenido.addView(LinearLayout(this).apply {
                for (i in 0 until 4) {
                    val o = tanda.getOrNull(i)
                    addView(if (o == null) View(context) else LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        gravity = Gravity.CENTER_HORIZONTAL
                        setPadding(0, dp(context, 6), 0, dp(context, 10))
                        contentDescription = nombre(o) + if (esta(o)) ", elegido" else ""
                        addView(TextView(context).apply {
                            val c = colores(o)
                            text = if (esta(o)) "✓" else ""
                            textSize = 20f
                            gravity = Gravity.CENTER
                            setTextColor(if (androidx.core.graphics.ColorUtils.calculateLuminance(c[0]) > 0.2) Color.BLACK else Color.WHITE)
                            background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, c).apply {
                                shape = GradientDrawable.OVAL
                                setStroke(dp(context, if (esta(o)) 3 else 1), if (esta(o)) EstiloSala.TEXTO else 0xFF4A4F5C.toInt())
                            }
                        }, LinearLayout.LayoutParams(dp(context, 50), dp(context, 50)))
                        addView(EstiloSala.texto(context, nombre(o), 12f, if (esta(o)) EstiloSala.TEXTO else EstiloSala.SUAVE).apply { gravity = Gravity.CENTER; maxLines = 1 })
                        setOnClickListener { alTocar(o) }
                    }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                }
            })
        }
    }
}
