package com.duwongsoftware.NyAnime.Utiles

import android.content.Context
import android.util.Log
import com.squareup.picasso.OkHttp3Downloader
import com.squareup.picasso.Picasso
import okhttp3.OkHttpClient

/**
 * Configura Picasso una sola vez (se llama desde RoomInicio.onCreate).
 *
 * - Manda un User-Agent de navegador (sin Referer) al pedir imágenes,
 *   porque los CDN de imágenes suelen rechazar pedidos que no parecen de un navegador.
 * - Escribe en el Logcat (tag "PicassoError") cada imagen que no carga y el motivo,
 *   así se puede ver enseguida qué está fallando.
 */
object PicassoConfig {

    private const val TAG = "PicassoError"
    private const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Mobile Safari/537.36"

    fun init(context: Context) {
        val cliente = OkHttpClient.Builder()
            .addInterceptor { chain ->
                // El Referer de jkanime solo para imágenes de jkanime: antes iba en todas, y otras
                // webs (ej. AnimeFLV, con Cloudflare) rechazan imágenes pedidas "desde" otro sitio.
                // (toString() trae el link en OkHttp 3 y 4, así no depende de la versión)
                val deJkanime = chain.request().toString().contains("jkanime", ignoreCase = true)
                val pedido = chain.request().newBuilder()
                    .header("User-Agent", USER_AGENT)
                    .apply { if (deJkanime) header("Referer", "https://jkanime.net/") else removeHeader("Referer") }
                    .header("Accept", "image/avif,image/webp,image/*,*/*;q=0.8")
                    .build()
                chain.proceed(pedido)
            }
            .build()

        val picasso = Picasso.Builder(context.applicationContext)
            .downloader(OkHttp3Downloader(cliente))
            .listener { _, uri, error ->
                Log.e(TAG, "No se pudo cargar la imagen: $uri", error)
            }
            .build()

        try {
            Picasso.setSingletonInstance(picasso)
        } catch (e: IllegalStateException) {
            // Ya estaba configurado (por ejemplo si alguien usó Picasso.get() antes)
            Log.w(TAG, "Picasso ya estaba inicializado", e)
        }
    }
}
