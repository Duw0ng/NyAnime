package com.duwongsoftware.NyAnime.Utiles.Transmision

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.duwongsoftware.NyAnime.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Mantiene viva la transmisión (el servidor que le pasa el video a la tele) aunque se
 * bloquee el celular o se salga de la app. Muestra una notificación con "Detener".
 */
class TransmisionServicio : Service() {

    companion object {
        const val EXTRA_TV = "tv"
        private const val ACCION_DETENER = "com.duwongsoftware.NyAnime.TRANSMISION_DETENER"
        private const val CANAL = "transmision"
        private const val ID_NOTIFICACION = 7420
    }

    private val alcance = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var wifiLock: WifiManager.WifiLock? = null
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACCION_DETENER) {
            alcance.launch { SesionTransmision.detener(this@TransmisionServicio) }
            stopSelf()
            return START_NOT_STICKY
        }
        val tv = intent?.getStringExtra(EXTRA_TV) ?: SesionTransmision.tv?.nombre ?: "la tele"
        crearCanal()
        val detener = PendingIntent.getService(
            this, 1, Intent(this, TransmisionServicio::class.java).setAction(ACCION_DETENER),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notificacion = NotificationCompat.Builder(this, CANAL)
            .setSmallIcon(R.drawable.notify_icon)
            .setContentTitle("Transmitiendo a $tv")
            .setContentText("Dejá el celular conectado al mismo Wi‑Fi que la tele")
            .setOngoing(true)
            .setSilent(true)
            .addAction(0, "Detener", detener)
            .build()
        ServiceCompat.startForeground(
            this, ID_NOTIFICACION, notificacion,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0
        )
        ServidorTransmision.iniciar(this)
        tomarCandados()
        return START_NOT_STICKY
    }

    private fun crearCanal() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(CANAL) == null) {
            nm.createNotificationChannel(NotificationChannel(CANAL, "Transmisión a la TV", NotificationManager.IMPORTANCE_LOW))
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
        wifiLock?.let { if (it.isHeld) it.release() }
        wakeLock?.let { if (it.isHeld) it.release() }
        ServidorTransmision.detener()
        super.onDestroy()
    }
}
