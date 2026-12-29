package com.duwongsoftware.NyAnime.Actividades.Ajustes

import com.duwongsoftware.nyanime.idioma.tr
import android.content.Intent
import android.graphics.Color
import com.duwongsoftware.nyanime.idioma.Idioma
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
    private val idiomaAntes by lazy { prefsIdioma().getString("idioma", null) }
    private var idioma: String? = null
    private fun prefsIdioma() = getSharedPreferences("Configuracion General", MODE_PRIVATE)

    private fun elegido() = "$moderno ${Tema.acento} ${Tema.fondo}" +
        (if (Tema.acento == Tema.Acento.PROPIO) " ${Tema.propio}" else "") + (if (Tema.fondo == Tema.Fondo.PROPIO) " ${Tema.fondoPropio}" else "")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        supportActionBar?.hide()
        moderno = savedInstanceState?.getBoolean("moderno") ?: Diseno.moderno
        idioma = if (savedInstanceState != null) savedInstanceState.getString("idioma") else idiomaAntes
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
        outState.putString("idioma", idioma)
    }

    /** Si cambió algo, la app vuelve al inicio con todas las pantallas nuevas. */
    private fun salir() {
        when {
            idioma != idiomaAntes -> reiniciar()
            elegido() == alEntrar -> finish()
            else -> Diseno.cambiar(this, moderno)
        }
    }

    /** El idioma se elige una sola vez, al abrir la app: hay que empezar de cero. */
    private fun reiniciar() {
        prefsIdioma().edit().putString("idioma", idioma).putBoolean("DisenoModerno", moderno).commit()
        startActivity(Intent.makeRestartActivityTask(android.content.ComponentName(this, com.duwongsoftware.NyAnime.ExtractCookiesActivity::class.java)))
        Runtime.getRuntime().exit(0)
    }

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
        contenido.addView(EstiloSala.texto(this, tr("Personalización"), 28f, negrita = true))

        titulo(tr("Color"), tr("El que resalta en botones, barras y lo que está elegido"))
        // El de la app cambia según el modo: naranja en claro y violeta en oscuro
        grilla(Tema.Acento.values().filter { it != Tema.Acento.PROPIO || Tema.sePuedePropio }, { it.nombre }, { it == Tema.acento }, { a -> if (a == Tema.Acento.ORIGINAL) intArrayOf(0xFFFF9D00.toInt(), 0xFF7F00CF.toInt()) else intArrayOf(a.claro, a.claro) }) {
            if (it == Tema.Acento.PROPIO) elegirColor(tr("Tu color"), Tema.propio) { c -> Tema.elegirPropio(this, c); armar() }
            else { Tema.elegir(this, it); armar() }
        }
        titulo(tr("Fondo"), tr("Se nota en modo oscuro"))
        grilla(Tema.Fondo.values().filter { it != Tema.Fondo.PROPIO || Tema.sePuedePropio }, { it.nombre }, { it == Tema.fondo }, { intArrayOf(it.fondo, it.superficie2) }) {
            if (it == Tema.Fondo.PROPIO) elegirColor(tr("Tu fondo"), Tema.fondoPropio) { c -> Tema.elegirFondoPropio(this, c); armar() }
            else { Tema.elegir(this, it); armar() }
        }

        titulo(tr("Diseño"), tr("El clásico es el original de NyAnime"))
        contenido.addView(LinearLayout(this).apply {
            listOf(true to tr("Moderno"), false to tr("Clásico")).forEachIndexed { i, (cual, nombre) ->
                addView(EstiloSala.boton(context, nombre, lleno = moderno == cual) { moderno = cual; armar() },
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { if (i > 0) leftMargin = dp(context, 10) })
            }
        })
        titulo("Idioma / Language", tr("La app se vuelve a abrir para cambiarlo"))
        contenido.addView(LinearLayout(this).apply {
            listOf(Idioma.Opcion.AUTOMATICO to tr("Automático"), Idioma.Opcion.ESPANOL to "Español", Idioma.Opcion.INGLES to "English").forEachIndexed { i, (cual, nombre) ->
                val esta = (idioma ?: Idioma.Opcion.AUTOMATICO.name) == cual.name
                addView(EstiloSala.boton(context, nombre, lleno = esta) { idioma = cual.name.takeIf { cual != Idioma.Opcion.AUTOMATICO }; armar() }.apply { setPadding(0, dp(context, 10), 0, dp(context, 10)) },
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { if (i > 0) leftMargin = dp(context, 10) })
            }
        })
        contenido.espacio(28)
        contenido.addView(EstiloSala.boton(this, if (elegido() == alEntrar && idioma == idiomaAntes) tr("Listo") else tr("Aplicar")) { salir() })
        contenido.espacio(10)
        contenido.addView(EstiloSala.texto(this, tr("Claro u oscuro se elige en Ajustes → Configuración general."), 13f, EstiloSala.SUAVE).apply { gravity = Gravity.CENTER })
    }

    /** Tono, intensidad y brillo con barras, o el código del color. */
    private fun elegirColor(titulo: String, inicial: Int, listo: (Int) -> Unit) {
        val esFondo = titulo == tr("Tu fondo")
        val hsv = FloatArray(3).also { Color.colorToHSV(inicial, it) }
        fun color() = Color.HSVToColor(hsv)
        val muestra = TextView(this).apply { text = tr("Así se ve"); textSize = 16f; gravity = Gravity.CENTER; setPadding(0, dp(context, 18), 0, dp(context, 18)) }
        val codigo = EstiloSala.campo(this, "#FF9800")
        var escribiendo = false
        fun pintar(conCodigo: Boolean = true) {
            val c = if (esFondo) Tema.fondoOscuro(color(), 0f) else Tema.acentoClaro(color())
            muestra.background = EstiloSala.fondo(c, 14, this, 0xFF4A4F5C.toInt())
            muestra.setTextColor(if (esFondo) EstiloSala.TEXTO else Color.BLACK)
            if (conCodigo) { escribiendo = true; codigo.setText(String.format("#%06X", color() and 0xFFFFFF)); escribiendo = false }
        }
        val barras = ArrayList<android.widget.SeekBar>()
        val caja = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(context, 20), dp(context, 12), dp(context, 20), 0)
            addView(muestra)
            listOf(tr("Tono") to 360, tr("Intensidad") to 100, tr("Brillo") to 100).forEachIndexed { i, (nombre, maximo) ->
                espacio(12)
                addView(EstiloSala.texto(context, nombre, 13f, EstiloSala.SUAVE))
                addView(android.widget.SeekBar(context).apply {
                    max = maximo
                    progress = if (i == 0) hsv[0].toInt() else (hsv[i] * 100).toInt()
                    contentDescription = nombre
                    setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
                        override fun onProgressChanged(b: android.widget.SeekBar, v: Int, delUsuario: Boolean) {
                            if (!delUsuario) return
                            hsv[i] = if (i == 0) v.toFloat() else v / 100f
                            pintar()
                        }
                        override fun onStartTrackingTouch(b: android.widget.SeekBar) {}
                        override fun onStopTrackingTouch(b: android.widget.SeekBar) {}
                    })
                    barras += this
                })
            }
            espacio(12)
            addView(EstiloSala.texto(context, tr("Código (opcional)"), 13f, EstiloSala.SUAVE))
            addView(codigo)
            espacio(8)
            addView(EstiloSala.texto(context, if (esFondo) tr("Se oscurece lo necesario para que los textos se lean. Se nota en modo oscuro.") else tr("Se ajusta lo necesario para que los textos se lean."), 12f, EstiloSala.SUAVE))
        }
        codigo.addTextChangedListener(object : android.text.TextWatcher {
            override fun afterTextChanged(s: android.text.Editable) {
                if (escribiendo) return
                val h = s.toString().trim().removePrefix("#")
                if (!Regex("[0-9a-fA-F]{6}").matches(h)) return
                Color.colorToHSV(0xFF000000.toInt() or h.toInt(16), hsv)
                barras.forEachIndexed { i, b -> b.progress = if (i == 0) hsv[0].toInt() else (hsv[i] * 100).toInt() }
                pintar(conCodigo = false)
            }
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })
        pintar()
        // Fondo oscuro siempre, como el resto de esta pantalla
        val ventana = androidx.appcompat.app.AlertDialog.Builder(this).setTitle(null)
            .setView(ScrollView(this).apply { setBackgroundColor(EstiloSala.SUPERFICIE); addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(EstiloSala.texto(context, titulo, 20f, negrita = true).apply { setPadding(dp(context, 20), dp(context, 18), dp(context, 20), 0) })
                addView(caja)
                addView(LinearLayout(context).apply { id = android.R.id.extractArea; setPadding(dp(context, 20), dp(context, 16), dp(context, 20), dp(context, 20)) })
            }) }).create()
        ventana.show()
        ventana.findViewById<LinearLayout>(android.R.id.extractArea)?.apply {
            addView(EstiloSala.boton(context, tr("Usar este")) { ventana.dismiss(); listo(color()) })
            addView(EstiloSala.boton(context, tr("Cancelar"), lleno = false) { ventana.dismiss() }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { leftMargin = dp(context, 10) })
        }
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
                        contentDescription = nombre(o) + if (esta(o)) tr(", elegido") else ""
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
