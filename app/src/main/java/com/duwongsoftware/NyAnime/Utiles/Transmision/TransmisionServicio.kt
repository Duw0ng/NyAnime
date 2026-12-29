package com.duwongsoftware.NyAnime.Utiles.Transmision

import com.duwongsoftware.nyanime.idioma.tr
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.media.app.NotificationCompat.MediaStyle
import com.duwongsoftware.NyAnime.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Mantiene viva la transmisión (el servidor que le pasa el video a la tele) aunque se
 * bloquee el celular o se salga de la app, y muestra los controles en la notificación
 * y en la pantalla bloqueada: atrasar/adelantar 10 s, pausa, siguiente episodio y detener.
 * También responde a los botones de auriculares/reloj (sesión multimedia).
 */
class TransmisionServicio : Service() {

    companion object {
        const val EXTRA_TV = "tv"
        private const val ACCION_DETENER = "com.duwongsoftware.NyAnime.TRANSMISION_DETENER"
        private const val ACCION_PAUSA = "com.duwongsoftware.NyAnime.TRANSMISION_PAUSA"
        private const val ACCION_ATRAS = "com.duwongsoftware.NyAnime.TRANSMISION_ATRAS"
        private const val ACCION_ADELANTE = "com.duwongsoftware.NyAnime.TRANSMISION_ADELANTE"
        private const val ACCION_SIGUIENTE = "com.duwongsoftware.NyAnime.TRANSMISION_SIGUIENTE"
        private const val CANAL = "transmision"
        private const val ID_NOTIFICACION = 7420
    }

    private val alcance = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val principal = Handler(Looper.getMainLooper())
    private var wifiLock: WifiManager.WifiLock? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var sesion: MediaSessionCompat? = null
    private var enPrimerPlano = false

    private val oyente: () -> Unit = { principal.post { if (SesionTransmision.activa || SesionTransmision.aviso != null) actualizar() } }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        crearCanal()
        sesion = MediaSessionCompat(this, "NyAnimeTV").apply {
            setCallback(object : MediaSessionCompat.Callback() {
                override fun onPlay() { if (SesionTransmision.enPausa) accion { SesionTransmision.alternarPausa() } }
                override fun onPause() { if (!SesionTransmision.enPausa) accion { SesionTransmision.alternarPausa() } }
                override fun onSkipToNext() { accion { SesionTransmision.siguiente(this@TransmisionServicio) } }
                override fun onFastForward() { accion { SesionTransmision.mover(10_000) } }
                override fun onRewind() { accion { SesionTransmision.mover(-10_000) } }
                override fun onSeekTo(pos: Long) { accion { SesionTransmision.irA(pos) } }
                override fun onStop() { accion { SesionTransmision.detener(this@TransmisionServicio) } }
            })
            isActive = true
        }
        SesionTransmision.escuchar(oyente)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACCION_DETENER -> {
                accion { SesionTransmision.detener(this@TransmisionServicio) }
                stopSelf()
                return START_NOT_STICKY
            }
            ACCION_PAUSA -> accion { SesionTransmision.alternarPausa() }
            ACCION_ATRAS -> accion { SesionTransmision.mover(-10_000) }
            ACCION_ADELANTE -> accion { SesionTransmision.mover(10_000) }
            ACCION_SIGUIENTE -> accion { SesionTransmision.siguiente(this@TransmisionServicio) }
        }
        val notificacion = armarNotificacion(intent?.getStringExtra(EXTRA_TV))
        if (!enPrimerPlano) {
            ServiceCompat.startForeground(
                this, ID_NOTIFICACION, notificacion,
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0
            )
            enPrimerPlano = true
        } else publicar(notificacion)
        ServidorTransmision.iniciar(this)
        tomarCandados()
        return START_NOT_STICKY
    }

    private fun accion(trabajo: suspend () -> Unit) {
        alcance.launch {
            try { trabajo() } catch (e: Exception) { }
            actualizar()
        }
    }

    private fun actualizar() {
        if (!enPrimerPlano) return
        publicar(armarNotificacion(null))
    }

    private fun publicar(n: android.app.Notification) {
        try { NotificationManagerCompat.from(this).notify(ID_NOTIFICACION, n) } catch (e: SecurityException) { }
    }

    private fun pendiente(accion: String, codigo: Int) = PendingIntent.getService(
        this, codigo, Intent(this, TransmisionServicio::class.java).setAction(accion),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    private fun armarNotificacion(nombreTv: String?): android.app.Notification {
        val tv = nombreTv ?: SesionTransmision.tv?.nombre ?: tr("la tele")
        val titulo = SesionTransmision.video?.titulo?.takeIf { it.isNotBlank() } ?: "NyAnime"
        val pausa = SesionTransmision.enPausa
        val buscable = SesionTransmision.permiteBuscar
        val haySiguiente = SesionTransmision.siguienteEpisodio != null
        val texto = SesionTransmision.aviso ?: if (pausa) tr("En pausa en {0}", tv) else tr("Transmitiendo a {0}", tv)

        // Sesión multimedia: lo que muestran la pantalla bloqueada y los controles del sistema
        sesion?.setMetadata(MediaMetadataCompat.Builder()
            .putString(MediaMetadataCompat.METADATA_KEY_TITLE, titulo)
            .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, texto)
            .build())
        var acciones = PlaybackStateCompat.ACTION_PLAY_PAUSE or PlaybackStateCompat.ACTION_PLAY or
            PlaybackStateCompat.ACTION_PAUSE or PlaybackStateCompat.ACTION_STOP
        if (buscable) acciones = acciones or PlaybackStateCompat.ACTION_FAST_FORWARD or PlaybackStateCompat.ACTION_REWIND
        if (haySiguiente) acciones = acciones or PlaybackStateCompat.ACTION_SKIP_TO_NEXT
        sesion?.setPlaybackState(PlaybackStateCompat.Builder()
            .setActions(acciones)
            .setState(if (pausa) PlaybackStateCompat.STATE_PAUSED else PlaybackStateCompat.STATE_PLAYING,
                PlaybackStateCompat.PLAYBACK_POSITION_UNKNOWN, if (pausa) 0f else 1f)
            .build())

        val abrir = packageManager.getLaunchIntentForPackage(packageName)?.let {
            PendingIntent.getActivity(this, 0, it, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        }
        val b = NotificationCompat.Builder(this, CANAL)
            .setSmallIcon(R.drawable.notify_icon)
            .setContentTitle(titulo)
            .setContentText(texto)
            .setContentIntent(abrir)
            .setOngoing(true)
            .setSilent(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setCategory(NotificationCompat.CATEGORY_TRANSPORT)

        val compactas = mutableListOf<Int>()
        var i = 0
        if (buscable) { b.addAction(android.R.drawable.ic_media_rew, "−10 s", pendiente(ACCION_ATRAS, 2)); i++ }
        b.addAction(if (pausa) android.R.drawable.ic_media_play else android.R.drawable.ic_media_pause,
            if (pausa) tr("Seguir") else tr("Pausa"), pendiente(ACCION_PAUSA, 3))
        compactas += i++
        if (buscable) { b.addAction(android.R.drawable.ic_media_ff, "+10 s", pendiente(ACCION_ADELANTE, 4)); i++ }
        if (haySiguiente) {
            b.addAction(android.R.drawable.ic_media_next, tr("Siguiente"), pendiente(ACCION_SIGUIENTE, 5))
            compactas += i++
        }
        b.addAction(android.R.drawable.ic_menu_close_clear_cancel, tr("Detener"), pendiente(ACCION_DETENER, 1))
        compactas += i

        b.setStyle(MediaStyle()
            .setMediaSession(sesion?.sessionToken)
            .setShowActionsInCompactView(*compactas.take(3).toIntArray()))
        return b.build()
    }

    private fun crearCanal() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(CANAL) == null) {
            nm.createNotificationChannel(NotificationChannel(CANAL, tr("Transmisión a la TV"), NotificationManager.IMPORTANCE_LOW).apply {
                lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
            })
        }
    }

    /** Que el Wi‑Fi y el procesador no se duerman mientras la tele pide video. */
    private fun tomarCandados() {
        if (wifiLock == null) {
            val wifi = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            @Suppress("DEPRECATION")
            wifiLock = wifi.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "nyanime:transmision").apply {
                setReferenceCounted(false); acquire()
            }
        }
        if (wakeLock == null) {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "nyanime:transmision").apply {
                setReferenceCounted(false); acquire(4 * 60 * 60 * 1000L)
            }
        }
    }

    override fun onDestroy() {
        enPrimerPlano = false
        SesionTransmision.dejarDeEscuchar(oyente)
        sesion?.run { isActive = false; release() }
        sesion = null
        wifiLock?.let { if (it.isHeld) it.release() }
        wakeLock?.let { if (it.isHeld) it.release() }
        ServidorTransmision.detener()
        alcance.cancel()
        super.onDestroy()
    }
}
