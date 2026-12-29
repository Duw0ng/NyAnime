package com.duwongsoftware.NyAnime.Adaptadores.Recyclers

import com.duwongsoftware.nyanime.idioma.tr
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.MediaStore.Video
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.webkit.*
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat.startActivity
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.RecyclerView
import com.duwongsoftware.NyAnime.Actividades.ExoPlayerActivity
import com.duwongsoftware.NyAnime.Actividades.VideoExtractor
import com.duwongsoftware.NyAnime.Clases.Anime_Servidores
import com.duwongsoftware.NyAnime.Fragmentos.NewEstrenosFragment2
import com.duwongsoftware.NyAnime.R
import com.makeramen.roundedimageview.RoundedImageView
import com.squareup.picasso.Picasso
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.launch

/**
 * Lista de servidores alternativos.
 * [alElegir]: si está, se llama al tocar uno con una función para abrirlo en el navegador
 * (VideoExtractor primero intenta sacar el video sin navegador y solo si no puede la usa).
 */
class RecyclerView_Servidores(
    var context: Context,
    var list: List<Anime_Servidores>?,
    val builder: AlertDialog,
    val Webview: WebView,
    val ChromeClient: WebChromeClient,
    val alElegir: ((Anime_Servidores, () -> Unit) -> Unit)? = null
) : RecyclerView.Adapter<RecyclerView_Servidores.ViewHolder>() {
    class ViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView){
        val Servidores=itemView.findViewById<TextView>(R.id.CAP_Anime)

    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val inflater = context.getSystemService(Context.LAYOUT_INFLATER_SERVICE) as LayoutInflater
        return  ViewHolder(inflater.inflate(R.layout.item_caps,parent,false))
    }

    override fun getItemCount(): Int {
        return list!!.size
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        holder.Servidores.text = list?.get(position)!!.Servidor

        holder.itemView.setOnClickListener {
            builder.dismiss()
            val elegido = list?.get(position) ?: return@setOnClickListener
            val abrir = { abrirEnNavegador(elegido) }
            if (alElegir != null) alElegir.invoke(elegido, abrir) else abrir()
        }

    }

    /** Abre el reproductor del servidor en el WebView y espera a que pida un .m3u8 (el método de siempre). */
    private fun abrirEnNavegador(elegido: Anime_Servidores) {
        run {
            Webview.loadUrl(elegido.url)

            Webview.scrollBarStyle = WebView.SCROLLBARS_OUTSIDE_OVERLAY
            Webview.isScrollbarFadingEnabled = true
            Webview.isLongClickable = true
            Webview.setLayerType(View.LAYER_TYPE_HARDWARE, null)
            Webview.webChromeClient = ChromeClient

            Webview.webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    Webview.isVisible = true

                }
                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                    // Cargar la URL en el mismo WebView
                    return true
                }

                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse?
                {
                    Log.i("URL SERVIDORES",request.url.toString())
                    if (request.url.toString().contains(".m3u8")){
                        Log.i("URL ACTUAL",request.url.toString())
                        // Mismos encabezados con que el reproductor web pidió la lista (Referer, Origin...)
                        val enc = HashMap<String, String>(request.requestHeaders.orEmpty())
                        if (enc.keys.none { it.equals("User-Agent", true) }) enc["User-Agent"] = com.duwongsoftware.NyAnime.Utiles.Red.USER_AGENT
                        ExoPlayerActivity.encabezados = enc
                        ExoPlayerActivity.esHls = true
                        ExoPlayerActivity.claveServidor = elegido.url

                                view.post {
                                    CargaCapNuevoMetodo(request.url.toString(),context)
                                    Toast.makeText(context,tr("Formato compartible con reproductor principal, abriendo.."),Toast.LENGTH_SHORT).show()
                                    view.destroy()
                                    if (context is Activity) {
                                        (context as Activity).finishAndRemoveTask()
                                    }

                                }

                    }
                    return super.shouldInterceptRequest(view, request)
                }
            }

            val SecundariosSettings = Webview.settings
            SecundariosSettings.setSupportZoom(true)
            SecundariosSettings.builtInZoomControls = true
            SecundariosSettings.displayZoomControls = false
            SecundariosSettings.loadWithOverviewMode = true
            SecundariosSettings.layoutAlgorithm = WebSettings.LayoutAlgorithm.NARROW_COLUMNS
            SecundariosSettings.domStorageEnabled = true
            SecundariosSettings.javaScriptEnabled = true
            SecundariosSettings.userAgentString ="Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/105.0.0.0 Safari/537.36"


            Toast.makeText(context,tr("Seleccionaste: ")+ elegido.Servidor, Toast.LENGTH_SHORT).show()
        }
    }
    fun CargaCapNuevoMetodo(url: String?,packageContext: Context){
        if (url.toString().contains(".m3u8") or url.toString().contains(".mp4") or url.toString().contains("https://jkanime.net/stream")){
            VideoExtractor().finishAndRemoveTask()
            ExoPlayerActivity.url = url.toString()
            ExoPlayerActivity.link = VideoExtractor.url
            ExoPlayerActivity.EpisodioAnime = VideoExtractor.CapActual
            ExoPlayerActivity.CapsMax = VideoExtractor.CapsMax
            ExoPlayerActivity.NombreAnime = VideoExtractor.NombreAnime
            Log.i("ERROR","AUN NO")
            context.startActivity(Intent(context, ExoPlayerActivity::class.java))
            Log.i("ERROR","SI")
        }

    }
}