package com.duwongsoftware.nyanime.escritorio.nucleo

import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Dónde guarda NyAnime sus cosas en la PC:
 *  - Windows: %APPDATA%\NyAnime
 *  - Linux/macOS: ~/.nyanime
 */
object Datos {
    val carpeta: File by lazy {
        val appData = System.getenv("APPDATA")
        val dir = if (!appData.isNullOrBlank()) File(appData, "NyAnime")
        else File(System.getProperty("user.home"), ".nyanime")
        dir.apply { mkdirs() }
    }

    fun archivo(nombre: String) = File(carpeta, nombre)

    /** Escribe primero a un temporal y después lo reemplaza, para no dejar archivos cortados si se cierra la app. */
    @Synchronized
    fun guardarTexto(nombre: String, texto: String) {
        val destino = archivo(nombre)
        val tmp = File(carpeta, "$nombre.tmp")
        tmp.writeText(texto, Charsets.UTF_8)
        if (!tmp.renameTo(destino)) {
            destino.delete()
            tmp.renameTo(destino)
        }
    }

    fun leerTexto(nombre: String): String? =
        archivo(nombre).takeIf { it.exists() }?.runCatching { readText(Charsets.UTF_8) }?.getOrNull()

    fun leerObjeto(nombre: String): JSONObject =
        leerTexto(nombre)?.let { runCatching { JSONObject(it) }.getOrNull() } ?: JSONObject()

    fun leerLista(nombre: String): JSONArray =
        leerTexto(nombre)?.let { runCatching { JSONArray(it) }.getOrNull() } ?: JSONArray()

    /** Guarda el registro de la app (lo que antes salía en Logcat) en nyanime.log. */
    fun activarRegistro(copia: File? = null) {
        val log = archivo("nyanime.log")
        copia?.delete()
        if (log.length() > 2_000_000) log.delete()
        val anterior = Log.salida
        Log.salida = { nivel, tag, mensaje, error ->
            anterior(nivel, tag, mensaje, error)
            runCatching {
                synchronized(this) {
                    val linea = "${java.time.LocalDateTime.now().toString().take(19)} $nivel/$tag: $mensaje" +
                        (error?.let { "\n" + it.stackTraceToString() } ?: "") + "\n"
                    log.appendText(linea)
                    copia?.appendText(linea)
                }
            }
        }
    }
}

/** Preferencias simples (lo que en Android eran SharedPreferences), en ajustes.json. */
object Ajustes {
    private const val ARCHIVO = "ajustes.json"
    private val datos: JSONObject by lazy { Datos.leerObjeto(ARCHIVO) }

    @Synchronized fun texto(clave: String, porDefecto: String? = null): String? =
        if (datos.has(clave)) datos.optString(clave) else porDefecto

    @Synchronized fun numero(clave: String, porDefecto: Long = 0): Long = datos.optLong(clave, porDefecto)

    @Synchronized fun booleano(clave: String, porDefecto: Boolean = false): Boolean = datos.optBoolean(clave, porDefecto)

    @Synchronized fun objeto(clave: String): JSONObject = datos.optJSONObject(clave) ?: JSONObject()

    @Synchronized fun poner(clave: String, valor: Any?) {
        if (valor == null) datos.remove(clave) else datos.put(clave, valor)
        Datos.guardarTexto(ARCHIVO, datos.toString(2))
    }
}
