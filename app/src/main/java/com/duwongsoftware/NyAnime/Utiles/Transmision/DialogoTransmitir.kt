package com.duwongsoftware.NyAnime.Utiles.Transmision

import com.duwongsoftware.nyanime.idioma.trFrase
import com.duwongsoftware.nyanime.idioma.tr
import android.app.AlertDialog
import android.text.InputType
import android.util.TypedValue
import android.view.LayoutInflater
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.duwongsoftware.NyAnime.R
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Hoja "Transmitir a la TV": busca televisores (DLNA y LG webOS), manda el video y
 * después funciona como control remoto. Si ya hay una transmisión, abre directo el control.
 *
 * @param video lo que se está viendo ahora; null si solo se quiere controlar la transmisión en curso.
 */
class DialogoTransmitir(private val actividad: AppCompatActivity, private val video: VideoParaTV?) {

    private val hoja = BottomSheetDialog(actividad)
    private val vista = LayoutInflater.from(actividad).inflate(R.layout.dialogo_transmitir, null)

    private val subtitulo: TextView = vista.findViewById(R.id.TrSubtitulo)
    private val panelBuscar: LinearLayout = vista.findViewById(R.id.TrPanelBuscar)
    private val buscando: ProgressBar = vista.findViewById(R.id.TrBuscando)
    private val estadoBusqueda: TextView = vista.findViewById(R.id.TrEstadoBusqueda)
    private val lista: LinearLayout = vista.findViewById(R.id.TrLista)
    private val panelControl: LinearLayout = vista.findViewById(R.id.TrPanelControl)
    private val dispositivo: TextView = vista.findViewById(R.id.TrDispositivo)
    private val estado: TextView = vista.findViewById(R.id.TrEstado)
    private val panelBarra: View = vista.findViewById(R.id.TrPanelBarra)
    private val barra: SeekBar = vista.findViewById(R.id.TrBarra)
    private val tiempo: TextView = vista.findViewById(R.id.TrTiempo)
    private val duracion: TextView = vista.findViewById(R.id.TrDuracion)
    private val playPausa: MaterialButton = vista.findViewById(R.id.TrPlayPausa)
    private val atras: MaterialButton = vista.findViewById(R.id.TrAtras)
    private val adelante: MaterialButton = vista.findViewById(R.id.TrAdelante)
    private val botonSiguiente: MaterialButton = vista.findViewById(R.id.TrSiguiente)
    /** Cuando la sesión cambia sola (pasó al siguiente, terminó...), se refresca el panel. */
    private val oyente: () -> Unit = { actividad.runOnUiThread { if (hoja.isShowing && panelControl.isVisible) actualizarTextos() } }

    private var trabajoBusqueda: Job? = null
    private var trabajoPosicion: Job? = null
    private var arrastrando = false
    private val vistos = mutableSetOf<String>()

    fun mostrar() {
        hoja.setContentView(vista)
        hoja.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        hoja.behavior.skipCollapsed = true
        subtitulo.text = video?.titulo ?: SesionTransmision.video?.titulo.orEmpty()

        vista.findViewById<View>(R.id.TrBuscarDeNuevo).setOnClickListener { buscar() }
        vista.findViewById<View>(R.id.TrPorIp).setOnClickListener { pedirIp() }
        vista.findViewById<View>(R.id.TrOtraTele).setOnClickListener {
            if (video == null) Toast.makeText(actividad, tr("Abrí un episodio para mandarlo a otra tele"), Toast.LENGTH_SHORT).show()
            else mostrarBusqueda()
        }
        prepararControles()

        hoja.setOnDismissListener {
            trabajoBusqueda?.cancel()
            trabajoPosicion?.cancel()
            SesionTransmision.dejarDeEscuchar(oyente)
        }
        SesionTransmision.escuchar(oyente)
        if (SesionTransmision.activa) mostrarControl() else mostrarBusqueda()
        hoja.show()
    }

    // ------------------------------------------------------------------ buscar

    private fun mostrarBusqueda() {
        panelControl.isVisible = false
        panelBuscar.isVisible = true
        trabajoPosicion?.cancel()
        if (video == null) {
            estadoBusqueda.text = tr("No hay ningún video para mandar.")
            buscando.isVisible = false
            return
        }
        buscar()
    }

    private fun buscar() {
        trabajoBusqueda?.cancel()
        lista.removeAllViews()
        vistos.clear()
        buscando.isVisible = true
        estadoBusqueda.text = tr("Buscando televisores y Chromecast en tu Wi‑Fi…")
        if (ServidorTransmision.ipLocal() == null) {
            buscando.isVisible = false
            estadoBusqueda.text = tr("Conectá el celular al Wi‑Fi (el mismo de la tele).")
            return
        }
        trabajoBusqueda = actividad.lifecycleScope.launch {
            val encontrados = BuscadorTelevisores.buscar(actividad, 5000) { tv ->
                actividad.runOnUiThread { agregar(tv) }
            }
            buscando.isVisible = false
            estadoBusqueda.text = if (encontrados.isEmpty())
                tr("No apareció ninguna tele. Fijate que esté prendida y en el mismo Wi‑Fi.")
            else tr("Elegí dónde ver el episodio:")
        }
    }

    private fun agregar(tv: Televisor) {
        if (!vistos.add(tv.clave)) return
        val fila = TextView(actividad).apply {
            val detalle = listOf(tv.tipo.etiqueta, tv.modelo, tv.ip).filter { it.isNotBlank() }.joinToString(" · ")
            text = "${tv.nombre}\n$detalle"
            setTextColor(ContextCompat.getColor(actividad, R.color.color_text_primary))
            textSize = 15f
            val p = (12 * resources.displayMetrics.density).toInt()
            setPadding(p, p, p, p)
            val fondo = TypedValue()
            actividad.theme.resolveAttribute(android.R.attr.selectableItemBackground, fondo, true)
            setBackgroundResource(fondo.resourceId)
            setOnClickListener { transmitir(tv) }
        }
        lista.addView(fila)
    }

    /** Para LG que no aparecen solos (algunos routers bloquean la búsqueda). */
    private fun pedirIp() {
        val campo = EditText(actividad).apply {
            hint = "Ej: 192.168.0.25"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        }
        AlertDialog.Builder(actividad, R.style.CustomAlertDialogStyle)
            .setTitle(tr("IP del televisor LG"))
            .setMessage(tr("La ves en la tele en Configuración → Red → Estado de la red."))
            .setView(campo)
            .setPositiveButton(tr("Conectar")) { _, _ ->
                val ip = campo.text.toString().trim()
                if (Regex("""\d{1,3}(\.\d{1,3}){3}""").matches(ip)) transmitir(Televisor("LG webOS ($ip)", ip, TipoTV.WEBOS))
                else Toast.makeText(actividad, tr("Esa IP no parece válida"), Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton(tr("Cancelar"), null)
            .show()
    }

    private fun transmitir(tv: Televisor) {
        val v = video ?: return
        trabajoBusqueda?.cancel()
        buscando.isVisible = true
        estadoBusqueda.text = tr("Conectando con {0}…", tv.nombre)
        lista.isEnabled = false
        actividad.lifecycleScope.launch {
            try {
                SesionTransmision.empezar(actividad, tv, v) {
                    actividad.runOnUiThread {
                        estadoBusqueda.text = tr("Aceptá el aviso de NyAnime que apareció en la tele.")
                        Toast.makeText(actividad, tr("Mirá la tele: aceptá la conexión de NyAnime"), Toast.LENGTH_LONG).show()
                    }
                }
                mostrarControl()
            } catch (e: Exception) {
                SesionTransmision.detener(actividad)
                buscando.isVisible = false
                estadoBusqueda.text = tr("No se pudo: {0}", e.message ?: tr("error desconocido"))
            }
        }
    }

    // ------------------------------------------------------------------ control remoto

    private fun prepararControles() {
        fun accion(trabajo: suspend () -> Unit) {
            actividad.lifecycleScope.launch {
                try { trabajo() } catch (e: Exception) {
                    Toast.makeText(actividad, tr("La tele no respondió: {0}", e.message), Toast.LENGTH_SHORT).show()
                }
                actualizarTextos()
            }
        }
        playPausa.setOnClickListener { accion { SesionTransmision.alternarPausa() } }
        atras.setOnClickListener { accion { SesionTransmision.mover(-10_000) } }
        adelante.setOnClickListener { accion { SesionTransmision.mover(10_000) } }
        vista.findViewById<View>(R.id.TrVolMenos).setOnClickListener { accion { SesionTransmision.volumen(false) } }
        vista.findViewById<View>(R.id.TrVolMas).setOnClickListener { accion { SesionTransmision.volumen(true) } }
        botonSiguiente.setOnClickListener {
            botonSiguiente.isEnabled = false
            actividad.lifecycleScope.launch {
                SesionTransmision.siguiente(actividad)
                botonSiguiente.isEnabled = true
                actualizarTextos()
            }
        }
        vista.findViewById<View>(R.id.TrDetener).setOnClickListener {
            actividad.lifecycleScope.launch {
                SesionTransmision.detener(actividad)
                Toast.makeText(actividad, tr("Transmisión detenida"), Toast.LENGTH_SHORT).show()
                hoja.dismiss()
            }
        }
        barra.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, progreso: Int, delUsuario: Boolean) {
                if (delUsuario) tiempo.text = ClienteDLNA.aTiempo(progreso * 1000L).removePrefix("00:")
            }
            override fun onStartTrackingTouch(s: SeekBar?) { arrastrando = true }
            override fun onStopTrackingTouch(s: SeekBar?) {
                arrastrando = false
                val segundos = s?.progress ?: return
                accion { SesionTransmision.irA(segundos * 1000L) }
            }
        })
    }

    private fun mostrarControl() {
        panelBuscar.isVisible = false
        panelControl.isVisible = true
        val tv = SesionTransmision.tv
        dispositivo.text = "En ${tv?.nombre ?: tr("la tele")} (${tv?.tipo?.etiqueta.orEmpty()})"
        // En LG webOS no hay forma de saber la posición ni de saltar a un minuto
        val buscable = SesionTransmision.permiteBuscar
        panelBarra.isVisible = buscable
        atras.isEnabled = buscable
        adelante.isEnabled = buscable
        actualizarTextos()
        trabajoPosicion?.cancel()
        if (buscable) trabajoPosicion = actividad.lifecycleScope.launch {
            while (isActive && SesionTransmision.activa) {
                SesionTransmision.posicion()?.let { (pos, dur) ->
                    if (dur > 0) {
                        barra.max = (dur / 1000).toInt()
                        duracion.text = ClienteDLNA.aTiempo(dur).removePrefix("00:")
                    }
                    if (!arrastrando) {
                        barra.progress = (pos / 1000).toInt()
                        tiempo.text = ClienteDLNA.aTiempo(pos).removePrefix("00:")
                    }
                }
                delay(1000)
            }
        }
    }

    private fun actualizarTextos() {
        val pausa = SesionTransmision.enPausa
        playPausa.text = if (pausa) tr("Seguir") else tr("Pausa")
        SesionTransmision.video?.titulo?.let { subtitulo.text = it }
        val sig = SesionTransmision.siguienteEpisodio
        botonSiguiente.isVisible = SesionTransmision.activa && sig != null
        botonSiguiente.text = tr("Siguiente: {0}", trFrase(sig?.Cap.orEmpty()))
        estado.text = SesionTransmision.aviso ?: when {
            !SesionTransmision.activa -> tr("Sin transmisión")
            pausa -> tr("En pausa")
            else -> tr("Reproduciendo en la tele. Podés bloquear el celular: los controles quedan en la notificación.")
        }
    }
}
