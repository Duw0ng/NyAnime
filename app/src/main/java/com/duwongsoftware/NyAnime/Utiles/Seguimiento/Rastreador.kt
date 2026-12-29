package com.duwongsoftware.NyAnime.Utiles.Seguimiento

import android.content.Context
import android.net.Uri
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Un anime en AniList / MyAnimeList. */
data class AnimeRemoto(
    val id: Long,
    val titulo: String,
    /** Todos los nombres conocidos (romaji, inglés, japonés, sinónimos) para compararlo con el de la web. */
    val titulos: List<String>,
    val episodios: Int?,
    val anio: Int?,
    val formato: String?,
)

/** Lo que el usuario tiene anotado de ese anime en su lista. */
data class EstadoEnLista(val progreso: Int, val estado: String?)

/** Una cuenta de seguimiento (AniList o MyAnimeList). Todo bloqueante: llamar en segundo plano. */
interface Rastreador {
    val id: String
    val nombre: String
    /** Tiene Client ID: el de NyAnime o uno propio (ver [ClavesSeguimiento]). */
    fun configurado(context: Context): Boolean
    /** Página donde se crea un Client ID propio (null = no se puede usar uno propio) y la Redirect URL que hay que poner ahí. */
    val paginaClientId: String?
    val redireccion: String

    fun conectado(context: Context): Boolean
    fun usuario(context: Context): String?
    /** Página donde el usuario autoriza a NyAnime. */
    fun urlLogin(context: Context): String
    /** Recibe nyanime://anilist… / nyanime://mal… después de autorizar. */
    fun completarLogin(context: Context, uri: Uri)
    fun desconectar(context: Context)

    fun buscar(context: Context, texto: String): List<AnimeRemoto>
    fun estado(context: Context, animeId: Long): EstadoEnLista?
    /** Pone [episodios] vistos; si llega al total lo marca como completado. */
    fun actualizar(context: Context, animeId: Long, episodios: Int, total: Int?)
}

/** Para HTTP sencillo con HttpURLConnection. */
internal object Http {
    class Error(val codigo: Int, mensaje: String) : IOException(mensaje)

    fun pedir(
        url: String,
        metodo: String = "GET",
        cuerpo: String? = null,
        tipo: String = "application/json",
        encabezados: Map<String, String> = emptyMap(),
    ): String {
        val con = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = metodo
            connectTimeout = 12_000
            readTimeout = 20_000
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "NyAnime")
            for ((k, v) in encabezados) setRequestProperty(k, v)
            if (cuerpo != null) {
                doOutput = true
                setRequestProperty("Content-Type", tipo)
            }
        }
        cuerpo?.let { c -> con.outputStream.use { it.write(c.toByteArray(Charsets.UTF_8)) } }
        val codigo = con.responseCode
        val texto = (if (codigo in 200..299) con.inputStream else con.errorStream)
            ?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty()
        if (codigo !in 200..299) throw Error(codigo, "HTTP $codigo: ${texto.take(200)}")
        return texto
    }

    fun formulario(vararg pares: Pair<String, String>) =
        pares.joinToString("&") { (k, v) -> Uri.encode(k) + "=" + Uri.encode(v) }
}
