package com.duwongsoftware.NyAnime.Actividades.Ajustes

import com.duwongsoftware.nyanime.idioma.tr
import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.duwongsoftware.NyAnime.R
import com.duwongsoftware.NyAnime.Utiles.RegistroErrores
import com.duwongsoftware.NyAnime.Utiles.Tema
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Ajustes > Reportar un problema: arma un archivo con lo necesario para entenderlo. No envía nada solo. */
class ReporteActivity : AppCompatActivity() {
    private lateinit var campo: EditText
    private lateinit var vista: TextView
    private var texto = ""
    private var despues: (() -> Unit)? = null

    private val elegirDestino = registerForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        val seguir = despues
        despues = null
        if (uri == null) return@registerForActivityResult
        val contenido = texto
        lifecycleScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching { contentResolver.openOutputStream(uri, "wt")!!.use { it.write(contenido.toByteArray()) } }.isSuccess
            }
            Toast.makeText(this@ReporteActivity, if (ok) tr("Informe guardado") else tr("No se pudo guardar"), Toast.LENGTH_SHORT).show()
            if (ok) seguir?.invoke()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val contenido = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(16), dp(16), dp(24)) }
        contenido.addView(escribir(tr("Reportar un problema"), 22f).apply { setTypeface(typeface, Typeface.BOLD) })
        contenido.addView(escribir(
            tr("Se arma un archivo con la versión, tu equipo, el estado de las webs y lo último que registró la app. No lleva tus cuentas, claves ni links, ") +
            tr("pero puede nombrar algún anime que hayas abierto. No se envía nada solo: lo ves, lo guardás y lo mandás vos."), 14f).apply { alpha = 0.75f; setPadding(0, dp(6), 0, dp(12)) })
        campo = EditText(this).apply {
            hint = tr("¿Qué pasó? ¿Qué estabas haciendo?")
            setTextColor(color(R.color.color_text_primary))
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            minLines = 3
            gravity = Gravity.TOP
            setText(savedInstanceState?.getString("problema") ?: intent.getStringExtra("problema").orEmpty())
        }
        contenido.addView(campo)
        contenido.addView(boton(tr("Reportar en GitHub")) { armar { guardar { abrirGitHub() } } })
        contenido.addView(boton(tr("Solo guardar el archivo")) { armar { guardar(null) } })
        contenido.addView(boton(tr("Ver qué se incluye")) { armar { vista.text = recortado(); vista.visibility = View.VISIBLE } })
        vista = escribir("", 11f).apply {
            typeface = Typeface.MONOSPACE
            setTextIsSelectable(true)
            setBackgroundColor(Tema.superficie(this@ReporteActivity))
            setPadding(dp(10), dp(10), dp(10), dp(10))
            visibility = View.GONE
        }
        contenido.addView(vista)
        setContentView(ScrollView(this).apply { setBackgroundColor(Tema.fondo(this@ReporteActivity)); addView(contenido) })
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("problema", campo.text.toString())
    }

    private fun armar(listo: () -> Unit) {
        val problema = campo.text.toString()
        lifecycleScope.launch {
            texto = withContext(Dispatchers.IO) { RegistroErrores.informe(applicationContext, problema) }
            listo()
        }
    }

    private fun guardar(seguir: (() -> Unit)?) {
        despues = seguir
        elegirDestino.launch("NyAnime-informe-${SimpleDateFormat("yyyy-MM-dd-HHmm", Locale.US).format(Date())}.txt")
    }

    /** Un texto muy largo traba la pantalla: se muestra el principio y el final. */
    private fun recortado() = if (texto.length <= 20_000) texto else texto.take(8_000) + "\n\n[…]\n\n" + texto.takeLast(12_000)

    private fun abrirGitHub() {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(RegistroErrores.link(this, campo.text.toString()))))
        } catch (e: Exception) {
            Toast.makeText(this, tr("No hay un navegador para abrir GitHub"), Toast.LENGTH_SHORT).show()
        }
    }

    private fun color(id: Int) = ContextCompat.getColor(this, id)
    private fun dp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()
    private fun escribir(t: String, tam: Float) = TextView(this).apply { text = t; setTextSize(TypedValue.COMPLEX_UNIT_SP, tam); setTextColor(color(R.color.color_text_primary)) }
    private fun boton(t: String, accion: () -> Unit) = Button(this, null, android.R.attr.borderlessButtonStyle).apply {
        text = t
        setTextColor(Tema.acento(this@ReporteActivity))
        gravity = Gravity.START or Gravity.CENTER_VERTICAL
        setOnClickListener { accion() }
    }
}
