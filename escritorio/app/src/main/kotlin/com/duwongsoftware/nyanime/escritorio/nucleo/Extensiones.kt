package com.duwongsoftware.nyanime.escritorio.nucleo

import android.util.Log
import com.duwongsoftware.nyanime.api.ApiFuentes
import com.duwongsoftware.nyanime.api.FabricaFuentes
import com.duwongsoftware.nyanime.api.Fuente
import java.io.File
import java.net.URLClassLoader
import java.security.MessageDigest
import java.util.jar.JarFile

/** Una extensión (.jar) de NyAnime para escritorio. */
data class ExtensionInstalada(
    val archivo: File,
    val paquete: String,
    val nombre: String,
    val version: String,
    val versionApi: Int,
    /** SHA-256 del .jar. */
    val huella: String,
    /** true si vino con la app (se confía sola). */
    val incluida: Boolean,
    val confiable: Boolean,
    val fuentes: List<Fuente> = emptyList(),
    val error: String? = null
) {
    val cargada get() = confiable && error == null && fuentes.isNotEmpty()
}

/**
 * Carga extensiones al estilo Tachiyomi/Mihon, pero con .jar en vez de APK.
 *
 * Hay dos carpetas:
 *  - las que vienen con la app (recursos/extensiones): son de confianza.
 *  - las que agrega el usuario (%APPDATA%\NyAnime\extensiones): no se cargan hasta que el usuario
 *    las marque como confiables, y la confianza queda atada al contenido del .jar (si cambia, se vuelve a pedir).
 * Si la misma extensión está en las dos, gana la del usuario (así se puede actualizar sin reinstalar la app).
 */
object Extensiones {
    private const val TAG = "Extensiones"
    private const val CLAVE_CONFIANZA = "extensiones_confiables"

    @Volatile
    var instaladas: List<ExtensionInstalada> = emptyList()
        private set

    val fuentes: List<Fuente> get() = instaladas.filter { it.cargada }.flatMap { it.fuentes }

    /** Carpeta donde el usuario pone sus extensiones. */
    val carpetaUsuario: File get() = File(Datos.carpeta, "extensiones").apply { mkdirs() }

    /** Carpeta con las extensiones que trae la app (la arma Compose al empaquetar o al correr). */
    private val carpetaIncluidas: File?
        get() = System.getProperty("compose.application.resources.dir")?.let { File(it, "extensiones") }
            ?: System.getProperty("nyanime.extensiones")?.let { File(it) }

    private val cargadores = mutableListOf<URLClassLoader>()

    @Synchronized
    fun cargar(): List<ExtensionInstalada> {
        cargadores.forEach { runCatching { it.close() } }
        cargadores.clear()

        val delUsuario = carpetaUsuario.listFiles { f -> f.extension.equals("jar", true) }.orEmpty().toList()
        val incluidas = carpetaIncluidas?.listFiles { f -> f.extension.equals("jar", true) }.orEmpty().toList()

        val usadas = mutableSetOf<String>()
        val paquetes = mutableSetOf<String>()
        val resultado = mutableListOf<ExtensionInstalada>()
        // Primero las del usuario: si repiten paquete con una incluida, gana la del usuario
        for ((archivo, esIncluida) in delUsuario.map { it to false } + incluidas.map { it to true }) {
            val ext = try {
                leer(archivo, esIncluida, usadas, paquetes)
            } catch (e: Throwable) {
                Log.e(TAG, "Extensión ${archivo.name} con problemas", e)
                ExtensionInstalada(archivo, archivo.nameWithoutExtension, archivo.nameWithoutExtension, "?", 0, "",
                    esIncluida, false, error = e.message ?: e.javaClass.simpleName)
            } ?: continue
            resultado += ext
        }
        instaladas = resultado.sortedBy { it.nombre.lowercase() }
        Log.i(TAG, "Extensiones: ${instaladas.size} instaladas, ${fuentes.size} fuentes cargadas")
        return instaladas
    }

    private fun leer(archivo: File, incluida: Boolean, usadas: MutableSet<String>, paquetes: MutableSet<String>): ExtensionInstalada? {
        val atributos = JarFile(archivo).use { it.manifest?.mainAttributes }
            ?: error("El .jar no tiene manifiesto: no es una extensión de NyAnime")
        val paquete = atributos.getValue("NyAnime-Paquete").orEmpty().ifBlank { archivo.nameWithoutExtension }
        if (!paquetes.add(paquete)) return null // ya está la versión del usuario
        val nombre = atributos.getValue("NyAnime-Nombre").orEmpty().ifBlank { archivo.nameWithoutExtension }
        val version = atributos.getValue("NyAnime-Version").orEmpty().ifBlank { "?" }
        val versionApi = atributos.getValue("NyAnime-Api")?.toIntOrNull() ?: 0
        val clases = atributos.getValue("NyAnime-Clase").orEmpty().split(';').map { it.trim() }.filter { it.isNotEmpty() }
        val huella = sha256(archivo)
        val confiable = incluida || confianza()[paquete] == huella
        val base = ExtensionInstalada(archivo, paquete, nombre, version, versionApi, huella, incluida, confiable)

        if (!confiable) return base
        if (versionApi != ApiFuentes.VERSION)
            return base.copy(error = "Hecha para la API $versionApi; esta versión de NyAnime usa la API ${ApiFuentes.VERSION}")
        if (clases.isEmpty()) return base.copy(error = "Falta NyAnime-Clase en el manifiesto")

        // El cargador usa la app como padre: Fuente, Jsoup, org.json y Kotlin salen de NyAnime
        val cargador = URLClassLoader(arrayOf(archivo.toURI().toURL()), Extensiones::class.java.classLoader)
        cargadores += cargador
        val fuentes = clases.flatMap { nombreClase ->
            when (val obj = instanciar(Class.forName(nombreClase, true, cargador))) {
                is Fuente -> listOf(obj)
                is FabricaFuentes -> obj.crear()
                else -> throw IllegalStateException("$nombreClase no implementa Fuente ni FabricaFuentes")
            }
        }.filter { f ->
            usadas.add(f.id).also { if (!it) Log.w(TAG, "Fuente ${f.id} de $paquete ignorada: ese id ya existe") }
        }
        if (fuentes.isEmpty()) return base.copy(error = "No trajo fuentes nuevas (¿id repetido?)")
        return base.copy(fuentes = fuentes)
    }

    private fun instanciar(clase: Class<*>): Any =
        runCatching { clase.getField("INSTANCE").get(null) }.getOrNull()
            ?: clase.getDeclaredConstructor().newInstance()

    // --- Confianza ---

    private fun confianza(): Map<String, String> {
        val o = Ajustes.objeto(CLAVE_CONFIANZA)
        return o.keySet().associateWith { o.optString(it) }
    }

    fun confiar(ext: ExtensionInstalada) {
        val o = Ajustes.objeto(CLAVE_CONFIANZA)
        o.put(ext.paquete, ext.huella)
        Ajustes.poner(CLAVE_CONFIANZA, o)
    }

    fun dejarDeConfiar(ext: ExtensionInstalada) {
        val o = Ajustes.objeto(CLAVE_CONFIANZA)
        o.remove(ext.paquete)
        Ajustes.poner(CLAVE_CONFIANZA, o)
    }

    /** Copia un .jar elegido por el usuario a su carpeta de extensiones. */
    fun agregar(jar: File): File {
        val destino = File(carpetaUsuario, jar.name)
        jar.copyTo(destino, overwrite = true)
        return destino
    }

    /** Borra una extensión del usuario (las incluidas no se pueden borrar). */
    fun quitar(ext: ExtensionInstalada) {
        if (ext.incluida) return
        dejarDeConfiar(ext)
        cargadores.forEach { runCatching { it.close() } }
        cargadores.clear()
        ext.archivo.delete()
    }

    private fun sha256(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { entrada ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = entrada.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }
}
