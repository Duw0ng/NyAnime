package com.duwongsoftware.nyanime.escritorio.nucleo

import com.duwongsoftware.nyanime.idioma.tr
import android.util.Log
import com.duwongsoftware.nyanime.api.ApiFuentes
import com.duwongsoftware.nyanime.extensiones.ListasExtensiones
import com.duwongsoftware.nyanime.extensiones.ListasExtensiones.Publicada
import org.json.JSONArray
import java.io.File
import java.io.IOException
import java.util.jar.JarFile

/**
 * Las listas de extensiones de otras personas que agregó el usuario. Lo que se instala de acá queda en su carpeta de
 * extensiones, como si lo hubiera puesto a mano: no se usa hasta que confíe, y cada versión nueva se vuelve a confirmar.
 */
object ListasAjenas {
    private const val CLAVE = "listas_extensiones"

    val urls: List<String> get() = Ajustes.texto(CLAVE)?.let { t -> runCatching { JSONArray(t).let { a -> (0 until a.length()).map(a::getString) } }.getOrNull() }.orEmpty()
    fun poner(l: List<String>) = Ajustes.poner(CLAVE, JSONArray(l).toString())

    class Resultado(val extensiones: List<Publicada>, val caidas: List<String>)

    /** Usa la red. Una lista que no responde no frena a las demás. */
    fun traer(): Resultado {
        val todas = ArrayList<Publicada>()
        val caidas = ArrayList<String>()
        for (u in urls) try {
            ListasExtensiones.traer(u, windows = true).filterTo(todas) { p -> todas.none { it.paquete == p.paquete } }
        } catch (e: Exception) {
            Log.w("Extensiones", "No responde la lista $u: ${e.message}")
            caidas += ListasExtensiones.nombre(u)
        }
        return Resultado(todas, caidas)
    }

    fun sirve(p: Publicada) = p.api == ApiFuentes.VERSION
    private fun puesta(p: Publicada) = Extensiones.instaladas.firstOrNull { it.paquete == p.paquete && !it.incluida }
    fun instalada(p: Publicada) = puesta(p) != null
    fun esMasNueva(p: Publicada) = puesta(p)?.let { Version.esMasNueva(p.version, it.version) } == true

    /** La baja, la comprueba y la deja en la carpeta del usuario. Devuelve la extensión, todavía sin confiar. Usa la red. */
    fun instalar(p: Publicada): ExtensionInstalada {
        val datos = ListasExtensiones.bajar(p)
        val tmp = File.createTempFile("nyanime-ext", ".jar")
        try {
            tmp.writeBytes(datos)
            val a = JarFile(tmp).use { it.manifest?.mainAttributes }
            if (a?.getValue("NyAnime-Paquete") != p.paquete || a.getValue("NyAnime-Version") != p.version)
                throw IOException(tr("el archivo de {0} es de otra extensión u otra versión", p.nombre))
            puesta(p)?.let { Extensiones.quitar(it) }
            tmp.copyTo(File(Extensiones.carpetaUsuario, "${p.paquete}-${p.version}.jar"), overwrite = true)
        } finally { tmp.delete() }
        return Extensiones.cargar().firstOrNull { it.paquete == p.paquete && !it.incluida } ?: throw IOException(tr("no se pudo leer {0}", p.nombre))
    }
}
