package com.duwongsoftware.NyAnime.Utiles

import com.duwongsoftware.nyanime.idioma.tr
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.util.Log
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.duwongsoftware.NyAnime.R
import com.duwongsoftware.nyanime.extensiones.ListasExtensiones
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Avisa cuando hay una versión nueva de la app o de las extensiones, mirando el último
 * "release" del repositorio de GitHub (ya no está en Play Store).
 *
 * Cada release lleva un archivo index.json (lo arma herramientas/generar_release.py):
 *   {"app": {"versionCode": 18, "versionName": "V1.0.6", "apk": "NyAnime-V1.0.6.apk", "notas": "..."},
 *    "extensiones": [{"paquete": "com.duwongsoftware.nyanime.ext.jkanime", "nombre": "JKAnime",
 *                     "versionCode": 3, "apk": "NyAnime-ext-jkanime-v3.apk"}]}
 * y los APK con esos nombres. Los instala [InstaladorApk].
 */
object Actualizaciones {
    private const val TAG = "Actualizaciones"
    const val REPOSITORIO = "Duw0ng/NyAnime"
    private const val BASE = "https://github.com/$REPOSITORIO/releases/latest/download/"
    const val PAGINA = "https://github.com/$REPOSITORIO/releases/latest"
    private const val PREFS = "actualizaciones"
    private const val UN_DIA = 24 * 60 * 60 * 1000L

    data class Nueva(val nombre: String, val paquete: String, val versionNueva: String, val versionActual: String?, val apk: String,
                     /** Vacío = de NyAnime. Si no, la lista de otra persona ("usuario/repo") y de dónde se baja. */
                     val lista: String = "", val direccion: String = "", val sha256: String = "", val idioma: String = "") {
        val instalada get() = versionActual != null
        val url get() = direccion.ifBlank { BASE + Uri.encode(apk) }
    }

    data class Resultado(val app: Nueva?, val extensiones: List<Nueva>, val disponibles: List<Nueva>, val notas: String) {
        val hayAlgo get() = app != null || extensiones.isNotEmpty()
    }

    /** Baja index.json del último release y lo compara con lo instalado. Bloqueante. [anotar]: cuenta como la búsqueda del día. */
    fun buscar(context: Context, anotar: Boolean = true): Resultado {
        val con = (URL(BASE + "index.json").openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 15_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "NyAnime")
        }
        val codigo = con.responseCode
        if (codigo == 404) throw IllegalStateException(tr("Todavía no hay ninguna versión publicada en GitHub"))
        if (codigo >= 400) throw IllegalStateException(tr("GitHub respondió {0}", codigo))
        val json = JSONObject(con.inputStream.use { it.readBytes().toString(Charsets.UTF_8) })
        val pm = context.packageManager

        val app = json.optJSONObject("app")?.let { a ->
            val actual = versionDe(pm, context.packageName)
            val nueva = a.optLong("versionCode")
            if (actual != null && nueva > actual.first) Nueva("NyAnime", context.packageName, a.optString("versionName"), actual.second, a.optString("apk")) else null
        }
        val actualizar = mutableListOf<Nueva>()
        val disponibles = mutableListOf<Nueva>()
        json.optJSONArray("extensiones")?.let { lista ->
            for (i in 0 until lista.length()) {
                val e = lista.optJSONObject(i) ?: continue
                val paquete = e.optString("paquete")
                val actual = versionDe(pm, paquete)
                val nueva = Nueva(e.optString("nombre", paquete), paquete, "1.${e.optLong("versionCode")}", actual?.second, e.optString("apk"),
                    sha256 = e.optString("sha256"), idioma = e.optString("idioma"))
                when {
                    actual == null -> disponibles += nueva
                    e.optLong("versionCode") > actual.first -> actualizar += nueva
                }
            }
        }
        // Las listas que agregó el usuario. Si una no responde, las demás siguen
        for (url in listas(context)) try {
            for (p in ListasExtensiones.traer(url, windows = false)) {
                if ((actualizar + disponibles).any { it.paquete == p.paquete }) continue
                val actual = versionDe(pm, p.paquete)
                val n = Nueva(p.nombre, p.paquete, "v${p.version}", actual?.second, p.archivo, p.lista, p.url, p.sha256, p.idioma)
                if (actual == null) disponibles += n else if (p.version.toLong() > actual.first) actualizar += n
            }
        } catch (e: Exception) { Log.w(TAG, "No responde la lista $url: ${e.message}") }
        if (anotar) context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putLong("ultima", System.currentTimeMillis()).apply()
        return Resultado(app, actualizar, disponibles, json.optJSONObject("app")?.optString("notas").orEmpty())
    }

    // Las listas de extensiones de otras personas (links a su index.json)
    fun listas(c: Context): List<String> {
        val a = org.json.JSONArray(c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("listas", "[]"))
        return (0 until a.length()).map { a.getString(it) }
    }
    fun ponerListas(c: Context, l: List<String>) =
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("listas", org.json.JSONArray(l).toString()).apply()

    /** (versionCode, versionName) instalados, o null si no está instalado. */
    private fun versionDe(pm: PackageManager, paquete: String): Pair<Long, String>? = try {
        val info = pm.getPackageInfo(paquete, 0)
        val codigo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode else @Suppress("DEPRECATION") info.versionCode.toLong()
        codigo to (info.versionName ?: codigo.toString())
    } catch (e: PackageManager.NameNotFoundException) { null }

    /** Al abrir la app: busca una vez por día, en silencio, y solo avisa si hay algo nuevo. */
    fun revisarAlIniciar(actividad: AppCompatActivity) {
        val prefs = actividad.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!prefs.getBoolean("automatico", true)) return
        if (System.currentTimeMillis() - prefs.getLong("ultima", 0) < UN_DIA) return
        actividad.lifecycleScope.launch {
            val r = try { withContext(Dispatchers.IO) { buscar(actividad) } } catch (e: Exception) {
                Log.i(TAG, "No se pudo buscar actualizaciones: ${e.message}"); return@launch
            }
            if (r.hayAlgo && !actividad.isFinishing) mostrar(actividad, r)
        }
    }

    /** La web de [paquete] cambió: si ya hay una extensión arreglada, la ofrece sin esperar a la búsqueda diaria. */
    fun revisarExtension(actividad: AppCompatActivity, paquete: String?) {
        actividad.lifecycleScope.launch {
            val r = try { withContext(Dispatchers.IO) { buscar(actividad) } } catch (e: Exception) {
                Log.i(TAG, "No se pudo buscar actualizaciones: ${e.message}"); return@launch
            }
            if (r.extensiones.any { it.paquete == paquete } && !actividad.isFinishing) mostrar(actividad, r)
        }
    }

    /** Desde Ajustes: busca ahora y siempre muestra el resultado. */
    fun revisarAhora(actividad: AppCompatActivity) {
        Toast.makeText(actividad, tr("Buscando actualizaciones…"), Toast.LENGTH_SHORT).show()
        actividad.lifecycleScope.launch {
            try {
                val r = withContext(Dispatchers.IO) { buscar(actividad) }
                if (actividad.isFinishing) return@launch
                if (r.hayAlgo || r.disponibles.isNotEmpty()) mostrar(actividad, r)
                else Toast.makeText(actividad, tr("Tenés todo actualizado"), Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                Toast.makeText(actividad, tr("No se pudo buscar: {0}", e.message), Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun mostrar(actividad: AppCompatActivity, r: Resultado) {
        val todas = listOfNotNull(r.app) + r.extensiones + r.disponibles
        val textos = todas.map { n ->
            when {
                n == r.app && r.notas.isNotBlank() -> tr("{0}: {1} → {2}\nNovedades: {3}", n.nombre, n.versionActual, n.versionNueva, r.notas)
                n.instalada -> "${n.nombre}: ${n.versionActual} → ${n.versionNueva}"
                n.lista.isNotBlank() -> tr("{0} (extensión de {1}, sin instalar)", n.nombre, n.lista)
                else -> tr("{0} (extensión nueva, sin instalar)", n.nombre)
            }
        }.toTypedArray()
        AlertDialog.Builder(actividad, R.style.CustomAlertDialogStyle)
            .setTitle(if (r.hayAlgo) tr("Hay versiones nuevas: tocá una para instalarla") else tr("Todo al día. Extensiones disponibles:"))
            .setItems(textos) { _, i -> InstaladorApk.instalar(actividad, todas[i]) }
            .setPositiveButton(tr("Ver en GitHub")) { _, _ -> abrir(actividad, PAGINA) }
            .setNegativeButton(tr("Después"), null)
            .show()
    }

    private fun abrir(context: Context, url: String) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            Toast.makeText(context, tr("No hay un navegador para abrir el link"), Toast.LENGTH_SHORT).show()
        }
    }

    fun automatico(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("automatico", true)
    fun ponerAutomatico(context: Context, activo: Boolean) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("automatico", activo).apply()
}
