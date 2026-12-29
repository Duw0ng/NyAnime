package com.duwongsoftware.NyAnime.Actividades.Ajustes

import com.duwongsoftware.nyanime.idioma.trFrase
import com.duwongsoftware.nyanime.idioma.tr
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
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.duwongsoftware.NyAnime.R
import com.duwongsoftware.NyAnime.Utiles.Actualizaciones
import com.duwongsoftware.NyAnime.Utiles.InstaladorApk
import com.duwongsoftware.NyAnime.Utiles.Fuentes.EstadoWebs
import com.duwongsoftware.NyAnime.Utiles.Fuentes.ExtensionInstalada
import com.duwongsoftware.NyAnime.Utiles.Fuentes.Extensiones
import com.duwongsoftware.NyAnime.Utiles.Fuentes.Fuentes
import com.duwongsoftware.NyAnime.Utiles.Fuentes.ProbadorFuentes
import com.duwongsoftware.nyanime.api.ApiFuentes
import com.duwongsoftware.nyanime.api.EstadoWeb
import com.duwongsoftware.nyanime.api.Fuente
import com.duwongsoftware.nyanime.extensiones.ListasExtensiones
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.drop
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
        contenido.addView(texto(tr("Extensiones"), 22f, negrita = true))
        contenido.addView(texto(
            tr("Cada extensión suma una web a NyAnime. Las de NyAnime se instalan desde acá con un toque. ") +
            tr("Si instalás el APK de otra persona, no se usa hasta que confíes en ella: ") +
            tr("hacelo solo si la conocés, porque puede ejecutar código dentro de la app."),
            14f, alfa = 0.75f).apply { setPadding(0, dp(6), 0, dp(12)) })
        cargando = ProgressBar(this).apply { isIndeterminate = true }
        contenido.addView(cargando)
        lista = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        contenido.addView(lista)
        setContentView(ScrollView(this).apply {
            setBackgroundColor(com.duwongsoftware.NyAnime.Utiles.Tema.fondo(this@ExtensionesActivity))
            addView(contenido)
        })
        // Terminó (o se canceló) una instalación
        lifecycleScope.launch { InstaladorApk.cambios.drop(1).collect { recargar(); buscarEnGitHub() } }
        buscarEnGitHub()
    }

    /** Lo publicado en GitHub: lo que falta instalar y lo que tiene una versión nueva. null = todavía no se sabe. */
    private var publicado: Actualizaciones.Resultado? = null
    private var sinPublicado = false

    private fun buscarEnGitHub() {
        lifecycleScope.launch {
            try { publicado = withContext(Dispatchers.IO) { Actualizaciones.buscar(this@ExtensionesActivity, anotar = false) }; sinPublicado = false }
            catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { sinPublicado = true }
            if (cargando.visibility != View.VISIBLE) mostrar(Extensiones.instaladas)
        }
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
        if (Fuentes.integradas.isNotEmpty()) lista.addView(seccion(tr("Integradas")))
        Fuentes.integradas.forEach { f ->
            lista.addView(tarjeta(f.nombre, tr("{0} · viene con la app", f.dominio), null).also { t ->
                t.addView(fila(boton(tr("Probar")) { probar(listOf(f)) }))
            })
        }

        lista.addView(seccion(tr("Instaladas ({0})", extensiones.size)))
        if (extensiones.isEmpty()) {
            lista.addView(texto(tr("Todavía no hay extensiones instaladas."), 14f, alfa = 0.7f).apply {
                setPadding(0, dp(4), 0, dp(4))
            })
        }
        extensiones.forEach { ext -> lista.addView(tarjetaExtension(ext)) }

        val faltan = publicado?.disponibles.orEmpty().filter { n -> extensiones.none { it.paquete == n.paquete } }
        if (publicado == null || faltan.isNotEmpty()) lista.addView(seccion(tr("Para instalar")))
        if (publicado == null) lista.addView(texto(if (sinPublicado) tr("No se pudo traer la lista. Revisá tu conexión y volvé a entrar.") else tr("Buscando…"), 14f, alfa = 0.7f))
        faltan.forEach { n ->
            val datos = listOf(n.versionNueva.let { if (it.startsWith("v")) it else "v$it" }, if (n.lista.isBlank()) tr("de NyAnime") else tr("de {0}", n.lista), ListasExtensiones.idioma(n.idioma))
            lista.addView(tarjeta(n.nombre, datos.filter { it.isNotBlank() }.joinToString(" · "), null).also { t ->
                t.addView(fila(boton(tr("Instalar")) { InstaladorApk.instalar(this, n) }))
            })
        }

        mostrarListas()

        lista.addView(texto(
            tr("¿Querés crear una, para una web en cualquier idioma? La guía está en GitHub. ") +
            tr("API de extensiones: versión {0}.", ApiFuentes.VERSION),
            12f, alfa = 0.6f).apply { setPadding(0, dp(16), 0, 0) })
    }

    /** Las listas de otras personas: sus extensiones aparecen arriba, en "Para instalar". */
    private fun mostrarListas() {
        lista.addView(seccion(tr("Listas de otras personas")))
        lista.addView(texto("Si alguien publica sus extensiones, agregá su lista y las vas a ver acá. NyAnime no las revisa.", 13f, alfa = 0.7f)
            .apply { setPadding(0, 0, 0, dp(8)) })
        val urls = Actualizaciones.listas(this)
        urls.forEach { u ->
            lista.addView(tarjeta(ListasExtensiones.nombre(u), u, null).also { t ->
                t.addView(fila(boton(tr("Quitar")) { Actualizaciones.ponerListas(this, urls - u); mostrar(Extensiones.instaladas); buscarEnGitHub() }))
            })
        }
        lista.addView(fila(boton(tr("Agregar una lista")) { agregarLista() }))
    }

    private fun agregarLista() {
        val campo = EditText(this).apply { hint = "usuario/repositorio"; isSingleLine = true }
        val ventana = AlertDialog.Builder(this, R.style.CustomAlertDialogStyle)
            .setTitle(tr("Agregar una lista"))
            .setMessage(tr("Escribí el repositorio de GitHub de quien las hizo, o el link a su index.json.\n\n") +
                tr("Una extensión puede ejecutar código dentro de la app: agregá solo listas de gente en la que confíes."))
            .setView(campo)
            .setPositiveButton(tr("Agregar"), null)
            .setNegativeButton(tr("Cancelar"), null)
            .show()
        ventana.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener { b ->
            val url = ListasExtensiones.normalizar(campo.text.toString())
            when {
                url == null -> campo.error = tr("Tiene que ser usuario/repositorio o un link https a un .json")
                url in Actualizaciones.listas(this) -> campo.error = tr("Ya la agregaste")
                else -> {
                    b.isEnabled = false
                    lifecycleScope.launch {
                        try {
                            val hay = withContext(Dispatchers.IO) { ListasExtensiones.traer(url, windows = false) }
                            Actualizaciones.ponerListas(this@ExtensionesActivity, Actualizaciones.listas(this@ExtensionesActivity) + url)
                            ventana.dismiss()
                            Toast.makeText(this@ExtensionesActivity, if (hay.isEmpty()) tr("Agregada, pero todavía no tiene extensiones para Android") else tr("Agregada: {0} para instalar", hay.size), Toast.LENGTH_LONG).show()
                            buscarEnGitHub()
                        } catch (e: kotlinx.coroutines.CancellationException) { throw e
                        } catch (e: Exception) {
                            campo.error = tr("No se pudo agregar: {0}", e.message)
                            b.isEnabled = true
                        }
                    }
                }
            }
        }
    }

    private fun tarjetaExtension(ext: ExtensionInstalada): LinearLayout {
        val estado = when {
            !ext.confiable -> tr("Sin confirmar: no se usa hasta que confíes en ella")
            ext.error != null -> tr("Error: {0}", ext.error)
            else -> tr("Activa · fuentes: ") + ext.fuentes.joinToString {
                if (Fuentes.esPrincipal(this, it)) tr("{0} ★ principal", it.nombre) else it.nombre
            }
        }
        val t = tarjeta(ext.nombre, (listOf("v${ext.version}", ext.paquete) + ext.fuentes.map { ListasExtensiones.idioma(it.idioma) }.distinct()).filter { it.isNotBlank() }.joinToString(" · "), estado)
        ext.fuentes.firstOrNull()?.let { EstadoWebs.estados.value[it.id] }?.let { d ->
            t.addView(texto(EstadoWebs.corto(d), 13f).apply { if (d.estado != EstadoWeb.ANDA) setTextColor(colorAcento) })
        }
        val botones = mutableListOf<View>()
        publicado?.extensiones?.firstOrNull { it.paquete == ext.paquete }?.let { n ->
            botones += boton(tr("Actualizar a {0}", n.versionNueva)) { InstaladorApk.instalar(this, n) }
        }
        if (ext.confiable) {
            if (ext.cargada) {
                ext.fuentes.filterNot { Fuentes.esPrincipal(this, it) }.forEach { f ->
                    botones += boton(if (ext.fuentes.size > 1) tr("Principal: {0}", f.nombre) else tr("Usar como principal")) {
                        Fuentes.elegirPrincipal(this, f); recargar()
                    }
                }
                botones += boton(tr("Probar")) { comprobar(ext) }
            }
            botones += boton(tr("No confiar")) { Extensiones.dejarDeConfiar(this, ext); recargar() }
        } else {
            botones += boton(tr("Confiar")) { pedirConfianza(ext) }
        }
        botones += boton(tr("Desinstalar")) { desinstalar(ext) }
        botones.chunked(3).forEach { t.addView(fila(*it.toTypedArray())) }
        return t
    }

    private fun pedirConfianza(ext: ExtensionInstalada) {
        AlertDialog.Builder(this, R.style.CustomAlertDialogStyle)
            .setTitle(tr("¿Confiar en {0}?", ext.nombre))
            .setMessage(
                tr("Esta extensión va a poder ejecutar código dentro de NyAnime.\n\n") +
                tr("Paquete: {0}\nFirma: {1}…\n\n", ext.paquete, ext.firma.take(16)) +
                tr("Si más adelante se actualiza con otra firma, se va a volver a bloquear.")
            )
            .setPositiveButton(tr("Confiar")) { _, _ -> Extensiones.confiar(this, ext); recargar() }
            .setNegativeButton(tr("Cancelar"), null)
            .show()
    }

    private fun desinstalar(ext: ExtensionInstalada) {
        Extensiones.dejarDeConfiar(this, ext)
        startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:${ext.paquete}")))
    }

    /** Dice si la web anda, está caída o cambió. Con "Detalle" se ve el informe completo. */
    private fun comprobar(ext: ExtensionInstalada) {
        val f = ext.fuentes.firstOrNull() ?: return
        val espera = AlertDialog.Builder(this, R.style.CustomAlertDialogStyle).setMessage(tr("Probando {0}…", f.nombre)).setCancelable(false).show()
        lifecycleScope.launch {
            val antes = EstadoWebs.estados.value[f.id]
            EstadoWebs.sospecha(f, ya = true)
            val d = withTimeoutOrNull(120_000) { EstadoWebs.estados.first { it[f.id] != null && it[f.id] !== antes }[f.id] }
            espera.dismiss()
            if (isFinishing) return@launch
            recargar()
            AlertDialog.Builder(this@ExtensionesActivity, R.style.CustomAlertDialogStyle)
                .setTitle(f.nombre).setMessage(d?.let { trFrase(it.explicacion(f.nombre)) } ?: tr("Tardó demasiado. Probá de nuevo en un rato."))
                .setPositiveButton(tr("Aceptar"), null)
                .setNeutralButton(tr("Detalle")) { _, _ -> probar(ext.fuentes) }
                .show()
            if (d?.estado == EstadoWeb.CAMBIO) com.duwongsoftware.NyAnime.Utiles.Actualizaciones.revisarExtension(this@ExtensionesActivity, ext.paquete)
        }
    }

    private fun probar(fuentes: List<Fuente>) {
        val campo = EditText(this).apply { hint = tr("Anime a buscar"); setText("one piece") }
        AlertDialog.Builder(this, R.style.CustomAlertDialogStyle)
            .setTitle(tr("Probar fuente"))
            .setView(campo)
            .setPositiveButton(tr("Probar")) { _, _ ->
                val busqueda = campo.text.toString().trim().ifEmpty { "one piece" }
                val espera = AlertDialog.Builder(this, R.style.CustomAlertDialogStyle)
                    .setMessage(tr("Probando…")).setCancelable(false).show()
                lifecycleScope.launch {
                    val informe = withContext(Dispatchers.IO) {
                        fuentes.joinToString("\n────────\n") { f ->
                            try { ProbadorFuentes.probar(f, busqueda) }
                            catch (e: Throwable) { tr("{0}: falló ({1}: {2})", f.nombre, e.javaClass.simpleName, e.message) }
                        }
                    }
                    espera.dismiss()
                    AlertDialog.Builder(this@ExtensionesActivity, R.style.CustomAlertDialogStyle)
                        .setTitle(tr("Resultado")).setMessage(informe)
                        .setPositiveButton(tr("Aceptar"), null).show()
                }
            }
            .setNegativeButton(tr("Cancelar"), null)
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
