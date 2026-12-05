package com.duwongsoftware.NyAnime.Utiles.Fuentes

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import com.duwongsoftware.nyanime.api.Navegador
import org.json.JSONObject
import org.json.JSONTokener
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Navegador interno para las extensiones: el mismo método que usaba la ficha de jkanime
 * (WebView con JavaScript y almacenamiento DOM, sin dejar que la página navegue a otro lado,
 * espera después de cargar y se lee el HTML ya armado).
 *
 * Se usa uno a la vez para no gastar memoria: si dos fuentes lo piden juntas, la segunda espera.
 */
class NavegadorWebView(context: Context) : Navegador {
    private val app = context.applicationContext
    private val principal = Handler(Looper.getMainLooper())

    @Synchronized
    override fun html(url: String, esperarA: String?, esperaMs: Long, tiempoMaxMs: Long): String {
        check(Looper.myLooper() != Looper.getMainLooper()) { "El navegador no se puede usar desde el hilo principal" }
        val listo = CountDownLatch(1)
        var resultado: String? = null
        var error: String? = null
        var web: WebView? = null
        val inicio = System.currentTimeMillis()

        fun leerHtml(w: WebView) {
            w.evaluateJavascript("(function(){return document.documentElement.outerHTML;})();") { valor ->
                resultado = decodificar(valor)
                listo.countDown()
            }
        }

        fun esperarSelector(w: WebView, selector: String) {
            val js = "(function(){return document.querySelector(${JSONObject.quote(selector)}) != null;})();"
            w.evaluateJavascript(js) { hay ->
                val vencido = System.currentTimeMillis() - inicio > tiempoMaxMs - esperaMs
                when {
                    hay == "true" -> principal.postDelayed({ leerHtml(w) }, esperaMs)
                    vencido -> leerHtml(w)   // no apareció: se devuelve lo que hay
                    else -> principal.postDelayed({ esperarSelector(w, selector) }, 400)
                }
            }
        }

        principal.post {
            try {
                web = crearWebView().apply {
                    webViewClient = object : WebViewClient() {
                        private var cargada = false

                        // Igual que antes: solo se permite la página pedida, nada de redirecciones a publicidad
                        override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean =
                            request?.url?.toString() != url

                        override fun onPageStarted(view: WebView?, u: String?, favicon: Bitmap?) {}

                        override fun onPageFinished(view: WebView?, u: String?) {
                            if (cargada || view == null) return
                            cargada = true
                            if (esperarA != null) esperarSelector(view, esperarA)
                            else principal.postDelayed({ leerHtml(view) }, esperaMs)
                        }
                    }
                    loadUrl(url)
                }
            } catch (e: Throwable) {
                error = e.message ?: e.javaClass.simpleName
                listo.countDown()
            }
        }

        val termino = listo.await(tiempoMaxMs + 3000, TimeUnit.MILLISECONDS)
        if (!termino) {
            // Se pasó del tiempo: se intenta leer lo que haya cargado hasta ahora
            principal.post { web?.let { leerHtml(it) } }
            listo.await(3000, TimeUnit.MILLISECONDS)
        }
        principal.post { web?.apply { stopLoading(); destroy() } }

        error?.let { throw IllegalStateException("El navegador no pudo abrir la página: $it") }
        val html = resultado
        if (html.isNullOrBlank()) throw IllegalStateException("El navegador no devolvió nada (tiempo agotado en $url)")
        Log.i(TAG, "HTML de $url en ${System.currentTimeMillis() - inicio} ms (${html.length} caracteres)")
        return html
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun crearWebView() = WebView(app).apply {
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.loadsImagesAutomatically = false   // no hacen falta para leer el HTML
        settings.blockNetworkImage = true
        // Sin pantalla: se le da un tamaño para que la página se arme como en un celular normal
        layout(0, 0, 1080, 1920)
    }

    /** evaluateJavascript devuelve un string en formato JSON ("...<..."): se decodifica bien. */
    private fun decodificar(valor: String?): String? = try {
        if (valor == null || valor == "null") null else JSONTokener(valor).nextValue() as? String
    } catch (e: Exception) {
        Log.e(TAG, "No se pudo decodificar el HTML", e); null
    }

    companion object {
        private const val TAG = "NavegadorWebView"
    }
}
