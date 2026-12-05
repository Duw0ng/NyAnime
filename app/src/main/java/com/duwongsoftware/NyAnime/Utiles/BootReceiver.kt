package com.duwongsoftware.NyAnime.Utiles

import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.util.Log

class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
           // val serviceIntent = Intent(context, NotificacionesAnimeNuevo::class.java)
          //  ContextCompat.startForegroundService(context, serviceIntent)

            // WorkManager ya se reprograma solo al reiniciar; esto solo asegura que esté activo
            val prefs = context.getSharedPreferences("Configuracion General", Context.MODE_PRIVATE)
            if (prefs.getBoolean("Notificaciones", true)) EpisodiosNuevosWorker.programar(context)

            Log.i("Servicio Iniciado al prender el dispositivo","True")
        }
    }

}