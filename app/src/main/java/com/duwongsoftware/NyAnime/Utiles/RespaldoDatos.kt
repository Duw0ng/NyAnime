package com.duwongsoftware.NyAnime.Utiles

import android.content.Context
import android.net.Uri
import android.util.Log
import com.duwongsoftware.NyAnime.Clases.Persistencia.Favoritos.FavoritosEntity
import com.duwongsoftware.NyAnime.Clases.Persistencia.Historial.HistorialEntity
import com.duwongsoftware.NyAnime.Clases.Persistencia.Notificaciones.AnimeNewEpisodeDatabase
import com.duwongsoftware.NyAnime.Clases.Persistencia.Notificaciones.AnimeNewEpisodeEntity
import com.duwongsoftware.NyAnime.Clases.Persistencia.YaVistos.YaVistoEntity
import com.duwongsoftware.NyAnime.inicio.RoomInicio
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Respaldo de los datos del usuario en un archivo .json que se puede guardar donde quiera
 * (Drive, Descargas, otro celular...):
 *  - Favoritos, Historial, Ya vistos y animes con notificación de episodio nuevo
 *  - Minuto visto de cada episodio, último capítulo visto por anime, ajustes y gustos
 *    (todas las preferencias propias de la app)
 *  - Perfil de recomendaciones
 *
 * Importar SUMA lo del archivo a lo que ya hay: no borra nada y no duplica.
 * Llamar siempre desde un hilo de fondo (usa Room y archivos).
 */
object RespaldoDatos {

    private const val TAG = "RespaldoDatos"
    private const val VERSION = 1
    private val ARCHIVOS_EXTRA = listOf("perfil_usuario.json")

    data class Resumen(val favoritos: Int, val historial: Int, val vistos: Int, val notificaciones: Int, val preferencias: Int) {
        fun texto() = "$favoritos favoritos, $historial del historial, $vistos ya vistos, " +
            "$notificaciones avisos de episodios y $preferencias grupos de ajustes/progreso"
    }

    // ------------------------------------------------------------------ exportar

    fun exportar(context: Context, destino: Uri): Resumen {
        val ctx = context.applicationContext
        val raiz = JSONObject().put("app", "NyAnime").put("version", VERSION).put("fecha", System.currentTimeMillis())

        val favoritos = RoomInicio.database.FavoritosDao().getAllTasks()
        raiz.put("favoritos", JSONArray().apply {
            favoritos.forEach { put(JSONObject().put("name", it.name).put("url", it.url).put("img", it.img).put("isDone", it.isDone)) }
        })

        val historial = RoomInicio.database_historial.HistorialDao().getAllTasks().sortedBy { it.id }
        raiz.put("historial", JSONArray().apply {
            historial.forEach {
                put(JSONObject().put("name", it.name).put("url", it.url).put("NombreAnime", it.NombreAnime)
                    .put("CapAnime", it.CapAnime).put("CapMax", it.CapMax).put("isDone", it.isDone))
            }
        })

        val vistos = RoomInicio.database_viewed.YaVistoDao().getAllTasks()
        raiz.put("vistos", JSONArray().apply {
            vistos.forEach {
                put(JSONObject().put("name", it.name).put("url", it.url).put("img", it.img)
                    .put("YaVisto", it.YaVisto).put("isDone", it.isDone))
            }
        })

        val avisos = AnimeNewEpisodeDatabase.getInstance(ctx).animeDao().getAllAnime()
        raiz.put("notificaciones", JSONArray().apply {
            avisos.forEach {
                put(JSONObject().put("nombreAnime", it.nombreAnime).put("animeUrl", it.animeUrl).put("ultimoEpisodio", it.ultimoEpisodio))
            }
        })

        val prefs = JSONObject()
        for (nombre in nombresDePreferencias(ctx)) {
            val valores = JSONObject()
            for ((clave, valor) in ctx.getSharedPreferences(nombre, Context.MODE_PRIVATE).all) {
                val v = when (valor) {
                    is Boolean -> JSONObject().put("t", "b").put("v", valor)
                    is Int -> JSONObject().put("t", "i").put("v", valor)
                    is Long -> JSONObject().put("t", "l").put("v", valor)
                    is Float -> JSONObject().put("t", "f").put("v", valor.toDouble())
                    is String -> JSONObject().put("t", "s").put("v", valor)
                    is Set<*> -> JSONObject().put("t", "ss").put("v", JSONArray(valor.map { it.toString() }))
                    else -> null
                }
                if (v != null) valores.put(clave, v)
            }
            if (valores.length() > 0) prefs.put(nombre, valores)
        }
        raiz.put("preferencias", prefs)

        val archivos = JSONObject()
        for (n in ARCHIVOS_EXTRA) {
            val f = File(ctx.filesDir, n)
            if (f.exists()) archivos.put(n, f.readText())
        }
        raiz.put("archivos", archivos)

        ctx.contentResolver.openOutputStream(destino, "wt")?.use { it.write(raiz.toString(1).toByteArray(Charsets.UTF_8)) }
            ?: throw IllegalStateException("No se pudo escribir el archivo")

        return Resumen(favoritos.size, historial.size, vistos.size, avisos.size, prefs.length())
    }

    // ------------------------------------------------------------------ importar

    fun importar(context: Context, origen: Uri): Resumen {
        val ctx = context.applicationContext
        val texto = ctx.contentResolver.openInputStream(origen)?.use { it.readBytes().toString(Charsets.UTF_8) }
            ?: throw IllegalStateException("No se pudo leer el archivo")
        val raiz = JSONObject(texto)
        require(raiz.optString("app") == "NyAnime") { "Este archivo no es un respaldo de NyAnime" }

        // Favoritos: se agrega si no estaba (mismo link)
        val daoFav = RoomInicio.database.FavoritosDao()
        val favActuales = daoFav.getAllTasks().map { it.url }.toMutableSet()
        var nFav = 0
        raiz.optJSONArray("favoritos")?.objetos()?.forEach { o ->
            val url = o.optString("url")
            if (url.isNotEmpty() && favActuales.add(url)) {
                daoFav.addTask(FavoritosEntity(name = o.optString("name"), url = url, img = o.optString("img"), isDone = o.optBoolean("isDone", true)))
                nFav++
            }
        }

        // Historial: en el mismo orden, sin repetir entradas idénticas
        val daoHist = RoomInicio.database_historial.HistorialDao()
        val histActual = daoHist.getAllTasks().map { it.name + "|" + it.url }.toMutableSet()
        var nHist = 0
        raiz.optJSONArray("historial")?.objetos()?.forEach { o ->
            val clave = o.optString("name") + "|" + o.optString("url")
            if (histActual.add(clave)) {
                daoHist.addTask(HistorialEntity(name = o.optString("name"), url = o.optString("url"),
                    NombreAnime = o.optString("NombreAnime"), CapAnime = o.optString("CapAnime"),
                    CapMax = o.optString("CapMax"), isDone = o.optBoolean("isDone", false)))
                nHist++
            }
        }

        // Ya vistos: si el anime ya estaba, se queda con el número de vistas más alto
        val daoVistos = RoomInicio.database_viewed.YaVistoDao()
        var nVistos = 0
        raiz.optJSONArray("vistos")?.objetos()?.forEach { o ->
            val nombre = o.optString("name")
            if (nombre.isEmpty()) return@forEach
            val veces = o.optInt("YaVisto", 1)
            if (daoVistos.count(nombre) == 0) {
                daoVistos.addTask(YaVistoEntity(name = nombre, url = o.optString("url"), img = o.optString("img"),
                    YaVisto = veces, isDone = o.optBoolean("isDone", true)))
                nVistos++
            } else if (veces > daoVistos.Vistos(nombre)) {
                daoVistos.update(veces, nombre)
            }
        }

        // Avisos de episodio nuevo
        val daoAvisos = AnimeNewEpisodeDatabase.getInstance(ctx).animeDao()
        val avisosActuales = daoAvisos.getAllAnime().map { it.animeUrl }.toMutableSet()
        var nAvisos = 0
        raiz.optJSONArray("notificaciones")?.objetos()?.forEach { o ->
            val url = o.optString("animeUrl")
            if (url.isNotEmpty() && avisosActuales.add(url)) {
                daoAvisos.insertAnime(AnimeNewEpisodeEntity(nombreAnime = o.optString("nombreAnime"),
                    animeUrl = url, ultimoEpisodio = o.optInt("ultimoEpisodio")))
                nAvisos++
            }
        }

        // Preferencias: se combinan. Para el minuto visto se queda el mayor (no pisa lo que viste en este celular)
        val prefs = raiz.optJSONObject("preferencias") ?: JSONObject()
        var nPrefs = 0
        for (nombre in prefs.claves()) {
            val valores = prefs.getJSONObject(nombre)
            val sp = ctx.getSharedPreferences(nombre, Context.MODE_PRIVATE)
            val editor = sp.edit()
            // Ajustes: se copian tal cual. Progreso (minutos, último capítulo visto): gana el más avanzado
            val combinar = nombre != "Configuracion General"
            for (clave in valores.claves()) {
                val o = valores.getJSONObject(clave)
                when (o.optString("t")) {
                    "b" -> editor.putBoolean(clave, o.getBoolean("v"))
                    "i" -> editor.putInt(clave, if (combinar && sp.all[clave] is Int) maxOf(o.getInt("v"), sp.getInt(clave, 0)) else o.getInt("v"))
                    "l" -> editor.putLong(clave, if (combinar && sp.all[clave] is Long) maxOf(o.getLong("v"), sp.getLong(clave, 0L)) else o.getLong("v"))
                    "f" -> editor.putFloat(clave, o.getDouble("v").toFloat())
                    "s" -> editor.putString(clave, o.getString("v"))
                    "ss" -> editor.putStringSet(clave, o.getJSONArray("v").let { a -> (0 until a.length()).map { a.getString(it) }.toSet() })
                }
            }
            editor.apply()
            nPrefs++
        }

        // Archivos (perfil de recomendaciones): solo si en este celular todavía no hay uno
        raiz.optJSONObject("archivos")?.let { a ->
            for (n in a.claves()) {
                if (n !in ARCHIVOS_EXTRA) continue
                val f = File(ctx.filesDir, n)
                if (!f.exists()) f.writeText(a.getString(n))
            }
        }

        Log.i(TAG, "Importado: $nFav favoritos, $nHist historial, $nVistos vistos, $nAvisos avisos, $nPrefs preferencias")
        return Resumen(nFav, nHist, nVistos, nAvisos, nPrefs)
    }

    // ------------------------------------------------------------------ util

    /** Todas las preferencias propias de la app (las de librerías como WorkManager o anuncios quedan afuera). */
    private fun nombresDePreferencias(ctx: Context): List<String> {
        val carpeta = File(ctx.applicationInfo.dataDir, "shared_prefs")
        return carpeta.listFiles()?.map { it.name.removeSuffix(".xml") }?.filter { n ->
            !n.startsWith("androidx.") && !n.startsWith("com.google") && !n.startsWith("WebView") &&
                !n.contains("admob", ignoreCase = true) && !n.startsWith("_") && !n.startsWith("FirebaseHeartBeat") &&
                n != "saltos_opening"
        } ?: emptyList()
    }

    private fun JSONArray.objetos(): List<JSONObject> = (0 until length()).mapNotNull { optJSONObject(it) }

    /** En Android, JSONObject.keys() no tiene tipo: se convierte a lista de String. */
    private fun JSONObject.claves(): List<String> = keys().asSequence().map { it.toString() }.toList()
}
