package com.duwongsoftware.NyAnime.Actividades

import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.duwongsoftware.NyAnime.Actividades.Ajustes.ConfiguracionPrincipal
import com.duwongsoftware.NyAnime.Actividades.Ajustes.ExtensionesActivity
import com.duwongsoftware.NyAnime.ExtractCookiesActivity
import com.duwongsoftware.NyAnime.Fragmentos.FavoritosFragments.DescargasFragment
import com.duwongsoftware.NyAnime.R
import com.duwongsoftware.NyAnime.Utiles.Fuentes.Extensiones
import com.duwongsoftware.NyAnime.Utiles.Fuentes.Fuentes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Se muestra cuando no hay ninguna extensión instalada y confiable.
 * NyAnime es una base: sin una extensión no hay de dónde sacar animes, pero las descargas
 * y los ajustes se pueden usar igual.
 */
class BienvenidaActivity : AppCompatActivity() {

    private lateinit var estado: TextView
    private lateinit var empezar: Button

    private val colorTexto by lazy { ContextCompat.getColor(this, R.color.color_text_primary) }
    private val colorAcento by lazy { ContextCompat.getColor(this, R.color.color_primary) }
    private val colorTarjeta by lazy { ContextCompat.getColor(this, R.color.color_background_secondary) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val contenido = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), dp(32), dp(24), dp(32))
        }
        contenido.addView(ImageView(this).apply {
            setImageResource(R.mipmap.ic_launcher_foreground)
            layoutParams = LinearLayout.LayoutParams(dp(170), dp(170))
        })
        contenido.addView(texto("Bienvenido a NyAnime", 26f, negrita = true, centro = true))
        contenido.addView(texto(
            "NyAnime funciona con extensiones: cada una suma una web de anime. " +
            "Para empezar, instalá al menos una y marcala como confiable.",
            15f, alfa = 0.75f, centro = true).apply { setPadding(0, dp(8), 0, dp(20)) })

        listOf(
            "1" to "Instalá el APK de una extensión (por ejemplo, NyAnime: JKAnime).",
            "2" to "Entrá a Extensiones y tocá Confiar en la que instalaste.",
            "3" to "Volvé acá y tocá Empezar."
        ).forEach { (n, t) -> contenido.addView(paso(n, t)) }

        estado = texto("", 13f, alfa = 0.7f, centro = true).apply { setPadding(0, dp(14), 0, dp(4)) }
        contenido.addView(estado)

        empezar = botonLleno("Empezar") {
            startActivity(Intent(this, ExtractCookiesActivity::class.java))
            finish()
        }.apply { visibility = View.GONE }
        contenido.addView(empezar)
        contenido.addView(botonLleno("Extensiones") {
            startActivity(Intent(this, ExtensionesActivity::class.java))
        })
        contenido.addView(botonSimple("Mis descargas") {
            startActivity(Intent(this, DescargasActivity::class.java))
        })
        contenido.addView(botonSimple("Ajustes") {
            startActivity(Intent(this, ConfiguracionPrincipal::class.java))
        })

        setContentView(ScrollView(this).apply {
            setBackgroundColor(ContextCompat.getColor(this@BienvenidaActivity, R.color.color_background_terciary))
            isFillViewport = true
            addView(contenido)
        })
    }

    override fun onResume() {
        super.onResume()
        // Al volver de Extensiones: si ya hay una confiable, aparece "Empezar"
        lifecycleScope.launch {
            val extensiones = withContext(Dispatchers.IO) { Extensiones.cargar(this@BienvenidaActivity) }
            val hay = Fuentes.hayAlguna
            empezar.visibility = if (hay) View.VISIBLE else View.GONE
            estado.text = when {
                hay -> "Listo: ya hay ${Fuentes.todas.size} fuente(s) para usar."
                extensiones.isNotEmpty() -> "Hay ${extensiones.size} extensión(es) instalada(s) sin confirmar o con error. Revisalas en Extensiones."
                else -> "Todavía no hay extensiones instaladas."
            }
        }
    }

    // ---------------------------------------------------------------- piezas

    private fun dp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()

    private fun texto(t: String, tam: Float, negrita: Boolean = false, alfa: Float = 1f, centro: Boolean = false) =
        TextView(this).apply {
            text = t
            setTextSize(TypedValue.COMPLEX_UNIT_SP, tam)
            setTextColor(colorTexto)
            alpha = alfa
            if (negrita) setTypeface(typeface, Typeface.BOLD)
            if (centro) gravity = Gravity.CENTER
        }

    private fun paso(numero: String, t: String) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = GradientDrawable().apply { cornerRadius = dp(12).toFloat(); setColor(colorTarjeta) }
        setPadding(dp(14), dp(12), dp(14), dp(12))
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { bottomMargin = dp(8) }
        addView(TextView(this@BienvenidaActivity).apply {
            text = numero
            gravity = Gravity.CENTER
            setTextColor(0xFFFFFFFF.toInt())
            setTypeface(typeface, Typeface.BOLD)
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(colorAcento) }
            layoutParams = LinearLayout.LayoutParams(dp(28), dp(28)).apply { marginEnd = dp(12) }
        })
        addView(texto(t, 14f).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
    }

    private fun botonLleno(t: String, accion: () -> Unit) = Button(this).apply {
        text = t
        isAllCaps = false
        setTextColor(0xFFFFFFFF.toInt())
        setTypeface(typeface, Typeface.BOLD)
        background = GradientDrawable().apply { cornerRadius = dp(24).toFloat(); setColor(colorAcento) }
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)).apply { topMargin = dp(10) }
        setOnClickListener { accion() }
    }

    private fun botonSimple(t: String, accion: () -> Unit) = Button(this, null, android.R.attr.borderlessButtonStyle).apply {
        text = t
        isAllCaps = false
        setTextColor(colorAcento)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44)).apply { topMargin = dp(4) }
        setOnClickListener { accion() }
    }
}

/** Muestra la pestaña de Descargas sola, para poder ver lo descargado aunque no haya extensiones. */
class DescargasActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val contenedor = FrameLayout(this).apply {
            id = View.generateViewId()
            setBackgroundColor(ContextCompat.getColor(this@DescargasActivity, R.color.color_background_primary))
        }
        setContentView(contenedor)
        if (savedInstanceState == null) {
            supportFragmentManager.beginTransaction().replace(contenedor.id, DescargasFragment()).commit()
        }
    }
}
