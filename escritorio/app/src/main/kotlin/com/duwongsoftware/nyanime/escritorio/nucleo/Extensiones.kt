package com.duwongsoftware.nyanime.escritorio.nucleo

import com.duwongsoftware.nyanime.idioma.tr
import android.util.Log
import com.duwongsoftware.nyanime.api.ApiFuentes
import com.duwongsoftware.nyanime.api.FabricaFuentes
import com.duwongsoftware.nyanime.api.Fuente
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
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
    val error: String? = null,
    /** Es de las que vienen con la app, pero en una versión más nueva que se bajó después. */
    val actualizada: Boolean = false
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
 * Si la misma extensión está en las dos, gana la del usuario.
 *
 * Las que vienen con la app se pueden actualizar solas (ver ActualizadorExtensiones): las nuevas quedan en
 * %APPDATA%\NyAnime\extensiones-nyanime. Si una bajada falla, se sigue usando la que trajo la app.
 */
object Extensiones {
    private const val TAG = "Extensiones"
    private const val CLAVE_CONFIANZA = "extensiones_confiables"

    @Volatile
    var instaladas: List<ExtensionInstalada> = emptyList()
        private set

    private val _cambios = MutableStateFlow(0)
    /** Cambia cada vez que se vuelven a cargar: las pantallas abiertas tienen que pedir de nuevo su fuente. */
    val cambios: StateFlow<Int> = _cambios

    val fuentes: List<Fuente> get() = instaladas.filter { it.cargada }.flatMap { it.fuentes }

    /** Carpeta donde el usuario pone sus extensiones. */
    val carpetaUsuario: File get() = File(Datos.carpeta, "extensiones").apply { mkdirs() }

    /** Las que vienen con la app, en versiones más nuevas. */
    internal val carpetaBajadas: File get() = File(Datos.carpeta, "extensiones-nyanime")
    private const val CLAVE_BAJADAS = "extensiones_bajadas"

    /** Solo se cargan las que bajó la app: las que tienen anotada esta huella. */
    internal fun anotarBajada(paquete: String, huella: String) =
        Ajustes.poner(CLAVE_BAJADAS, Ajustes.objeto(CLAVE_BAJADAS).put(paquete, huella))

    /** Las bajadas que sirven: las que nadie tocó y son más nuevas que las de la app. Borra las demás. */
    private fun bajadas(incluidas: List<File>): List<File> {
        fun datos(f: File) = runCatching { JarFile(f).use { it.manifest?.mainAttributes } }.getOrNull()
        val deLaApp = incluidas.mapNotNull { f -> datos(f)?.let { it.getValue("NyAnime-Paquete") to it.getValue("NyAnime-Version") } }.toMap()
        val huellas = Ajustes.objeto(CLAVE_BAJADAS)
        return carpetaBajadas.listFiles { f -> f.extension.equals("jar", true) }.orEmpty().filter { f ->
            val a = datos(f)
            val paquete = a?.getValue("NyAnime-Paquete")
            val sirve = paquete != null && huellas.optString(paquete) == sha256(f) &&
                Version.esMasNueva(a.getValue("NyAnime-Version").orEmpty(), deLaApp[paquete] ?: return@filter false)
            if (!sirve) f.delete()
            sirve
        }
    }

    /** Carpeta con las extensiones que trae la app (la arma Compose al empaquetar o al correr). */
    private val carpetaIncluidas: File?
        get() = System.getProperty("compose.application.resources.dir")?.let { File(it, "extensiones") }
            ?: System.getProperty("nyanime.extensiones")?.let { File(it) }

    private val cargadores = mutableListOf<URLClassLoader>()

    @Synchronized
    fun cargar(soltarAnteriores: Boolean = true): List<ExtensionInstalada> {
        // Al actualizar con la app abierta, lo que se está viendo o bajando sigue con la extensión anterior
        if (soltarAnteriores) {
            cargadores.forEach { runCatching { it.close() } }
            cargadores.clear()
        }

        val delUsuario = carpetaUsuario.listFiles { f -> f.extension.equals("jar", true) }.orEmpty().toList()
        val incluidas = carpetaIncluidas?.listFiles { f -> f.extension.equals("jar", true) }.orEmpty().toList()

        val usadas = mutableSetOf<String>()
        val paquetes = mutableSetOf<String>()
        val resultado = mutableListOf<ExtensionInstalada>()
        val delUsuarioPaquetes = delUsuario.mapNotNull { f -> runCatching { JarFile(f).use { it.manifest?.mainAttributes?.getValue("NyAnime-Paquete") } }.getOrNull() }
        val nuevas = bajadas(incluidas).mapNotNull { f ->
            val probadas = mutableSetOf<String>()
            val ext = try { leer(f, true, probadas, mutableSetOf()) } catch (e: Throwable) { Log.e(TAG, "La actualización ${f.name} no sirve", e); null }
            if (ext == null || !ext.cargada) { Log.w(TAG, "Se sigue con la extensión que trajo la app en lugar de ${f.name}"); null }
            else if (ext.paquete in delUsuarioPaquetes) null
            else ext.copy(actualizada = true)
        }
        nuevas.forEach { e -> paquetes += e.paquete; usadas += e.fuentes.map { it.id }; resultado += e }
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
        _cambios.update { it + 1 }
        return instaladas
    }

    private fun leer(archivo: File, incluida: Boolean, usadas: MutableSet<String>, paquetes: MutableSet<String>): ExtensionInstalada? {
        val atributos = JarFile(archivo).use { it.manifest?.mainAttributes }
            ?: error(tr("El .jar no tiene manifiesto: no es una extensión de NyAnime"))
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
            return base.copy(error = tr("Hecha para la API {0}; esta versión de NyAnime usa la API {1}", versionApi, ApiFuentes.VERSION))
        if (clases.isEmpty()) return base.copy(error = tr("Falta NyAnime-Clase en el manifiesto"))

        // El cargador usa la app como padre: Fuente, Jsoup, org.json y Kotlin salen de NyAnime
        val cargador = URLClassLoader(arrayOf(archivo.toURI().toURL()), Extensiones::class.java.classLoader)
        cargadores += cargador
        val fuentes = clases.flatMap { nombreClase ->
            when (val obj = instanciar(Class.forName(nombreClase, true, cargador))) {
                is Fuente -> listOf(obj)
                is FabricaFuentes -> obj.crear()
                else -> throw IllegalStateException(tr("{0} no implementa Fuente ni FabricaFuentes", nombreClase))
            }
        }.filter { f ->
            usadas.add(f.id).also { if (!it) Log.w(TAG, "Fuente ${f.id} de $paquete ignorada: ese id ya existe") }
        }
        if (fuentes.isEmpty()) return base.copy(error = tr("No trajo fuentes nuevas (¿id repetido?)"))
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
