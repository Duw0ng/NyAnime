package com.duwongsoftware.NyAnime.Actividades

import com.duwongsoftware.nyanime.idioma.tr
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.duwongsoftware.NyAnime.Utiles.Salas.EstiloSala
import com.duwongsoftware.NyAnime.Utiles.Salas.EstiloSala.dp
import com.duwongsoftware.nyanime.remoto.ClienteRemoto
import com.duwongsoftware.nyanime.remoto.ErrorRemoto
import com.duwongsoftware.nyanime.remoto.Ordenes
import com.squareup.picasso.Picasso
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.util.Locale

/** El celular como control remoto de NyAnime en la PC. */
class ControlRemotoActivity : AppCompatActivity() {
    companion object {
        private fun archivo(c: Context) = File(c.filesDir, "control_remoto.json")
        fun vinculado(c: Context) = archivo(c).exists()
    }

    private lateinit var contenido: LinearLayout
    private val cliente by lazy { ClienteRemoto(archivo(applicationContext)) }
    private var trabajo: Job? = null
    private var ocupado = false
    private var error: String? = null
    private var conIp = false
    private var confirmando = false
    private var escrito = ""
    private var ipEscrita = ""

    // Lo que cambia mientras se controla
    private var panel: Panel? = null
    private var estado = JSONObject()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        supportActionBar?.hide()
        contenido = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(context, 18), dp(context, 24), dp(context, 18), dp(context, 24))
        }
        setContentView(ScrollView(this).apply {
            setBackgroundColor(EstiloSala.FONDO)
            isFillViewport = true
            addView(contenido)
        })
        armar()
    }

    override fun onStart() { super.onStart(); seguir() }

    override fun onStop() {
        super.onStop()
        trabajo?.cancel()
        trabajo = null
        val c = cliente
        Thread { c.cerrar() }.start()
    }

    /** Pregunta cómo va la PC una vez por segundo, mientras se ve esta pantalla. */
    private fun seguir() {
        trabajo?.cancel()
        if (!cliente.vinculada) return
        trabajo = lifecycleScope.launch {
            while (isActive) {
                mandar(Ordenes.ESTADO, 0)
                delay(if (error == null) 1_000 else 3_000)
            }
        }
    }

    private suspend fun mandar(orden: String, numero: Long) {
        try {
            estado = withContext(Dispatchers.IO) { cliente.pedir(orden, numero) }
            error = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = if (e is ErrorRemoto) e.message else tr("Algo salió mal con la conexión")
            estado = JSONObject()
        }
        mostrar()
    }

    private fun orden(orden: String, numero: Long = 0) {
        lifecycleScope.launch {
            mandar(orden, numero)
            delay(300) // la PC tarda un instante en cumplirla
            if (error == null) mandar(Ordenes.ESTADO, 0)
        }
    }

    /** Los botones de volumen del celular manejan el de la PC. */
    override fun onKeyDown(codigo: Int, e: KeyEvent?): Boolean {
        if (panel != null && estado.optBoolean("viendo") && (codigo == KeyEvent.KEYCODE_VOLUME_UP || codigo == KeyEvent.KEYCODE_VOLUME_DOWN)) {
            orden(Ordenes.VOLUMEN, if (codigo == KeyEvent.KEYCODE_VOLUME_UP) 5 else -5)
            return true
        }
        return super.onKeyDown(codigo, e)
    }

    // ------------------------------------------------------------ pantallas

    private fun LinearLayout.espacio(alto: Int = 10) = addView(View(context), LinearLayout.LayoutParams(1, dp(context, alto)))

    private fun armar() {
        contenido.removeAllViews()
        panel = null
        contenido.addView(EstiloSala.texto(this, tr("Control remoto"), 28f, negrita = true))
        when {
            confirmando -> desvincular()
            cliente.vinculada -> { panel = Panel(); mostrar() }
            else -> vincular()
        }
    }

    private fun vincular() {
        val c = this
        contenido.addView(EstiloSala.texto(c, tr("Pausá, adelantá y cambiá de episodio en la PC desde acá. Los dos tienen que estar en el mismo wifi."), 14f, EstiloSala.SUAVE))
        contenido.espacio(16)
        contenido.addView(EstiloSala.texto(c, tr("En NyAnime de la PC: Ajustes → Control remoto. Activalo, tocá \"Vincular un celular\" y escribí acá el código que muestra."), 15f))
        contenido.espacio(14)
        val campo = EstiloSala.campo(c, "ABCD-2345").apply {
            textSize = 24f
            gravity = Gravity.CENTER
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            filters = arrayOf(InputFilter.AllCaps(), InputFilter.LengthFilter(12))
            setText(escrito)
        }
        contenido.addView(campo)
        val ip = EstiloSala.campo(c, tr("Dirección de la PC, ej. 192.168.0.5")).apply { setText(ipEscrita) }
        contenido.espacio()
        if (conIp) { contenido.addView(ip); contenido.espacio() }
        error?.let { contenido.addView(EstiloSala.texto(c, it, 14f, EstiloSala.ROJO)); contenido.espacio() }
        contenido.addView(EstiloSala.boton(c, if (ocupado) tr("Buscando la PC…") else tr("Vincular")) {
            if (ocupado) return@boton
            ocupado = true
            error = null
            escrito = campo.text.toString()
            ipEscrita = if (conIp) ip.text.toString() else ""
            armar()
            lifecycleScope.launch {
                try {
                    withContext(Dispatchers.IO) { cliente.vincular(escrito, "${Build.MANUFACTURER} ${Build.MODEL}".trim(), ipEscrita) }
                    escrito = ""
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    error = if (e is ErrorRemoto) e.message else tr("Algo salió mal. Probá de nuevo")
                } finally {
                    ocupado = false
                }
                armar()
                seguir()
            }
        })
        if (!conIp && error != null) {
            contenido.espacio()
            contenido.addView(EstiloSala.boton(c, tr("Escribir la dirección de la PC"), lleno = false) { escrito = campo.text.toString(); conIp = true; armar() })
        }
    }

    private fun desvincular() {
        contenido.addView(EstiloSala.texto(this, tr("¿Desvincular de {0}? Para volver a usarlo vas a necesitar un código nuevo.", cliente.nombrePC), 15f))
        contenido.espacio(14)
        contenido.addView(EstiloSala.boton(this, tr("Desvincular")) {
            trabajo?.cancel()
            lifecycleScope.launch { withContext(Dispatchers.IO) { cliente.desvincular() }; confirmando = false; error = null; armar() }
        })
        contenido.espacio()
        contenido.addView(EstiloSala.boton(this, tr("Cancelar"), lleno = false) { confirmando = false; armar() })
    }

    private fun mostrar() { panel?.mostrar(estado, error) }

    private inner class Panel {
        private val c = this@ControlRemotoActivity
        private var arrastrando = false
        private var portada = ""
        private var duracion = 0L
        private val donde = EstiloSala.texto(c, tr("Conectando con {0}…", cliente.nombrePC), 14f, EstiloSala.SUAVE)
        private val zona = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; visibility = View.GONE }
        private val imagen = ImageView(c).apply { scaleType = ImageView.ScaleType.CENTER_CROP; background = EstiloSala.fondo(EstiloSala.SUPERFICIE2, 14, c); clipToOutline = true }
        private val titulo = EstiloSala.texto(c, "", 20f, negrita = true).apply { gravity = Gravity.CENTER; maxLines = 2 }
        private val episodio = EstiloSala.texto(c, "", 14f, EstiloSala.SUAVE).apply { gravity = Gravity.CENTER }
        private val barra = SeekBar(c).apply { max = 1000 }
        private val va = EstiloSala.texto(c, "0:00", 13f, EstiloSala.SUAVE)
        private val total = EstiloSala.texto(c, "0:00", 13f, EstiloSala.SUAVE).apply { gravity = Gravity.END }
        private val pausa = redondo("▶", 76, 30f, true) { orden(Ordenes.PAUSA) }
        private val anterior = redondo("⏮", 52, 18f) { orden(Ordenes.ANTERIOR) }
        private val siguiente = redondo("⏭", 52, 18f) { orden(Ordenes.SIGUIENTE) }
        private val volumen = EstiloSala.texto(c, "", 15f).apply { gravity = Gravity.CENTER }
        private val saltar = EstiloSala.boton(c, tr("Saltar")) { orden(Ordenes.SALTAR) }

        init {
            contenido.addView(donde)
            contenido.espacio(16)
            contenido.addView(zona, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            zona.addView(imagen, LinearLayout.LayoutParams(dp(c, 170), dp(c, 243)))
            zona.espacio(14)
            zona.addView(titulo)
            zona.addView(episodio)
            zona.espacio(12)
            zona.addView(barra, ancho())
            zona.addView(LinearLayout(c).apply {
                addView(va, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(total, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                setPadding(dp(c, 14), 0, dp(c, 14), 0)
            }, ancho())
            zona.espacio(12)
            zona.addView(fila(anterior, redondo("-10", 52, 15f) { orden(Ordenes.MOVER, -10_000) }, pausa, redondo("+10", 52, 15f) { orden(Ordenes.MOVER, 10_000) }, siguiente))
            zona.espacio(14)
            zona.addView(saltar)
            zona.espacio(14)
            zona.addView(fila(redondo("–", 48, 20f) { orden(Ordenes.VOLUMEN, -5) }, volumen, redondo("+", 48, 20f) { orden(Ordenes.VOLUMEN, 5) }))
            zona.espacio(14)
            zona.addView(EstiloSala.boton(c, tr("Pantalla completa"), lleno = false) { orden(Ordenes.PANTALLA) })
            contenido.espacio(28)
            contenido.addView(EstiloSala.texto(c, tr("Desvincular"), 14f, EstiloSala.SUAVE).apply {
                gravity = Gravity.CENTER
                setPadding(0, dp(c, 10), 0, dp(c, 10))
                setOnClickListener { confirmando = true; armar() }
            }, ancho())
            barra.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar, p: Int, delUsuario: Boolean) { if (delUsuario) va.text = hora(duracion * p / 1000) }
                override fun onStartTrackingTouch(s: SeekBar) { arrastrando = true }
                override fun onStopTrackingTouch(s: SeekBar) { arrastrando = false; if (duracion > 0) orden(Ordenes.IR, duracion * s.progress / 1000) }
            })
        }

        private fun ancho() = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)

        private fun redondo(texto: String, tam: Int, letra: Float, lleno: Boolean = false, alTocar: () -> Unit): TextView =
            EstiloSala.texto(c, texto, letra, if (lleno) android.graphics.Color.BLACK else EstiloSala.TEXTO, true).apply {
                gravity = Gravity.CENTER
                background = EstiloSala.fondo(if (lleno) EstiloSala.NARANJA else EstiloSala.SUPERFICIE2, tam / 2, c)
                layoutParams = LinearLayout.LayoutParams(dp(c, tam), dp(c, tam))
                setOnClickListener { alTocar() }
            }

        private fun fila(vararg v: View) = LinearLayout(c).apply {
            gravity = Gravity.CENTER
            v.forEach { x ->
                val p = (x.layoutParams as? LinearLayout.LayoutParams) ?: LinearLayout.LayoutParams(dp(c, 130), ViewGroup.LayoutParams.WRAP_CONTENT)
                p.leftMargin = dp(c, 6)
                p.rightMargin = dp(c, 6)
                addView(x, p)
            }
        }

        private fun hora(ms: Long): String {
            val s = ms / 1000
            return if (s >= 3600) String.format(Locale.ROOT, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60) else String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60)
        }

        fun mostrar(e: JSONObject, error: String?) {
            val viendo = error == null && e.optBoolean("viendo")
            zona.visibility = if (viendo) View.VISIBLE else View.GONE
            donde.setTextColor(if (error != null) EstiloSala.ROJO else EstiloSala.SUAVE)
            donde.text = when {
                error != null -> error
                viendo -> if (e.optBoolean("tele")) tr("{0} lo está pasando a la tele", cliente.nombrePC) else tr("Reproduciendo en {0}", cliente.nombrePC)
                e.length() == 0 -> tr("Conectando con {0}…", cliente.nombrePC)
                else -> tr("Conectado con {0}. Abrí un episodio en la PC para controlarlo desde acá.", cliente.nombrePC)
            }
            if (!viendo) return
            titulo.text = e.optString("titulo")
            episodio.text = tr("Episodio {0}", e.optInt("episodio")) + (e.optInt("total").let { if (it > 0) tr(" de {0}", it) else "" }) + e.optString("mensaje").let { if (it.isBlank()) "" else "\n$it" }
            val i = e.optString("imagen")
            if (i != portada) {
                portada = i
                imagen.setImageDrawable(null)
                if (i.startsWith("http")) Picasso.get().load(i).into(imagen)
            }
            duracion = e.optLong("duracion")
            total.text = hora(duracion)
            if (!arrastrando) {
                va.text = hora(e.optLong("posicion"))
                barra.progress = if (duracion > 0) (e.optLong("posicion") * 1000 / duracion).toInt().coerceIn(0, 1000) else 0
            }
            pausa.text = if (e.optBoolean("reproduciendo")) "❚❚" else "▶"
            anterior.alpha = if (e.optBoolean("hayAnterior")) 1f else 0.35f
            siguiente.alpha = if (e.optBoolean("haySiguiente")) 1f else 0.35f
            volumen.text = if (e.has("volumen")) tr("Volumen {0} %", e.optInt("volumen")) else tr("Volumen")
            saltar.text = e.optString("saltar")
            saltar.visibility = if (e.optString("saltar").isBlank()) View.GONE else View.VISIBLE
        }
    }
}
