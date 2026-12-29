package com.duwongsoftware.NyAnime.Utiles.Transmision

import com.duwongsoftware.nyanime.idioma.tr
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import com.duwongsoftware.NyAnime.Actividades.ExoPlayerActivity
import android.util.Log
import androidx.core.content.ContextCompat
import com.duwongsoftware.NyAnime.Clases.Persistencia.Historial.HistorialEntity
import com.duwongsoftware.NyAnime.Utiles.EpisodiosVistos
import com.duwongsoftware.NyAnime.Utiles.Extractores.ResolverEpisodio
import com.duwongsoftware.NyAnime.Utiles.Fuentes.EpisodiosActuales
import com.duwongsoftware.NyAnime.Utiles.Fuentes.Fuentes
import com.duwongsoftware.NyAnime.inicio.RoomInicio
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Lo que hace falta para mandar un video a la tele. */
data class VideoParaTV(
    val url: String,
    val encabezados: Map<String, String>,
    val esHls: Boolean,
    val titulo: String,
    val imagen: String? = null,
    /** Desde dónde seguir (lo que ya se vio en el celular). */
    val posicionMs: Long = 0,
    /** Link del episodio en la web (para saber cuál sigue). */
    val linkEpisodio: String? = null,
    val nombreAnime: String = "",
    /** "Capitulo 5" */
    val capitulo: String = "",
)

/**
 * La transmisión en curso (una sola a la vez): a qué tele, qué video y los controles.
 * Además vigila la tele: cuando el episodio termina, manda solo el siguiente
 * (si está activado "Siguiente episodio automático" en Ajustes).
 */
object SesionTransmision {
    private const val TAG = "SesionTransmision"

    var tv: Televisor? = null
        private set
    var video: VideoParaTV? = null
        private set
    var enPausa = false
        private set
    /** Texto corto de lo que está pasando ("Buscando Capitulo 6…"), para la notificación y el panel. */
    var aviso: String? = null
        private set

    private var dlna: ClienteDLNA? = null
    private var webos: ClienteWebOS? = null
    private var cast: ClienteChromecast? = null
    private var enlace: ServidorTransmision.Enlace? = null
    /** En un HLS convertido, la tele cuenta desde 0 cada vez que se pide desde otro minuto. */
    private var desplazamientoMs = 0L
    private var appContext: Context? = null

    private val alcance = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Por qué se cortó la última transmisión (la tele se desconectó...), para avisarlo. */
    @Volatile var ultimoError: String? = null
        private set

    /**
     * Último minuto conocido del episodio en la tele (y su duración). Se guarda cada pocos segundos
     * en el mismo lugar donde el reproductor guarda el minuto de cada episodio: así el celular sigue
     * exactamente donde quedó la tele. En los LG webOS la tele no informa el minuto: se calcula con el reloj.
     */
    @Volatile var posicionTele = 0L
        private set
    @Volatile var duracionTele = 0L
        private set
    @Volatile private var relojDesde = 0L
    @Volatile private var vistoMarcado: String? = null
    private var vigilante: Job? = null
    @Volatile private var pasandoAlSiguiente = false

    /** Avisos de cambios (los escucha la notificación). Se llaman desde cualquier hilo. */
    private val oyentes = mutableSetOf<() -> Unit>()
    fun escuchar(oyente: () -> Unit) = synchronized(oyentes) { oyentes.add(oyente) }
    fun dejarDeEscuchar(oyente: () -> Unit) = synchronized(oyentes) { oyentes.remove(oyente) }
    private fun avisarCambio() = synchronized(oyentes) { oyentes.toList() }.forEach { runCatching { it() } }
    private fun ponerAviso(texto: String?) { aviso = texto; avisarCambio() }

    val activa get() = tv != null
    /** DLNA y Chromecast informan la posición y permiten adelantar a un minuto exacto (webOS no). */
    val permiteBuscar get() = dlna != null || cast != null
    /** El episodio que sigue al que se está viendo, si se conoce. */
    val siguienteEpisodio get() = video?.linkEpisodio?.let { EpisodiosActuales.siguiente(it) }

    /**
     * Manda [videoTV] a [televisor]. [alPedirPermiso] avisa que en el LG apareció el cartel para aceptar.
     * Tira una excepción con un mensaje entendible si algo falla.
     */
    suspend fun empezar(context: Context, televisor: Televisor, videoTV: VideoParaTV, alPedirPermiso: () -> Unit) {
        detener(context, cerrarServicio = false)
        val app = context.applicationContext
        appContext = app
        // El servicio mantiene vivo el servidor aunque se bloquee el celular
        ContextCompat.startForegroundService(app, Intent(app, TransmisionServicio::class.java).putExtra(TransmisionServicio.EXTRA_TV, televisor.nombre))

        withContext(Dispatchers.IO) {
            val e = if (televisor.tipo == TipoTV.CHROMECAST) ServidorTransmision.prepararCast(app, videoTV.url, videoTV.encabezados, videoTV.esHls)
                else ServidorTransmision.preparar(app, videoTV.url, videoTV.encabezados, videoTV.esHls)
            // Un HLS convertido puede arrancar directo en el minuto donde iba el celular
            val inicio = if (e.continuo && videoTV.posicionMs > 5000) e.indiceInicio(videoTV.posicionMs) else 0L
            val url = e.desde(inicio)
            Log.i(TAG, "Mandando a ${televisor.nombre} (${televisor.tipo}): $url [${e.mime}]")
            when (televisor.tipo) {
                TipoTV.DLNA -> {
                    val cliente = ClienteDLNA(televisor)
                    cliente.reproducir(url, videoTV.titulo, e.mime, videoTV.imagen)
                    dlna = cliente
                    if (!e.continuo && videoTV.posicionMs > 5000) seguirDesde(cliente, videoTV.posicionMs)
                }
                TipoTV.CHROMECAST -> {
                    val cliente = ClienteChromecast(televisor.ip, televisor.puerto.takeIf { it > 0 } ?: 8009)
                    try {
                        cliente.conectar()
                        // El Chromecast arranca solo en el minuto donde iba el celular
                        val desde = videoTV.posicionMs.takeIf { it > 5000 } ?: 0L
                        cliente.reproducir(url, e.mime, videoTV.titulo, videoTV.imagen, desde, e.duracionMs, e.hlsFmp4)
                    } catch (ex: Exception) {
                        cliente.cerrar()
                        throw IllegalStateException(ex.message ?: tr("No se pudo conectar con el Chromecast"))
                    }
                    cast = cliente
                }
                TipoTV.WEBOS -> {
                    val cliente = ClienteWebOS(app, televisor.ip)
                    if (!cliente.conectar(alPedirPermiso)) {
                        throw IllegalStateException(tr("No se pudo conectar con la tele. ¿Está prendida y aceptaste el aviso?"))
                    }
                    cliente.reproducir(url, videoTV.titulo, e.mime, videoTV.imagen)
                    webos = cliente
                }
            }
            enlace = e
            desplazamientoMs = inicio
            tv = televisor
            video = videoTV
            enPausa = false
            aviso = null
            ultimoError = null
            posicionTele = videoTV.posicionMs
            duracionTele = e.duracionMs
            relojDesde = System.currentTimeMillis()
            guardarProgreso(app)
        }
        avisarCambio()
        vigilar(app)
    }

    /** Espera a que la tele arranque y salta al minuto donde iba en el celular. */
    private suspend fun seguirDesde(cliente: ClienteDLNA, ms: Long) {
        repeat(20) {
            delay(750)
            val estado = try { cliente.estado() } catch (e: Exception) { "" }
            if (estado == "PLAYING") {
                try { cliente.irA(ms) } catch (e: Exception) { Log.w(TAG, "La tele no dejó adelantar: ${e.message}") }
                return
            }
        }
    }

    // ------------------------------------------------------------------ fin del episodio

    private fun autoSiguienteActivado(context: Context) =
        context.getSharedPreferences("Configuracion General", Context.MODE_PRIVATE).getBoolean("AutoSiguiente", true)

    /**
     * Mira cada pocos segundos si el episodio terminó en la tele.
     * DLNA: la tele pasa a STOPPED estando cerca del final.
     * webOS: no informa el minuto; se usa que el celular ya le pasó el video entero (HLS convertido)
     * y que la tele cerró el reproductor.
     */
    private fun vigilar(context: Context) {
        vigilante?.cancel()
        val inicioServido = ServidorTransmision.finDelFlujo
        vigilante = alcance.launch {
            var vioReproducir = false
            var ultimaPos = 0L
            var ultimaDur = 0L
            var appVisor: String? = null
            var fallos = 0
            var vueltas = 0
            while (isActive && activa) {
                delay(2500)
                val d = dlna
                val w = webos
                // ¿Sigue la tele del otro lado? (se apagó, se fue de la red...)
                val responde = try {
                    when {
                        d != null -> d.estado().isNotEmpty()
                        w != null -> w.conectado
                        cast != null -> cast!!.conectado
                        else -> true
                    }
                } catch (e: Exception) { false }
                fallos = if (responde) 0 else fallos + 1
                if (fallos >= 3) {
                    cortar(context, tr("Se perdió la conexión con {0}. El episodio quedó guardado donde iba.", tv?.nombre ?: tr("la tele")))
                    return@launch
                }
                if (!responde) continue
                actualizarPosicion()
                if (++vueltas % 4 == 0) guardarProgreso(context)
                val terminado = try {
                    when {
                        d != null -> {
                            val estado = d.estado()
                            if (estado == "PLAYING") {
                                vioReproducir = true
                                posicion()?.let { (p, dur) -> ultimaPos = p; if (dur > 0) ultimaDur = dur }
                            }
                            val parado = vioReproducir && !enPausa && estado in setOf("STOPPED", "NO_MEDIA_PRESENT")
                            val alFinal = (ultimaDur > 0 && ultimaPos >= ultimaDur - 120_000) || ServidorTransmision.finDelFlujo > inicioServido
                            if (parado && !alFinal) {
                                // Se cerró el video desde la tele: no es el final del episodio
                                cortar(context, tr("La tele dejó de reproducir el video. El episodio quedó guardado donde iba."))
                                return@launch
                            }
                            parado && alFinal
                        }
                        cast != null -> {
                            val c = cast!!
                            if (c.estado == "PLAYING" || c.estado == "PAUSED") vioReproducir = true
                            if (!vioReproducir && c.estado == "IDLE" && c.motivoFin == "ERROR") {
                                cortar(context, tr("El Chromecast no pudo reproducir este video (formato no compatible). Probá con otro servidor."))
                                return@launch
                            }
                            if (c.appCerrada || (vioReproducir && c.estado == "IDLE" && c.motivoFin in setOf("CANCELLED", "INTERRUPTED", "ERROR"))) {
                                cortar(context, tr("Se cerró el video en {0}. El episodio quedó guardado donde iba.", tv?.nombre ?: tr("el Chromecast")))
                                return@launch
                            }
                            vioReproducir && c.estado == "IDLE" && c.motivoFin == "FINISHED"
                        }
                        w != null -> {
                            val app = w.appEnPrimerPlano()
                            if (appVisor == null && app != null) appVisor = app
                            val cerroVisor = app != null && appVisor != null && app != appVisor
                            if (cerroVisor && ServidorTransmision.finDelFlujo <= inicioServido) {
                                cortar(context, tr("Se cerró el video en la tele. El episodio quedó guardado donde iba."))
                                return@launch
                            }
                            ServidorTransmision.finDelFlujo > inicioServido && cerroVisor
                        }
                        else -> false
                    }
                } catch (e: Exception) { false }
                if (terminado) {
                    Log.i(TAG, "El episodio terminó en la tele")
                    guardarProgreso(context, terminado = true)
                    if (autoSiguienteActivado(context) && siguienteEpisodio != null) {
                        alcance.launch { siguiente(context) }
                    } else {
                        ponerAviso(tr("Terminó el episodio"))
                    }
                    return@launch
                }
            }
        }
    }

    /**
     * Busca el video del episodio siguiente y lo manda a la misma tele.
     * Lo usan el fin automático, la notificación y el panel. Devuelve false si no se pudo.
     */
    suspend fun siguiente(context: Context): Boolean {
        if (pasandoAlSiguiente) return false
        val actual = video ?: return false
        val televisor = tv ?: return false
        val sig = siguienteEpisodio ?: run { ponerAviso(tr("No hay episodio siguiente")); return false }
        pasandoAlSiguiente = true
        try {
            ponerAviso(tr("Buscando {0}…", sig.Cap))
            val extraido = withContext(Dispatchers.IO) {
                Fuentes.paraFicha(sig.Link)?.let { fuente -> ResolverEpisodio.resolver(fuente, sig.Link) }
            }
            if (extraido == null) {
                ponerAviso(tr("No se pudo abrir {0} solo: abrilo desde el celular", sig.Cap))
                return false
            }
            val nuevo = actual.copy(
                url = extraido.url,
                encabezados = extraido.encabezados,
                esHls = extraido.esHls,
                titulo = "${actual.nombreAnime} ${sig.Cap}".trim(),
                posicionMs = 0,
                linkEpisodio = sig.Link,
                capitulo = sig.Cap,
            )
            empezar(context, televisor, nuevo) {}
            registrarVisto(context, nuevo)
            return true
        } catch (e: Exception) {
            Log.w(TAG, "No se pudo pasar al siguiente", e)
            ponerAviso(tr("No se pudo pasar al siguiente: {0}", e.message))
            return false
        } finally {
            pasandoAlSiguiente = false
        }
    }

    /** Como al abrirlo en el celular: queda visto y en el historial ("Continuar viendo"). */
    private fun registrarVisto(context: Context, v: VideoParaTV) {
        val link = v.linkEpisodio ?: return
        // El "visto" se marca al pasar el 85 % en la tele (guardarProgreso), igual que en el celular
        RoomInicio.appScope.launch {
            runCatching {
                RoomInicio.database_historial.HistorialDao().addTask(HistorialEntity(
                    name = "${v.nombreAnime} ${v.capitulo}", url = link, NombreAnime = v.nombreAnime,
                    CapAnime = v.capitulo, CapMax = EpisodiosActuales.lista.size.toString()))
            }
        }
    }

    // ------------------------------------------------------------------ minuto sincronizado con el celular

    /** Las mismas preferencias que usa ExoPlayerActivity (getPreferences) para el minuto de cada episodio. */
    private fun prefsReproductor(context: Context): SharedPreferences {
        val clase = ExoPlayerActivity::class.java.name
        val paquete = context.packageName
        val nombre = if (clase.startsWith("$paquete.")) clase.substring(paquete.length + 1) else clase
        return context.getSharedPreferences(nombre, Context.MODE_PRIVATE)
    }

    /** Guarda el minuto de la tele (0 si ya terminó, como hace el reproductor) y marca visto al 85 %. */
    private fun guardarProgreso(context: Context, terminado: Boolean = false) {
        val v = video ?: return
        val link = v.linkEpisodio ?: return
        val dur = duracionTele
        val pos = posicionTele
        val casiFinal = terminado || (dur > 0 && pos >= dur - 120_000)
        prefsReproductor(context).edit().putLong(link, if (casiFinal) 0L else pos).apply()
        if ((terminado || (dur > 0 && pos >= dur * 0.85)) && vistoMarcado != link) {
            vistoMarcado = link
            EpisodiosVistos.numeroDe(v.capitulo)?.let { n ->
                if (EpisodiosActuales.contiene(link)) {
                    EpisodiosVistos.marcar(context, EpisodiosActuales.urlAnime, v.nombreAnime, listOf(n), true)
                }
            }
        }
    }

    /** Actualiza el minuto de la tele (DLNA lo pregunta; webOS lo calcula con el reloj). */
    private suspend fun actualizarPosicion() {
        val ahora = System.currentTimeMillis()
        if (dlna != null || cast != null) {
            posicion()?.let { (p, d) -> if (p > 0) posicionTele = p; if (d > 0) duracionTele = d }
        } else if (webos != null && !enPausa) {
            posicionTele += ahora - relojDesde
            if (duracionTele > 0) posicionTele = posicionTele.coerceAtMost(duracionTele)
        }
        relojDesde = ahora
    }

    /** La tele se desconectó o cerró el video: se guarda dónde quedó y la sesión se termina. */
    private suspend fun cortar(context: Context, motivo: String) {
        Log.w(TAG, "Fin de la transmisión: $motivo")
        guardarProgreso(context)
        vigilante = null // que detener() no cancele este mismo vigilante a mitad de camino
        detener(context, avisarALaTele = false)
        ultimoError = motivo
        avisarCambio()
    }

    // ------------------------------------------------------------------ controles

    suspend fun alternarPausa() = withContext(Dispatchers.IO) {
        actualizarPosicion()
        if (enPausa) { dlna?.play(); webos?.play(); cast?.play() } else { dlna?.pausa(); webos?.pausa(); cast?.pausa() }
        enPausa = !enPausa
        appContext?.let { guardarProgreso(it) }
        avisarCambio()
    }

    /** Adelanta o atrasa (solo DLNA). */
    suspend fun mover(deltaMs: Long) {
        val (pos, dur) = posicion() ?: return
        val destino = (pos + deltaMs).coerceAtLeast(0).let { if (dur > 0) it.coerceAtMost(dur - 1000) else it }
        irA(destino)
    }

    suspend fun irA(ms: Long) = withContext(Dispatchers.IO) {
        cast?.let { cc ->
            cc.irA(ms)
            posicionTele = ms
            enPausa = false
            relojDesde = System.currentTimeMillis()
            avisarCambio()
            return@withContext
        }
        val c = dlna ?: return@withContext
        val e = enlace
        if (e != null && e.continuo) {
            // Video armado desde HLS: se le vuelve a mandar empezando en ese minuto
            val inicio = e.indiceInicio(ms)
            c.reproducir(e.desde(inicio), video?.titulo.orEmpty(), e.mime, video?.imagen)
            desplazamientoMs = inicio
            enPausa = false
            posicionTele = inicio
            avisarCambio()
        } else { c.irA(ms); posicionTele = ms }
        relojDesde = System.currentTimeMillis()
    }

    /** (posición, duración) en ms, o null si la tele no lo informa. */
    suspend fun posicion(): Pair<Long, Long>? = withContext(Dispatchers.IO) {
        try {
            cast?.let { cc ->
                cc.actualizar()
                return@withContext cc.posicionMs to (cc.duracionMs.takeIf { it > 0 } ?: enlace?.duracionMs ?: 0L)
            }
            val c = dlna ?: return@withContext null
            val (pos, dur) = c.posicion()
            val e = enlace
            if (e != null && e.continuo) (pos + desplazamientoMs) to e.duracionMs else pos to dur
        } catch (e: Exception) { null }
    }

    suspend fun volumen(subir: Boolean) = withContext(Dispatchers.IO) {
        dlna?.let { c ->
            val actual = c.volumen() ?: 15
            c.ponerVolumen(actual + if (subir) 3 else -3)
        }
        webos?.let { if (subir) it.subirVolumen() else it.bajarVolumen() }
        cast?.let { it.ponerVolumen(it.volumenActual + if (subir) 0.05 else -0.05) }
    }

    /** Corta la transmisión, apaga el servidor y la notificación. */
    suspend fun detener(context: Context, cerrarServicio: Boolean = true, avisarALaTele: Boolean = true) = withContext(Dispatchers.IO) {
        vigilante?.cancel()
        vigilante = null
        if (avisarALaTele && video != null) {
            // Último minuto antes de cortar, para que el celular siga desde ahí
            runCatching { actualizarPosicion(); guardarProgreso(context) }
            try { dlna?.detener() } catch (e: Exception) { }
            try { webos?.detener() } catch (e: Exception) { }
            try { cast?.detener() } catch (e: Exception) { }
        }
        webos?.cerrar()
        cast?.cerrar()
        dlna = null
        webos = null
        cast = null
        enlace = null
        desplazamientoMs = 0
        tv = null
        video = null
        enPausa = false
        if (cerrarServicio) {
            aviso = null
            ServidorTransmision.detener()
            context.applicationContext.stopService(Intent(context.applicationContext, TransmisionServicio::class.java))
        }
        avisarCambio()
    }
}
