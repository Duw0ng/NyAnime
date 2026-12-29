package com.duwongsoftware.nyanime.escritorio.nucleo

import com.duwongsoftware.nyanime.idioma.tr
import android.util.Log
import com.duwongsoftware.nyanime.api.ApiFuentes
import org.json.JSONArray
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.security.MessageDigest
import java.util.jar.JarFile

/**
 * Actualiza las extensiones que vienen con la app sin bajar todo el instalador. Salen del mismo release de GitHub que la
 * app (index.json, parte "windowsExtensiones"), y se comprueba que cada archivo sea el que dice ese índice.
 */
object ActualizadorExtensiones {
    private const val TAG = "Extensiones"
    private const val MAXIMO = 10L * 1024 * 1024

    data class Nueva(val paquete: String, val nombre: String, val version: String, val actual: String, val archivo: String, val sha256: String)

    /** Lo que ya se tiene de una extensión. [propia]: la puso el usuario a mano, y no se toca. */
    class Tengo(val version: String, val propia: Boolean)

    /** De la [lista] del índice, las que son más nuevas que las instaladas. */
    fun nuevas(lista: JSONArray?, tengo: Map<String, Tengo>, api: Int = ApiFuentes.VERSION): List<Nueva> =
        (0 until (lista?.length() ?: 0)).mapNotNull { lista?.optJSONObject(it) }.mapNotNull { o ->
            val paquete = o.optString("paquete")
            val t = tengo[paquete] ?: return@mapNotNull null
            val n = Nueva(paquete, o.optString("nombre", paquete), o.optString("version"), t.version, o.optString("archivo"), o.optString("sha256").lowercase())
            val sirve = !t.propia && o.optInt("api") == api && Version.esMasNueva(n.version, t.version) &&
                Regex("[A-Za-z0-9_.-]+\\.jar").matches(n.archivo) && Regex("[a-z0-9_.]+").matches(paquete) &&
                Regex("[0-9.]+").matches(n.version) && Regex("[0-9a-f]{64}").matches(n.sha256)
            n.takeIf { sirve }
        }

    /** La baja, la comprueba y la deja lista en [carpeta]. Tira IOException si algo no cierra. */
    fun bajar(n: Nueva, carpeta: File, abrir: (String) -> ByteArray = ::pedir): File {
        val datos = abrir(n.archivo)
        val huella = MessageDigest.getInstance("SHA-256").digest(datos).joinToString("") { "%02x".format(it) }
        if (huella != n.sha256) throw IOException(tr("el archivo de {0} no es el que corresponde", n.nombre))
        carpeta.mkdirs()
        val tmp = File(carpeta, "${n.paquete}.tmp")
        tmp.writeBytes(datos)
        val a = JarFile(tmp).use { it.manifest?.mainAttributes }
        if (a?.getValue("NyAnime-Paquete") != n.paquete || a.getValue("NyAnime-Version") != n.version) {
            tmp.delete()
            throw IOException(tr("el archivo de {0} es de otra extensión u otra versión", n.nombre))
        }
        // Con la versión en el nombre: Windows no deja reemplazar un .jar que se está usando
        val destino = File(carpeta, "${n.paquete}-${n.version}.jar")
        destino.delete()
        if (!tmp.renameTo(destino)) { tmp.delete(); throw IOException(tr("no se pudo guardar {0}", destino.name)) }
        return destino
    }

    /** Instala las [lista] y las empieza a usar sin cerrar la app. Devuelve las que no se pudieron. */
    @Synchronized fun instalar(lista: List<Nueva>): Map<Nueva, String> {
        val fallos = LinkedHashMap<Nueva, String>()
        for (n in lista) try {
            bajar(n, Extensiones.carpetaBajadas)
            Extensiones.anotarBajada(n.paquete, n.sha256)
        } catch (e: Exception) {
            Log.w(TAG, "No se pudo actualizar ${n.nombre}", e)
            fallos[n] = e.message ?: e.javaClass.simpleName
        }
        if (fallos.size < lista.size) {
            val quedaron = Extensiones.cargar(soltarAnteriores = false).filter { it.cargada }.associate { it.paquete to it.version }
            for (n in lista) if (n !in fallos) {
                if (quedaron[n.paquete] == n.version) Log.i(TAG, "${n.nombre} actualizada: ${n.actual} -> ${n.version}")
                else fallos[n] = tr("la versión nueva no se pudo cargar (se sigue usando la anterior)")
            }
        }
        return fallos
    }

    private fun pedir(archivo: String): ByteArray {
        val c = URI(Actualizaciones.BASE + archivo).toURL().openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 10_000
            c.readTimeout = 20_000
            c.setRequestProperty("User-Agent", "NyAnime")
            if (c.responseCode !in 200..299) throw IOException(tr("GitHub respondió {0}", c.responseCode))
            if (c.contentLengthLong > MAXIMO) throw IOException(tr("el archivo es demasiado grande"))
            return c.inputStream.use { it.readNBytes(MAXIMO.toInt()) }
        } finally {
            c.disconnect()
        }
    }
}
