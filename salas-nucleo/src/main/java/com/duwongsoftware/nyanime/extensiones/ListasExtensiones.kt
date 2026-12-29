package com.duwongsoftware.nyanime.extensiones

import com.duwongsoftware.nyanime.idioma.tr
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.security.MessageDigest

/**
 * Listas de extensiones de otras personas. Una lista es un index.json, igual al que publica NyAnime en sus releases, con los
 * archivos al lado (la guía está en docs/EXTENSIONS.md). Lo que sale de acá nunca se usa sin que el usuario confíe en ello.
 */
object ListasExtensiones {
    /** Nadie más puede publicar con los nombres de paquete de NyAnime. */
    private const val RESERVADO = "com.duwongsoftware.nyanime"
    private const val MAXIMO_INDICE = 1024 * 1024
    const val MAXIMO_JAR = 10 * 1024 * 1024

    /**
     * Una extensión publicada en una lista. [version]: número (Android) o "1.4" (Windows). [url]: de dónde se baja.
     * [sha256] vacío = la lista no lo dice (en Windows es obligatorio).
     */
    data class Publicada(val lista: String, val paquete: String, val nombre: String, val version: String, val archivo: String,
                         val url: String, val sha256: String, val api: Int, val idioma: String)

    /**
     * Lo que escribe el usuario -> el link del index.json, o null si no sirve.
     * Acepta "usuario/repositorio", el link de GitHub o el link directo a un .json.
     */
    fun normalizar(texto: String): String? {
        val t = texto.trim().trimEnd('/')
        if (Regex("[\\w-]+/[\\w.-]+").matches(t)) return deGitHub(t.substringBefore('/'), t.substringAfter('/'))
        val u = runCatching { URI(if (t.startsWith("github.com/", true)) "https://$t" else t) }.getOrNull() ?: return null
        if (!u.scheme.equals("https", true) || u.host.isNullOrBlank() || u.userInfo != null) return null
        if (u.path.orEmpty().endsWith(".json", true)) return u.toString()
        val partes = u.path.orEmpty().split('/').filter { it.isNotBlank() }
        return if (u.host.removePrefix("www.").equals("github.com", true) && partes.size >= 2) deGitHub(partes[0], partes[1]) else null
    }

    private fun deGitHub(usuario: String, repo: String): String? {
        val r = repo.removeSuffix(".git")
        return if (r.isBlank() || r == "." || r == "..") null else "https://github.com/$usuario/$r/releases/latest/download/index.json"
    }

    /** "usuario/repositorio", o la web si no es de GitHub. */
    fun nombre(url: String): String =
        Regex("https://github\\.com/([^/]+/[^/]+)/releases/latest/download/index\\.json").matchEntire(url)?.groupValues?.get(1)
            ?: runCatching { URI(url).host.removePrefix("www.") }.getOrDefault(url)

    /** Las extensiones de una lista. Lo que está mal escrito se saltea. Tira una excepción si no es una lista. */
    fun leer(url: String, texto: String, windows: Boolean): List<Publicada> {
        val json = try { JSONObject(texto) } catch (e: Exception) { throw IOException(tr("eso no es una lista de extensiones")) }
        val clave = if (windows) "windowsExtensiones" else "extensiones"
        if (!json.has("extensiones") && !json.has("windowsExtensiones")) throw IOException(tr("eso no es una lista de extensiones"))
        val lista: JSONArray = json.optJSONArray(clave) ?: return emptyList()
        return (0 until lista.length()).mapNotNull { lista.optJSONObject(it) }.mapNotNull { o ->
            val archivo = o.optString(if (windows) "archivo" else "apk")
            val p = Publicada(nombre(url), o.optString("paquete"), o.optString("nombre").ifBlank { o.optString("paquete") }.take(40),
                if (windows) o.optString("version") else o.optLong("versionCode").toString(), archivo,
                url.substringBefore('?').substringBeforeLast('/') + "/" + archivo, o.optString("sha256").lowercase(), o.optInt("api", -1),
                o.optString("idioma").lowercase().takeIf { Regex("[a-z]{2,3}(-[a-z]{2,4})?").matches(it) }.orEmpty())
            p.takeIf {
                Regex("[A-Za-z0-9_.-]+\\." + if (windows) "jar" else "apk").matches(archivo) && ".." !in archivo &&
                    Regex("[A-Za-z][\\w]*(\\.[A-Za-z][\\w]*)+").matches(it.paquete) && !it.paquete.lowercase().startsWith(RESERVADO) &&
                    (if (windows) Regex("[0-9]+(\\.[0-9]+)*").matches(it.version) && it.sha256.length == 64 else it.version != "0") &&
                    (it.sha256.isEmpty() || Regex("[0-9a-f]{64}").matches(it.sha256))
            }
        }.distinctBy { it.paquete }
    }

    /** Baja y lee una lista. Usa la red. */
    fun traer(url: String, windows: Boolean): List<Publicada> = leer(url, String(pedir(url, MAXIMO_INDICE), Charsets.UTF_8), windows)

    /** Baja un archivo de una lista y comprueba que sea el que dice (si lo dice). */
    fun bajar(p: Publicada, maximo: Int = MAXIMO_JAR): ByteArray = pedir(p.url, maximo).also { comprobar(p, it) }

    fun comprobar(p: Publicada, datos: ByteArray) {
        if (p.sha256.isNotEmpty() && huella(datos) != p.sha256) throw IOException(tr("el archivo de {0} no es el que dice la lista", p.nombre))
    }

    fun huella(datos: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(datos).joinToString("") { "%02x".format(it) }

    private fun pedir(url: String, maximo: Int): ByteArray {
        val c = URI(url).toURL().openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 10_000
            c.readTimeout = 20_000
            c.setRequestProperty("User-Agent", "NyAnime")
            val codigo = c.responseCode
            if (codigo == 404) throw IOException(tr("no hay ninguna lista publicada ahí"))
            if (codigo !in 200..299) throw IOException(tr("la web respondió {0}", codigo))
            if (!c.url.protocol.equals("https", true)) throw IOException(tr("la lista no usa una conexión segura"))
            c.inputStream.use { entrada ->
                val salida = java.io.ByteArrayOutputStream()
                val b = ByteArray(32 * 1024)
                while (true) {
                    val n = entrada.read(b)
                    if (n < 0) return salida.toByteArray()
                    salida.write(b, 0, n)
                    if (salida.size() > maximo) throw IOException(tr("el archivo es demasiado grande"))
                }
            }
        } finally { c.disconnect() }
        @Suppress("UNREACHABLE_CODE") return ByteArray(0)
    }

    /** "es" -> "Español". Vacío si no se sabe. */
    fun idioma(codigo: String): String {
        if (codigo.isBlank()) return ""
        val l = java.util.Locale.forLanguageTag(codigo)
        return l.getDisplayLanguage(l).replaceFirstChar { it.titlecase(l) }
    }
}
