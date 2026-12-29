package com.duwongsoftware.NyAnime.Utiles

import com.duwongsoftware.nyanime.idioma.tr
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobScheduler
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.duwongsoftware.NyAnime.Actividades.Animes_Info_Activity
import com.duwongsoftware.NyAnime.Clases.Persistencia.Notificaciones.AnimeNewEpisodeDatabase
import com.duwongsoftware.NyAnime.Clases.Persistencia.Notificaciones.AnimeNewEpisodeEntity
import com.duwongsoftware.NyAnime.Clases.Persistencia.Notificaciones.AnimeNotifyDelete
import com.duwongsoftware.NyAnime.R
import com.duwongsoftware.NyAnime.Utiles.Fuentes.Extensiones
import com.duwongsoftware.NyAnime.Utiles.Fuentes.Fuentes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Revisa cada 30 minutos (cuando hay internet) si salió un episodio nuevo de los animes
 * con aviso activado, y manda una notificación.
 *
 * Reemplaza al viejo JobService, que corría en un bucle infinito con Thread.sleep y que Android
 * terminaba cortando. WorkManager lo vuelve a programar solo, también después de reiniciar el celular.
 */
class EpisodiosNuevosWorker(contexto: Context, params: WorkerParameters) : CoroutineWorker(contexto, params) {

    companion object {
        private const val TAG = "EpisodiosNuevos"
        private const val NOMBRE = "episodios_nuevos"
        private const val CANAL = "anime_channel"

        /** Programa la revisión periódica. Si ya estaba programada, no hace nada. */
        fun programar(context: Context) {
            // Se cancela el JobService viejo (id 0) para que no queden los dos andando
            try {
                (context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as JobScheduler).cancel(0)
            } catch (_: Exception) {}

            val pedido = PeriodicWorkRequestBuilder<EpisodiosNuevosWorker>(30, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(context)
                .enqueueUniquePeriodicWork(NOMBRE, ExistingPeriodicWorkPolicy.KEEP, pedido)
        }

        fun cancelar(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(NOMBRE)
        }
    }

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val preferencias = applicationContext.getSharedPreferences("Configuracion General", Context.MODE_PRIVATE)
        if (!preferencias.getBoolean("Notificaciones", true)) return@withContext Result.success()

        val dao = AnimeNewEpisodeDatabase.getInstance(applicationContext).animeDao()
        val animes = dao.getAllAnime()
        Log.i(TAG, "Revisando ${animes.size} animes con aviso")
        for (anime in animes) {
            if (isStopped) break
            // Si falla uno (página caída, cambio en el sitio), se sigue con los demás
            try {
                val episodios = episodios(anime.animeUrl)
                val ultimo = episodios.maxOfOrNull { it.numero } ?: continue
                // Se había anotado de más (la web puede mostrar los que va a tener): sin esto no avisaría nunca
                if (ultimo < anime.ultimoEpisodio) dao.updateLastEpisode(anime.animeUrl, ultimo)
                val nuevo = ultimo.takeIf { it > anime.ultimoEpisodio }
                if (nuevo != null) {
                    val descarga = DescargaAutomatica.encolar(applicationContext, anime, episodios)
                    notificar(anime, nuevo, descarga)
                    dao.updateLastEpisode(anime.animeUrl, nuevo)
                }
            } catch (e: Throwable) {
                Log.w(TAG, "No se pudo revisar ${anime.nombreAnime}", e)
            }
        }
        Result.success()
    }

    /**
     * La lista de episodios la da la extensión de la web del anime (con su navegador interno si hace falta).
     */
    private fun episodios(animeUrl: String): List<com.duwongsoftware.nyanime.api.EpisodioFuente> {
        if (Extensiones.fuentes.isEmpty()) Extensiones.cargar(applicationContext)
        val fuente = Fuentes.porUrl(animeUrl) ?: run {
            Log.w(TAG, "Ninguna extensión reconoce $animeUrl"); return emptyList()
        }
        return fuente.episodios(animeUrl)
    }

    private fun notificar(anime: AnimeNewEpisodeEntity, episodio: Int, descarga: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val canal = NotificationChannel(CANAL, tr("Episodios nuevos"), NotificationManager.IMPORTANCE_HIGH)
            applicationContext.getSystemService(NotificationManager::class.java)?.createNotificationChannel(canal)
        }
        val abrir = Intent(applicationContext, Animes_Info_Activity::class.java).apply {
            putExtra("url", anime.animeUrl)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val pendiente = PendingIntent.getActivity(applicationContext, anime.animeUrl.hashCode(), abrir,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notificacion = NotificationCompat.Builder(applicationContext, CANAL)
            .setSmallIcon(R.drawable.ic_stat_name)
            .setContentTitle(tr("{0}: nuevo episodio", anime.nombreAnime))
            .setContentText(if (!descarga) tr("El episodio {0} ya está disponible para ver", episodio)
                else if (DescargaAutomatica.modo(applicationContext, anime.animeUrl) == DescargaAutomatica.SOLO_WIFI) tr("El episodio {0} se descarga cuando haya wifi", episodio)
                else tr("El episodio {0} se está descargando", episodio))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(pendiente)
            .setAutoCancel(true)
            .build()
        try {
            // Mismo id por anime: si salen dos seguidos, se actualiza en vez de apilarse
            NotificationManagerCompat.from(applicationContext).notify(anime.animeUrl.hashCode(), notificacion)
        } catch (e: SecurityException) {
            Log.w(TAG, "Sin permiso de notificaciones")
        }
    }
}
