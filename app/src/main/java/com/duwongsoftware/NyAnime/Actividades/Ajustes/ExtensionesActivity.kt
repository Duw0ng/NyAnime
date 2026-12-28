package com.duwongsoftware.NyAnime.Actividades.Ajustes

import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.duwongsoftware.NyAnime.R
import com.duwongsoftware.NyAnime.Utiles.Fuentes.EstadoWebs
import com.duwongsoftware.NyAnime.Utiles.Fuentes.ExtensionInstalada
import com.duwongsoftware.NyAnime.Utiles.Fuentes.Extensiones
import com.duwongsoftware.NyAnime.Utiles.Fuentes.Fuentes
import com.duwongsoftware.NyAnime.Utiles.Fuentes.ProbadorFuentes
import com.duwongsoftware.nyanime.api.ApiFuentes
import com.duwongsoftware.nyanime.api.EstadoWeb
import com.duwongsoftware.nyanime.api.Fuente
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Ajustes > Extensiones: lista las fuentes integradas y las extensiones instaladas (APKs aparte),
 * y permite confiar en ellas, probarlas o desinstalarlas.
 */
class ExtensionesActivity : AppCompatActivity() {

    private lateinit var lista: LinearLayout
    private lateinit var cargando: ProgressBar

    private val colorTexto by lazy { ContextCompat.getColor(this, R.color.color_text_primary) }
    private val colorFondo by lazy { com.duwongsoftware.NyAnime.Utiles.Tema.superficie(this) }
    private val colorAcento by lazy { com.duwongsoftware.NyAnime.Utiles.Tema.acento(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val contenido = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(24))
        }
        contenido.addView(texto("Extensiones", 22f, negrita = true))
        contenido.addView(texto(
            "Las extensiones son apps aparte que suman webs a NyAnime. Instalá el APK de la extensión " +
            "y volvé a esta pantalla. Por seguridad, una extensión nueva no se usa hasta que la marques como confiable: " +
            "solo confiá en extensiones de quien conozcas, porque pueden ejecutar código dentro de la app.",
            14f, alfa = 0.75f).apply { setPadding(0, dp(6), 0, dp(12)) })
        cargando = ProgressBar(this).apply { isIndeterminate = true }
        contenido.addView(cargando)
        lista = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        contenido.addView(lista)
        setContentView(ScrollView(this).apply {
            setBackgroundColor(com.duwongsoftware.NyAnime.Utiles.Tema.fondo(this@ExtensionesActivity))
            addView(contenido)
        })
    }

    override fun onResume() {
        super.onResume()
        recargar()   // por si se instaló o desinstaló algo mientras tanto
    }

    private fun recargar() {
        cargando.visibility = View.VISIBLE
        lifecycleScope.launch {
            val extensiones = withContext(Dispatchers.IO) { Extensiones.cargar(this@ExtensionesActivity) }
            cargando.visibility = View.GONE
            mostrar(extensiones)
        }
    }

    private fun mostrar(extensiones: List<ExtensionInstalada>) {
        lista.removeAllViews()
        if (Fuentes.integradas.isNotEmpty()) lista.addView(seccion("Integradas"))
        Fuentes.integradas.forEach { f ->
            lista.addView(tarjeta(f.nombre, "${f.dominio} · viene con la app", null).also { t ->
                t.addView(fila(boton("Probar") { probar(listOf(f)) }))
            })
        }

        lista.addView(seccion("Instaladas (${extensiones.size})"))
        if (extensiones.isEmpty()) {
            lista.addView(texto("Todavía no hay extensiones instaladas.", 14f, alfa = 0.7f).apply {
                setPadding(0, dp(4), 0, dp(4))
            })
        }
        extensiones.forEach { ext -> lista.addView(tarjetaExtension(ext)) }

        lista.addView(texto(
            "Para programar una: en el proyecto de Android Studio está el módulo extension-plantilla. " +
            "API de extensiones: versión ${ApiFuentes.VERSION}.",
            12f, alfa = 0.6f).apply { setPadding(0, dp(16), 0, 0) })
    }

    private fun tarjetaExtension(ext: ExtensionInstalada): LinearLayout {
        val estado = when {
            !ext.confiable -> "Sin confirmar: no se usa hasta que confíes en ella"
            ext.error != null -> "Error: ${ext.error}"
            else -> "Activa · fuentes: " + ext.fuentes.joinToString {
                if (Fuentes.esPrincipal(this, it)) "${it.nombre} ★ principal" else it.nombre
            }
        }
        val t = tarjeta(ext.nombre, "v${ext.version} · ${ext.paquete}", estado)
        ext.fuentes.firstOrNull()?.let { EstadoWebs.estados.value[it.id] }?.let { d ->
            t.addView(texto(EstadoWebs.corto(d), 13f).apply { if (d.estado != EstadoWeb.ANDA) setTextColor(colorAcento) })
        }
        val botones = mutableListOf<View>()
        if (ext.confiable) {
            if (ext.cargada) {
                ext.fuentes.filterNot { Fuentes.esPrincipal(this, it) }.forEach { f ->
                    botones += boton(if (ext.fuentes.size > 1) "Principal: ${f.nombre}" else "Usar como principal") {
                        Fuentes.elegirPrincipal(this, f); recargar()
                    }
                }
                botones += boton("Probar") { comprobar(ext) }
            }
            botones += boton("No confiar") { Extensiones.dejarDeConfiar(this, ext); recargar() }
        } else {
            botones += boton("Confiar") { pedirConfianza(ext) }
        }
        botones += boton("Desinstalar") { desinstalar(ext) }
        botones.chunked(3).forEach { t.addView(fila(*it.toTypedArray())) }
        return t
    }

    private fun pedirConfianza(ext: ExtensionInstalada) {
        AlertDialog.Builder(this, R.style.CustomAlertDialogStyle)
            .setTitle("¿Confiar en ${ext.nombre}?")
            .setMessage(
                "Esta extensión va a poder ejecutar código dentro de NyAnime.\n\n" +
                "Paquete: ${ext.paquete}\nFirma: ${ext.firma.take(16)}…\n\n" +
                "Si más adelante se actualiza con otra firma, se va a volver a bloquear."
            )
            .setPositiveButton("Confiar") { _, _ -> Extensiones.confiar(this, ext); recargar() }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun desinstalar(ext: ExtensionInstalada) {
        Extensiones.dejarDeConfiar(this, ext)
        startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:${ext.paquete}")))
    }

    /** Dice si la web anda, está caída o cambió. Con "Detalle" se ve el informe completo. */
    private fun comprobar(ext: ExtensionInstalada) {
        val f = ext.fuentes.firstOrNull() ?: return
        val espera = AlertDialog.Builder(this, R.style.CustomAlertDialogStyle).setMessage("Probando ${f.nombre}…").setCancelable(false).show()
        lifecycleScope.launch {
            val antes = EstadoWebs.estados.value[f.id]
            EstadoWebs.sospecha(f, ya = true)
            val d = withTimeoutOrNull(120_000) { EstadoWebs.estados.first { it[f.id] != null && it[f.id] !== antes }[f.id] }
            espera.dismiss()
            if (isFinishing) return@launch
            recargar()
            AlertDialog.Builder(this@ExtensionesActivity, R.style.CustomAlertDialogStyle)
                .setTitle(f.nombre).setMessage(d?.explicacion(f.nombre) ?: "Tardó demasiado. Probá de nuevo en un rato.")
                .setPositiveButton("Aceptar", null)
                .setNeutralButton("Detalle") { _, _ -> probar(ext.fuentes) }
                .show()
            if (d?.estado == EstadoWeb.CAMBIO) com.duwongsoftware.NyAnime.Utiles.Actualizaciones.revisarExtension(this@ExtensionesActivity, ext.paquete)
        }
    }

    private fun probar(fuentes: List<Fuente>) {
        val campo = EditText(this).apply { hint = "Anime a buscar"; setText("one piece") }
        AlertDialog.Builder(this, R.style.CustomAlertDialogStyle)
            .setTitle("Probar fuente")
            .setView(campo)
            .setPositiveButton("Probar") { _, _ ->
                val busqueda = campo.text.toString().trim().ifEmpty { "one piece" }
                val espera = AlertDialog.Builder(this, R.style.CustomAlertDialogStyle)
                    .setMessage("Probando…").setCancelable(false).show()
                lifecycleScope.launch {
                    val informe = withContext(Dispatchers.IO) {
                        fuentes.joinToString("\n────────\n") { f ->
                            try { ProbadorFuentes.probar(f, busqueda) }
                            catch (e: Throwable) { "${f.nombre}: falló (${e.javaClass.simpleName}: ${e.message})" }
                        }
                    }
                    espera.dismiss()
                    AlertDialog.Builder(this@ExtensionesActivity, R.style.CustomAlertDialogStyle)
                        .setTitle("Resultado").setMessage(informe)
                        .setPositiveButton("Aceptar", null).show()
                }
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    // --- Piezas de interfaz ---

    private fun dp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()

    private fun texto(t: String, tam: Float, negrita: Boolean = false, alfa: Float = 1f) = TextView(this).apply {
        text = t
        setTextSize(TypedValue.COMPLEX_UNIT_SP, tam)
        setTextColor(colorTexto)
        alpha = alfa
        if (negrita) setTypeface(typeface, Typeface.BOLD)
    }

    private fun seccion(t: String) = texto(t, 18f, negrita = true).apply { setPadding(0, dp(16), 0, dp(6)) }

    private fun tarjeta(titulo: String, subtitulo: String, estado: String?) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(colorFondo)
        setPadding(dp(14), dp(12), dp(14), dp(8))
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { bottomMargin = dp(10) }
        addView(texto(titulo, 17f, negrita = true))
        addView(texto(subtitulo, 12f, alfa = 0.7f))
        if (estado != null) addView(texto(estado, 13f).apply { setPadding(0, dp(4), 0, 0) })
    }

    private fun fila(vararg vistas: View) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.END
        vistas.forEach { addView(it) }
    }

    private fun boton(t: String, accion: () -> Unit) = Button(this, null, android.R.attr.borderlessButtonStyle).apply {
        text = t
        setTextColor(colorAcento)
        setOnClickListener { accion() }
    }
}
