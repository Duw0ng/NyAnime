package com.duwongsoftware.NyAnime.Utiles

import android.content.Context
import android.net.ConnectivityManager
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Géneros de TODOS los animes.
 *
 * El directorio de jkanime no dice los géneros de cada anime, pero sí deja filtrar por género.
 * Así que se recorre cada género (unas 520 páginas en total) y se anota qué animes tiene.
 * Con eso:
 *   - Explorar puede combinar texto + género/demografía/categoría al instante.
 *   - El recomendador sabe de qué géneros es cada anime.
 *
 * Se hace UNA vez, despacio (2 s entre páginas, para que jkanime no bloquee), en segundo plano,
 * SOLO con Wi-Fi, y guarda el avance para seguir si se corta. Se renueva cada 30 días.
 * Los animes nuevos que aparezcan en el medio toman sus géneros al abrir su ficha (PerfilUsuario).
 */
object IndiceGeneros {

    private const val TAG = "IndiceGeneros"
    private const val ARCHIVO = "indice_generos.json"
    private const val PAUSA = 2000L
    private const val UN_MES = 30L * 24 * 60 * 60 * 1000
    private const val PAGINAS_POPULARES = 10   // los 300 más populares, para ordenar y recomendar

    /** Claves que se recorren: géneros + la categoría donghua. */
    private val CLAVES: List<String> = Catalogo.GENEROS.map { it.first } + "cat:donghua"

    data class Estado(val completo: Boolean, val progreso: Int)

    private val alcance = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var trabajo: Job? = null

    // genero -> ids de animes con ese género
    @Volatile private var porGenero: Map<String, Set<Int>> = emptyMap()
    // id -> géneros (lo inverso, para el recomendador)
    @Volatile private var porAnime: Map<Int, Set<String>> = emptyMap()
    // id -> puesto de popularidad (0 = el más popular)
    @Volatile private var popularidad: Map<Int, Int> = emptyMap()
    @Volatile private var cargado = false

    private val _estado = MutableStateFlow(Estado(false, 0))
    val estado: StateFlow<Estado> = _estado

    fun idsDe(clave: String): Set<Int> = porGenero[if (clave == "donghua") "cat:donghua" else clave] ?: emptySet()
    fun generosDe(id: Int): Set<String> = porAnime[id] ?: emptySet()
    fun rankingPopularidad(): Map<Int, Int> = popularidad
    fun completo(): Boolean = _estado.value.completo

    /** ¿Explorar puede resolver este filtro con lo descargado? */
    fun cubre(clave: String): Boolean = porGenero.containsKey(if (clave == "donghua") "cat:donghua" else clave)

    /** Solo lee lo que ya estaba guardado (rápido, sin internet). */
    fun cargarGuardado(context: Context) {
        if (cargado) return
        val app = context.applicationContext
        alcance.launch {
            try { if (!cargado) publicar(leer(File(app.filesDir, ARCHIVO))) }
            catch (e: Exception) { Log.e(TAG, "No se pudieron leer los géneros", e) }
        }
    }

    /** Carga lo guardado y, si falta algo y hay Wi-Fi, sigue descargando. */
    fun preparar(context: Context) {
        val app = context.applicationContext
        if (trabajo?.isActive == true) return
        trabajo = alcance.launch {
            try {
                val archivo = File(app.filesDir, ARCHIVO)
                val datos = leer(archivo)
                publicar(datos)
                val viejo = System.currentTimeMillis() - datos.optLong("fecha", 0) > UN_MES
                if (datos.optBoolean("completo") && !viejo) return@launch
                if (!conWifi(app)) {
                    Log.i(TAG, "Sin Wi-Fi: los géneros se descargan después")
                    return@launch
                }
                if (datos.optBoolean("completo") && viejo) {
                    // Renovación mensual: se empieza de cero pero se siguen usando los datos viejos
                    datos.put("hechos", JSONObject()).put("completo", false).remove("pendiente")
                }
                descargar(archivo, datos)
            } catch (e: Exception) {
                Log.e(TAG, "No se pudieron preparar los géneros", e)
            }
        }
    }

    private suspend fun descargar(archivo: File, datos: JSONObject) {
        val hechos = datos.optJSONObject("hechos") ?: JSONObject().also { datos.put("hechos", it) }
        val generos = datos.optJSONObject("generos") ?: JSONObject().also { datos.put("generos", it) }

        // 1) Popularidad (pocas páginas, se hace primero porque sirve enseguida)
        if (!hechos.optBoolean("_popularidad")) {
            val ids = JSONArray()
            for (p in 1..PAGINAS_POPULARES) {
                val (lista, ultima) = IndiceAnimes.paginaFiltrada("filtro=popularidad&p=$p")
                lista.forEach { ids.put(it.id) }
                if (p >= ultima) break
                delay(PAUSA)
            }
            datos.put("populares", ids)
            hechos.put("_popularidad", true)
            guardar(archivo, datos); publicar(datos)
        }

        // 2) Cada género, página por página
        CLAVES.forEachIndexed { i, clave ->
            if (hechos.optBoolean(clave)) return@forEachIndexed
            val parametro = if (clave.startsWith("cat:")) "categoria=" + clave.removePrefix("cat:") else "genero=$clave"
            // ¿Quedó a medias? se sigue desde esa página
            val pendiente = datos.optJSONObject("pendiente")?.takeIf { it.optString("clave") == clave }
            val ids = pendiente?.optJSONArray("ids") ?: JSONArray()
            var p = pendiente?.optInt("pagina", 1) ?: 1
            var ultima = Int.MAX_VALUE
            while (p <= ultima) {
                val (lista, ultimaReal) = IndiceAnimes.paginaFiltrada("$parametro&p=$p")
                ultima = ultimaReal
                lista.forEach { ids.put(it.id) }
                p++
                if (p % 5 == 0) {
                    datos.put("pendiente", JSONObject().put("clave", clave).put("pagina", p).put("ids", ids))
                    guardar(archivo, datos)
                }
                delay(PAUSA)
            }
            generos.put(clave, ids)
            hechos.put(clave, true)
            datos.remove("pendiente")
            guardar(archivo, datos)
            publicar(datos, progreso = (i + 1) * 100 / CLAVES.size)
            Log.i(TAG, "Género $clave listo (${ids.length()} animes) ${(i + 1)}/${CLAVES.size}")
        }
        datos.put("completo", true).put("fecha", System.currentTimeMillis())
        guardar(archivo, datos)
        publicar(datos)
    }

    private fun publicar(datos: JSONObject, progreso: Int? = null) {
        val generos = datos.optJSONObject("generos") ?: JSONObject()
        val mapa = HashMap<String, Set<Int>>()
        val inverso = HashMap<Int, MutableSet<String>>()
        val claves = generos.keys()
        while (claves.hasNext()) {
            val clave: String = claves.next().toString()
            val arr = generos.getJSONArray(clave)
            val set = HashSet<Int>(arr.length() * 2)
            for (i in 0 until arr.length()) {
                val id = arr.getInt(i)
                set.add(id)
                if (!clave.startsWith("cat:")) inverso.getOrPut(id) { HashSet() }.add(clave)
            }
            mapa[clave] = set
        }
        val pop = HashMap<Int, Int>()
        datos.optJSONArray("populares")?.let { arr -> for (i in 0 until arr.length()) pop.putIfAbsent(arr.getInt(i), i) }
        porGenero = mapa
        porAnime = inverso
        popularidad = pop
        cargado = true
        val completo = datos.optBoolean("completo")
        val hechos = datos.optJSONObject("hechos")?.let { h -> CLAVES.count { h.optBoolean(it) } } ?: 0
        _estado.value = Estado(completo, progreso ?: if (completo) 100 else hechos * 100 / CLAVES.size)
    }

    private fun conWifi(context: Context): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        return cm.activeNetwork != null && !cm.isActiveNetworkMetered
    }

    private fun guardar(archivo: File, datos: JSONObject) {
        val temporal = File(archivo.parentFile, archivo.name + ".tmp")
        temporal.writeText(datos.toString())
        temporal.renameTo(archivo)
    }

    private fun leer(archivo: File): JSONObject = try {
        if (archivo.exists()) JSONObject(archivo.readText()) else JSONObject()
    } catch (e: Exception) {
        Log.e(TAG, "Archivo de géneros dañado, se empieza de nuevo", e)
        JSONObject()
    }
}
