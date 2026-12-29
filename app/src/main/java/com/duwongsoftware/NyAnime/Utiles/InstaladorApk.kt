package com.duwongsoftware.NyAnime.Utiles

import com.duwongsoftware.nyanime.idioma.tr
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.duwongsoftware.NyAnime.R
import com.duwongsoftware.NyAnime.Utiles.Fuentes.Extensiones
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Instala extensiones (y actualiza la app) sin pasar por el navegador: baja el APK del release de GitHub, comprueba que
 * sea el que dice ser y firmado por NyAnime, y le pide a Android que lo instale. Android siempre pregunta antes.
 */
object InstaladorApk {
    private const val TAG = "InstaladorApk"

    private val _cambios = MutableStateFlow(0)
    /** Cambia cada vez que se termina de instalar algo. */
    val cambios: StateFlow<Int> = _cambios
    internal fun avisarCambio() = _cambios.update { it + 1 }

    private class NoEsDeNyAnime(mensaje: String) : Exception(mensaje)

    fun instalar(actividad: AppCompatActivity, n: Actualizaciones.Nueva) {
        // Android pide un permiso, una sola vez, para que una app pueda instalar otras
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !actividad.packageManager.canRequestPackageInstalls()) {
            AlertDialog.Builder(actividad, R.style.CustomAlertDialogStyle)
                .setTitle(tr("Falta un permiso"))
                .setMessage(tr("Para instalar desde acá, Android pide que autorices a NyAnime una sola vez.\n\nActivá \"Permitir de esta fuente\", volvé y tocá Instalar de nuevo."))
                .setPositiveButton(tr("Ir al permiso")) { _, _ ->
                    try {
                        actividad.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${actividad.packageName}")))
                    } catch (e: Exception) { conNavegador(actividad, n) }
                }
                .setNeutralButton(tr("Usar el navegador")) { _, _ -> conNavegador(actividad, n) }
                .setNegativeButton(tr("Cancelar"), null)
                .show()
            return
        }
        val espera = AlertDialog.Builder(actividad, R.style.CustomAlertDialogStyle)
            .setMessage(tr("Descargando {0}…", n.nombre)).setCancelable(false).show()
        actividad.lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val apk = bajar(actividad, n) { p -> actividad.runOnUiThread { if (espera.isShowing) espera.setMessage(tr("Descargando {0}… {1}%", n.nombre, p)) } }
                    try {
                        comprobar(actividad, apk, n)
                        // La pide el usuario desde la lista de NyAnime: al terminar no hace falta confirmarla otra vez
                        if (n.paquete != actividad.packageName && n.lista.isBlank()) Extensiones.pedida(actividad, n.paquete)
                        mandar(actividad.applicationContext, apk, n)
                    } finally { apk.delete() }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: NoEsDeNyAnime) {
                Log.e(TAG, "No se instala ${n.apk}", e)
                if (!actividad.isFinishing) AlertDialog.Builder(actividad, R.style.CustomAlertDialogStyle)
                    .setTitle(tr("No se instaló")).setMessage(e.message).setPositiveButton(tr("Aceptar"), null).show()
            } catch (e: Throwable) {
                Log.w(TAG, "No se pudo instalar ${n.apk}", e)
                if (!actividad.isFinishing) AlertDialog.Builder(actividad, R.style.CustomAlertDialogStyle)
                    .setTitle(tr("No se pudo instalar {0}", n.nombre))
                    .setMessage(tr("Revisá tu conexión y probá de nuevo, o bajalo con el navegador."))
                    .setPositiveButton(tr("Usar el navegador")) { _, _ -> conNavegador(actividad, n) }
                    .setNegativeButton(tr("Cancelar"), null)
                    .show()
            } finally {
                runCatching { espera.dismiss() }
            }
        }
    }

    private fun bajar(c: Context, n: Actualizaciones.Nueva, progreso: (Int) -> Unit): File {
        val carpeta = File(c.cacheDir, "instalar").apply { mkdirs() }
        val destino = File(carpeta, "${n.paquete}.apk")
        val con = (URL(n.url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000; readTimeout = 30_000; instanceFollowRedirects = true
            setRequestProperty("User-Agent", "NyAnime")
        }
        if (con.responseCode >= 400) error(tr("GitHub respondió {0}", con.responseCode))
        val total = con.contentLength.toLong()
        var bajado = 0L
        var ultimo = -1
        con.inputStream.use { entrada ->
            destino.outputStream().use { salida ->
                val b = ByteArray(64 * 1024)
                while (true) {
                    val l = entrada.read(b)
                    if (l < 0) break
                    salida.write(b, 0, l)
                    bajado += l
                    val p = if (total > 0) (bajado * 100 / total).toInt() else -1
                    if (p >= 0 && p != ultimo) { ultimo = p; progreso(p) }
                }
            }
        }
        if (total > 0 && bajado != total) { destino.delete(); error(tr("La descarga quedó a medias")) }
        return destino
    }

    /** El APK tiene que ser el que se pidió y estar firmado con la misma clave que esta app. */
    @Suppress("DEPRECATION")
    private fun comprobar(c: Context, apk: File, n: Actualizaciones.Nueva) {
        val pm = c.packageManager
        val info = pm.getPackageArchiveInfo(apk.path, PackageManager.GET_SIGNATURES) ?: error(tr("El archivo descargado no sirve"))
        if (info.packageName != n.paquete) throw NoEsDeNyAnime(tr("El archivo descargado no es {0}.", n.nombre))
        if (n.sha256.length == 64 && huella(apk) != n.sha256.lowercase()) throw NoEsDeNyAnime(tr("El archivo de {0} no es el que dice la lista.", n.nombre))
        if (n.lista.isNotBlank()) return // de otra persona: la firma es suya, y no se usa hasta que el usuario confíe
        val suya = info.signatures?.firstOrNull() ?: return // Android la comprueba igual al instalar
        val propia = pm.getPackageInfo(c.packageName, PackageManager.GET_SIGNATURES).signatures?.firstOrNull()
        if (propia != null && suya != propia) throw NoEsDeNyAnime(
            tr("{0} está firmada con otra clave que tu NyAnime. Puede pasar si compilaste la app vos mismo: en ese caso bajala desde GitHub.", n.nombre))
    }

    private fun huella(f: File): String {
        val d = java.security.MessageDigest.getInstance("SHA-256")
        f.inputStream().use { e -> val b = ByteArray(64 * 1024); while (true) { val l = e.read(b); if (l < 0) break; d.update(b, 0, l) } }
        return d.digest().joinToString("") { "%02x".format(it) }
    }

    private fun mandar(c: Context, apk: File, n: Actualizaciones.Nueva) {
        val instalador = c.packageManager.packageInstaller
        val id = instalador.createSession(PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(n.paquete)
            setSize(apk.length())
        })
        try {
            instalador.openSession(id).use { s ->
                s.openWrite("base.apk", 0, apk.length()).use { salida ->
                    apk.inputStream().use { it.copyTo(salida) }
                    s.fsync(salida)
                }
                val aviso = Intent(c, InstaladorReceptor::class.java).putExtra("nombre", n.nombre)
                // Tiene que ser modificable: Android le agrega cómo salió la instalación
                val banderas = PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
                s.commit(PendingIntent.getBroadcast(c, id, aviso, banderas).intentSender)
            }
        } catch (e: Throwable) {
            runCatching { instalador.abandonSession(id) }
            throw e
        }
    }

    fun conNavegador(c: Context, n: Actualizaciones.Nueva) {
        try {
            c.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(n.url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            Toast.makeText(c, tr("No hay un navegador para abrir el link"), Toast.LENGTH_SHORT).show()
        }
    }
}

/** Android avisa acá cómo va la instalación: primero pide que el usuario confirme y después dice si salió bien. */
class InstaladorReceptor : BroadcastReceiver() {
    override fun onReceive(c: Context, intent: Intent) {
        val nombre = intent.getStringExtra("nombre").orEmpty()
        when (val estado = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirmar = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                try { c.startActivity(confirmar.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                catch (e: Exception) { Log.w("InstaladorApk", "No se pudo mostrar la confirmación", e) }
            }
            PackageInstaller.STATUS_SUCCESS -> {
                Toast.makeText(c, tr("{0} instalada", nombre), Toast.LENGTH_SHORT).show()
                InstaladorApk.avisarCambio()
            }
            PackageInstaller.STATUS_FAILURE_ABORTED -> InstaladorApk.avisarCambio() // la canceló el usuario
            else -> {
                Log.w("InstaladorApk", "Falló $nombre: $estado ${intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)}")
                Toast.makeText(c, when (estado) {
                    PackageInstaller.STATUS_FAILURE_CONFLICT -> tr("Ya tenés {0} con otra firma. Desinstalala y probá de nuevo", nombre)
                    PackageInstaller.STATUS_FAILURE_STORAGE -> tr("No hay espacio para instalar {0}", nombre)
                    PackageInstaller.STATUS_FAILURE_BLOCKED -> tr("El celular bloqueó la instalación de {0}", nombre)
                    else -> tr("No se pudo instalar {0}", nombre)
                }, Toast.LENGTH_LONG).show()
                InstaladorApk.avisarCambio()
            }
        }
    }
}
