package com.duwongsoftware.NyAnime

import com.duwongsoftware.nyanime.idioma.tr
import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.util.TypedValue
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.duwongsoftware.NyAnime.Actividades.BienvenidaActivity
import com.duwongsoftware.NyAnime.Fragmentos.HomeFragment
import com.duwongsoftware.NyAnime.Utiles.EpisodiosNuevosWorker
import com.duwongsoftware.NyAnime.Utiles.Fuentes.Extensiones
import com.duwongsoftware.NyAnime.Utiles.Fuentes.Fuentes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket

/**
 * Pantalla de carga (la que abre el ícono de la app).
 *
 * Pasos:
 *  1. Preparar la app (tema, avisos de episodios nuevos, limpieza de temporales viejos)
 *  2. Cargar las extensiones -> si no hay ninguna confiable, va a la pantalla de bienvenida
 *  3. Comprobar la conexión -> si no hay, avisa y deja reintentar
 *  4. Conectar con la fuente principal (Fuente.preparar(): cookies, etc.)
 */
class ExtractCookiesActivity : AppCompatActivity() {

    private lateinit var progreso: ProgressBar
    private lateinit var estado: TextView
    private lateinit var listaPasos: LinearLayout
    private lateinit var reintentar: Button
    private var latido: Animator? = null

    private val pasos = listOf(tr("Preparando la app"), tr("Cargando extensiones"), tr("Comprobando conexión"), tr("Conectando con la fuente"))
    private val filas = mutableListOf<Pair<TextView, TextView>>()   // (símbolo, texto)
    private var animSimbolo: ValueAnimator? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val preferencias = getSharedPreferences("Configuracion General", Context.MODE_PRIVATE)
        AppCompatDelegate.setDefaultNightMode(
            preferencias.getInt("theme_mode", AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM)
        )
        setContentView(R.layout.activity_extract_cookies)

        progreso = findViewById(R.id.progressBar)
        estado = findViewById(R.id.Cargando)
        listaPasos = findViewById(R.id.ListaPasos)
        reintentar = findViewById(R.id.BotonReintentar)
        findViewById<TextView>(R.id.VersionApp).text = runCatching {
            "v" + packageManager.getPackageInfo(packageName, 0).versionName
        }.getOrDefault("")
        reintentar.setOnClickListener { reintentar.visibility = View.GONE; arrancar() }

        armarPasos()
        animarEntrada()
        arrancar()
    }

    private fun arrancar() {
        lifecycleScope.launch {
            // 1. Preparar
            marcarPaso(0)
            withContext(Dispatchers.IO) { limpiarTemporales() }
            val preferencias = getSharedPreferences("Configuracion General", Context.MODE_PRIVATE)
            if (preferencias.getBoolean("Notificaciones", true)) EpisodiosNuevosWorker.programar(this@ExtractCookiesActivity)
            else EpisodiosNuevosWorker.cancelar(this@ExtractCookiesActivity)
            delay(250)

            // 2. Extensiones
            marcarPaso(1)
            val extensiones = withContext(Dispatchers.IO) { Extensiones.cargar(this@ExtractCookiesActivity) }
            val fuente = Fuentes.principal(this@ExtractCookiesActivity)
            if (fuente == null) {
                estado.text = if (extensiones.isEmpty()) tr("No hay extensiones instaladas")
                else tr("Hay extensiones sin confirmar")
                completarYIr(Intent(this@ExtractCookiesActivity, BienvenidaActivity::class.java))
                return@launch
            }
            delay(150)

            // 3. Conexión
            marcarPaso(2)
            val internet = withContext(Dispatchers.IO) { hayInternet() }
            if (!internet) {
                marcarError(2, tr("Sin conexión a internet. Revisá el Wi-Fi o los datos."))
                return@launch
            }

            // 4. Fuente principal (como mucho 12 s: si tarda más, se sigue igual)
            marcarPaso(3, tr("Conectando con {0}", fuente.nombre))
            val preparar = async(Dispatchers.IO) { runCatching { fuente.preparar() } }
            withTimeoutOrNull(12_000) { preparar.await() }

            HomeFragment.Status = "OK"
            completarYIr(Intent(this@ExtractCookiesActivity, MainActivity::class.java))
        }
    }

    // ---------------------------------------------------------------- pasos

    private fun armarPasos() {
        listaPasos.removeAllViews(); filas.clear()
        val color = ContextCompat.getColor(this, R.color.color_text_primary)
        pasos.forEach { texto ->
            val fila = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, dp(3), 0, dp(3))
            }
            val simbolo = TextView(this).apply {
                text = "○"; setTextColor(color); textSize = 14f; alpha = 0.35f
                width = dp(26)
            }
            val etiqueta = TextView(this).apply {
                text = texto; setTextColor(color); textSize = 14f; alpha = 0.35f
            }
            fila.addView(simbolo); fila.addView(etiqueta)
            listaPasos.addView(fila)
            filas += simbolo to etiqueta
        }
    }

    /** Marca los pasos anteriores como hechos y [indice] como el actual; mueve la barra. */
    private fun marcarPaso(indice: Int, texto: String? = null) {
        val acento = com.duwongsoftware.NyAnime.Utiles.Tema.acento(this)
        val color = ContextCompat.getColor(this, R.color.color_text_primary)
        animSimbolo?.cancel()
        filas.forEachIndexed { i, (simbolo, etiqueta) ->
            when {
                i < indice -> {
                    simbolo.text = "✓"; simbolo.setTextColor(Color.parseColor("#2ecc71")); simbolo.alpha = 1f
                    etiqueta.alpha = 0.75f; etiqueta.setTypeface(null, Typeface.NORMAL)
                }
                i == indice -> {
                    simbolo.text = "●"; simbolo.setTextColor(acento)
                    etiqueta.alpha = 1f; etiqueta.setTypeface(null, Typeface.BOLD)
                    if (texto != null) etiqueta.text = texto
                    animSimbolo = ValueAnimator.ofFloat(1f, 0.25f).apply {
                        duration = 600; repeatMode = ValueAnimator.REVERSE; repeatCount = ValueAnimator.INFINITE
                        addUpdateListener { simbolo.alpha = it.animatedValue as Float }
                        start()
                    }
                }
                else -> {
                    simbolo.text = "○"; simbolo.setTextColor(color); simbolo.alpha = 0.35f
                    etiqueta.alpha = 0.35f; etiqueta.setTypeface(null, Typeface.NORMAL)
                }
            }
        }
        estado.text = (texto ?: pasos[indice]) + "…"
        moverBarra(((indice + 0.5f) / pasos.size * 1000).toInt())
    }

    private fun marcarError(indice: Int, mensaje: String) {
        animSimbolo?.cancel()
        filas.getOrNull(indice)?.first?.apply { text = "✕"; setTextColor(Color.parseColor("#e74c3c")); alpha = 1f }
        estado.text = mensaje
        reintentar.visibility = View.VISIBLE
    }

    private suspend fun completarYIr(destino: Intent) {
        animSimbolo?.cancel()
        filas.forEach { (s, e) ->
            if (s.text != "✕") { s.text = "✓"; s.setTextColor(Color.parseColor("#2ecc71")); s.alpha = 1f }
            e.alpha = 0.75f; e.setTypeface(null, Typeface.NORMAL)
        }
        moverBarra(1000)
        delay(350)
        latido?.cancel()
        startActivity(destino)
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
        finish()
    }

    private fun moverBarra(hasta: Int) {
        ObjectAnimator.ofInt(progreso, "progress", progreso.progress, hasta).apply {
            duration = 450; interpolator = DecelerateInterpolator(); start()
        }
    }

    // ---------------------------------------------------------------- animaciones

    private fun animarEntrada() {
        val logo = findViewById<ImageView>(R.id.LogoCarga)
        val brillo = findViewById<View>(R.id.BrilloCarga)
        val nombre = findViewById<View>(R.id.NombreApp)
        val lema = findViewById<View>(R.id.LemaApp)

        logo.scaleX = 0.6f; logo.scaleY = 0.6f
        nombre.translationY = dp(12).toFloat(); lema.translationY = dp(12).toFloat()
        listaPasos.translationY = dp(16).toFloat()

        val entrada = AnimatorSet().apply {
            playTogether(
                ObjectAnimator.ofFloat(logo, View.ALPHA, 0f, 1f).setDuration(500),
                ObjectAnimator.ofFloat(logo, View.SCALE_X, 0.6f, 1f).setDuration(700),
                ObjectAnimator.ofFloat(logo, View.SCALE_Y, 0.6f, 1f).setDuration(700),
                ObjectAnimator.ofFloat(brillo, View.ALPHA, 0f, 1f).setDuration(900)
            )
            interpolator = OvershootInterpolator(1.6f)
        }
        val textos = AnimatorSet().apply {
            playTogether(
                ObjectAnimator.ofFloat(nombre, View.ALPHA, 0f, 1f),
                ObjectAnimator.ofFloat(nombre, View.TRANSLATION_Y, nombre.translationY, 0f),
                ObjectAnimator.ofFloat(lema, View.ALPHA, 0f, 0.6f),
                ObjectAnimator.ofFloat(lema, View.TRANSLATION_Y, lema.translationY, 0f),
                ObjectAnimator.ofFloat(listaPasos, View.ALPHA, 0f, 1f),
                ObjectAnimator.ofFloat(listaPasos, View.TRANSLATION_Y, listaPasos.translationY, 0f),
                ObjectAnimator.ofFloat(progreso, View.ALPHA, 0f, 1f)
            )
            duration = 450; startDelay = 250; interpolator = DecelerateInterpolator()
        }
        AnimatorSet().apply {
            playTogether(entrada, textos)
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) { latir(logo, brillo) }
            })
            start()
        }
    }

    /** Latido suave del logo y del halo mientras carga. */
    private fun latir(logo: View, brillo: View) {
        latido = AnimatorSet().apply {
            val escalaX = ObjectAnimator.ofFloat(logo, View.SCALE_X, 1f, 1.05f)
            val escalaY = ObjectAnimator.ofFloat(logo, View.SCALE_Y, 1f, 1.05f)
            val halo = ObjectAnimator.ofFloat(brillo, View.ALPHA, 1f, 0.45f)
            listOf(escalaX, escalaY, halo).forEach {
                it.repeatMode = ValueAnimator.REVERSE; it.repeatCount = ValueAnimator.INFINITE
            }
            playTogether(escalaX, escalaY, halo)
            duration = 900; interpolator = AccelerateDecelerateInterpolator()
            start()
        }
    }

    override fun onDestroy() {
        latido?.cancel(); animSimbolo?.cancel()
        super.onDestroy()
    }

    // ---------------------------------------------------------------- utilidades

    /**
     * Antes se borraba TODO el caché al abrir, y eso rompía una descarga que estuviera corriendo.
     * Ahora se respetan los temporales de descargas y solo se borra lo de más de un día.
     */
    private fun limpiarTemporales() {
        val limite = System.currentTimeMillis() - 24L * 60 * 60 * 1000
        cacheDir?.listFiles()?.forEach { f: File ->
            if (f.name.startsWith("descarga_")) return@forEach
            if (f.lastModified() < limite) f.deleteRecursively()
        }
    }

    private fun hayInternet(): Boolean = try {
        Socket().use { it.connect(InetSocketAddress("8.8.8.8", 53), 2000) }
        true
    } catch (e: IOException) {
        false
    }

    private fun dp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()
}
