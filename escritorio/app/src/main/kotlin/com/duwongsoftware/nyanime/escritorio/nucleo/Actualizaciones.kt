package com.duwongsoftware.nyanime.escritorio.nucleo

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLEncoder

/**
 * Avisa cuando hay una versión nueva de NyAnime para Windows, mirando el index.json del último release de GitHub
 * (el mismo que lee la app de Android; lo arma herramientas/generar_release.py). La parte de Windows es:
 *   "windows": {"version": "1.1.0", "instalador": "NyAnime-1.1.0.exe", "tamano": 190371328, "notas": "..."}
 * Las extensiones vienen dentro del instalador, así que se actualizan junto con la app.
 */
object Actualizaciones {
    private const val REPOSITORIO = "Duw0ng/NyAnime"
    private const val BASE = "https://github.com/$REPOSITORIO/releases/latest/download/"
    const val PAGINA = "https://github.com/$REPOSITORIO/releases/latest"
    private const val UN_DIA = 24 * 60 * 60 * 1000L

    data class Nueva(val version: String, val actual: String, val url: String, val megas: Long, val notas: String)

    val versionActual: String? get() = System.getProperty("nyanime.version")

    /** true si la búsqueda automática está prendida y ya pasó un día desde la última. */
    fun tocaBuscar(): Boolean = Ajustes.booleano("buscar_actualizaciones", true) &&
        System.currentTimeMillis() - Ajustes.numero("actualizaciones_ultima", 0) !in 0..UN_DIA

    fun omitida(version: String) = Ajustes.texto("actualizacion_omitida") == version
    fun omitir(version: String) = Ajustes.poner("actualizacion_omitida", version)

    /** Devuelve la versión nueva, o null si está al día. Usa la red: llamarla en segundo plano. */
    fun buscar(): Nueva? {
        val actual = versionActual ?: throw IllegalStateException("no se sabe qué versión es esta")
        val con = (URI(BASE + "index.json").toURL().openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 15_000
            setRequestProperty("User-Agent", "NyAnime")
        }
        val texto = try {
            val codigo = con.responseCode
            if (codigo == 404) throw IllegalStateException("todavía no hay ninguna versión publicada en GitHub")
            if (codigo !in 200..299) throw IllegalStateException("GitHub respondió $codigo")
            con.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
        } finally {
            con.disconnect()
        }
        Ajustes.poner("actualizaciones_ultima", System.currentTimeMillis())
        // Un release puede traer solo la app de Android
        val w = JSONObject(texto).optJSONObject("windows") ?: return null
        val version = w.optString("version")
        val archivo = w.optString("instalador")
        if (archivo.isBlank() || !Version.esMasNueva(version, actual)) return null
        val url = BASE + URLEncoder.encode(archivo, Charsets.UTF_8).replace("+", "%20")
        return Nueva(version, actual, url, w.optLong("tamano") / 1_000_000, w.optString("notas"))
    }
}
