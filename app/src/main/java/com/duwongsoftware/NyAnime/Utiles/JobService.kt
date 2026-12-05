package com.duwongsoftware.NyAnime.Utiles

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.getSystemService
import com.duwongsoftware.NyAnime.Actividades.Animes_Info_Activity
import com.duwongsoftware.NyAnime.Clases.Persistencia.Notificaciones.AnimeNewEpisodeDAO
import com.duwongsoftware.NyAnime.Clases.Persistencia.Notificaciones.AnimeNewEpisodeDatabase
import com.duwongsoftware.NyAnime.Clases.Persistencia.Notificaciones.AnimeNewEpisodeEntity
import com.duwongsoftware.NyAnime.Clases.Persistencia.Notificaciones.AnimeNotifyDelete
import com.duwongsoftware.NyAnime.R
import kotlinx.coroutines.*
import org.htmlunit.*
import org.htmlunit.html.HtmlPage
import org.htmlunit.util.WebConnectionWrapper
import org.jsoup.Jsoup
import java.io.IOException
import java.util.*

@SuppressLint("SpecifyJobSchedulerIdRange")
class JobService : JobService() {

    private lateinit var animeDao: AnimeNewEpisodeDAO
    private lateinit var scope: CoroutineScope
    private var shouldContinue = true

    private lateinit var webClient: WebClient

    override fun onCreate() {
        super.onCreate()
        val animeDatabase = AnimeNewEpisodeDatabase.getInstance(applicationContext)
        animeDao = animeDatabase.animeDao()
        scope = CoroutineScope(Dispatchers.IO)
    }

    override fun onStartJob(params: JobParameters?): Boolean {
        val animeDatabase = AnimeNewEpisodeDatabase.getInstance(applicationContext)
        animeDao = animeDatabase.animeDao()
        scope = CoroutineScope(Dispatchers.IO)


        try {
            // Tareas que pueden producir excepciones
            // ...
            val isConnected = isInternetConnected()
            if (isConnected) {
                scope.launch {
                    while (shouldContinue) {

                        // Log.i("Servicio", "aun iniciado")
                        // Log.i("Coneccion internet","Con Internet")
                        delay(15 * 60 * 1000)
                        // Log.i("Servicio", "Iniciado")
                        checkNewEpisodes()

                    }
                }
            } else {
                scope.launch {
                    // Log.i("Coneccion internet","Sin Internet")
                    delay(15 * 60 * 1000)

                }
            }
        } catch (e: Exception) {
            // Manejar la excepción aquí
            e.printStackTrace()

            // Reiniciar el servicio para intentar nuevamente
            val jobScheduler = getSystemService(Context.JOB_SCHEDULER_SERVICE) as JobScheduler
            jobScheduler.cancelAll() // Cancelar el trabajo actual
            val jobInfo = JobInfo.Builder(0, ComponentName(this, com.duwongsoftware.NyAnime.Utiles.JobService::class.java))
                .setMinimumLatency(RETRY_DELAY) // Retraso antes de reiniciar el servicio
                .setPersisted(true)
                .build()
            jobScheduler.schedule(jobInfo)
        }





        return true
    }

    override fun onStopJob(params: JobParameters?): Boolean {
        shouldContinue = false
        return true
    }


    private suspend fun checkNewEpisodes() {
        val animeList = withContext(Dispatchers.IO) { animeDao.getAllAnime() }
        for (anime in animeList) {
            val newEpisode = getNewEpisode(anime.animeUrl, anime.ultimoEpisodio)
            // Log.i("Ultimo EP Guardado",anime.ultimoEpisodio.toString())
            if (newEpisode != null) {
               // Log.i("Servicio Iniciado 3","True")
                showNotification(anime, newEpisode)
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun getNewEpisode(animeUrl: String, maxEpisode: Int): Int? {
        val terminado: Int?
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

        val page: HtmlPage = webClient.getPage(animeUrl)
        webClient.waitForBackgroundJavaScriptStartingBefore(1000)

        // Esperar a que la página se cargue completamente antes de continuar
        webClient.waitForBackgroundJavaScript(1000)
        val response: WebResponse = page.webResponse
        val content = response.contentAsString
        val Anime_InfoExtra = Jsoup.parse(content.toString()).select(".col-md-6")
        // Log.i("ANIME TERMINADO / JOB SERVICE", content.toString())
        val Anime_InfoExtra_Extraer = Anime_InfoExtra.select("li")
        if (Anime_InfoExtra_Extraer.text().contains("Concluido")){
            animeDao.EliminarAnime(AnimeNotifyDelete(animeUrl))
        }
        // Log.i("ANIME TERMINADO / JOB SERVICE",Anime_InfoExtra_Extraer.text().contains("Concluido").toString())
        val jsCode = """
            var z= ${content.substringAfter("if(\$('.enemision.currently').length) {\n" +
                "\t\$('#proxep.ul').show();").substringBefore("}\n" +
                "        \n" +
                "\tvar jkthumb")}
                    
        """.trimIndent()
        val jsCode2 = """
            z.responseText
                    
        """.trimIndent()

        val result = page.executeJavaScript(jsCode)
        webClient.waitForBackgroundJavaScript(6000)
        var result2= page.executeJavaScript(jsCode2)
        while (result.javaScriptResult == null) {
            Thread.sleep(100)
        }
        var ajaxResult = result2.javaScriptResult.toString()
        terminado = if (ajaxResult.contains("javascript")){
            webClient.waitForBackgroundJavaScript(5000)
            result2= page.executeJavaScript(jsCode2)
            ajaxResult = result2.javaScriptResult.toString()

            ajaxResult.substringAfter("[{\"number\":\"").substringBefore("\",\"title\"").toInt()
        }else{
            webClient.waitForBackgroundJavaScript(2000)
            result2= page.executeJavaScript(jsCode2)
            webClient.waitForBackgroundJavaScript(1000)
            ajaxResult = result2.javaScriptResult.toString()
            if (ajaxResult =="[]"){
                ajaxResult= 0.toString()
                ajaxResult.toInt()
            }else{
                ajaxResult.substringAfter("[{\"number\":\"").substringBefore("\",\"title\"").toInt()
            }
        }

        webClient.close()

        return if (maxEpisode !=terminado){
            terminado
        }else{
            null
        }
    }


    private fun showNotification(anime: AnimeNewEpisodeEntity, newEpisode: Int) {
        val notificationManager = ContextCompat.getSystemService(this, NotificationManager::class.java)
        val intent = Intent(this, Animes_Info_Activity::class.java)
        intent.putExtra("url", anime.animeUrl)
        val pendingIntent = PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_ONE_SHOT or PendingIntent.FLAG_IMMUTABLE)

        val notificationBuilder = NotificationCompat.Builder(this, "anime_channel")
            .setSmallIcon(R.drawable.ic_stat_name) // establecer el icono de la app como small icon
            .setContentTitle("${anime.nombreAnime}: Nuevo episodio disponible")
            .setContentText("Episodio $newEpisode ya está disponible para ver")
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel("anime_channel", "Anime Channel", NotificationManager.IMPORTANCE_HIGH)
            notificationManager?.createNotificationChannel(channel)
        }

        fun generarIdNotificacion(): Int {
            val random = Random()
            return random.nextInt()
        }

        NotificationManagerCompat.from(this).notify(generarIdNotificacion(), notificationBuilder.build())
        animeDao.updateLastEpisode(anime.animeUrl, newEpisode)
    }

    private fun isInternetConnected(): Boolean {
        val connectivityManager = getSystemService<ConnectivityManager>()
        if (connectivityManager != null) {
            val networkCapabilities = connectivityManager.activeNetwork ?: return false
            val activeNetwork = connectivityManager.getNetworkCapabilities(networkCapabilities)
            return activeNetwork != null &&
                    (activeNetwork.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                            activeNetwork.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR))
        }
        return false
    }


    companion object {
        private const val RETRY_DELAY = 5000L // Retraso de reinicio en milisegundos
    }
}