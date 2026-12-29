package com.duwongsoftware.nyanime.escritorio

import android.util.Log
import com.duwongsoftware.nyanime.escritorio.nucleo.Seguimiento
import com.duwongsoftware.nyanime.escritorio.ui.CuentasUI
import com.duwongsoftware.nyanime.escritorio.ui.SalaActiva
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import javax.swing.SwingUtilities
import kotlin.concurrent.thread

/**
 * Links nyanime://: invitaciones a salas (nyanime://sala/CODIGO?servidor=...) y la vuelta del navegador al
 * conectar AniList o MyAnimeList (nyanime://anilist..., nyanime://mal...).
 *  - Registra el protocolo nyanime:// en Windows (solo para el usuario, sin pedir permisos) cuando la app está instalada.
 *  - Mantiene una sola NyAnime abierta: si se abre un link con la app ya abierta, se le pasa a esa y la nueva se cierra.
 */
object EnlacesSala {
    private const val TAG = "EnlacesSala"
    private const val PUERTO = 47909

    /** Devuelve false si ya había otra NyAnime abierta (y ya se le pasó el link): esta tiene que cerrarse. */
    fun primeraInstancia(args: Array<String>): Boolean {
        val link = args.firstOrNull { it.startsWith("nyanime:", true) }
        val servidor = runCatching { ServerSocket(PUERTO, 10, InetAddress.getLoopbackAddress()) }.getOrNull()
        if (servidor == null) {
            // Ya hay una abierta: se le manda el link (o solo que se muestre)
            val ok = runCatching {
                Socket(InetAddress.getLoopbackAddress(), PUERTO).use { s ->
                    s.soTimeout = 2000
                    s.getOutputStream().write(((link ?: "mostrar") + "\n").toByteArray())
                    s.getOutputStream().flush()
                }
            }.isSuccess
            if (ok) return false
            Log.w(TAG, "El puerto $PUERTO está ocupado por otro programa: se abre igual")
            link?.let { pendiente = it }
            return true
        }
        link?.let { pendiente = it }
        thread(isDaemon = true, name = "enlaces-sala") {
            while (true) {
                val c = runCatching { servidor.accept() }.getOrNull() ?: break
                runCatching {
                    c.use {
                        it.soTimeout = 3000
                        val linea = it.getInputStream().bufferedReader().readLine()?.trim().orEmpty().take(8000) // el acceso de AniList es largo
                        SwingUtilities.invokeLater {
                            alMostrar?.invoke()
                            if (linea.startsWith("nyanime:", true)) atender(linea)
                        }
                    }
                }
            }
        }
        return true
    }

    /** Link con el que se abrió la app (se atiende cuando la interfaz ya está lista). */
    var pendiente: String? = null

    fun atender(link: String) {
        if (Seguimiento.esLinkDeCuenta(link)) CuentasUI.completar(link) else SalaActiva.abrirLink(link)
    }

    /** Trae la ventana al frente (lo pone Main). */
    var alMostrar: (() -> Unit)? = null

    /** Registra nyanime:// en Windows apuntando al NyAnime.exe instalado (si no es el instalado, no hace nada). */
    fun registrarProtocolo() {
        if (!System.getProperty("os.name").orEmpty().lowercase().contains("win")) return
        val exe = ProcessHandle.current().info().command().orElse(null) ?: return
        if (!File(exe).name.equals("NyAnime.exe", true)) return
        thread(isDaemon = true, name = "registrar-protocolo") {
            val clave = "HKCU\\Software\\Classes\\nyanime"
            // Las comillas van escapadas a mano: Java pasa tal cual lo que empieza y termina con comillas, y reg lo partiría en dos
            val icono = "\"\\\"$exe\\\",0\""
            val comando = "\"\\\"$exe\\\" \\\"%1\\\"\""
            val ordenes = listOf(
                listOf("reg", "add", clave, "/ve", "/d", "URL:NyAnime", "/f"),
                listOf("reg", "add", clave, "/v", "URL Protocol", "/d", "", "/f"),
                listOf("reg", "add", "$clave\\DefaultIcon", "/ve", "/d", icono, "/f"),
                listOf("reg", "add", "$clave\\shell\\open\\command", "/ve", "/d", comando, "/f")
            )
            for (o in ordenes) {
                runCatching {
                    val p = ProcessBuilder(o).redirectErrorStream(true).start()
                    p.outputStream.close()
                    val salida = p.inputStream.readBytes().decodeToString().trim()
                    check(p.waitFor() == 0) { salida }
                }.onFailure { Log.w(TAG, "No se pudo registrar nyanime://", it); return@thread }
            }
            Log.i(TAG, "Protocolo nyanime:// registrado para $exe")
        }
    }
}
