package com.duwongsoftware.NyAnime.Utiles

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import com.duwongsoftware.NyAnime.Utiles.Fuentes.EstadoWebs
import com.duwongsoftware.NyAnime.Utiles.Fuentes.Extensiones
import com.duwongsoftware.NyAnime.Utiles.Fuentes.Fuentes
import com.duwongsoftware.NyAnime.Utiles.Seguimiento.AniList
import com.duwongsoftware.NyAnime.Utiles.Seguimiento.MyAnimeList
import com.duwongsoftware.nyanime.informe.Informe
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Guarda por qué se cerró la app y arma el informe de "Reportar un problema". */
object RegistroErrores {
    private const val MAXIMO_REGISTRO = 100_000
    private const val PREFS = "informes"

    private fun carpeta(c: Context) = File(c.filesDir, "cierres")

    /** Desde acá, si la app se cierra por un error, queda anotado. */
    fun iniciar(context: Context) {
        val app = context.applicationContext
        val anterior = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { hilo, e ->
            runCatching {
                val dir = carpeta(app).apply { mkdirs() }
                File(dir, "${System.currentTimeMillis()}.txt").writeText("Hilo: ${hilo.name}\n" + android.util.Log.getStackTraceString(e).ifBlank { e.stackTraceToString() })
                dir.listFiles().orEmpty().sortedByDescending { it.name }.drop(3).forEach { it.delete() }
            }
            anterior?.uncaughtException(hilo, e)
        }
    }

    /** true una sola vez por cada cierre por error. */
    fun huboCierreNuevo(c: Context): Boolean {
        val ultimo = carpeta(c).listFiles().orEmpty().maxOfOrNull { it.nameWithoutExtension.toLongOrNull() ?: 0L } ?: return false
        val prefs = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (ultimo <= prefs.getLong("avisado", 0)) return false
        prefs.edit().putLong("avisado", ultimo).apply()
        return true
    }

    /** Lo último que anotó la app (Android solo le deja leer lo suyo). */
    private fun registro(): String = try {
        val p = ProcessBuilder("logcat", "-d", "-v", "time", "-t", "1500").redirectErrorStream(true).start()
        p.inputStream.bufferedReader().use { it.readText() }
    } catch (e: Exception) {
        "No se pudo leer: ${e.message}"
    }

    private fun version(c: Context) = try {
        "NyAnime para Android " + c.packageManager.getPackageInfo(c.packageName, 0).versionName
    } catch (e: Exception) { "NyAnime para Android" }

    private fun equipo(c: Context): String {
        val memoria = ActivityManager.MemoryInfo().also { (c.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(it) }
        return "${Build.MANUFACTURER} ${Build.MODEL}\nAndroid ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})\n" +
            "Memoria: ${memoria.availMem / 1_048_576} MB libres de ${memoria.totalMem / 1_048_576} MB\n" +
            "Diseño: ${if (Diseno.moderno) "moderno" else "clásico"}"
    }

    private fun webs(c: Context) = Extensiones.instaladas.joinToString("\n") { e ->
        val estado = e.fuentes.firstOrNull()?.let { EstadoWebs.estados.value[it.id] }
        "${e.nombre} ${e.version}" + (if (!e.confiable) " (sin confirmar)" else "") +
            (if (e.fuentes.any { Fuentes.esPrincipal(c, it) }) " [principal]" else "") +
            (e.error?.let { " ERROR: $it" } ?: "") + (estado?.let { ": ${it.estado}, ${it.detalle}" } ?: "")
    }

    private fun cierres(c: Context) = carpeta(c).listFiles().orEmpty().sortedByDescending { it.name }.joinToString("\n\n") { f ->
        val cuando = f.nameWithoutExtension.toLongOrNull()?.let { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(it)) } ?: f.name
        "$cuando\n" + runCatching { f.readText().take(12_000) }.getOrDefault("")
    }.ifBlank { "Ninguno" }

    private fun privados(c: Context) = listOfNotNull(AniList.usuario(c), MyAnimeList.usuario(c))

    /** Lee el registro: no llamar en el hilo de la pantalla. */
    fun informe(c: Context, problema: String): String = Informe.armar(version(c), problema, listOf(
        "Equipo" to equipo(c), "Webs" to webs(c), "Cierres por error" to cierres(c),
        "Registro" to Informe.agrupar(Informe.final(registro(), MAXIMO_REGISTRO))
    ), privados(c))

    fun link(c: Context, problema: String): String {
        val limpio = Informe.limpiar(problema.trim(), privados(c))
        val cuerpo = limpio.take(1500) + "\n\n---\n" + version(c) + "\nAndroid ${Build.VERSION.RELEASE}, ${Build.MANUFACTURER} ${Build.MODEL}\n\nAgregá acá el archivo NyAnime-informe que guardaste."
        return "https://github.com/${Actualizaciones.REPOSITORIO}/issues/new?title=" + android.net.Uri.encode(limpio.lineSequence().firstOrNull().orEmpty().take(70)) +
            "&body=" + android.net.Uri.encode(cuerpo)
    }
}
