package com.duwongsoftware.NyAnime.Actividades

import com.duwongsoftware.nyanime.idioma.tr
import com.duwongsoftware.nyanime.idioma.trFrase
import android.widget.Toast
import com.duwongsoftware.NyAnime.Utiles.Red
import com.duwongsoftware.NyAnime.Utiles.Diseno
import com.duwongsoftware.NyAnime.Utiles.PerfilUsuario
import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.*
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.View
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.*
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.content.ContentProviderCompat.requireContext
import androidx.core.text.htmlEncode
import androidx.core.view.isVisible
import androidx.core.view.size
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import com.duwongsoftware.NyAnime.Adaptadores.Menu_Adapter_Anime
import com.duwongsoftware.NyAnime.Adaptadores.Persistencia.RecyclerView_Favoritos
import com.duwongsoftware.NyAnime.Adaptadores.Persistencia.RecyclerView_Historial
import com.duwongsoftware.NyAnime.Adaptadores.Persistencia.RecyclerView_YaVisto
import com.duwongsoftware.NyAnime.Adaptadores.Recyclers.RecyclerView_Agregados
import com.duwongsoftware.NyAnime.Adaptadores.Recyclers.RecyclerView_Capitulos_Anime
import com.duwongsoftware.NyAnime.Adaptadores.Recyclers.RecyclerView_InfoExtraAnime
import com.duwongsoftware.NyAnime.Clases.Anime_Episodes
import com.duwongsoftware.NyAnime.Clases.Animes_Agregados
import com.duwongsoftware.NyAnime.Clases.ExtraInfoAnime
import com.duwongsoftware.NyAnime.Utiles.Fuentes.Fuentes
import com.duwongsoftware.NyAnime.Utiles.Fuentes.EpisodiosActuales
import com.duwongsoftware.NyAnime.Clases.Persistencia.Favoritos.AnimeEsp
import com.duwongsoftware.NyAnime.Clases.Persistencia.Favoritos.FavoritosEntity
import com.duwongsoftware.NyAnime.Clases.Persistencia.Historial.HistorialEntity
import com.duwongsoftware.NyAnime.Clases.Persistencia.Notificaciones.AnimeNewEpisodeDAO
import com.duwongsoftware.NyAnime.Clases.Persistencia.Notificaciones.AnimeNewEpisodeDatabase
import com.duwongsoftware.NyAnime.Clases.Persistencia.Notificaciones.AnimeNewEpisodeEntity
import com.duwongsoftware.NyAnime.Clases.Persistencia.Notificaciones.AnimeNotifyDelete
import com.duwongsoftware.NyAnime.Clases.Persistencia.YaVistos.YaVistoEntity
import com.duwongsoftware.NyAnime.Fragmentos.Capitulos_anime
import com.duwongsoftware.NyAnime.Fragmentos.info_anime
import com.duwongsoftware.NyAnime.R
import com.duwongsoftware.NyAnime.R.*
import com.duwongsoftware.NyAnime.Utiles.DownloadImageTask
import com.duwongsoftware.NyAnime.Utiles.OnImageDownloadedListener
import com.duwongsoftware.NyAnime.inicio.RoomInicio
import com.google.android.material.tabs.TabLayout
import com.google.android.material.tabs.TabLayoutMediator
import com.makeramen.roundedimageview.RoundedImageView
import com.squareup.picasso.Picasso
import kotlinx.coroutines.*
import okhttp3.OkHttpClient
import okhttp3.Request
import org.htmlunit.*
import org.htmlunit.html.HtmlPage
import org.htmlunit.util.WebConnectionWrapper
import org.jsoup.Jsoup
import java.io.IOException

@SuppressLint("SetTextI18n")

class Animes_Info_Activity : AppCompatActivity() {
    companion object{
        var url =""


        lateinit var recyclerView: RecyclerView
        @SuppressLint("StaticFieldLeak")
        lateinit var tasks: MutableList<FavoritosEntity>
        @SuppressLint("StaticFieldLeak")
        lateinit var adapter: RecyclerView_Favoritos


        lateinit var viewed:MutableList<YaVistoEntity>
        @SuppressLint("StaticFieldLeak")
        lateinit var adapter_viewed:RecyclerView_YaVisto

        lateinit var history: MutableList<HistorialEntity>
        @SuppressLint("StaticFieldLeak")
        lateinit var adapter_history: RecyclerView_Historial

        lateinit var prefs :SharedPreferences

        //Notificaciones//
        private lateinit var database: AnimeNewEpisodeDatabase
        private lateinit var animeDao: AnimeNewEpisodeDAO
        private var isAnimeAdded = false
        @SuppressLint("StaticFieldLeak")
        lateinit var toggleButton: ToggleButton

        //Ultimo Episodio//
        var pagina = 0
        var PaginaCargada = false

        lateinit var ExtractorCaps:WebView

        var TituloSecundario = ""
    }
    private lateinit var webClient: WebClient


    @SuppressLint("SetJavaScriptEnabled")
    /**
     * Se tocó un anime relacionado estando en esta ficha: como la pantalla es "singleTask",
     * Android no abre otra sino que avisa acá. El link nuevo ya está en [url]: se recarga todo.
     */
    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        recreate()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(Diseno.layout(layout.new_info_anime, layout.new_info_anime_moderno))
        Capitulos_anime.reiniciar()   // que no aparezca la lista del anime anterior
        if (TituloSecundario.isEmpty()){

        }else{
            if (TituloSecundario.contains(".") or TituloSecundario.contains("//") or TituloSecundario.contains("/")){
                TituloSecundario = TituloSecundario.replace(".","").replace("//"," ").replace("/"," ")
            }
            prefs = getSharedPreferences(TituloSecundario.toString(),Context.MODE_PRIVATE)

        }
        val LoadingAnime = findViewById<TextView>(id.CargandoAnime)
        val ProgressBar = findViewById<ProgressBar>(id.progressBarInfoAnime)
        val LoadingPage = findViewById<ConstraintLayout>(id.Loading)
        val PrincipalAnimeInfo = findViewById<ConstraintLayout>(id.PrincipalAnimeInfo)
        PrincipalAnimeInfo.isVisible = false
        LoadingAnime.text =tr("Cargando información del anime, espere...")
        ProgressBar.progress =10

        database = AnimeNewEpisodeDatabase.getInstance(applicationContext)
        animeDao = database.animeDao()

        toggleButton = findViewById(id.NotifyAnime)
        val ConfigGeneral = getSharedPreferences("Configuracion General",Context.MODE_PRIVATE)

        tasks = ArrayList()
        viewed = ArrayList()
        history = ArrayList()
        getTasks()
        onBackPressedDispatcher.addCallback(this, onBackPressedCallback)

        val ShortcutButton = findViewById<ToggleButton>(id.ShortcutAnime)
        ShortcutButton.isVisible = false

        val TituloAnime = findViewById<TextView>(id.Titulo_Anime)
        val PortadaAnime =findViewById<ImageView>(id.Portada_Anime)
        val AnimeBG = findViewById<RoundedImageView>(id.Anime_BG)

        val viewPager = findViewById<ViewPager2>(id.viewPager)
        val tablayout = findViewById<TabLayout>(id.TabLayout_Anime_Info)
        tablayout.isPaddingRelative
        tablayout.tabMode = TabLayout.MODE_FIXED
        tablayout.setTabTextColors(Color.parseColor("#3766FB"), Color.parseColor("#000000"))
        val adapter = Menu_Adapter_Anime(supportFragmentManager, lifecycle, 2)
        viewPager.adapter = adapter
        viewPager.offscreenPageLimit = 1
        viewPager.isUserInputEnabled = true


        TabLayoutMediator(tablayout,viewPager){ tab, position ->
            when (position) {
                0 -> {
                    tab.setCustomView(Diseno.layout(layout.custom_item_tab_anime, layout.custom_item_tab_anime_moderno))
                    tab.customView?.findViewById<TextView>(id.tabTitle)?.setText(tr("INFORMACIÓN"))

                }
                1 -> {
                    tab.setCustomView(Diseno.layout(layout.custom_item_tab_anime, layout.custom_item_tab_anime_moderno))
                    tab.customView?.findViewById<TextView>(id.tabTitle)?.setText("CAPITULOS")
                }

            }

        }.attach()

        // El link que llega en el Intent (notificación, acceso directo) manda sobre el que quedó guardado
        intent.getStringExtra("url")?.takeIf { it.isNotBlank() }?.let { url = it }
        com.duwongsoftware.NyAnime.Utiles.VerEn.reiniciar()
        // Si para este anime se eligió otra web, se abre esa
        com.duwongsoftware.NyAnime.Utiles.Fuentes.WebPreferida.para(url)?.let { url = it.url }
        CargarCaps()
        ProgressBar.progress =25
        var ExtraInfoAnime = listOf<ExtraInfoAnime>()

        var AnimeAdicional_list = listOf<Animes_Agregados>()



        lifecycleScope.launch(Dispatchers.Default) {
            // Sin internet o con jkanime caído, antes la app se cerraba: ahora avisa y vuelve atrás
            // La ficha la arma la extensión de la web de este anime
            // Solo la extensión de la web del link: la principal no sabe abrir fichas de otra web
            val fuente = Fuentes.paraFicha(url)
            if (fuente == null) {
                val web = Fuentes.webDe(url).ifBlank { tr("esa web") }
                Log.w("Animes_Info", "Ninguna extensión activa abre $url")
                fichaLista.completeExceptionally(IllegalStateException("Sin extensión para $url"))
                withContext(Dispatchers.Main) {
                    Toast.makeText(this@Animes_Info_Activity,
                        tr("Este anime es de {0}. Instalá o activá su extensión para abrirlo.", web), Toast.LENGTH_LONG).show()
                    finish()
                }
                return@launch
            }
            val ficha = try {
                fuente.ficha(url)
            } catch (e: Throwable) {
                Log.e("Animes_Info", "No se pudo cargar $url", e)
                fichaLista.completeExceptionally(e)
                withContext(Dispatchers.Main) {
                    Toast.makeText(this@Animes_Info_Activity, tr("No se pudo cargar el anime. Revisá tu conexión."), Toast.LENGTH_LONG).show()
                    finish()
                }
                return@launch
            }
            com.duwongsoftware.NyAnime.Utiles.VerEn.anime.value = com.duwongsoftware.NyAnime.Utiles.VerEn.Anime(fuente.id, url, ficha.titulo, ficha.imagen)
            fichaLista.complete(ficha)
            var Anime_Titulo = ficha.titulo
            val Anime_Sinopsis = ficha.sinopsis
            val Anime_Imagen = ficha.imagen
            val finalizado = ficha.estado.contains("Finalizado", true) || ficha.estado.contains("Concluido", true)
            for ((clave, valor) in ficha.datos) {
                val extra = ExtraInfoAnime()
                extra.Info = "$clave: $valor"
                ExtraInfoAnime = ExtraInfoAnime.plus(extra)
            }
            runOnUiThread { ProgressBar.progress = 47 }   // las vistas solo se tocan desde el hilo principal

            // Recomendaciones: se anota que se abrió este anime, con sus géneros y su tipo
            try {
                val generosAnime = ficha.generos.map { com.duwongsoftware.NyAnime.Utiles.IndiceAnimes.normalizar(it).replace(' ', '-') }
                    .filter { it.isNotBlank() }.toSet()
                val tipoAnime = ficha.datos["Tipo"].orEmpty()
                PerfilUsuario.registrarFicha(applicationContext, url, Anime_Titulo, Anime_Imagen, generosAnime, tipoAnime)
            } catch (e: Exception) {
                Log.e("Recomendaciones", "No se pudo registrar la ficha", e)
            }

            AnimeAdicional_list = ficha.relacionados.map { r ->
                Animes_Agregados().apply {
                    Titulo = r.titulo; Imagen = r.imagen; Tipo = r.tipo; Link = r.urlAnime
                    Estado = if (r.estado.isNotBlank()) tr("Estado: {0}", trFrase(r.estado)) else ""
                }
            }
            runOnUiThread { ProgressBar.progress = 88 }

            launch(Dispatchers.Main){


                ProgressBar.progress =100
                LoadingPage.isVisible = false
                PrincipalAnimeInfo.isVisible = true

                if (ConfigGeneral.getBoolean("Notificaciones",true)){
                    toggleButton.isVisible = !finalizado
                }else{
                    toggleButton.isVisible = ConfigGeneral.getBoolean("Notificaciones",true)

                }
                // En el diseño moderno cada botón tiene un círculo detrás: sin la campana quedaba vacío
                if (Diseno.moderno) (toggleButton.parent as? View)?.isVisible = toggleButton.isVisible

                TituloAnime.text = Anime_Titulo
                info_anime.Sinopsis.text = Anime_Sinopsis


                // Log.i("InfoExtra", Anime_Titulo)

                fun CreateShortcut(){
                    // Verifica si el dispositivo es compatible con Pinned Shortcuts
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        // Obtén el ShortcutManager
                        val shortcutManager = getSystemService(ShortcutManager::class.java)

                        // Verifica si el ShortcutManager es nulo
                        if (shortcutManager != null) {
                            // Crea un Intent para la actividad que se abrirá al hacer clic en el shortcut
                            val intent = Intent(this@Animes_Info_Activity, Animes_Info_Activity::class.java)
                            intent.action = Intent.CATEGORY_LAUNCHER // Establece una acción para el intent
                            intent.flags = Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP // Agrega las banderas necesarias


                            // Configura los datos adicionales que deseas enviar a la actividad
                            intent.putExtra("url", url)

                            // Crea un ShortcutInfo.Builder para construir el shortcut
                            val shortcutBuilder = ShortcutInfo.Builder(this@Animes_Info_Activity, Anime_Titulo)

                            // Descarga la imagen desde la URL y establece el icono del shortcut
                            DownloadImageTask(object : OnImageDownloadedListener {
                                override fun onImageDownloaded(bitmap: Bitmap?) {
                                    if (bitmap != null) {
                                        // Establece el icono del shortcut
                                        // Ajusta la imagen al tamaño del icono del shortcut
                                        val shortcutIconSize = shortcutManager.iconMaxWidth
                                        val scaledBitmap = Bitmap.createScaledBitmap(
                                            bitmap,
                                            shortcutIconSize,
                                            shortcutIconSize,
                                            false
                                        )
                                        val icon = Icon.createWithBitmap(scaledBitmap)
                                        shortcutBuilder.setIcon(icon)

                                        // Establece el título y la descripción del shortcut
                                        shortcutBuilder.setShortLabel(Anime_Titulo)

                                        // Establece el Intent que se abrirá al hacer clic en el shortcut
                                        shortcutBuilder.setIntent(intent)

                                        // Agrega el shortcut a la lista de pinned shortcuts
                                        shortcutManager.requestPinShortcut(
                                            shortcutBuilder.build(),
                                            null
                                        )
                                    }
                                }
                            }).execute(Anime_Imagen)
                        }
                    }
                }
                ShortcutButton.isVisible = true
                val preferences = getPreferences(Context.MODE_PRIVATE)
                val ShortCutGuardado = preferences.getBoolean(Anime_Titulo + " Shortcut",false)
                ShortcutButton.isChecked = ShortCutGuardado
                ShortcutButton.setOnClickListener {
                    CreateShortcut()
                    Toast.makeText(this@Animes_Info_Activity,tr("Se Agrego o se Actualizo un acceso directo del anime"),Toast.LENGTH_SHORT).show()
                    val editor: SharedPreferences.Editor = preferences.edit()
                    editor.putBoolean("$Anime_Titulo Shortcut", ShortcutButton.isChecked) // value to store
                    editor.apply()

                }

                if (Anime_Titulo.contains(".") or Anime_Titulo.contains("//") or Anime_Titulo.contains("/")){
                    Anime_Titulo = Anime_Titulo.replace(".","").replace("//"," ").replace("/"," ")
                }
                prefs = getSharedPreferences(Anime_Titulo.toString(),Context.MODE_PRIVATE)
                if (Anime_Imagen!="") {
                    Picasso.get().load(Anime_Imagen).into(PortadaAnime)
                    Picasso.get().load(Anime_Imagen).into(AnimeBG)
                }


                info_anime.AnimeAdicional.adapter = RecyclerView_Agregados(this@Animes_Info_Activity,
                    AnimeAdicional_list
                )
                info_anime.list = ExtraInfoAnime
                // Mostrar TODA la información adicional (antes solo 2 y el resto en un diálogo al tocar)
                info_anime.recyclerView.isNestedScrollingEnabled = false
                info_anime.recyclerView.adapter =RecyclerView_InfoExtraAnime(this@Animes_Info_Activity,ExtraInfoAnime,ExtraInfoAnime.size)
                findViewById<View>(id.ProponerEnSala)?.let { boton ->
                    val direccion = url
                    boton.isVisible = com.duwongsoftware.NyAnime.Utiles.Salas.SalaAndroid.activa
                    boton.setOnClickListener {
                        com.duwongsoftware.NyAnime.Utiles.Salas.ProponerAnime.deAnime(this@Animes_Info_Activity, direccion, ficha.titulo, ficha.imagen)
                    }
                }
                findViewById<View>(id.OrdenSaga)?.let { boton ->
                    val direccion = url
                    boton.setOnClickListener { SagaActivity.abrir(this@Animes_Info_Activity, direccion, ficha.titulo, ficha.relacionados) }
                }
                val ContenidoAdicionalText = findViewById<TextView>(id.ContenidoAdicionalText)

                if(AnimeAdicional_list.isEmpty()){
                    ContenidoAdicionalText.isVisible = false
                    info_anime.AnimeAdicional.isVisible = false
                }

                // El diálogo con la info completa ya no hace falta: ahora se ve todo directamente
                // Log.i("InfoTitulo", Anime_Titulo)
                // Log.i("InfoSinopsis", Anime_Sinopsis)
                // Log.i("InfoImagen", Anime_Imagen)
                // Log.i("InfoExtra", Anime_InfoExtra.toString())


                // (Los botones de página de Capítulos los maneja solo mostrarCapitulosPaginados:
                //  antes acá se ocultaban, y como los episodios a veces llegan ANTES que esta parte,
                //  se borraban los botones y quedaban solo los primeros 12 capítulos.)


                // Seguimiento en AniList / MyAnimeList (solo si hay alguna cuenta conectada)
                val botonSeguimiento: View? = findViewById(id.SeguimientoAnime)
                val marcoSeguimiento: View? = findViewById(id.MarcoSeguimiento)
                botonSeguimiento?.let { boton ->
                    val hayCuenta = com.duwongsoftware.NyAnime.Utiles.Seguimiento.Seguimiento.conectados(this@Animes_Info_Activity).isNotEmpty()
                    boton.isVisible = hayCuenta
                    marcoSeguimiento?.isVisible = hayCuenta
                    boton.setOnClickListener {
                        com.duwongsoftware.NyAnime.Utiles.Seguimiento.DialogoSeguimiento(this@Animes_Info_Activity, url, ficha.titulo).mostrar()
                    }
                }

                // Para ver, Pausados, Abandonados y las listas propias
                findViewById<android.widget.ImageButton>(id.ListasAnime)?.let { boton ->
                    val direccion = url
                    fun pintar() = boton.setImageResource(if (com.duwongsoftware.NyAnime.Utiles.SincroAndroid.listas.de(direccion).isEmpty())
                        com.duwongsoftware.NyAnime.R.drawable.ic_listas else com.duwongsoftware.NyAnime.R.drawable.ic_listas_en)
                    pintar()
                    boton.setOnClickListener {
                        com.duwongsoftware.NyAnime.Utiles.DialogoListas.mostrar(this@Animes_Info_Activity, direccion, ficha.titulo, ficha.imagen) { pintar() }
                    }
                }

                val FavoritoButton = findViewById<ToggleButton>(id.FavoritoButton)

                val tgpref = preferences.getBoolean(Anime_Titulo, false)
                FavoritoButton.isChecked = tgpref
                FavoritoButton.setOnClickListener {
                    val editor: SharedPreferences.Editor = preferences.edit()
                    editor.putBoolean(Anime_Titulo, FavoritoButton.isChecked) // value to store
                    editor.apply()
                    if (FavoritoButton.isChecked == true){
                        Toast.makeText(this@Animes_Info_Activity,tr("Agregado a Favoritos"),Toast.LENGTH_SHORT).show()
                        addTask(FavoritosEntity(name = Anime_Titulo,url = url, img = Anime_Imagen))
                        PerfilUsuario.favorito(applicationContext, url, Anime_Titulo, Anime_Imagen, agregado = true)

                    }
                    if (FavoritoButton.isChecked == false){
                        Toast.makeText(this@Animes_Info_Activity,tr("Se ha eliminado de Favoritos"),Toast.LENGTH_SHORT).show()
                        EliminarFavorito(Anime_Titulo)
                        PerfilUsuario.favorito(applicationContext, url, Anime_Titulo, Anime_Imagen, agregado = false)
                    }
                }

                isAnimeAdded = animeDao.getAnimeByUrl(url) != null

                toggleButton.isChecked = isAnimeAdded
                toggleButton.setOnCheckedChangeListener { _, isChecked ->
                    lifecycleScope.launch {
                        toggleAnime(url, Anime_Titulo, isChecked)
                    }
                    if (isChecked) com.duwongsoftware.NyAnime.Utiles.DescargaAutomatica.preguntar(this@Animes_Info_Activity, url, ficha.titulo)
                    else com.duwongsoftware.NyAnime.Utiles.DescargaAutomatica.quitar(this@Animes_Info_Activity, url)
                }





            }
        }



    }
    /** Se completa cuando la extensión trae la ficha (los episodios necesitan el título y la portada). */
    private val fichaLista = kotlinx.coroutines.CompletableDeferred<com.duwongsoftware.nyanime.api.FichaAnime>()
    private var totalEpisodios = 0

    /**
     * Muestra los episodios que trajo la extensión: la lista completa en la pestaña Capítulos
     * y "Último episodio visto".
     */
    private fun mostrarEpisodios(eps: List<com.duwongsoftware.nyanime.api.EpisodioFuente>,
                                 ficha: com.duwongsoftware.nyanime.api.FichaAnime) {
        val episodios = eps.map { e ->
            Anime_Episodes().apply {
                Link = e.urlEpisodio
                Cap = "Capitulo ${e.numero}"
                img = ficha.imagen
                Titulo_Anime = ficha.titulo
                url = Companion.url
            }
        }
        totalEpisodios = eps.maxOfOrNull { it.numero } ?: 0 // el número del último, no cuántos hay
        EpisodiosActuales.guardar(Companion.url, episodios)
        com.duwongsoftware.NyAnime.Utiles.VerEn.anime.let { a -> a.value = a.value?.copy(cuantos = episodios.size) }
        if (episodios.isEmpty()) {
            Toast.makeText(this, tr("Sin Episodios/Anime Nuevo"), Toast.LENGTH_SHORT).show()
            return
        }
        Capitulos_anime.mostrar(episodios)   // lista completa estilo Mihon (pestaña Capítulos)

        val titulo = ficha.titulo.replace(".", "").replace("//", " ").replace("/", " ")
        prefs = getSharedPreferences(titulo, Context.MODE_PRIVATE)
        val Ultimo = findViewById<Spinner>(id.ultimo)
        Ultimo.isVisible = false
        Ultimo.adapter = ArrayAdapter<Int>(this, android.R.layout.simple_list_item_1, (1..episodios.size).toList())
        val spinnerValue: Int = prefs.getInt(Companion.url, -1)
        val ultimovisto = findViewById<TextView>(id.ultimovisto)
        val ultvist = spinnerValue + 1
        ultimovisto.text = if (ultvist == 0) "" else tr("Ultimo Episodio Visto: {0}", ultvist)
        ultimovisto.isVisible = true
        if (spinnerValue != -1 && spinnerValue < episodios.size) Ultimo.setSelection(spinnerValue)
        Ultimo.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p0: AdapterView<*>?, p1: View?, p2: Int, p3: Long) {
                prefs.edit().putInt(Companion.url, Ultimo.selectedItemPosition).apply()
                ultimovisto.text = tr("Ultimo Episodio Visto: {0}", ultvist)
            }
            override fun onNothingSelected(p0: AdapterView<*>?) {}
        }
    }

    fun extractBodyHttp(url: String): String? {
        webClient = WebClient(BrowserVersion.BEST_SUPPORTED)
        webClient.options.isThrowExceptionOnScriptError = false
        webClient.options.isThrowExceptionOnFailingStatusCode = false
        webClient.options.isCssEnabled = false
        webClient.options.isJavaScriptEnabled = true

        webClient.webConnection = object : WebConnectionWrapper(webClient) {
            override fun getResponse(request: WebRequest): WebResponse? {
                try {
                    // Trata de obtener la respuesta de la conexión
                    return super.getResponse(request)
                } catch (e: IOException) {
                    // Si la conexión falla, devuelve una respuesta vacía
                    val x = ""
                    val z = x.toByteArray()

                    // Devuelve una respuesta vacía para bloquear la solicitud
                    return WebResponse(WebResponseData(z,200,"OK", mutableListOf()),request,200)
                }
            }
        }
        Log.i("URL:",url)
        val page: HtmlPage = webClient.getPage(url)
        webClient.waitForBackgroundJavaScriptStartingBefore(3000)

        // Esperar a que la página se cargue completamente antes de continuar
        webClient.waitForBackgroundJavaScript(2000)
        val response: WebResponse = page.webResponse
        val content = response.contentAsString
        webClient.close()
        return content.toString()
    }

    private val onBackPressedCallback: OnBackPressedCallback = object : OnBackPressedCallback(true) {
        override fun handleOnBackPressed() {

            if (com.duwongsoftware.NyAnime.pressedTime + 2000 > System.currentTimeMillis()) {
                finishAndRemoveTask()
                PaginaCargada = false
            }
            else {

                Toast.makeText(baseContext, tr("Presione otra vez para salir"), Toast.LENGTH_SHORT).show()
            }
            com.duwongsoftware.NyAnime.pressedTime = System.currentTimeMillis()
        }
    }


    fun getTasks() {
        lifecycleScope.launch(Dispatchers.Default) {
            tasks = RoomInicio.database.FavoritosDao().getAllTasks()
            launch(Dispatchers.Main) {
                setUpRecyclerView(tasks)
                IniciarAnimesVistos(viewed)
                setUpRecyclerView1(history)
            }
        }
    }

    fun addTask(task: FavoritosEntity){
        lifecycleScope.launch(Dispatchers.Default) {
            val id = RoomInicio.database.FavoritosDao().addTask(task)
            val recoveryTask = RoomInicio.database.FavoritosDao().getTaskById(id)
            launch(Dispatchers.Main) {
                tasks.add(recoveryTask)
                adapter.notifyItemInserted(tasks.size)
            }
        }
    }

    fun EliminarFavorito(name:String){
        lifecycleScope.launch(Dispatchers.Default){
            val NombreAnime = name
            RoomInicio.database.FavoritosDao().EliminarAnime(AnimeEsp(name = NombreAnime))
        }
    }

    fun updateTask(task: FavoritosEntity) {
        lifecycleScope.launch(Dispatchers.Default) {
            task.isDone = !task.isDone
            RoomInicio.database.FavoritosDao().updateTask(task)
        }
    }

    fun deleteTask(task: FavoritosEntity){
        lifecycleScope.launch(Dispatchers.Default) {
            val position = tasks.indexOf(task)
            RoomInicio.database.FavoritosDao().deleteTask(task)
            tasks.remove(task)
            launch(Dispatchers.Main) {
//                toast("delete ${tasks[position].name}")
                adapter.notifyItemRemoved(position)
            }
        }
    }



    fun setUpRecyclerView(tasks: List<FavoritosEntity>) {
        adapter = RecyclerView_Favoritos(this,tasks, { updateTask(it) }, {deleteTask(it)})
        recyclerView = findViewById(id.rvTask)
        recyclerView.setHasFixedSize(true)
        recyclerView.layoutManager = LinearLayoutManager(this)
        recyclerView.adapter = adapter
    }

    fun addViewed(task: YaVistoEntity){
        lifecycleScope.launch(Dispatchers.Default) {
            val id = RoomInicio.database_viewed.YaVistoDao().addTask(task)
            val recoveryTask = RoomInicio.database_viewed.YaVistoDao().getTaskById(id)
            launch(Dispatchers.Main) {
                viewed.add(recoveryTask)
                adapter_viewed.notifyItemInserted(viewed.size)
            }
        }
    }
    fun updateViewed(task: YaVistoEntity) {
        lifecycleScope.launch(Dispatchers.Default) {
            task.isDone = !task.isDone
            RoomInicio.database_viewed.YaVistoDao().updateTask(task)
        }
    }

    fun deleteViewed(task: YaVistoEntity){
        lifecycleScope.launch(Dispatchers.Default) {
            val position = viewed.indexOf(task)
            RoomInicio.database_viewed.YaVistoDao().deleteTask(task)
            viewed.remove(task)
            launch(Dispatchers.Main) {
//                toast("delete ${tasks[position].name}")
                adapter.notifyItemRemoved(position)
            }
        }
    }



    fun IniciarAnimesVistos(tasks: List<YaVistoEntity>) {
        adapter_viewed = RecyclerView_YaVisto(this,tasks, { updateViewed(it) }, {deleteViewed(it)})
        recyclerView = findViewById(id.rvTask)
        recyclerView.setHasFixedSize(true)
        recyclerView.layoutManager = LinearLayoutManager(this)
        recyclerView.adapter = adapter_viewed
    }

    fun addEp(task: HistorialEntity){
        lifecycleScope.launch(Dispatchers.Default) {
            val id = RoomInicio.database_historial.HistorialDao().addTask(task)
            val recoveryTask = RoomInicio.database_historial.HistorialDao().getTaskById(id)
            launch(Dispatchers.Main) {
                history.add(recoveryTask)
                adapter_history.notifyItemInserted(history.size)
            }
        }
    }
    fun updateEp(task: HistorialEntity) {
        lifecycleScope.launch(Dispatchers.Default) {
            task.isDone = !task.isDone
            RoomInicio.database_historial.HistorialDao().updateTask(task)
        }
    }

    fun deleteEp(task: HistorialEntity){
        lifecycleScope.launch(Dispatchers.Default) {
            val position = history.indexOf(task)
            RoomInicio.database_historial.HistorialDao().deleteTask(task)
            history.remove(task)
            launch(Dispatchers.Main) {
//                toast("delete ${tasks[position].name}")
                adapter.notifyItemRemoved(position)
            }
        }
    }
    fun setUpRecyclerView1(tasks: List<HistorialEntity>) {
        adapter_history = RecyclerView_Historial(this,tasks, { updateEp(it) }, {deleteEp(it)})
        recyclerView = findViewById(id.rvTask)
        recyclerView.setHasFixedSize(true)
        recyclerView.layoutManager = LinearLayoutManager(this)
        recyclerView.adapter = adapter_history
    }

    //Descargas//
    private suspend fun toggleAnime(animeUrl: String, TituloAnime:String, isChecked: Boolean) {
        withContext(Dispatchers.IO) {
            if (isChecked) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    animeDao.insertAnime(AnimeNewEpisodeEntity(animeUrl = animeUrl, nombreAnime = TituloAnime, ultimoEpisodio = totalEpisodios))
                } else {
                    animeDao.insertAnime(AnimeNewEpisodeEntity(animeUrl = animeUrl, nombreAnime = TituloAnime, ultimoEpisodio = totalEpisodios))
                }
            } else {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    animeDao.EliminarAnime(AnimeNotifyDelete(animeUrl))
                } else {
                    animeDao.EliminarAnime(AnimeNotifyDelete(animeUrl))
                }
            }
        }
    }

    /** Pide los episodios a la extensión (ella usa el navegador interno si la web lo necesita). */
    fun CargarCaps(){
        lifecycleScope.launch(Dispatchers.IO) {
            val fuente = Fuentes.paraFicha(url) ?: return@launch   // el aviso lo da la ficha
            val episodios = try { fuente.episodios(url) } catch (e: Throwable) {
                Log.e("Animes_Info", "No se pudieron cargar los episodios de $url", e)
                withContext(Dispatchers.Main) {
                    Toast.makeText(this@Animes_Info_Activity, tr("No se pudieron cargar los episodios"), Toast.LENGTH_SHORT).show()
                }
                return@launch
            }
            val ficha = try { fichaLista.await() } catch (e: Exception) { return@launch }
            withContext(Dispatchers.Main) { if (!isFinishing) mostrarEpisodios(episodios, ficha) }
        }
    }
}
