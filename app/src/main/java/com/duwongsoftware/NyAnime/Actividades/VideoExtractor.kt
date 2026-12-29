package com.duwongsoftware.NyAnime.Actividades
import com.duwongsoftware.nyanime.idioma.tr
import com.duwongsoftware.NyAnime.Utiles.DescargaWorker
import com.duwongsoftware.NyAnime.Utiles.Fuentes.Fuentes
import com.duwongsoftware.NyAnime.Utiles.Fuentes.SeguirEnOtraWeb
import com.duwongsoftware.NyAnime.Utiles.Fuentes.EpisodiosActuales
import com.duwongsoftware.NyAnime.Utiles.EpisodiosVistos
import com.duwongsoftware.NyAnime.Utiles.Extractores.Extractores
import com.duwongsoftware.NyAnime.Utiles.Extractores.ResolverEpisodio
import com.duwongsoftware.NyAnime.Utiles.Extractores.VideoExtraido
import kotlinx.coroutines.withContext
import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.ConnectivityManager
import android.net.Uri
import android.os.*
import android.provider.Settings
import android.util.Log
import android.view.View
import android.view.WindowManager
import android.webkit.*
import android.widget.FrameLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.AppCompatButton
import androidx.core.app.ActivityCompat
import androidx.core.content.ContentProviderCompat.requireContext
import androidx.core.content.ContextCompat
import androidx.core.content.ContextCompat.*
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.duwongsoftware.NyAnime.Adaptadores.Recyclers.RecyclerView_Servidores
import com.duwongsoftware.NyAnime.Clases.Anime_Servidores
import com.duwongsoftware.NyAnime.Clases.ExtraInfoAnime
import com.duwongsoftware.NyAnime.Clases.Persistencia.Historial.HistorialEntity
import com.duwongsoftware.NyAnime.Fragmentos.Capitulos_anime
import com.duwongsoftware.NyAnime.MainActivity
import com.duwongsoftware.NyAnime.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.launch
import org.htmlunit.BrowserVersion
import org.htmlunit.WebClient
import org.htmlunit.html.HtmlPage
import java.io.File
import java.lang.Runnable

var pressedTime: Long = 0

class VideoExtractor : AppCompatActivity()
{
    companion object{
        var url = ""
        var CapsMax =""
        var CapActual =""
        var NombreAnime =""


        //Descargas//
        var Descargar= ""
        private var downloadID: Long = 0
        //Descargas//

        lateinit var prefs : SharedPreferences
    }
    private lateinit var webView: WebView

    private lateinit var Secundarios: WebView


    private lateinit var progressBarVideo: ProgressBar
    private lateinit var CargandoVideo: TextView
    var Modo: Int = 1
    var referrer = ""


    override fun onCreate(savedInstanceState: Bundle?)
    {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_vod)

        progressBarVideo = findViewById(R.id.progressBarVideo)
        CargandoVideo = findViewById(R.id.CargandoVideo)
        CargandoVideo.text = tr("Cargando...")

        supportActionBar?.hide()
        onBackPressedDispatcher.addCallback(this, onBackPressedCallback)

        if (Descargar == "Si"){
            if (isReadExternalStoragePermissionGranted()){
                //Permiso concedido
            }else{
                Toast.makeText(this,tr("Aceptá el permiso para poder descargar y ver el progreso"),Toast.LENGTH_LONG).show()
                requestReadExternalStoragePermission()
            }
        }



        prefs = getSharedPreferences("VerAnimes",Context.MODE_PRIVATE)

        // Se marca como visto al abrirlo (también al pasar al siguiente desde el reproductor)
        if (Descargar != "Si" && EpisodiosActuales.contiene(url)) {
            EpisodiosVistos.numeroDe(CapActual)?.let { numero ->
                EpisodiosVistos.marcar(this, EpisodiosActuales.urlAnime, NombreAnime, listOf(numero), true)
            }
        }

        if (!prefs.getBoolean("Ayuda",false)){
            val builder = AlertDialog.Builder(this,R.style.CustomAlertDialogStyle)

            builder.setCancelable(false)
            builder.setMessage(
                tr("Cuando el reproductor termine de cargar por favor tocar el boton de play(Boton en el centro de la pantalla),") +
                        tr(" automaticamente se abrira el reproductor personalizado de la app y ya podra ver el capitulo")
            )
            builder.setPositiveButton(tr("OK. No repetir otra vez")){ _, _ ->
                val edit = prefs.edit()
                edit.putBoolean("Ayuda",true)
                edit.apply()
            }
            builder.setNeutralButton(tr("OK, Recordarmelo")){_, _ ->
                val edit = prefs.edit()
                edit.putBoolean("Ayuda",false)
                edit.apply()
            }
            val alertDialog: AlertDialog = builder.create()

            alertDialog.show()
        }


        // WebView Control
        webView = findViewById(R.id.webview)

        webView.scrollBarStyle = WebView.SCROLLBARS_OUTSIDE_OVERLAY
        webView.isScrollbarFadingEnabled = true
        webView.isLongClickable = true
        webView.setLayerType(View.LAYER_TYPE_HARDWARE, null)
        webView.webChromeClient = MyChrome()
        webView.webViewClient = MyWebViewClient()
        webView.isVisible = false

        registerForContextMenu(webView)
        // Set WebSettings for a WebView
        val webSettings = webView.settings
        webSettings.setSupportZoom(true)
        webSettings.builtInZoomControls = true
        webSettings.displayZoomControls = false
        webSettings.loadWithOverviewMode = true
        webSettings.layoutAlgorithm = WebSettings.LayoutAlgorithm.NARROW_COLUMNS
        webSettings.domStorageEnabled = true
        webSettings.userAgentString ="Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/105.0.0.0 Safari/537.36"


        val cm = this.getSystemService(CONNECTIVITY_SERVICE) as ConnectivityManager
        val ani = cm.activeNetworkInfo
        if (ani != null && ani.isConnected)
            webSettings.cacheMode = WebSettings.LOAD_DEFAULT
        else
            webSettings.cacheMode = WebSettings.LOAD_CACHE_ELSE_NETWORK

        webSettings.allowFileAccess = true
        webSettings.javaScriptEnabled = true                            // Enable this only if you need JavaScript support!
        webSettings.javaScriptCanOpenWindowsAutomatically = true       // Enable this only if you want pop-ups!
        webSettings.mediaPlaybackRequiresUserGesture = true
        fullScreen()

        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true);
        if (savedInstanceState == null) {
            resolverConExtension()
        }

        //En caso de no poder usar el servidor principal//
        Secundarios = findViewById(R.id.Secundarios)

        Secundarios.scrollBarStyle = WebView.SCROLLBARS_OUTSIDE_OVERLAY
        Secundarios.isScrollbarFadingEnabled = true
        Secundarios.isLongClickable = true
        Secundarios.setLayerType(View.LAYER_TYPE_HARDWARE, null)
        Secundarios.webChromeClient = MyChrome()
        Secundarios.isVisible = false

        registerForContextMenu(Secundarios)
        // Set WebSettings for a WebView
        val SecundariosSettings = Secundarios.settings
        SecundariosSettings.setSupportZoom(true)
        SecundariosSettings.builtInZoomControls = true
        SecundariosSettings.displayZoomControls = false
        SecundariosSettings.loadWithOverviewMode = true
        SecundariosSettings.layoutAlgorithm = WebSettings.LayoutAlgorithm.NARROW_COLUMNS
        SecundariosSettings.domStorageEnabled = true
        SecundariosSettings.userAgentString ="Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/105.0.0.0 Safari/537.36"






    }

    fun fullScreen(){
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            WindowCompat.setDecorFitsSystemWindows(window, false)
            WindowInsetsControllerCompat(window, View(this)).let { controller ->
                controller.hide(WindowInsetsCompat.Type.systemBars())
                controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        }else{
            window.setFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN, WindowManager.LayoutParams.FLAG_FULLSCREEN)
            supportActionBar?.hide()
            window.decorView.apply {
                // Hide both the navigation bar and the status bar.
                // SYSTEM_UI_FLAG_FULLSCREEN is only available on Android 4.1 and higher, but as
                // a general rule, you should design your app to hide the status bar whenever you
                // hide the navigation bar.
                systemUiVisibility = View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_FULLSCREEN
            }
        }
    }

    //Advertise filter with the lists
    inner class MyWebViewClient : WebViewClient()
    {
        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse?
        {
            // Log.i("URL",request.url.toString())
            if(Modo == 1){
                // jkanime movió el reproductor de /um a /jkplayer/um
                if (request.url.toString().contains("https://jkanime.net/um") || request.url.toString().contains("https://jkanime.net/jkplayer/um")){
                    referrer = request.url.toString()
                    Log.i("Referrer:",referrer)
                }
                if (request.url.toString().contains(".m3u8")){
                    Log.i("URL ACTUAL",request.url.toString())
                    Log.i("Referrer cargado :",referrer)
                    CargaCapNuevoMetodo(request.url.toString(),this@VideoExtractor,referrer)
                    view.post {
                        view.destroy()
                        finishAndRemoveTask()
                    }
                }
                else if(
                    request.url.toString().contains("mega.nz") or
                    request.url.toString().contains("voe") or
                    request.url.toString().contains("filemoon") or
                    request.url.toString().contains("streamwish") or
                    request.url.toString().contains("mp4upload") or
                    request.url.toString().contains("mixdrop") or
                    request.url.toString().contains("streamtape") or
                    request.url.toString().contains("jk.php?u=stream") or
                    request.url.toString().contains("jkokru.php")){
                    view.post {
                        Toast.makeText(this@VideoExtractor,tr("No esta disponible el server principal, usando secundarios"),Toast.LENGTH_SHORT).show()
                        view.stopLoading()

                        // Los servidores alternativos los da la extensión
                        mostrarServidoresDeFuente()
                        //function Servers(numero) {
                        //    let resultado;
                        //
                        //    resultado = document.getElementsByClassName("servers")[numero].text +" ; " + video[numero+1]
                        //    return resultado
                        //}
                        //Uso solamente en JS

                    }
                }
            }


            //val empty = ByteArrayInputStream("".toByteArray())
            //val kk5 = adservers.toString()

            // if (kk5.contains(":::::" + request.url.host))
            //    return WebResourceResponse("text/plain", "utf-8", empty)



            return super.shouldInterceptRequest(view, request)
        }


    }

    inner class MyChrome internal constructor() : WebChromeClient() {
        private var mCustomView: View? = null
        private var mCustomViewCallback: CustomViewCallback? = null
        protected var mFullscreenContainer: FrameLayout? = null
        private var mOriginalOrientation = 0
        private var mOriginalSystemUiVisibility = 0


        override fun getDefaultVideoPoster(): Bitmap? {
            return if (mCustomView == null) {
                null
            } else BitmapFactory.decodeResource(applicationContext.resources, 2130837573)
        }



        override fun onHideCustomView() {
            (window.decorView as FrameLayout).removeView(mCustomView)
            mCustomView = null
            window.decorView.systemUiVisibility = mOriginalSystemUiVisibility
            requestedOrientation = mOriginalOrientation
            mCustomViewCallback!!.onCustomViewHidden()
            mCustomViewCallback = null
        }

        override fun onShowCustomView(
            paramView: View,
            paramCustomViewCallback: CustomViewCallback
        ) {
            if (mCustomView != null) {
                onHideCustomView()
                return
            }
            mCustomView = paramView
            mOriginalSystemUiVisibility = window.decorView.systemUiVisibility
            mOriginalOrientation = requestedOrientation
            mCustomViewCallback = paramCustomViewCallback
            (window.decorView as FrameLayout).addView(mCustomView, FrameLayout.LayoutParams(-1, -1))
            window.decorView.systemUiVisibility = 3846 or View.SYSTEM_UI_FLAG_LAYOUT_STABLE

        }

    }
    /**
     * Pide el video a la extensión de la web del episodio:
     *  1. fuente.video(): link directo -> reproductor (o descarga)
     *  2. si no hay, fuente.servidores(): se muestran para elegir
     *  3. si tampoco, se abre la página y se espera a que el navegador pida un .m3u8
     */
    private fun resolverConExtension() {
        val fuente = Fuentes.paraFicha(url)   // solo la extensión de la web del episodio
        if (fuente == null) { webView.loadUrl(url); return }
        CargandoVideo.text = tr("Buscando el video en {0}...", fuente.nombre)
        val episodio = url
        lifecycleScope.launch {
            // 1) link directo de la extensión, 2) cada servidor con los extractores propios
            val video = withContext(Dispatchers.IO) {
                ResolverEpisodio.resolver(fuente, episodio) { nombre ->
                    runOnUiThread { if (!isFinishing) CargandoVideo.text = tr("Probando {0}...", nombre) }
                }
            }
            if (isFinishing) return@launch
            if (video != null) {
                reproducir(video)
                return@launch
            }
            // 3) el mismo episodio en otra de las webs con extensión
            if (Descargar != "Si" && SeguirEnOtraWeb.activo(this@VideoExtractor) && Fuentes.todas.size > 1) {
                var cortar = false
                fun decir(t: String) { CargandoVideo.text = tr("{0}\n\nTocá acá para elegir un servidor de {1}", t, fuente.nombre) }
                decir(tr("{0} no anda. Buscando en otras webs...", fuente.nombre))
                CargandoVideo.setOnClickListener {
                    if (cortar) return@setOnClickListener
                    cortar = true
                    CargandoVideo.setOnClickListener(null)
                    lifecycleScope.launch { mostrarServidoresDeFuente(siNoHayAbrirPagina = true) }
                }
                val otra = withContext(Dispatchers.IO) {
                    SeguirEnOtraWeb.buscar(episodio, Companion.NombreAnime, Companion.CapActual, Companion.CapsMax.toIntOrNull() ?: 0,
                        seguir = { !cortar && !isFinishing }) { nombre ->
                        runOnUiThread { if (!isFinishing && !cortar) decir(tr("Probando en {0}...", nombre)) }
                    }
                }
                CargandoVideo.setOnClickListener(null)
                if (isFinishing || cortar) return@launch
                if (otra != null) {
                    Toast.makeText(this@VideoExtractor, tr("{0} no anda: se abre en {1}", fuente.nombre, otra.fuente.nombre), Toast.LENGTH_LONG).show()
                    reproducir(otra.video)
                    return@launch
                }
            }
            // 4) ninguno salió solo: que el usuario elija (Filemoon, Mega... se abren en el navegador)
            Toast.makeText(this@VideoExtractor, tr("No se pudo abrir automáticamente. Elegí un servidor."), Toast.LENGTH_SHORT).show()
            mostrarServidoresDeFuente(siNoHayAbrirPagina = true)
        }
    }

    /** Manda al reproductor un video ya resuelto, con los encabezados de su servidor. */
    private fun reproducir(video: VideoExtraido) {
        Modo = 0   // ya está: que el navegador no dispare otra vez
        ExoPlayerActivity.encabezados = video.encabezados
        ExoPlayerActivity.esHls = video.esHls
        ExoPlayerActivity.claveServidor = video.clave
        Log.i("VideoExtractor", "Reproduciendo desde ${video.servidor}: ${video.url}")
        CargaCapNuevoMetodo(video.url, this@VideoExtractor, video.encabezados["Referer"].orEmpty())
    }

    /**
     * Al tocar un servidor en la lista: si se puede, se saca el video sin navegador;
     * si no (Filemoon, Mega...) o falla, se abre el reproductor de la web como antes.
     */
    private fun probarServidor(servidor: Anime_Servidores, abrirEnNavegador: () -> Unit) {
        val nombre = ResolverEpisodio.nombreLindo(servidor.Servidor.replace("(Recomendado)", ""))
        if (!Extractores.puedeExtraer(servidor.url, nombre)) { abrirEnNavegador(); return }
        CargandoVideo.isVisible = true
        progressBarVideo.isVisible = true
        CargandoVideo.text = tr("Abriendo {0}...", nombre)
        val episodio = url
        lifecycleScope.launch {
            val video = withContext(Dispatchers.IO) { Extractores.extraer(servidor.url, nombre, episodio) }
            if (isFinishing) return@launch
            if (video != null) {
                Fuentes.paraFicha(episodio)?.let { com.duwongsoftware.NyAnime.Utiles.Extractores.ServidorPreferido.recordar(it.id, nombre) }
                reproducir(video)
            } else {
                Toast.makeText(this@VideoExtractor, tr("{0} no respondió, abriendo su reproductor...", nombre), Toast.LENGTH_SHORT).show()
                CargandoVideo.isVisible = false
                progressBarVideo.isVisible = false
                abrirEnNavegador()
            }
        }
    }

    /**
     * Muestra los servidores alternativos que da la extensión. Devuelve true si no había ninguno
     * y se abrió la página como último intento.
     */
    private suspend fun mostrarServidoresDeFuente(siNoHayAbrirPagina: Boolean): Boolean {
        val fuente = Fuentes.paraFicha(url)   // solo la extensión de la web del episodio
        val episodio = url
        val servidores = withContext(Dispatchers.IO) {
            fuente?.let { ResolverEpisodio.todosLosServidores(it, episodio) }.orEmpty()
        }
        if (servidores.isEmpty()) {
            if (siNoHayAbrirPagina) {
                CargandoVideo.text = tr("Abriendo la página del episodio...")
                webView.loadUrl(url)
            } else {
                Toast.makeText(this, tr("No se encontró ningún servidor para este episodio"), Toast.LENGTH_LONG).show()
            }
            return siNoHayAbrirPagina
        }
        val lista = servidores.map { s ->
            Anime_Servidores().apply {
                url = s.url
                Servidor = ResolverEpisodio.nombreLindo(s.nombre)
                // Los que la app abre sola (sin el reproductor de la web) van marcados
                if (Extractores.puedeExtraer(s.url, s.nombre)) Servidor = tr("{0} (Recomendado) ", Servidor)
            }
        }.sortedBy { if (Extractores.puedeExtraer(it.url, it.Servidor)) Extractores.prioridad(it.url, it.Servidor) else 99 }
        val builder = AlertDialog.Builder(this@VideoExtractor).create()
        val customview = layoutInflater.inflate(R.layout.select_server, null)
        val RecyclerViewServidores = customview.findViewById<RecyclerView>(R.id.Server_Selector)
        RecyclerViewServidores.adapter = RecyclerView_Servidores(this@VideoExtractor, lista, builder, Secundarios, MyChrome()) { servidor, abrirEnNavegador ->
            probarServidor(servidor, abrirEnNavegador)
        }
        RecyclerViewServidores.layoutManager = GridLayoutManager(this@VideoExtractor, 1, GridLayoutManager.VERTICAL, false)
        CargandoVideo.isVisible = false
        progressBarVideo.isVisible = false
        webView.isVisible = false
        builder.setView(customview)
        builder.setCanceledOnTouchOutside(false)
        builder.show()
        return false
    }

    private fun mostrarServidoresDeFuente() {
        lifecycleScope.launch { mostrarServidoresDeFuente(siNoHayAbrirPagina = false) }
    }

    fun CargaCapNuevoMetodo(url: String?,packageContext: Context,referrer: String?){
        if (url.toString().startsWith("http")){
            if(Descargar == "Si"){
                // Nuevo descargador: soporta .m3u8 (lo convierte a .mp4) y .mp4 directo.
                // Sigue en segundo plano y muestra el progreso en una notificación.
                Descargar = "No" // para que el próximo "Ver" no se convierta en descarga
                // Se encola la página del episodio: el descargador le vuelve a pedir el video a la extensión
                // (así usa los encabezados correctos de esa web)
                DescargaWorker.encolar(applicationContext, Companion.url, Companion.NombreAnime, Companion.CapActual)
                runOnUiThread {
                    Toast.makeText(this@VideoExtractor, tr("Descarga iniciada. Mirá el progreso en las notificaciones."), Toast.LENGTH_LONG).show()
                    finishAndRemoveTask()
                }
            }
            else{
                finishAndRemoveTask()
                ExoPlayerActivity.referrer = referrer.toString()
                ExoPlayerActivity.url = url.toString()
                ExoPlayerActivity.link =Companion.url
                ExoPlayerActivity.EpisodioAnime = Companion.CapActual
                ExoPlayerActivity.CapsMax = Companion.CapsMax
                ExoPlayerActivity.NombreAnime = Companion.NombreAnime
                Log.i("ERROR","AUN NO")
                startActivity(Intent(packageContext, ExoPlayerActivity::class.java))
                Log.i("ERROR","SI")

                }
            }

        else{

        }




    }
    private val onBackPressedCallback: OnBackPressedCallback = object : OnBackPressedCallback(true) {
        override fun handleOnBackPressed() {
        if (pressedTime + 2000 > System.currentTimeMillis()) {
            finish()
            Secundarios.destroy()
            webView.destroy()
        }
        else {
            Toast.makeText(baseContext, tr("Presione otra vez para salir"), Toast.LENGTH_SHORT).show()
        }
        pressedTime = System.currentTimeMillis()
    }
    }

    //Extraer Cap Nuevo Metodo//
    private fun cargarPaginaWebConJavaScript(url: String?, JS1: String?, JSResult: String?): String? {
        // Crear un WebClient de HtmlUnit
        progressBarVideo.progress = 10
        CargandoVideo.text = tr("Comunicandose con servidor")

        val webClient = WebClient(BrowserVersion.CHROME)
        webClient.options.isThrowExceptionOnScriptError = false
        webClient.options.isThrowExceptionOnFailingStatusCode = false
        webClient.options.isCssEnabled = false
        webClient.options.isJavaScriptEnabled = true
        try {
            // Cargar la página web
            val page: HtmlPage = webClient.getPage(url)
            progressBarVideo.progress = 23
            CargandoVideo.text = tr("Verificando capitulo")

            // Código JavaScript que deseas ejecutar en la página cargada
            val javascriptCode = """
$JS1
            """

            progressBarVideo.progress = 30
            CargandoVideo.text = "Confirmado..."

            val javascriptCode2 = """
$JSResult
            """
            progressBarVideo.progress = 57
            CargandoVideo.text = tr("Cargando Reproductor")

            // Ejecutar el JavaScript en la página cargada
            webClient.waitForBackgroundJavaScript(2000)

            val result = page.executeJavaScript(javascriptCode).javaScriptResult
            webClient.waitForBackgroundJavaScript(3000)
            progressBarVideo.progress = 80
            CargandoVideo.text = tr("Ya casi listo...")

            val result2 = page.executeJavaScript(javascriptCode2).javaScriptResult

            //Log.i("URLVIDEO NUEVO METODO",result2.toString())
            //Log.i("URLVIDEO NUEVO METODO",result.toString())
            // Mostrar el resultado en el logcat
            // Log.d("Javascript Result", result2?.toString() ?: "Sin resultado")
            webClient.close()
            progressBarVideo.progress = 95
            Log.i("CargarJSPagina",result2.toString())

            return result2.toString()
            // Log.i("ListaDomingos",animesDomingo.toString())
        } catch (e: Exception) {
            e.printStackTrace()
        }
        return null
    }


//Descargas

    private fun checkReadExternalStoragePermission() {
        // Verificar si el permiso ya está otorgado
        if (isReadExternalStoragePermissionGranted()) {
            // Ya tienes el permiso, puedes realizar la acción que requiere el permiso aquí
            // ...
        } else {
            // No tienes el permiso, solicítalo al usuario
            requestReadExternalStoragePermission()
        }
    }
    private fun requestReadExternalStoragePermission() {
        // Android 10+ guarda en la galería sin permisos de almacenamiento.
        // Android 13+ solo necesita permiso para mostrar la notificación de progreso.
        val permisos = when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> arrayOf(Manifest.permission.POST_NOTIFICATIONS)
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> return
            else -> arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
        ActivityCompat.requestPermissions(this, permisos, MainActivity.READ_EXTERNAL_STORAGE_PERMISSION_REQUEST_CODE)
    }
    private fun isReadExternalStoragePermissionGranted(): Boolean {
        val permiso = when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> Manifest.permission.POST_NOTIFICATIONS
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> return true
            else -> Manifest.permission.WRITE_EXTERNAL_STORAGE
        }
        return ContextCompat.checkSelfPermission(this, permiso) == PackageManager.PERMISSION_GRANTED
    }

    fun removeSpecialCharacters(name: String): String {
        val pattern = Regex("[^A-Za-z0-9 ]")
        return name.replace(pattern, "")
    }
    private fun downloadVideo(Descarga:String,NombreCap:String,NombreAnime:String) {
        val request = DownloadManager.Request(Uri.parse(Descarga))

        request.setTitle("$NombreAnime $NombreCap")
        // Log.i("Nombre Descarga", NombreAnime)
        // Log.i("Cap Descarga", NombreCap)

        request.setDescription(tr("Descargando"))
        request.allowScanningByMediaScanner()
        request.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
        val GeneralDir = File(Environment.DIRECTORY_DOWNLOADS, "NyAnime(Descargas)/")
        val dir = File(GeneralDir, "$NombreAnime/")
        val downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        val jkaDir = File(downloadsDir, "NyAnime(Descargas)")
        if (jkaDir.isDirectory){
            // Log.i("Existe carpeta","Existe")
            request.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, "NyAnime(Descargas)/"+NombreAnime+"/$NombreCap.mp4")
        }else{
            // Log.i("Existe carpeta","No Existe")
            GeneralDir.mkdirs()
            dir.mkdirs()
            request.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, "NyAnime(Descargas)/"+NombreAnime+"/$NombreCap.mp4")
        }



        val manager = getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        downloadID = manager.enqueue(request)

    }

    private val downloadCompleteReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val id = intent?.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1)
            if (id == downloadID) {
                val query = DownloadManager.Query().setFilterById(downloadID)
                val cursor = getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
                val downloadManager = cursor.query(query)
                if (downloadManager.moveToFirst()) {
                    val columnIndex = downloadManager.getColumnIndex(DownloadManager.COLUMN_STATUS)
                    if (DownloadManager.STATUS_SUCCESSFUL == downloadManager.getInt(columnIndex)) {
                        val uri = downloadManager.getString(downloadManager.getColumnIndexOrThrow(
                            DownloadManager.COLUMN_LOCAL_URI))
                        val builder = AlertDialog.Builder(this@VideoExtractor)
                        builder.setTitle(tr("Se Completo la descarga"))
                        builder.setMessage(tr("¿Quieres ver el episodio descargado ahora?"))
                        builder.setPositiveButton("Si") { dialog, _ ->
                            val intent_yes = Intent(Intent.ACTION_VIEW)
                            intent_yes.setDataAndType(Uri.parse(uri), "video/mp4")
                            startActivity(intent_yes)
                            dialog.dismiss()
                        }
                        builder.setNegativeButton("No") { dialog, _ ->
                            dialog.dismiss()
                        }
                        builder.show()
                    }
                }
            }
        }
    }


    override fun onResume() {
        super.onResume()
        androidx.core.content.ContextCompat.registerReceiver(this, downloadCompleteReceiver, IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE), androidx.core.content.ContextCompat.RECEIVER_EXPORTED)
    }

    override fun onPause() {
        super.onPause()
        unregisterReceiver(downloadCompleteReceiver)
    }

}