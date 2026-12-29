package com.duwongsoftware.NyAnime.Utiles

import com.duwongsoftware.nyanime.idioma.tr
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.core.view.isVisible
import com.duwongsoftware.NyAnime.R
import com.duwongsoftware.NyAnime.Utiles.Salas.EstiloSala
import com.duwongsoftware.NyAnime.Utiles.Salas.EstiloSala.dp
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Gestos del reproductor: deslizar hacia arriba o abajo cambia el brillo (mitad izquierda) o el volumen (mitad derecha),
 * y el candado, que bloquea la pantalla para no tocar nada sin querer.
 *
 * El reproductor le pasa cada toque en dispatchTouchEvent: si [toque] devuelve true, es de acá y no llega a los botones.
 */
class ControlesReproductor(
    private val a: Activity,
    /** false mientras hay algo abierto encima (la lista de episodios) o se está en la ventanita. */
    private val sePuede: () -> Boolean,
    /** Avisa a los botones de abajo que el toque ya no es para ellos. */
    private val cancelarToque: (MotionEvent) -> Unit,
    private val alBloquear: (Boolean) -> Unit
) {
    var bloqueado = false
        private set

    private val audio = a.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val reloj = Handler(Looper.getMainLooper())
    private val margen = ViewConfiguration.get(a).scaledTouchSlop * 2
    private val raiz: ViewGroup = a.findViewById(android.R.id.content)

    private var x0 = 0f
    private var y0 = 0f
    private var sirve = false
    private var deslizando = false
    private var enBrillo = false
    private var valor = 0f

    private val cartel = EstiloSala.texto(a, "", 18f, negrita = true).apply {
        background = EstiloSala.fondo(0xB3000000.toInt(), 14, a)
        gravity = Gravity.CENTER
        setPadding(dp(a, 20), dp(a, 12), dp(a, 20), dp(a, 12))
        isVisible = false
        raiz.addView(this, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL or Gravity.TOP).apply { topMargin = dp(a, 70) })
    }
    private val candado = ImageView(a).apply {
        setImageResource(R.drawable.ic_candado)
        contentDescription = tr("Desbloquear la pantalla")
        background = EstiloSala.fondo(0xB3000000.toInt(), 28, a)
        setPadding(dp(a, 14), dp(a, 14), dp(a, 14), dp(a, 14))
        isVisible = false
        setOnClickListener { desbloquear() }
        raiz.addView(this, FrameLayout.LayoutParams(dp(a, 56), dp(a, 56), Gravity.CENTER_VERTICAL or Gravity.START).apply { leftMargin = dp(a, 28) })
    }
    private val ocultarCartel = Runnable { cartel.isVisible = false }
    private val ocultarCandado = Runnable { candado.isVisible = false }

    fun bloquear() {
        if (bloqueado) return
        bloqueado = true
        alBloquear(true)
        decir(tr("Pantalla bloqueada"), 1500)
        mostrarCandado()
    }

    private fun desbloquear() {
        bloqueado = false
        candado.isVisible = false
        alBloquear(false)
        decir(tr("Pantalla desbloqueada"), 900)
    }

    /** Para que se vea cómo salir: con un toque, o con el botón de volver. */
    fun mostrarCandado() {
        candado.isVisible = true
        candado.bringToFront()
        reloj.removeCallbacks(ocultarCandado)
        reloj.postDelayed(ocultarCandado, 3000)
    }

    fun terminar() = reloj.removeCallbacksAndMessages(null)

    private fun decir(t: String, ms: Long) {
        cartel.text = t
        cartel.isVisible = true
        cartel.bringToFront()
        reloj.removeCallbacks(ocultarCartel)
        reloj.postDelayed(ocultarCartel, ms)
    }

    private fun sobreElCandado(e: MotionEvent): Boolean {
        if (!candado.isVisible) return false
        val lugar = IntArray(2).also { candado.getLocationInWindow(it) }
        return e.x >= lugar[0] && e.x <= lugar[0] + candado.width && e.y >= lugar[1] && e.y <= lugar[1] + candado.height
    }

    @SuppressLint("Recycle")
    fun toque(e: MotionEvent): Boolean {
        if (bloqueado) {
            if (sobreElCandado(e)) return false
            if (e.actionMasked == MotionEvent.ACTION_DOWN) mostrarCandado()
            return true
        }
        val alto = raiz.height.toFloat()
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                x0 = e.x
                y0 = e.y
                deslizando = false
                // Los bordes son de Android (barra de estado, volver) y abajo está la barra de tiempo
                sirve = sePuede() && y0 > dp(a, 48) && y0 < alto - dp(a, 64) && x0 > dp(a, 24) && x0 < raiz.width - dp(a, 24)
            }
            MotionEvent.ACTION_POINTER_DOWN -> if (!deslizando) sirve = false
            MotionEvent.ACTION_MOVE -> {
                val dx = e.x - x0
                val dy = e.y - y0
                if (!deslizando) {
                    if (!sirve) return false
                    // Mantener apretado o ir de costado es otra cosa
                    if (abs(dx) > margen && abs(dx) > abs(dy)) { sirve = false; return false }
                    if (abs(dy) < margen || abs(dy) < abs(dx) * 1.5f) { if (e.eventTime - e.downTime > 450) sirve = false; return false }
                    deslizando = true
                    enBrillo = x0 < raiz.width / 2f
                    valor = if (enBrillo) brillo() else volumen()
                    y0 = e.y
                    MotionEvent.obtain(e).also { it.action = MotionEvent.ACTION_CANCEL; cancelarToque(it); it.recycle() }
                    return true
                }
                // Tres cuartos de la pantalla van de 0 a 100
                valor = (valor - (e.y - y0) / (alto * 0.75f)).coerceIn(0f, 1f)
                y0 = e.y
                if (enBrillo) ponerBrillo(valor) else ponerVolumen(valor)
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (deslizando) { deslizando = false; sirve = false; return true }
        }
        return deslizando
    }

    private fun brillo(): Float {
        val propio = a.window.attributes.screenBrightness
        if (propio >= 0) return propio
        return runCatching { Settings.System.getInt(a.contentResolver, Settings.System.SCREEN_BRIGHTNESS) / 255f }.getOrDefault(0.5f).coerceIn(0f, 1f)
    }

    /** Solo mientras está abierto el reproductor: el brillo del celular queda como estaba. */
    private fun ponerBrillo(v: Float) {
        a.window.attributes = a.window.attributes.apply { screenBrightness = v.coerceAtLeast(0.01f) }
        decir("☀  ${(v * 100).roundToInt()} %", 700)
    }

    private fun maximo() = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
    private fun volumen() = audio.getStreamVolume(AudioManager.STREAM_MUSIC) / maximo().toFloat()
    private fun ponerVolumen(v: Float) {
        val nivel = (v * maximo()).roundToInt()
        // En "No molestar" algunos celulares no dejan
        runCatching { if (nivel != audio.getStreamVolume(AudioManager.STREAM_MUSIC)) audio.setStreamVolume(AudioManager.STREAM_MUSIC, nivel, 0) }
        decir("${if (nivel == 0) "🔇" else "🔊"}  ${(v * 100).roundToInt()} %", 700)
    }
}
