package com.duwongsoftware.nyanime.escritorio.nucleo

import com.duwongsoftware.nyanime.idioma.tr
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLEncoder

/**
 * Avisa cuando hay una versión nueva de NyAnime para Windows, mirando el index.json del último release de GitHub
 * (el mismo que lee la app de Android; lo arma herramientas/generar_release.py). La parte de Windows es:
 *   "windows": {"version": "1.1.0", "instalador": "NyAnime-1.1.0.exe", "tamano": 190371328, "notas": "..."}
 * Las extensiones vienen dentro del instalador, y además se pueden actualizar por separado:
 *   "windowsExtensiones": [{"paquete": "...", "nombre": "JKAnime", "version": "1.4", "api": 2, "archivo": "NyAnime-ext-jkanime-v4.jar", "sha256": "..."}]
 */
object Actualizaciones {
    private const val REPOSITORIO = "Duw0ng/NyAnime"
    internal const val BASE = "https://github.com/$REPOSITORIO/releases/latest/download/"
    const val PAGINA = "https://github.com/$REPOSITORIO/releases/latest"
    private const val UN_DIA = 24 * 60 * 60 * 1000L

    data class Nueva(val version: String, val actual: String, val url: String, val megas: Long, val notas: String)

    /** Extensiones con versión nueva, de la última búsqueda. */
    var extensiones by mutableStateOf<List<ActualizadorExtensiones.Nueva>>(emptyList())
        private set
    @Volatile private var ultimaPorFalla = 0L

    /** Una web dejó de andar: se fija si ya hay una extensión arreglada, sin esperar a mañana. */
    fun buscarPorFalla() {
        if (System.currentTimeMillis() - ultimaPorFalla < 60 * 60 * 1000L) return
        ultimaPorFalla = System.currentTimeMillis()
        buscar()
    }

    /** Instala las extensiones nuevas. Devuelve un mensaje para mostrar. Usa la red. */
    fun actualizarExtensiones(): String {
        val lista = extensiones
        if (lista.isEmpty()) return tr("Las extensiones están al día")
        val fallos = ActualizadorExtensiones.instalar(lista)
        extensiones = lista.filter { it in fallos }
        lista.filter { it !in fallos }.forEach { n -> Extensiones.instaladas.firstOrNull { it.paquete == n.paquete }?.fuentes?.forEach { EstadoWebs.olvidar(it.id) } }
        return if (fallos.isEmpty()) (if (lista.size == 1) tr("{0} actualizada", lista[0].nombre) else tr("{0} extensiones actualizadas", lista.size))
            else tr("No se pudo actualizar {0}: {1}", fallos.keys.joinToString { it.nombre }, fallos.values.first())
    }

    val versionActual: String? get() = System.getProperty("nyanime.version")

    /** true si la búsqueda automática está prendida y ya pasó un día desde la última. */
    fun tocaBuscar(): Boolean = Ajustes.booleano("buscar_actualizaciones", true) &&
        System.currentTimeMillis() - Ajustes.numero("actualizaciones_ultima", 0) !in 0..UN_DIA

    fun omitida(version: String) = Ajustes.texto("actualizacion_omitida") == version
    fun omitir(version: String) = Ajustes.poner("actualizacion_omitida", version)

    /** Devuelve la versión nueva, o null si está al día. Usa la red: llamarla en segundo plano. */
    fun buscar(): Nueva? {
        val actual = versionActual ?: throw IllegalStateException(tr("no se sabe qué versión es esta"))
        val con = (URI(BASE + "index.json").toURL().openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 15_000
            setRequestProperty("User-Agent", "NyAnime")
        }
        val texto = try {
            val codigo = con.responseCode
            if (codigo == 404) throw IllegalStateException(tr("todavía no hay ninguna versión publicada en GitHub"))
            if (codigo !in 200..299) throw IllegalStateException(tr("GitHub respondió {0}", codigo))
            con.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
        } finally {
            con.disconnect()
        }
        Ajustes.poner("actualizaciones_ultima", System.currentTimeMillis())
        val indice = JSONObject(texto)
        val tengo = Extensiones.instaladas.associate { it.paquete to ActualizadorExtensiones.Tengo(it.version, propia = !it.incluida) }
        extensiones = ActualizadorExtensiones.nuevas(indice.optJSONArray("windowsExtensiones"), tengo)
        if (extensiones.isNotEmpty()) {
            Log.i("Actualizaciones", "Extensiones nuevas: ${extensiones.joinToString { it.nombre + " " + it.version }}")
            if (Ajustes.booleano("extensiones_solas", false)) actualizarExtensiones()
        }
        // Un release puede traer solo la app de Android
        val w = indice.optJSONObject("windows") ?: return null
        val version = w.optString("version")
        val archivo = w.optString("instalador")
        if (archivo.isBlank() || !Version.esMasNueva(version, actual)) return null
        val url = BASE + URLEncoder.encode(archivo, Charsets.UTF_8).replace("+", "%20")
        return Nueva(version, actual, url, w.optLong("tamano") / 1_000_000, w.optString("notas"))
    }
}
