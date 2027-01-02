@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package com.duwongsoftware.NyAnime.Actividades

import com.duwongsoftware.nyanime.idioma.tr
import com.duwongsoftware.NyAnime.Clases.Persistencia.Historial.HistorialEntity
import com.duwongsoftware.NyAnime.inicio.RoomInicio
import com.duwongsoftware.NyAnime.Utiles.AsistenteReproductor
import com.duwongsoftware.NyAnime.Utiles.Fuentes.Fuentes
import com.duwongsoftware.NyAnime.Utiles.Fuentes.SeguirEnOtraWeb
import com.duwongsoftware.NyAnime.Utiles.Extractores.ResolverEpisodio
import com.duwongsoftware.NyAnime.Utiles.Extractores.VideoExtraido
import com.duwongsoftware.NyAnime.Utiles.Fuentes.EpisodiosActuales
import com.duwongsoftware.NyAnime.Utiles.Transmision.DialogoTransmitir
import com.duwongsoftware.NyAnime.Utiles.Transmision.VideoParaTV
import com.duwongsoftware.NyAnime.Utiles.Salas.DialogoVideoWeb
import com.duwongsoftware.NyAnime.Utiles.Salas.PanelSala
import com.duwongsoftware.NyAnime.Utiles.Salas.ReaccionesFlotantes
import com.duwongsoftware.NyAnime.Utiles.Salas.SalaAndroid
import com.duwongsoftware.nyanime.salas.MensajeChat
import com.duwongsoftware.nyanime.salas.PruebaWeb
import com.duwongsoftware.nyanime.salas.Sincronizador
import androidx.media3.common.ForwardingPlayer
import android.annotation.SuppressLint
import android.app.PictureInPictureParams
import android.content.*
import android.content.res.Configuration
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.*
import android.util.Log
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.*
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.AppCompatButton
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.duwongsoftware.NyAnime.Adaptadores.Recyclers.RecyclerView_Capitulos_Anime
import com.duwongsoftware.NyAnime.Clases.Anime_Episodes
import com.duwongsoftware.NyAnime.R
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Player.*
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.common.PlaybackException
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.htmlunit.BrowserVersion
import org.htmlunit.WebClient
import org.htmlunit.html.HtmlPage
import org.jsoup.Jsoup
import java.io.IOException
import java.util.*


class ExoPlayerActivity : AppCompatActivity(), Player.Listener {
    companion object{
        var url =""
        var link =""
        /** La que eligió el usuario; sigue en los próximos episodios hasta que se cierra la app. */
        var velocidadElegida = 1f
        var NombreAnime =""
        var EpisodioAnime=""
        var CapsMax =""
        var referrer = ""
        /**
         * Encabezados del servidor de donde salió el video (los pone VideoExtractor).
         * Si es null se usan los de la extensión de la web del episodio, como antes.
         */
        var encabezados: Map<String, String>? = null
        /** true si es HLS aunque el link no diga "m3u8" (Streamwish da listas .txt). */
        var esHls = false
        /** De qué servidor salió (para no volver a probarlo si falla). */
        var claveServidor = ""
        // Mismo User-Agent que usa el WebView de VideoExtractor para obtener el link
        const val USER_AGENT_REPRODUCTOR = com.duwongsoftware.NyAnime.Utiles.Red.USER_AGENT

    }

    var pagina = 0
    var timer: Timer? = null

    // Datos del servidor actual: se copian del companion al abrir para que no queden de un episodio anterior
    private var encabezadosVideo: Map<String, String>? = null
    private var hlsForzado = false
    private var claveActual = ""
    private val servidoresFallidos = mutableSetOf<String>()

    private var mPlayer: ExoPlayer? = null
    private lateinit var playerView: PlayerView

    private lateinit var handler: Handler
    //private lateinit var timerSalas: Timer
    private lateinit var userInput: EditText

    var NuevoLink =""

    // ------------------------------------------------------------ salas ("ver juntos")
    /** Mantiene este reproductor al mismo minuto que la sala (null si no hay sala). */
    private var sincro: Sincronizador? = null
    private val relojSala = Handler(Looper.getMainLooper())
    private var botonSala: Button? = null
    private var textoSala: TextView? = null

    /** true si hay sala y está viendo este mismo episodio. */
    private val enSala: Boolean get() = sincro?.enSincronia == true

    private val adaptadorSala = object : Sincronizador.Reproductor {
        override val posicion: Long get() = mPlayer?.currentPosition ?: 0L
        override val duracion: Long get() = mPlayer?.duration?.takeIf { it > 0 } ?: 0L
        override val reproduciendo: Boolean get() = mPlayer?.playWhenReady == true
        override val cargando: Boolean get() = mPlayer?.playbackState.let { it == null || it == STATE_BUFFERING || it == STATE_IDLE }
        override fun play() { mPlayer?.play() }
        override fun pausa() { mPlayer?.pause() }
        override fun irA(ms: Long) { mPlayer?.seekTo(ms) }
        override fun velocidad(v: Float) { mPlayer?.setPlaybackSpeed(v) }
    }

    private var tickAnterior = 0L
    private var vistoMs = 0L

    /** Para las estadísticas: tiempo mirando de verdad, sin contar pausas ni cargas. */
    private fun contarTiempo() {
        val ahora = android.os.SystemClock.elapsedRealtime()
        val paso = if (tickAnterior == 0L) 0L else (ahora - tickAnterior).coerceIn(0L, 2_000L)
        tickAnterior = ahora
        val pl = mPlayer ?: return
        if (pl.isPlaying) vistoMs += paso
        if (vistoMs < 5_000) return
        val listo = vistoMs
        vistoMs = 0
        val medio = SalaAndroid.medioDe(link)
        val numero = medio?.numero?.takeIf { it > 0 } ?: Regex("\\d+").findAll(EpisodioAnime).lastOrNull()?.value?.toIntOrNull()
        val ficha = medio?.urlAnime?.ifBlank { null } ?: com.duwongsoftware.nyanime.sincro.Fichas.deEpisodio(link, numero) ?: return
        val titulo = medio?.tituloAnime?.ifBlank { null } ?: NombreAnime
        val imagen = medio?.imagen.orEmpty()
        val termino = pl.duration > 0 && pl.currentPosition > pl.duration * 0.85
        val acompanado = enSala && (SalaAndroid.sala?.miembros?.size ?: 0) > 1
        com.duwongsoftware.NyAnime.inicio.RoomInicio.appScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            val e = com.duwongsoftware.NyAnime.Utiles.SincroAndroid.estadisticas
            e.sumar(ficha, titulo, imagen, listo)
            if (termino && numero != null) e.terminado(ficha, titulo, imagen, numero)
            if (java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY) in 2..4) com.duwongsoftware.NyAnime.Utiles.Logros.marcar("buho")
            if (acompanado) com.duwongsoftware.NyAnime.Utiles.Logros.marcar("sala")
            if (termino) com.duwongsoftware.NyAnime.Utiles.SincroAndroid.listas.alTerminar(ficha)
        }
    }

    private val tickSala = object : Runnable {
        override fun run() {
            runCatching { contarTiempo() }
            runCatching { sincro?.revisar() }
            runCatching { webAutomatica() }
            relojSala.postDelayed(this, 500)
        }
    }

    private val escuchaSala = object : SalaAndroid.Escucha {
        override fun alCambiar() { conectarSala(); actualizarBotonSala() }
        override fun alChat(msg: MensajeChat) = actualizarBotonSala()
        override fun alReaccion(nombre: String, emoji: String) = ReaccionesFlotantes.mostrar(this@ExoPlayerActivity, nombre, emoji)
    }

    /** Crea o quita el sincronizador según haya sala; si este celular abrió otro episodio y tiene permiso, la sala pasa a verlo. */
    private fun conectarSala() {
        val c = SalaAndroid.cliente
        if (c == null) {
            if (sincro != null) { sincro = null; aplicarVelocidad() }
            return
        }
        if (sincro == null) {
            sincro = Sincronizador(c, adaptadorSala).also { if (mPlayer != null) it.episodioCargado = link }
        }
        val sala = SalaAndroid.sala ?: return
        if (sala.medio?.urlEpisodio?.trimEnd('/') != link.trimEnd('/') && !propuesto && SalaAndroid.puedoControlar) {
            propuesto = true
            SalaAndroid.medioDe(link)?.let { SalaAndroid.ponerEpisodio(it) }
        }
    }
    private var propuesto = false

    private fun actualizarBotonSala() {
        val b = botonSala ?: return
        if (SalaAndroid.activa) {
            val n = SalaAndroid.mensajesNuevos
            b.text = if (n > 0) tr("Sala · {0} 💬", n) else tr("Sala {0} · {1} 👥", SalaAndroid.sala?.codigo ?: "", SalaAndroid.sala?.miembros?.size ?: 1)
        } else b.text = tr("Ver juntos")
        val sala = SalaAndroid.sala
        textoSala?.apply {
            val otra = sala?.medio?.takeIf { it.urlEpisodio.trimEnd('/') != link.trimEnd('/') }
            isVisible = otra != null
            text = otra?.let { tr("La sala está viendo {0} · tocá para ir", it.descripcion) } ?: ""
        }
    }

    private fun sinPermisoSala() = Toast.makeText(this, tr("Solo el anfitrión (o quien tenga permiso) puede controlar el video"), Toast.LENGTH_SHORT).show()

    /** Play/pausa del usuario: en una sala pasa por la sala para que lo vean todos. */
    private fun alternarPausaUsuario(): Boolean {
        val sc = sincro?.takeIf { enSala } ?: return false
        if (!sc.usuarioAlternarPausa()) sinPermisoSala()
        return true
    }

    /** Adelantar/atrasar del usuario. */
    private fun irAUsuario(ms: Long) {
        val destino = ms.coerceAtLeast(0)
        val sc = sincro?.takeIf { enSala }
        if (sc == null) mPlayer?.seekTo(destino) else if (!sc.usuarioIrA(destino)) sinPermisoSala()
    }

    /** Lo que ve la barra de controles: los botones de play/pausa y la barra de tiempo pasan por la sala. */
    private fun jugadorParaVista(jugador: ExoPlayer): Player = object : ForwardingPlayer(jugador) {
        override fun play() { if (!enSala) super.play() else if (!playWhenReady) alternarPausaUsuario() }
        override fun pause() { if (!enSala) super.pause() else if (playWhenReady) alternarPausaUsuario() }
        override fun setPlayWhenReady(playWhenReady: Boolean) {
            if (!enSala) super.setPlayWhenReady(playWhenReady) else if (playWhenReady != this.playWhenReady) alternarPausaUsuario()
        }
        override fun seekTo(positionMs: Long) = irAUsuario(positionMs)
        override fun seekTo(mediaItemIndex: Int, positionMs: Long) { if (!enSala) super.seekTo(mediaItemIndex, positionMs) else irAUsuario(positionMs) }
        override fun seekForward() = irAUsuario(currentPosition + seekForwardIncrement)
        override fun seekBack() = irAUsuario(currentPosition - seekBackIncrement)
    }

    /** Busca un servidor que se pueda ver en la página web de la sala. Acá se sigue viendo lo mismo. */
    private fun mostrarEnWeb() {
        DialogoVideoWeb(this, link, servidoresParaWeb() ?: return).mostrar()
    }

    /** Si está activado, muestra cada episodio en la web apenas empieza a verse acá. */
    private fun webAutomatica() {
        val c = SalaAndroid.cliente ?: return
        if (!SalaAndroid.webAutomatica || mPlayer?.playbackState != Player.STATE_READY) return
        SalaAndroid.videoWeb.revisar(c, link, servidoresParaWeb() ?: return)
    }

    private fun servidoresParaWeb(): (() -> List<PruebaWeb.Servidor>)? {
        val episodio = link
        val fuente = Fuentes.porUrl(episodio) ?: return null
        // Un video descargado o que pasa por el celular no se ve desde afuera
        val url = mPlayer?.currentMediaItem?.localConfiguration?.uri?.toString()?.takeIf { it.startsWith("https://") }
        val actual = url?.let { VideoExtraido(it, emptyMap(), tr("El que estás viendo"), claveActual, hlsForzado || it.contains("m3u8", true)) }
        return { ResolverEpisodio.servidoresParaWeb(fuente, episodio, actual) }
    }

    private fun abrirSala() {
        if (SalaAndroid.activa) {
            PanelSala(this, mostrarEnWeb = { mostrarEnWeb() }) {
                EpisodiosActuales.siguiente(link)?.let { SalaAndroid.medioDe(it.Link, it.Titulo_Anime) }
            }.mostrar()
        } else {
            startActivity(Intent(this, SalasActivity::class.java))
        }
    }

    private val LONG_PRESS_TIME_THRESHOLD = 500L // Umbral de tiempo para considerar un "mantenimiento pulsado" (en milisegundos)
    private var isLongPress = false
    private val MantenerPantalla = Handler()
    @SuppressLint("MissingInflatedId")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        encabezadosVideo = encabezados; encabezados = null
        hlsForzado = esHls; esHls = false
        claveActual = claveServidor; claveServidor = ""
        setContentView(R.layout.activity_exo_player)
        Log.i("URLVIDEO", link)
        supportActionBar?.hide()

        onBackPressedDispatcher.addCallback(this, onBackPressedCallback)
        val Boton_Selector_Caps = findViewById<AppCompatButton>(R.id.Botom_Selector_Caps)
        // Mantener la pantalla siempre activa mientras esta actividad esté en primer plano
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        playerView = findViewById(R.id.playerView)
        var checkThread = false

        val CastTV = findViewById<AppCompatButton>(R.id.Botom_CastTV)
        CastTV.setOnClickListener { transmitirATV("$NombreAnime $EpisodioAnime") }

        aplicarAjuste()
        findViewById<AppCompatButton>(R.id.Boton_AjustePantalla).setOnClickListener {
            val siguiente = AjustePantalla.entries[(ajustePantalla.ordinal + 1) % AjustePantalla.entries.size]
            getSharedPreferences("Configuracion General", Context.MODE_PRIVATE).edit().putString("AjustePantalla", siguiente.name).apply()
            aplicarAjuste()
            avisoAjuste?.cancel()
            avisoAjuste = Toast.makeText(this, siguiente.nombre, Toast.LENGTH_SHORT).also { it.show() }
        }

        val Selector_caps = findViewById<ConstraintLayout>(R.id.Selector_general)

        // Brillo, volumen, velocidad y bloqueo
        controles = com.duwongsoftware.NyAnime.Utiles.ControlesReproductor(this,
            sePuede = { mPlayer != null && playerView.isVisible && !Selector_caps.isShown && !(Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && isInPictureInPictureMode) },
            cancelarToque = { super.dispatchTouchEvent(it) },
            alBloquear = { bloqueada -> if (bloqueada) playerView.hideController(); playerView.useController = !bloqueada },
            saltar = { ms ->
                val p = mPlayer
                // El primer toque mostró los controles: no hacen falta para saltar
                playerView.hideController()
                if (p == null) false else {
                    val destino = (p.currentPosition + ms).coerceAtLeast(0)
                    irAUsuario(if (p.duration > 0) destino.coerceAtMost((p.duration - 1000).coerceAtLeast(0)) else destino)
                    true
                }
            })
        findViewById<AppCompatButton>(R.id.Boton_Candado).setOnClickListener { controles?.bloquear() }
        findViewById<AppCompatButton>(R.id.Boton_Velocidad).setOnClickListener { elegirVelocidad() }
        mostrarVelocidad()
        val Layout_Selector_Caps = findViewById<ConstraintLayout>(R.id.Layout_Selector_Caps)
        val RecyclerView_Selector_Caps = findViewById<RecyclerView>(R.id.recyclerView_Selector_Player)

        if (CapsMax.isBlank()){
            Selector_caps.isVisible = false
            Layout_Selector_Caps.isVisible = false
            RecyclerView_Selector_Caps.isVisible = false
        }else{
            Selector_caps.isVisible = false
            // Si la ficha ya trajo la lista de episodios de este anime (links reales de la extensión), se usa esa
            var ListaCaps = if (EpisodiosActuales.contiene(link)) EpisodiosActuales.lista else listOf<Anime_Episodes>()
            if (ListaCaps.isEmpty()) for(Caps in 1..CapsMax.toInt()){
                val anime = Anime_Episodes()
                anime.Cap = "Capitulo "+Caps
                anime.url = link.substring(0,link.length-2)
                anime.Titulo_Anime = NombreAnime
                anime.Link = link.substring(0,link.length-2) + Caps+"/"
                ListaCaps = ListaCaps.plus(anime)
                Log.i("LinkCapsExoPlayer",link.substring(0,link.length-2) + Caps)
            }
            // Selector estilo Mihon: todos los episodios en una lista, empezando en el que se está viendo
            val BotonSiguiente = findViewById<AppCompatButton>(R.id.Siguiente)
            val BotonAnterior = findViewById<AppCompatButton>(R.id.Anterior)
            val PaginaActual = findViewById<TextView>(R.id.PaginaActual)
            BotonSiguiente.isVisible = false
            BotonAnterior.isVisible = false
            PaginaActual.isVisible = false
            (RecyclerView_Selector_Caps.layoutParams as? ConstraintLayout.LayoutParams)?.let { params ->
                params.matchConstraintPercentHeight = 1f
                RecyclerView_Selector_Caps.layoutParams = params
            }

            Boton_Selector_Caps.setOnClickListener {
                Layout_Selector_Caps.isVisible = false
                Selector_caps.isVisible = true
                if (mPlayer != null){
                    mPlayer?.pause()
                }
                val maximo = CapsMax.toIntOrNull() ?: ListaCaps.size
                val adaptador = RecyclerView_Capitulos_Anime(this, ListaCaps, maximo)
                RecyclerView_Selector_Caps.layoutManager = LinearLayoutManager(this)
                RecyclerView_Selector_Caps.adapter = adaptador
                val actual = adaptador.posicionDe(link)
                if (actual >= 0) (RecyclerView_Selector_Caps.layoutManager as LinearLayoutManager).scrollToPositionWithOffset(actual, 0)
            }
            val Cerrar_Selector = findViewById<AppCompatButton>(R.id.Cerrar_Selector)
            Cerrar_Selector.setOnClickListener {
                Selector_caps.isVisible = false
                Layout_Selector_Caps.isVisible = true
                if (mPlayer != null){
                    mPlayer?.play()
                }
            }
        }

        //Creacion de capitulos//



        //val Titulo = findViewById<TextView>(R.id.TituloAnime)
        //val Episodio = findViewById<TextView>(R.id.EpisodioAnime)
        //val infoepisodio = findViewById<LinearLayout>(R.id.InfoEpisodio)
        //Titulo.text = NombreAnime
        //Episodio.text = EpisodioAnime
        var SiguienteCapLink =""
        var CapituloActual =""
        val ButtonNext = findViewById<ImageButton>(R.id.next_button)

        //Salas//
        val CrearSala = findViewById<Button>(R.id.CrearSala)
        val SalaActual = findViewById<TextView>(R.id.SalaActual)
        val UnirseSala = findViewById<Button>(R.id.UnirseSala)

        val preferences = getSharedPreferences("Configuracion General",Context.MODE_PRIVATE)
        // Salas nuevas (compartidas con NyAnime para PC): un solo botón arriba; el cartel avisa si la sala ve otra cosa
        SalaAndroid.iniciar(this)
        SalaAndroid.registrarReproductor(this, link)
        CrearSala.isVisible = true
        UnirseSala.isVisible = false
        botonSala = CrearSala
        textoSala = SalaActual
        CrearSala.setOnClickListener { abrirSala() }
        SalaActual.setOnClickListener { SalaAndroid.irAlMedio(this) }
        SalaAndroid.escuchar(escuchaSala)
        conectarSala()
        actualizarBotonSala()
        relojSala.post(tickSala)
        ButtonNext.isVisible = preferences.getBoolean("SiguienteCap",true)

        // Saltar opening/ending con los tiempos exactos del episodio + siguiente episodio automático
        val numeroEpisodio = Regex("\\d+").find(EpisodioAnime)?.value?.toIntOrNull()
            ?: Regex("(\\d+)\\D*$").find(link)?.groupValues?.get(1)?.toIntOrNull()
        AsistenteReproductor(this, { mPlayer }, NombreAnime, link, numeroEpisodio, { playerView.isControllerFullyVisible }) {
            if (ButtonNext.isVisible && ButtonNext.hasOnClickListeners()) { ButtonNext.performClick(); true } else false
        }.iniciar()
        //Salas//


        val CargamdoVideo = findViewById<TextView>(R.id.CargandoVideo)
        val ProgressBarVideo = findViewById<ProgressBar>(R.id.progressBarVideo)
        CargamdoVideo.isVisible = false
        ProgressBarVideo.isVisible = false


        // Antes esto corría en un Thread aparte y cambiaba la vista (ButtonNext) desde ahí, lo que puede
        // cerrar la app; además, si el hilo tardaba, el reproductor no arrancaba. Es un cálculo corto:
        // se hace acá mismo, en el hilo principal.
        run {

            val siguienteConocido = EpisodiosActuales.siguiente(link)
            if (EpisodiosActuales.contiene(link)) {
                // Lista real de la extensión: el siguiente es el que sigue en la lista
                if (siguienteConocido == null) {
                    ButtonNext.isVisible = false
                } else {
                    ButtonNext.isVisible = true
                    SiguienteCapLink = siguienteConocido.Link
                    CapituloActual = Regex("\\d+").findAll(siguienteConocido.Cap).lastOrNull()?.value.orEmpty()
                }
            } else if (EpisodioAnime.isNotEmpty() && EpisodioAnime.length > 9 && CapsMax.toIntOrNull() != null){
                if (EpisodioAnime.subSequence(9, EpisodioAnime.length).toString().toInt() == CapsMax.toInt()){
                    ButtonNext.isVisible = false

                }else{
                    // Log.i("CAPS MAX","CAPSMAX:${CapsMax}")
                    val CapActual = link.subSequence(link.length-4, link.length).toString().substringAfter("/").replace("/","")
                    val CapSiguiente = EpisodioAnime.subSequence(9, EpisodioAnime.length).toString().toInt() +1
                    val siguiente= link.replace("/$CapActual/","/$CapSiguiente/").replace("/$CapActual","/$CapSiguiente/")
                    // Log.i("CAPS Actual","CAPS Actual:${CapActual}")
                    // Log.i("CapSiguiente","CapSiguiente:${CapSiguiente}")
                    // Log.i("CapSiguiente","CapSiguiente:${siguiente}")
                    ButtonNext.isVisible = true
                    SiguienteCapLink = siguiente
                    CapituloActual = CapSiguiente.toString()
                }
            }else{
                ButtonNext.isVisible = false
            }


            checkThread = true
        }
        val mainHandler = Handler(Looper.getMainLooper())
        mainHandler.post(object : Runnable{
            override fun run() {
                if (checkThread){
                    // Log.i("Video",url)

                    // content:// y file:// = episodio descargado (pestaña Descargas), se reproduce sin internet
                    if (url.startsWith("http") or esArchivoLocal()){
                        val preferences: SharedPreferences = getPreferences(Context.MODE_PRIVATE)
                        val recuperar =preferences.getLong(link,0)

                        fullScreen()
                        fun AvisoError(){
                            val Minutos = recuperar/1000/60
                            val Segundos = recuperar/1000%60
                            val builder = AlertDialog.Builder(this@ExoPlayerActivity)
                            builder.setTitle(tr("¿Quieres Seguir Viendo?"))
                            builder.setMessage(tr("Ultimo Minuto Visto ={0}:{1}", Minutos, Segundos))
                            builder.setCancelable(false)
                            builder.setPositiveButton("Si"){dialogInterface, which ->

                                initPlayer(url)
                                fun RecuperarMinuto(){
                                    mPlayer?.seekTo(recuperar)
                                    Toast.makeText(baseContext, tr("Episodio Cargado,Guardando Progreso Visto..."), Toast.LENGTH_SHORT).show()
                                }
                                RecuperarMinuto()
                            }
                            builder.setNegativeButton("No"){ _, _ ->
                                builder.setCancelable(true)
                                initPlayer(url)
                            }
                            val alertDialog: AlertDialog = builder.create()
                            alertDialog.show()
                        }
                        if (recuperar > 0 && SalaAndroid.medio?.urlEpisodio?.trimEnd('/') != link.trimEnd('/')){
                            AvisoError()
                        }
                        else{
                            initPlayer(url)
                        }





                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                            applicationContext.startForegroundService(intent)
                        }

                        if (ButtonNext.isVisible){
                            ButtonNext.setOnClickListener{
                                if (SalaAndroid.activa && SalaAndroid.sala != null) {
                                    // En una sala el siguiente lo elige la sala (y se abre para todos, este celular incluido)
                                    SalaAndroid.medioDe(SiguienteCapLink)?.let { SalaAndroid.ponerEpisodio(it) }
                                    return@setOnClickListener
                                }
                                // Queda en el historial para que "Continuar viendo" siga desde este episodio
                                val animeActual = NombreAnime
                                val capMaxActual = Companion.CapsMax
                                RoomInicio.appScope.launch {
                                    RoomInicio.database_historial.HistorialDao().addTask(HistorialEntity(
                                        name = "$animeActual Capitulo $CapituloActual", url = SiguienteCapLink,
                                        NombreAnime = animeActual, CapAnime = "Capitulo $CapituloActual", CapMax = capMaxActual))
                                }
                                VideoExtractor.Descargar = "No"
                                finishAndRemoveTask()
                                VideoExtractor.CapActual = "Capitulo $CapituloActual"
                                VideoExtractor.CapsMax = Companion.CapsMax
                                VideoExtractor.url = SiguienteCapLink
                                startActivity(Intent(this@ExoPlayerActivity, VideoExtractor::class.java))

                            }
                        }



                        val leftLayout = findViewById<LinearLayout>(R.id.leftLayout)
                        val rightLayout = findViewById<LinearLayout>(R.id.rightLayout)
                        var lastLeftTapTime: Long = 0
                        var lastRightTapTime: Long = 0

                        leftLayout.setOnTouchListener { _, event ->
                            if (event.action == MotionEvent.ACTION_DOWN) {
                                val currentTime = System.currentTimeMillis()
                                val tapTime = currentTime - lastLeftTapTime
                                if (tapTime < 300) {
                                    val newPosition = (mPlayer?.currentPosition ?: 0L) - 10000 // Retroceder 10 segundos (10000 milisegundos)
                                    irAUsuario(newPosition)
                                }else
                                {
                                    playerView.hideController()
                                }
                                lastLeftTapTime = currentTime
                            }
                            true
                        }

                        rightLayout.setOnTouchListener { _, event ->
                            if (event.action == MotionEvent.ACTION_DOWN) {

                            }
                            true
                        }

                        rightLayout.setOnTouchListener { _, event ->
                            when (event.action) {
                                MotionEvent.ACTION_DOWN -> {

                                    val currentTime = System.currentTimeMillis()
                                    val tapTime = currentTime - lastRightTapTime
                                    if (tapTime < 300) {
                                        val newPosition = (mPlayer?.currentPosition ?: 0L) + 10000 // Adelantar 10 segundos (10000 milisegundos)
                                        irAUsuario(newPosition)
                                    }else
                                    {
                                        if (!enSala) MantenerPantalla.postDelayed({
                                            isLongPress = true
                                            val playbackParameters = PlaybackParameters(2f) // Aumentar la velocidad de reproducción a x2
                                            mPlayer?.playbackParameters = playbackParameters
                                        }, LONG_PRESS_TIME_THRESHOLD)
                                    }
                                    lastRightTapTime = currentTime

                                }
                                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                                    MantenerPantalla.removeCallbacksAndMessages(null)
                                    if (isLongPress) aplicarVelocidad() // vuelve a la elegida
                                    if (!isLongPress) {
                                        playerView.hideController()
                                    }
                                    isLongPress = false
                                }
                            }
                            true
                        }
                        // if (NombreAnime.isEmpty()){
                        //    infoepisodio.isVisible =false
                        // }
                        // else{
                        //   infoepisodio.isVisible = playerView.isControllerFullyVisible
                        //   playerView.setOnClickListener{
                        //       if (infoepisodio.isVisible){
                        //           playerView.hideController()
                        //           infoepisodio.isVisible =false
                        //       }else{
                        //           playerView.showController()
                        //           infoepisodio.isVisible =true
                        //       }
                        //  }
                        // }

                        /*SalaActual.isVisible = false
                        timerSalas = Timer()
                        handler = Handler(Looper.getMainLooper())

                        CrearSala.setOnClickListener {
                            CrearSala.isVisible = false
                            UnirseSala.isVisible = false
                            GlobalScope.launch(Dispatchers.IO) {
                                val ObtenerSala = Jsoup.connect("https://amenable-heliotrope-soybean.glitch.me/")
                                    .timeout(0)
                                    .userAgent("Mozilla")
                                    .ignoreHttpErrors(true)
                                    .get()
                                val SalaCreada = ObtenerSala.text().replace("Se ha creado una sala de prueba: ","")
                                val EnviarLinkSala = Jsoup.connect("https://amenable-heliotrope-soybean.glitch.me/sala/$SalaCreada/link/$url")
                                    .timeout(0)
                                    .userAgent("Mozilla")
                                    .ignoreHttpErrors(true)
                                    .get()
                                withContext(Dispatchers.Main) {
                                    SalaActual.text = "Sala Actual: $SalaCreada"
                                    // Log.i("LinkSala",EnviarLinkSala.text())
                                    SalaActual.isVisible = true


                                    timerSalas.schedule(object : TimerTask() {
                                        override fun run() {

                                            try {
                                                val salaId = SalaCreada // Obtén el ID de la sala

                                                val document = Jsoup.connect("https://amenable-heliotrope-soybean.glitch.me/reproducido/sala/$salaId")
                                                    .timeout(0)
                                                    .userAgent("Mozilla")
                                                    .ignoreHttpErrors(true)
                                                    .get()

                                                // Obtener el tiempo de reproducción actual
                                                val reproduccionElement = document.text()
                                                val tiempoReproduccion = reproduccionElement.replace("Tiempo Reproducido: ", "").toLong()
                                                handler.post {
                                                    // Realizar las operaciones necesarias con el tiempo de reproducción actual
                                                    // Log.d("ServerConnection", "Tiempo de reproducción actual: $tiempoReproduccion")

                                                    val tiempoReproduccionApp = if (mPlayer !=null){
                                                        mPlayer!!.currentPosition
                                                    } else {
                                                        0
                                                    }
                                                    val estado_reproductor= if(mPlayer!!.isPlaying){
                                                        "Activo"
                                                    }else{
                                                        "Pausa"
                                                    }
                                                    // Log.i("Tiempo",tiempoReproduccionApp.toString())
                                                    GlobalScope.launch(Dispatchers.IO) {
                                                        val url = "https://amenable-heliotrope-soybean.glitch.me/sala/$salaId/reproduccion/$tiempoReproduccionApp"
                                                        val response = Jsoup.connect(url)
                                                            .timeout(0)
                                                            .userAgent("Mozilla")
                                                            .ignoreHttpErrors(true)
                                                            .get()
                                                        val urlestado ="https://amenable-heliotrope-soybean.glitch.me/sala/$salaId/estado/$estado_reproductor"
                                                        val nuevo_estado = Jsoup.connect(urlestado)
                                                            .timeout(0)
                                                            .userAgent("Mozilla")
                                                            .ignoreHttpErrors(true)
                                                            .get()
                                                        withContext(Dispatchers.Main) {
                                                            // Procesar el resultado de la operación de red en el hilo principal
                                                            // Log.i("Servidor", response.text())
                                                            // Log.i("Servidor_estado", nuevo_estado.text())

                                                        }
                                                        // El tiempo de reproducción del servidor tiene una diferencia mayor a 1 o 2 segundos con respecto al tiempo de reproducción de la app
                                                        // Realiza otras operaciones aquí, como pausar la reproducción o mostrar una advertencia al usuario
                                                    }


                                                }
                                            }catch (e: IOException) {
                                                e.printStackTrace()
                                            }
                                        }
                                    }, 0, 500)



                                }

                            }

                        }

                        UnirseSala.setOnClickListener {
                            CrearSala.isVisible = false
                            UnirseSala.isVisible = false
                            GlobalScope.launch(Dispatchers.IO) {
                                withContext(Dispatchers.Main) {

                                    userInput = EditText(this@ExoPlayerActivity)

                                    val dialogBackgroundColor = com.duwongsoftware.NyAnime.Utiles.Tema.superficie(this@ExoPlayerActivity)

                                    val alertDialogBuilder = AlertDialog.Builder(this@ExoPlayerActivity)
                                    alertDialogBuilder.setTitle("¿Te quieres unir a una sala?")
                                    alertDialogBuilder.setMessage("Ingresa el codigo de sala:")
                                    alertDialogBuilder.setView(userInput)

                                    alertDialogBuilder.setPositiveButton("Aceptar") { dialog, which ->
                                        if (userInput.text.toString().isBlank()){
                                            Toast.makeText(this@ExoPlayerActivity,"Introduce un codigo de sala valido",Toast.LENGTH_SHORT).show()
                                        }else{
                                            val name = userInput.text.toString()

                                            SalaActual.text = "Sala Actual: $name"
                                            SalaActual.isVisible = true


                                            timerSalas.schedule(object : TimerTask() {
                                                override fun run() {

                                                    try {
                                                        val salaId = name // Obtén el ID de la sala

                                                        val document = Jsoup.connect("https://amenable-heliotrope-soybean.glitch.me/reproducido/sala/$salaId")
                                                            .timeout(0)
                                                            .userAgent("Mozilla")
                                                            .ignoreHttpErrors(true)
                                                            .get()

                                                        val obtener_estado= Jsoup.connect("https://amenable-heliotrope-soybean.glitch.me/estado/sala/$salaId").timeout(0)
                                                            .userAgent("Mozilla")
                                                            .ignoreHttpErrors(true)
                                                            .get()

                                                        val Estado_actual = obtener_estado.text()
                                                        if (Estado_actual!="La sala no existe."){
                                                            Estado_actual.replace("Estado: ", "").toString()

                                                        }

                                                        // Obtener el tiempo de reproducción actual
                                                        val reproduccionElement = document.text()
                                                        val tiempoReproduccion = if (reproduccionElement !="La sala no existe." ){
                                                            reproduccionElement.replace("Tiempo Reproducido: ", "").toString()
                                                        }else{
                                                            "La Sala no existe"
                                                        }

                                                        handler.post {
                                                            if (tiempoReproduccion =="La Sala no existe"){
                                                                timerSalas.cancel()
                                                                dialog.cancel()
                                                                CrearSala.isVisible = true
                                                                UnirseSala.isVisible = true
                                                                Toast.makeText(this@ExoPlayerActivity,"La sala no existe",Toast.LENGTH_SHORT).show()
                                                            }else{
                                                                // Realizar las operaciones necesarias con el tiempo de reproducción actual
                                                                // Log.d("ServerConnection", "Tiempo de reproducción actual: $tiempoReproduccion")
                                                                if (mPlayer !=null){
                                                                    if (Estado_actual != "Activo"){
                                                                        mPlayer!!.pause()
                                                                    }else{
                                                                        mPlayer!!.play()
                                                                    }

                                                                    val tiempoReproduccionApp = if (mPlayer !=null){
                                                                        mPlayer!!.currentPosition
                                                                    } else {
                                                                        0
                                                                    }

                                                                    val diffInMillis = tiempoReproduccionApp - tiempoReproduccion.toLong()
                                                                    if (diffInMillis > 3000) {
                                                                        // Si el reproductor está adelantado más de 3 segundos, retroceder al tiempo del servidor + 1 segundo
                                                                        mPlayer!!.seekTo(tiempoReproduccion.toLong() + 1000)
                                                                        mPlayer!!.play()
                                                                    } else if (diffInMillis < -3000) {
                                                                        // Si el reproductor está atrasado más de 3 segundos, avanzar al tiempo del servidor + 1 segundo
                                                                        mPlayer!!.seekTo(tiempoReproduccion.toLong() + 1000)
                                                                        mPlayer!!.play()

                                                                    }
                                                                    // Log.i("Tiempo",tiempoReproduccionApp.toString())
                                                                }

                                                            }




                                                        }
                                                    }catch (e: IOException) {
                                                        e.printStackTrace()
                                                    }
                                                }
                                            }, 0, 500)
                                        }

                                    }

                                    alertDialogBuilder.setNegativeButton("Cancelar") { dialog, which ->
                                        dialog.cancel()
                                        CrearSala.isVisible = true
                                        UnirseSala.isVisible = true
                                    }

                                    val alertDialog = alertDialogBuilder.create()
                                    alertDialog.window?.setBackgroundDrawable(ColorDrawable(dialogBackgroundColor))

                                    alertDialog.show()


                                }

                            }
                        }*/






                    }
                    else{
                        Toast.makeText(this@ExoPlayerActivity,tr("Carga Fallida, Reintentando"), Toast.LENGTH_LONG).show()
                        finish()
                    }

                }
                else

                    mainHandler.postDelayed(this,1000)
            }




        })
    }


    private fun initPlayer(videoURL : String) {

        // Create a player instance.
        // decoderFallback: si el decodificador por hardware no puede con el video (ej. AV1 de 10 bits,
        // el formato de AnimeAV1), prueba con el siguiente, incluido el de software de Android (10+).
        val renderers = DefaultRenderersFactory(this).setEnableDecoderFallback(true)
        mPlayer = ExoPlayer.Builder(this, renderers)
            // Se pausa con una llamada o si otra app pone sonido, y al desenchufar los auriculares
            .setAudioAttributes(androidx.media3.common.AudioAttributes.Builder()
                .setUsage(androidx.media3.common.C.USAGE_MEDIA)
                .setContentType(androidx.media3.common.C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
            .setHandleAudioBecomingNoisy(true)
            .build()
        registrarDecodificadoresAv1()

        mPlayer!!.addListener(object : EventListener, Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                when(playbackState){
                    STATE_READY -> {
                        // Se guarda la duración para que "Continuar viendo" muestre cuánto falta
                        val duracion = mPlayer?.duration ?: 0L
                        if (duracion > 0) getPreferences(Context.MODE_PRIVATE).edit().putLong(link + "_dur", duracion).apply()
                    }
                    STATE_IDLE ->{
                        val error = mPlayer?.playerError
                        if (error != null) Log.e("ExoPlayer", "Error ${error.errorCodeName} reproduciendo $url", error)
                        if (error != null && esErrorDeDecodificador(error)) {
                            // Reintentar no sirve: el link anda, es el celular el que no puede con el formato
                            playerView.isVisible = false
                            findViewById<ProgressBar>(R.id.progressBarVideo).isVisible = false
                            findViewById<TextView>(R.id.CargandoVideo).apply {
                                isVisible = true
                                text = tr("Tu celular no puede reproducir el formato de este video ") +
                                        tr("({0}). Probá con otro servidor.", error.errorCodeName)
                            }
                            return
                        }
                        if (esArchivoLocal()) {
                            // Un archivo descargado no se puede "volver a buscar" en jkanime
                            Toast.makeText(this@ExoPlayerActivity, tr("No se pudo reproducir el archivo descargado"), Toast.LENGTH_LONG).show()
                            return
                        }
                        Log.i("ERROR PLAYER","ERROR")
                        Log.i("Nuevo Link Player",NuevoLink)
                        Toast.makeText(this@ExoPlayerActivity,tr("Error en la reproducción, reintentando..."),Toast.LENGTH_SHORT).show()
                        fun guardarminuto() {
                            val preferences = getPreferences(Context.MODE_PRIVATE)
                            val editor: SharedPreferences.Editor = preferences.edit()
                            // Log.i("MINUTOGUARDADO", mPlayer!!.currentPosition.toString())
                            editor.putLong(link, mPlayer!!.currentPosition) // value to store
                            editor.apply()
                        }
                        guardarminuto()
                        playerView.isVisible = false

                        val CargamdoVideo = findViewById<TextView>(R.id.CargandoVideo)
                        val ProgressBarVideo = findViewById<ProgressBar>(R.id.progressBarVideo)
                        CargamdoVideo.isVisible = true
                        ProgressBarVideo.isVisible = true

                        lifecycleScope.launch(Dispatchers.IO) {
                            val nuevaUrlDinamica =cargarPaginaWebConJavaScript(link)
                            launch(Dispatchers.Main) {
                                if (nuevaUrlDinamica != null) {
                                    mPlayer?.setMediaSource(buildMediaSource(nuevaUrlDinamica))

                                    mPlayer?.prepare()
                                    CargamdoVideo.isVisible = false
                                    ProgressBarVideo.isVisible = false
                                    playerView.isVisible = true
                                    url = nuevaUrlDinamica

                                    val preferences: SharedPreferences = getPreferences(Context.MODE_PRIVATE)
                                    val recuperar =preferences.getLong(link,0)
                                    fun RecuperarMinuto(){
                                        mPlayer?.seekTo(recuperar)
                                        Toast.makeText(baseContext, tr("Episodio Cargado,Guardando Progreso Visto..."), Toast.LENGTH_SHORT).show()
                                    }
                                    RecuperarMinuto()
                                } else {
                                    CargamdoVideo.text = tr("No se pudo cargar el episodio. Probá con otro servidor.")
                                    ProgressBarVideo.isVisible = false
                                    Toast.makeText(this@ExoPlayerActivity, tr("No se pudo cargar el episodio"), Toast.LENGTH_LONG).show()
                                }}}


                    }

                }
            }

        })
        // Bind the player to the view (los controles pasan por la sala si hay una)
        playerView.player = jugadorParaVista(mPlayer!!)
        sincro?.episodioCargado = link

        //setting exoplayer when it is ready.
        mPlayer?.playWhenReady = true
        aplicarVelocidad()

        // Set the media source to be played.
        mPlayer?.setMediaSource(buildMediaSource(videoURL))

        // Prepare the player.
        mPlayer?.prepare()

    }



    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus){

        }else{
            if (mPlayer == null){

            }
            else{
                if (!SalaAndroid.activa) mPlayer?.pause()
                if (mPlayer!!.currentPosition ==mPlayer!!.contentDuration-2000) {
                    fun guardarminuto() {
                        val preferences = getPreferences(Context.MODE_PRIVATE)
                        val editor: SharedPreferences.Editor = preferences.edit()
                        // Log.i("MINUTOGUARDADO", mPlayer!!.currentPosition.toString())
                        editor.putLong(link, 0) // value to store
                        editor.apply()
                    }
                    guardarminuto()
                }else {
                    fun guardarminuto() {
                        val preferences = getPreferences(Context.MODE_PRIVATE)
                        val editor: SharedPreferences.Editor = preferences.edit()
                        // Log.i("MINUTOGUARDADO", mPlayer!!.currentPosition.toString())
                        editor.putLong(link, mPlayer!!.currentPosition) // value to store
                        editor.apply()
                    }
                    guardarminuto()
                }
            }
        }
    }

    private fun esArchivoLocal() = url.startsWith("content://") || url.startsWith("file://")

    private fun releasePlayer() {
        if (mPlayer == null) {
            return
        }
        //release player when done
        mPlayer?.release()
        mPlayer = null
    }
    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean,newconfig:Configuration) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            super.onPictureInPictureModeChanged(isInPictureInPictureMode,newconfig)
        }
        playerView.useController = !isInPictureInPictureMode
        if (!isInPictureInPictureMode && controles?.bloqueado == true) playerView.useController = false
        if (isInPictureInPictureMode) playerView.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT else aplicarAjuste()
    }

    // ------------------------------------------------------------ gestos, bloqueo y velocidad

    private var controles: com.duwongsoftware.NyAnime.Utiles.ControlesReproductor? = null

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean = controles?.toque(ev) == true || super.dispatchTouchEvent(ev)

    private fun aplicarVelocidad() { mPlayer?.setPlaybackSpeed(if (enSala) 1f else velocidadElegida) }

    private fun textoVelocidad(v: Float) = (if (v % 1f == 0f) v.toInt().toString() else v.toString()) + "x"
    private fun mostrarVelocidad() { findViewById<AppCompatButton>(R.id.Boton_Velocidad)?.text = textoVelocidad(velocidadElegida) }

    private fun elegirVelocidad() {
        if (enSala) { Toast.makeText(this, tr("En una sala todos miran a la misma velocidad"), Toast.LENGTH_SHORT).show(); return }
        val opciones = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f)
        androidx.appcompat.app.AlertDialog.Builder(this, R.style.CustomAlertDialogStyle)
            .setTitle(tr("Velocidad"))
            .setSingleChoiceItems(opciones.map { if (it == 1f) tr("Normal") else textoVelocidad(it) }.toTypedArray(), opciones.indexOf(velocidadElegida)) { d, i ->
                velocidadElegida = opciones[i]
                aplicarVelocidad()
                mostrarVelocidad()
                d.dismiss()
            }
            .show()
    }

    // ------------------------------------------------------------ cómo ocupa la pantalla el video

    private enum class AjustePantalla(val nombre: String, val modo: Int) {
        AJUSTAR(tr("Ajustar: el video entero, sin deformar"), AspectRatioFrameLayout.RESIZE_MODE_FIT),
        LLENAR(tr("Llenar: sin bordes, recorta un poco"), AspectRatioFrameLayout.RESIZE_MODE_ZOOM),
        ESTIRAR(tr("Estirar: sin bordes, deforma la imagen"), AspectRatioFrameLayout.RESIZE_MODE_FILL)
    }

    private var avisoAjuste: Toast? = null

    /** El que eligió el usuario; queda guardado para los próximos episodios. */
    private val ajustePantalla: AjustePantalla
        get() = getSharedPreferences("Configuracion General", Context.MODE_PRIVATE).getString("AjustePantalla", null)
            .let { guardado -> AjustePantalla.entries.firstOrNull { it.name == guardado } } ?: AjustePantalla.AJUSTAR

    private fun aplicarAjuste() { playerView.resizeMode = ajustePantalla.modo }

    /** Errores donde el link anda pero el celular no puede decodificar el video. */
    private fun esErrorDeDecodificador(e: PlaybackException): Boolean = e.errorCode in setOf(
        PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
        PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED
    )

    /** Deja en el Logcat qué decodificadores AV1 tiene el celular (para saber si puede con AnimeAV1). */
    private fun registrarDecodificadoresAv1() {
        try {
            val av1 = android.media.MediaCodecList(android.media.MediaCodecList.ALL_CODECS).codecInfos
                .filter { !it.isEncoder && it.supportedTypes.any { t -> t.equals("video/av01", true) } }
                .map { it.name }
            Log.i("ExoPlayer", "Decodificadores AV1 del celular: ${if (av1.isEmpty()) "ninguno" else av1.joinToString()}")
        } catch (e: Throwable) {
            Log.w("ExoPlayer", "No se pudieron listar los decodificadores", e)
        }
    }

    //creating mediaSource
    private fun buildMediaSource(videoURL :String): MediaSource {
        // Log.i("VIDEOURL",videoURL)
        // Create a data source factory.
        // HLS: ".m3u8" o reproductores que lo ponen en la ruta sin extensión
        // (ej. AnimeFLV/zilla-networks: https://player.zilla-networks.com/m3u8/<id>)
        if (videoURL.contains("m3u8", ignoreCase = true) || hlsForzado){
            val dataSourceFactory: DataSource.Factory = DefaultHttpDataSource.Factory().setUserAgent("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/105.0.0.0 Safari/537.36")

            // Create a progressive media source pointing to a stream uri.
            val mediaSource: MediaSource = HlsMediaSource.Factory(buildHttpDataSourceFactory())

                .createMediaSource(MediaItem.fromUri(videoURL))

            return mediaSource
        }else{
            // DefaultDataSource lee http(s) igual que antes y además content:// y file:// (descargas).
            // Para http usa los encabezados del servidor (MP4Upload, Mixdrop... piden su Referer)
            val dataSourceFactory: DataSource.Factory = DefaultDataSource.Factory(this, buildHttpDataSourceFactory())

            // Create a progressive media source pointing to a stream uri.
            val mediaSource: MediaSource = ProgressiveMediaSource.Factory(dataSourceFactory)
                .createMediaSource(MediaItem.fromUri(videoURL))

            return mediaSource
        }
    }

    private fun buildHttpDataSourceFactory(): HttpDataSource.Factory {
        // El servidor de video (playmudos) rechaza con 403 los pedidos que no parecen
        // venir del mismo navegador que pidió el link. Por eso ExoPlayer se presenta
        // EXACTAMENTE igual que el WebView de VideoExtractor (antes Util.getUserAgent le
        // agregaba "ExoPlayerLib/2.18.1" y el servidor lo trataba como otro cliente).
        // Los encabezados los da la extensión de la web del episodio (Referer, Origin, User-Agent...)
        val settings = HashMap<String, String>()
        val deLaFuente = encabezadosVideo ?: run {
            val fuente = Fuentes.paraUrl(link)
            try { fuente?.encabezadosVideo(link).orEmpty() } catch (e: Throwable) { emptyMap() }
        }
        var agente = USER_AGENT_REPRODUCTOR
        for ((clave, valor) in deLaFuente) {
            if (clave.equals("User-Agent", true)) agente = valor else settings[clave] = valor
        }

        return DefaultHttpDataSource.Factory()
            .setUserAgent(agente)
            .setDefaultRequestProperties(settings)
            .setAllowCrossProtocolRedirects(true)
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


    fun checkPIPPermission(){
        isInPictureInPictureMode
        if(!isInPictureInPictureMode){
            onBackPressed()
        }
    }
    @Suppress("DEPRECATION")
    fun enterPIPMode(){

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val params = PictureInPictureParams.Builder()
            this.enterPictureInPictureMode(params.build())
        } else {
            this.enterPictureInPictureMode()
        }
        Handler().postDelayed({checkPIPPermission()}, 30)
    }
    //Called when the user touches the Home or Recents button to leave the app.
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (mPlayer != null) {
            enterPIPMode()
            mPlayer?.pause()
            if (mPlayer!!.currentPosition >=mPlayer!!.contentDuration-120000) {
                fun guardarminuto() {
                    val preferences = getPreferences(Context.MODE_PRIVATE)
                    val editor: SharedPreferences.Editor = preferences.edit()
                    // Log.i("MINUTOGUARDADO", mPlayer!!.currentPosition.toString())
                    editor.putLong(link, 0) // value to store
                    editor.apply()
                }
                guardarminuto()
            }else{
                fun guardarminuto(){
                    val preferences = getPreferences(Context.MODE_PRIVATE)
                    val editor: SharedPreferences.Editor = preferences.edit()
                    // Log.i("MINUTOGUARDADO",mPlayer!!.currentPosition.toString())
                    editor.putLong(link, mPlayer!!.currentPosition) // value to store
                    editor.apply()
                }
                guardarminuto()
            }
        }



    }

    override fun setTurnScreenOn(turnScreenOn: Boolean) {
        super.setTurnScreenOn(turnScreenOn)
        if (turnScreenOn){

        }else{
            mPlayer?.pause()
        }
    }


    override fun onDestroy() {
        super.onDestroy()
        relojSala.removeCallbacksAndMessages(null)
        controles?.terminar()
        SalaAndroid.dejarDeEscuchar(escuchaSala)
        SalaAndroid.quitarReproductor(this)
        sincro = null
        oyenteTele?.let { com.duwongsoftware.NyAnime.Utiles.Transmision.SesionTransmision.dejarDeEscuchar(it) }
        oyenteTele = null
        if (mPlayer == null){
            NombreAnime =""
            EpisodioAnime =""
            //timerSalas.cancel()

        }else{
            //timerSalas.cancel()

            if (mPlayer!!.currentPosition >=mPlayer!!.contentDuration-120000) {
                fun guardarminuto() {
                    val preferences = getPreferences(Context.MODE_PRIVATE)
                    val editor: SharedPreferences.Editor = preferences.edit()
                    // Log.i("MINUTOGUARDADO", mPlayer!!.currentPosition.toString())
                    editor.putLong(link, 0) // value to store
                    editor.apply()
                }
                NombreAnime =""
                EpisodioAnime =""
                guardarminuto()
            }
            // Antes el reproductor no se liberaba si la pantalla se cerraba de otra forma (PiP, sistema)
            releasePlayer()
        }
        com.duwongsoftware.NyAnime.Widget.WidgetContinuar.actualizar(this)
    }

    private val onBackPressedCallback: OnBackPressedCallback = object : OnBackPressedCallback(true) {
        override fun handleOnBackPressed() {
        if (controles?.bloqueado == true) { controles?.mostrarCandado(); return }
        if (pressedTime + 2000 > System.currentTimeMillis()) {
            if (mPlayer == null){
                finish()
                finishAndRemoveTask()
            }else{
                if (mPlayer!!.currentPosition >=mPlayer!!.contentDuration-120000){
                    fun guardarminuto(){
                        val preferences = getPreferences(Context.MODE_PRIVATE)
                        val editor: SharedPreferences.Editor = preferences.edit()
                        // Log.i("MINUTOGUARDADO",mPlayer!!.currentPosition.toString())
                        editor.putLong(link, 0) // value to store
                        editor.apply()
                    }
                    NombreAnime =""
                    EpisodioAnime =""
                    guardarminuto()
                    releasePlayer()
                    finish()
                    finishAndRemoveTask()
                    //timerSalas.cancel()

                }else{
                    fun guardarminuto(){
                        val preferences = getPreferences(Context.MODE_PRIVATE)
                        val editor: SharedPreferences.Editor = preferences.edit()
                        // Log.i("MINUTOGUARDADO",mPlayer!!.currentPosition.toString())
                        editor.putLong(link, mPlayer!!.currentPosition) // value to store
                        editor.apply()
                    }
                    NombreAnime =""
                    EpisodioAnime =""
                    guardarminuto()
                    releasePlayer()
                    finish()
                    finishAndRemoveTask()
                    //timerSalas.cancel()

                }
            }
        }
        else {
            Toast.makeText(baseContext, tr("Presione otra vez para salir"), Toast.LENGTH_SHORT).show()
        }
        pressedTime = System.currentTimeMillis()
    }
}
    fun dividirEnSublistas(listaCompleta: List<Anime_Episodes>, tamanoSublista: Int): List<List<Anime_Episodes>> {
        val sublistas = mutableListOf<List<Anime_Episodes>>()
        var inicio = 0
        var fin = tamanoSublista

        while (inicio < listaCompleta.size) {
            if (fin > listaCompleta.size) {
                fin = listaCompleta.size
            }
            val sublista = listaCompleta.subList(inicio, fin)
            sublistas.add(sublista)
            inicio += tamanoSublista
            fin += tamanoSublista
        }

        return sublistas
    }
    // Cuántas veces se usó el plan B en este episodio (evita reintentar para siempre)
    private var intentosRespaldo = 0

    /**
     * Plan B cuando ExoPlayer no puede reproducir el link principal:
     * se le vuelve a pedir el video a la extensión de la web (fuente.video).
     * Devuelve el link nuevo o null si no lo encuentra.
     */
    fun cargarPaginaWebConJavaScript(url: String?): String? {
        val CargamdoVideo = findViewById<TextView>(R.id.CargandoVideo)
        val ProgressBarVideo = findViewById<ProgressBar>(R.id.progressBarVideo)
        fun estado(progreso: Int, texto: String) = runOnUiThread {
            CargamdoVideo.isVisible = true
            ProgressBarVideo.isVisible = true
            ProgressBarVideo.progress = progreso
            CargamdoVideo.text = texto
        }

        if (url.isNullOrBlank()) return null
        if (intentosRespaldo >= 4) {
            Log.e("URLVIDEO NUEVO METODO", "Ya se reintentó $intentosRespaldo veces, no se vuelve a intentar")
            return null
        }
        intentosRespaldo++

        // El link nuevo lo pide la extensión de la web del episodio
        try {
            estado(30, "Reintentando...")
            val fuente = Fuentes.paraFicha(url)   // solo la extensión de la web del episodio
            if (fuente == null) {
                Log.e("URLVIDEO NUEVO METODO", "Ninguna extensión reconoce $url")
                return null
            }
            // El servidor que estaba fallando no se vuelve a probar: se pasa al siguiente
            if (claveActual.isNotBlank()) servidoresFallidos += claveActual
            // Ese servidor ya no es el preferido: el próximo episodio prueba en el orden normal
            com.duwongsoftware.NyAnime.Utiles.Extractores.ServidorPreferido.olvidar(fuente.id)
            estado(60, tr("Buscando otro servidor..."))
            val video = ResolverEpisodio.resolver(fuente, url, servidoresFallidos) { nombre ->
                estado(60, tr("Probando {0}...", nombre))
            } ?: if (!SeguirEnOtraWeb.activo(this)) null else {
                // Ninguno de esta web anda: el mismo episodio en otra, en el mismo minuto
                estado(75, tr("{0} no anda. Buscando en otras webs...", fuente.nombre))
                SeguirEnOtraWeb.buscar(url, NombreAnime, EpisodioAnime, CapsMax.toIntOrNull() ?: 0, servidoresFallidos, { !isFinishing }) { nombre ->
                    estado(75, tr("Probando en {0}...", nombre))
                }?.also { otra ->
                    runOnUiThread { Toast.makeText(this, tr("{0} no anda: sigue en {1}", fuente.nombre, otra.fuente.nombre), Toast.LENGTH_LONG).show() }
                }?.video
            }
            if (video == null) {
                Log.e("URLVIDEO NUEVO METODO", "Ningún servidor de ${fuente.nombre} dio el video de $url")
                return null
            }
            encabezadosVideo = video.encabezados
            hlsForzado = video.esHls
            claveActual = video.clave
            Log.i("URLVIDEO NUEVO METODO", "${video.servidor}: ${video.url}")
            estado(95, tr("Abriendo {0}...", video.servidor))
            return video.url
        } catch (e: Throwable) {
            Log.e("URLVIDEO NUEVO METODO", "Error obteniendo el link del video", e)
        }
        return null
    }

    // ------------------------------------------------------------------ volver de la tele

    private var oyenteTele: (() -> Unit)? = null
    private var estabaEnLaTele = false

    /** Escucha la transmisión: cuando termina (o la tele se desconecta) el video sigue donde quedó la tele. */
    private fun vigilarTele() {
        if (oyenteTele != null) return
        val oyente: () -> Unit = {
            runOnUiThread {
                val sesion = com.duwongsoftware.NyAnime.Utiles.Transmision.SesionTransmision
                val enLaTele = sesion.activa && sesion.video?.linkEpisodio == link
                if (estabaEnLaTele && !enLaTele) volverDeLaTele(sesion.activa)
                estabaEnLaTele = enLaTele
            }
        }
        oyenteTele = oyente
        com.duwongsoftware.NyAnime.Utiles.Transmision.SesionTransmision.escuchar(oyente)
    }

    private fun volverDeLaTele(laTeleSigueConOtro: Boolean) {
        if (isFinishing || isDestroyed) return
        val sesion = com.duwongsoftware.NyAnime.Utiles.Transmision.SesionTransmision
        if (laTeleSigueConOtro) {
            Toast.makeText(this, tr("La tele siguió con {0}", sesion.video?.capitulo ?: tr("el episodio siguiente")), Toast.LENGTH_LONG).show()
            return
        }
        val pos = getPreferences(Context.MODE_PRIVATE).getLong(link, -1L)
        if (pos >= 0) {
            mPlayer?.seekTo(pos)
            mPlayer?.pause()
            val texto = if (pos == 0L) tr("El episodio terminó en la tele")
                else tr("Seguís donde quedó la tele (%d:%02d)").format(pos / 60000, pos / 1000 % 60)
            Toast.makeText(this, sesion.ultimoError ?: texto, Toast.LENGTH_LONG).show()
        }
    }

    /** Manda el episodio a una tele por DLNA o LG webOS (sin apps de terceros). */
    private fun transmitirATV(titulo: String) {
        vigilarTele()
        if (url.isBlank()) {
            Toast.makeText(this, tr("Esperá a que cargue el video"), Toast.LENGTH_SHORT).show()
            return
        }
        val posicion = mPlayer?.currentPosition ?: 0L
        mPlayer?.pause()
        val encabezados = LinkedHashMap<String, String>()
        if (!esArchivoLocal()) {
            val deLaFuente = encabezadosVideo ?: try { Fuentes.paraUrl(url)?.encabezadosVideo(url).orEmpty() } catch (e: Throwable) { emptyMap() }
            encabezados.putAll(deLaFuente)
            if (encabezados.keys.none { it.equals("User-Agent", true) }) encabezados["User-Agent"] = USER_AGENT_REPRODUCTOR
        }
        val video = VideoParaTV(
            url = url,
            encabezados = encabezados,
            esHls = hlsForzado || url.contains("m3u8", ignoreCase = true),
            titulo = titulo.trim(),
            imagen = null,
            posicionMs = posicion,
            linkEpisodio = link.takeIf { it.isNotBlank() },
            nombreAnime = NombreAnime,
            capitulo = EpisodioAnime
        )
        DialogoTransmitir(this, video).mostrar()
    }
}
