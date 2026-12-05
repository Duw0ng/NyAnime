package com.duwongsoftware.NyAnime.Utiles

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import com.duwongsoftware.NyAnime.inicio.RoomInicio
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/**
 * Descarga una imagen en segundo plano y avisa al listener en el hilo principal.
 * Antes usaba AsyncTask (deprecado desde Android 11); ahora usa corrutinas,
 * pero se llama igual: DownloadImageTask(listener).execute(url)
 */
class DownloadImageTask(private val listener: OnImageDownloadedListener) {

    fun execute(vararg urls: String) {
        val imageUrl = urls.firstOrNull() ?: return
        RoomInicio.appScope.launch {
            val bitmap = descargar(imageUrl)
            withContext(Dispatchers.Main) { listener.onImageDownloaded(bitmap) }
        }
    }

    private fun descargar(imageUrl: String): Bitmap? = try {
        val connection = URL(imageUrl).openConnection() as HttpURLConnection
        connection.connectTimeout = Red.TIMEOUT_MS
        connection.readTimeout = Red.TIMEOUT_MS
        connection.setRequestProperty("User-Agent", Red.USER_AGENT)
        connection.doInput = true
        connection.connect()
        connection.inputStream.use { BitmapFactory.decodeStream(it) }
    } catch (e: Exception) {
        Log.e("DownloadImageTask", "No se pudo descargar $imageUrl", e)
        null
    }
}
