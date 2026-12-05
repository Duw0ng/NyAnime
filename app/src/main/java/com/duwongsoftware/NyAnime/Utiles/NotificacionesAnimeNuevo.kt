package com.duwongsoftware.NyAnime.Utiles


import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.lifecycle.LifecycleService
import com.duwongsoftware.NyAnime.Actividades.Animes_Info_Activity
import com.duwongsoftware.NyAnime.Clases.Persistencia.Notificaciones.AnimeNewEpisodeDAO
import com.duwongsoftware.NyAnime.Clases.Persistencia.Notificaciones.AnimeNewEpisodeDatabase
import com.duwongsoftware.NyAnime.Clases.Persistencia.Notificaciones.AnimeNewEpisodeEntity
import com.duwongsoftware.NyAnime.R
import kotlinx.coroutines.*
import org.htmlunit.*
import org.htmlunit.html.HtmlPage
import org.htmlunit.util.WebConnectionWrapper
import java.io.IOException





class NotificacionesAnimeNuevo : LifecycleService() {

    private lateinit var animeDao: AnimeNewEpisodeDAO
    private var job: Job? = null
    private lateinit var scope: CoroutineScope
    private var shouldContinue = true

    private lateinit var webClient: WebClient

    override fun onCreate() {
        super.onCreate()
        val animeDatabase = AnimeNewEpisodeDatabase.getInstance(applicationContext)
        animeDao = animeDatabase.animeDao()
        scope = CoroutineScope(Dispatchers.IO)

    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startService(intent)
        }else{
            startService(intent)
        }




        // aquí puedes hacer lo que necesites con el código HTML obtenido


        fun stopCheckingNewEpisodes() {
            shouldContinue = false
        }

        // Inicia el loop para ejecutar la función cada 12 horas
        scope.launch {
            while (isActive && shouldContinue) {
                stopCheckingNewEpisodes()

                Log.i("Servicio","aun iniciado")
                delay(15 * 60 * 1000)
                Log.i("Servicio","Iniciado")
                checkNewEpisodes()
                shouldContinue = true
            }
        }

        return START_STICKY
    }

    private suspend fun checkNewEpisodes() {
        val animeList = withContext(Dispatchers.IO) { animeDao.getAllAnime() }
        for (anime in animeList) {
            val newEpisode = getNewEpisode(anime.animeUrl, anime.ultimoEpisodio)
            if (newEpisode != null) {
                Log.i("Servicio Iniciado 3","True")
                showNotification(anime, newEpisode)
            }
        }
    }

    private suspend fun getNewEpisode(animeUrl: String, maxEpisode: Int): Int? {
        return withContext(Dispatchers.IO) {

            webClient = WebClient(BrowserVersion.BEST_SUPPORTED)
            webClient.options.isThrowExceptionOnScriptError = false
            webClient.options.isThrowExceptionOnFailingStatusCode = false
            webClient.options.isJavaScriptEnabled = true

            webClient.webConnection = object : WebConnectionWrapper(webClient) {
                override fun getResponse(request: WebRequest): WebResponse? {
                    try {
                        // Trata de obtener la respuesta de la conexión
                        return super.getResponse(request)
                    } catch (e: IOException) {
                        // Si la conexión falla, devuelve una respuesta vacía
                        val x = ""
                        val z = x.toString().toByteArray()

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

            val jsCode = """
                var z= ${content.substringAfter("if(\$('.enemision.currently').length) {\n" +
                    "\t\$('#proxep.ul').show();").substringBefore("}\n" +
                    "        \n" +
                    "\tvar jkthumb")}
                        
"""
            val jsCode2 = """
                z.responseText
                        
"""
            val result = page.executeJavaScript(jsCode)
            webClient.waitForBackgroundJavaScript(6000)
            val result2= page.executeJavaScript(jsCode2)
            while (result.javaScriptResult == null) {
                withContext(Dispatchers.IO) {
                    Thread.sleep(100)
                }
            }
            val ajaxResult = result2.javaScriptResult.toString()
            val terminado = ajaxResult.substringAfter("[{\"number\":\"").substringBefore("\",\"title\"").toInt()

            webClient.close()

            if (maxEpisode !=terminado){
                return@withContext terminado
            }else{
                return@withContext null
            }

        }
    }

    private fun showNotification(anime: AnimeNewEpisodeEntity, newEpisode: Int) {
        val notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val intent = Intent(applicationContext, Animes_Info_Activity::class.java)
        intent.putExtra("url", anime.animeUrl)
        val pendingIntent = PendingIntent.getActivity(applicationContext, 0, intent, PendingIntent.FLAG_ONE_SHOT or PendingIntent.FLAG_IMMUTABLE)

        val notificationBuilder = NotificationCompat.Builder(applicationContext, "anime_channel")
            .setSmallIcon(R.drawable.ic_launcher_foreground) // establecer el icono de la app como small icon
            .setContentTitle("${anime.nombreAnime}: Nuevo episodio disponible")
            .setContentText("Episodio $newEpisode ya está disponible para ver")
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel("anime_channel", "Anime Channel", NotificationManager.IMPORTANCE_DEFAULT)
            notificationManager.createNotificationChannel(channel)
        }

        notificationManager.notify(0, notificationBuilder.build())

        // Actualiza el número del último episodio en la base de datos
        animeDao.updateLastEpisode(anime.animeUrl, newEpisode)
    }

    override fun onDestroy() {
        super.onDestroy()
        job?.cancel()
    }
}