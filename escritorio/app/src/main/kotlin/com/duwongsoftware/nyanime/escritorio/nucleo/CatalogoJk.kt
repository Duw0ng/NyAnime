package com.duwongsoftware.nyanime.escritorio.nucleo

import android.util.Log
import com.duwongsoftware.nyanime.api.Fuente
import com.duwongsoftware.nyanime.api.PaginaResultados
import com.duwongsoftware.nyanime.sugerir.Titulos
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import kotlin.concurrent.thread

/** Un anime del catálogo de JKAnime, con lo que hace falta para comparar. */
class AnimeJk(
    val id: Int, val titulo: String, val corto: String, val imagen: String, val url: String,
    val tipo: String, val estado: String, val sinopsis: String, val estudio: String
) {
    val claves: List<Titulos.Clave> by lazy { listOf(titulo, corto).filter { it.isNotBlank() }.map(Titulos::clave).distinct() }
}

/**
 * El catálogo completo de JKAnime con los géneros de cada anime: lo mismo que IndiceAnimes + IndiceGeneros en Android.
 *
 * Se baja solo si hace falta (JKAnime es la web elegida, o está activada la beta de recomendaciones en todas las webs),
 * de a una página y con pausas porque JKAnime bloquea (429) si se le pide todo junto. Guarda el avance: si se cierra la app,
 * sigue desde ahí. Después revisa las novedades una vez por día.
 */
object CatalogoJk {
    const val ID = "jkanime"
    const val CLAVE_BETA = "recomendaciones_todas_las_webs"
    private const val TAG = "CatalogoJk"
    private const val ANIMES = "catalogo_jkanime.json"
    private const val PARCIAL = "catalogo_jkanime_parcial.json"
    private const val GENEROS = "catalogo_jkanime_generos.json"
    private const val UN_DIA = 24L * 3_600_000
    private const val PAGINAS_POPULARES = 10

    /** Todo lo que necesita el recomendador, ya cargado. */
    class Catalogo(val animes: List<AnimeJk>, val porGenero: Map<String, Set<Int>>, val nombres: Map<String, String>, val ranking: Map<Int, Int>) {
        val generosDe: Map<Int, Set<String>> = HashMap<Int, MutableSet<String>>().also { m ->
            porGenero.forEach { (g, ids) -> ids.forEach { m.getOrPut(it) { HashSet() }.add(g) } }
        }
        private val porUrl = animes.associateBy { it.url.trim().trimEnd('/') }
        private val porTitulo = HashMap<Titulos.Clave, AnimeJk>().also { m -> animes.forEach { a -> a.claves.forEach { m.putIfAbsent(it, a) } } }
        private val porInicio = animes.flatMap { a -> a.claves.map { it to a } }.groupBy { it.first.junto.take(3) }

        /** El mismo anime en este catálogo, aunque [url] sea de otra web. */
        fun buscar(url: String, titulo: String): AnimeJk? {
            porUrl[url.trim().trimEnd('/')]?.let { return it }
            val c = Titulos.clave(titulo)
            return porTitulo[c] ?: porInicio[c.junto.take(3)]?.firstOrNull { Titulos.mismo(it.first, c) }?.second
        }
    }

    enum class Paso { NADA, SIN_EXTENSION, ANIMES, GENEROS, LISTO, CORTADO }
    data class Estado(val paso: Paso, val progreso: Int = 0, val cuantos: Int = 0)

    private val _estado = MutableStateFlow(Estado(Paso.NADA))
    val estado: StateFlow<Estado> get() = _estado
    /** null hasta que esté completo por primera vez. */
    @Volatile var catalogo: Catalogo? = null
        private set

    internal var pausaMs = 1700L
    private class YaNoHaceFalta : Exception()
    private val reloj = Object()
    @Volatile private var avisado = false

    val beta: Boolean get() = Ajustes.booleano(CLAVE_BETA, false)
    fun haceFalta() = beta || Fuentes.principal()?.id == ID

    fun iniciar() {
        thread(isDaemon = true, name = "catalogo-jkanime") {
            Thread.sleep(8_000)
            while (true) {
                avisado = false
                val salioBien = runCatching { if (haceFalta()) preparar() }.onFailure {
                    if (it is YaNoHaceFalta) _estado.value = Estado(Paso.NADA)
                    else {
                        Log.w(TAG, "Se cortó la descarga del catálogo", it)
                        _estado.value = Estado(if (catalogo != null) Paso.LISTO else Paso.CORTADO, _estado.value.progreso, catalogo?.animes?.size ?: 0)
                    }
                }.isSuccess
                synchronized(reloj) { if (!avisado) reloj.wait(if (salioBien) 6 * 3_600_000L else 10 * 60_000L) }
            }
        }
    }

    /** Cambió la web elegida o la opción: fijarse si ahora hace falta. */
    fun despertar() = synchronized(reloj) { avisado = true; reloj.notifyAll() }

    internal fun preparar() {
        var animes = leerAnimes(Datos.leerLista(ANIMES))
        val datos = Datos.leerObjeto(GENEROS)
        fun publicar() {
            if (animes.isEmpty() || datos.optLong("fecha") == 0L) return
            catalogo = armar(animes, datos)
        }
        if (catalogo == null) publicar()
        val yaEstaba = catalogo != null
        if (yaEstaba) _estado.value = Estado(Paso.LISTO, 100, animes.size)

        val f = Fuentes.porId(ID)
        if (f == null) { // lo que ya se bajó sirve igual
            if (!yaEstaba) _estado.value = Estado(Paso.SIN_EXTENSION)
            return
        }
        val ahora = System.currentTimeMillis()
        val edad = ahora - Datos.archivo(ANIMES).lastModified()
        val generosViejos = ahora - datos.optLong("fecha") > 30 * UN_DIA
        var cambio = false
        if (animes.isEmpty() || edad > 7 * UN_DIA) { animes = bajarAnimes(f, yaEstaba); cambio = true }
        else if (edad > UN_DIA) { animes = novedades(f, animes); cambio = true }
        if (cambio) Datos.guardarTexto(ANIMES, aJson(animes).toString())
        if (cambio && yaEstaba) publicar()

        if (generosViejos) { bajarGeneros(f, datos, yaEstaba); publicar() }
        _estado.value = Estado(Paso.LISTO, 100, animes.size)
    }

    private fun armar(animes: List<AnimeJk>, datos: JSONObject): Catalogo {
        fun ids(a: JSONArray?) = if (a == null) emptyList() else (0 until a.length()).map { a.optInt(it) }
        val g = datos.optJSONObject("generos") ?: JSONObject()
        val n = datos.optJSONObject("nombres") ?: JSONObject()
        val ranking = HashMap<Int, Int>()
        ids(datos.optJSONArray("populares")).forEachIndexed { i, id -> ranking.putIfAbsent(id, i) }
        return Catalogo(animes, g.keySet().associateWith { ids(g.optJSONArray(it)).toSet() }, n.keySet().associateWith { n.optString(it) }, ranking)
    }

    // ------------------------------------------------------------ descarga

    private fun pedir(f: Fuente, filtros: Map<String, String>, p: Int): PaginaResultados {
        var intentos = 0
        while (true) {
            if (!haceFalta()) throw YaNoHaceFalta()
            try {
                return f.directorio(filtros, p).also { Thread.sleep(pausaMs) }
            } catch (e: Exception) {
                intentos++
                val bloqueo = "429" in e.toString()
                if (intentos > (if (bloqueo) 6 else 3)) throw e
                Log.w(TAG, if (bloqueo) "JKAnime pidió frenar, esperando" else "Falló la página $p: ${e.message}")
                Thread.sleep(if (bloqueo) 30_000L * intentos else 3 * pausaMs * intentos)
            }
        }
    }

    private fun convertir(p: PaginaResultados) = p.animes.mapNotNull { r ->
        val id = r.idFuente.toIntOrNull() ?: return@mapNotNull null
        AnimeJk(id, r.titulo.trim(), r.tituloCorto.trim(), r.imagen, r.urlAnime, r.tipo, r.estado, r.sinopsis.replace(Regex("\\s+"), " ").take(500), r.estudio)
    }

    private fun bajarAnimes(f: Fuente, callado: Boolean): List<AnimeJk> {
        val lista = ArrayList<AnimeJk>()
        var p = 1
        // ¿Quedó una descarga a medias hace menos de 2 días?
        if (System.currentTimeMillis() - Datos.archivo(PARCIAL).lastModified() < 2 * UN_DIA) Datos.leerObjeto(PARCIAL).let { o ->
            val a = leerAnimes(o.optJSONArray("animes") ?: JSONArray())
            if (a.isNotEmpty()) { lista += a; p = o.optInt("siguiente", 1) }
        }
        var ultima = Int.MAX_VALUE
        while (p <= ultima) {
            val r = pedir(f, emptyMap(), p)
            ultima = r.ultimaPagina
            lista += convertir(r)
            // Los animes son más o menos un cuarto de todas las páginas; el resto son los géneros
            if (!callado) _estado.value = Estado(Paso.ANIMES, p * 25 / ultima.coerceAtLeast(1), lista.size)
            p++
            if (p % 5 == 0) Datos.guardarTexto(PARCIAL, JSONObject().put("siguiente", p).put("animes", aJson(lista)).toString())
        }
        if (lista.isEmpty()) error("El directorio de JKAnime vino vacío")
        Datos.archivo(PARCIAL).delete()
        return lista.distinctBy { it.id }
    }

    private fun novedades(f: Fuente, guardado: List<AnimeJk>): List<AnimeJk> {
        val ids = guardado.map { it.id }.toSet()
        val nuevos = ArrayList<AnimeJk>()
        for (p in 1..10) {
            val r = pedir(f, emptyMap(), p)
            val pagina = convertir(r)
            nuevos += pagina
            if (pagina.all { it.id in ids } || p >= r.ultimaPagina) break
        }
        return (nuevos + guardado).distinctBy { it.id }
    }

    /** El directorio no dice los géneros, pero deja filtrar: se recorre cada género y se anota qué animes tiene. */
    private fun bajarGeneros(f: Fuente, datos: JSONObject, callado: Boolean) {
        val lista = f.generos()
        if (lista.isEmpty()) error("JKAnime no dio sus géneros")
        // Lo nuevo se arma aparte: si es la renovación mensual, mientras tanto se siguen usando los datos anteriores
        val nuevo = datos.optJSONObject("bajando") ?: JSONObject().also { datos.put("bajando", it) }
        val hechos = nuevo.optJSONObject("generos") ?: JSONObject().also { nuevo.put("generos", it) }
        fun guardar() = Datos.guardarTexto(GENEROS, datos.toString())

        if (!nuevo.has("populares")) {
            val ids = JSONArray()
            for (p in 1..PAGINAS_POPULARES) {
                val r = pedir(f, mapOf("filtro" to "popularidad"), p)
                convertir(r).forEach { ids.put(it.id) }
                if (p >= r.ultimaPagina) break
            }
            nuevo.put("populares", ids)
            guardar()
        }
        lista.forEachIndexed { i, g ->
            if (hechos.has(g.id)) return@forEachIndexed
            // ¿Quedó a medias? se sigue desde esa página
            val pendiente = nuevo.optJSONObject("pendiente")?.takeIf { it.optString("clave") == g.id }
            val ids = pendiente?.optJSONArray("ids") ?: JSONArray()
            var p = pendiente?.optInt("pagina", 1) ?: 1
            var ultima = Int.MAX_VALUE
            while (p <= ultima) {
                val r = pedir(f, mapOf("genero" to g.id), p)
                ultima = r.ultimaPagina
                convertir(r).forEach { ids.put(it.id) }
                p++
                if (p % 5 == 0) { nuevo.put("pendiente", JSONObject().put("clave", g.id).put("pagina", p).put("ids", ids)); guardar() }
                if (!callado) _estado.value = Estado(Paso.GENEROS, 25 + ((i + (p - 1.0) / ultima.coerceAtLeast(1)) * 75 / lista.size).toInt().coerceAtMost(74), _estado.value.cuantos)
            }
            hechos.put(g.id, ids)
            nuevo.remove("pendiente")
            guardar()
        }
        datos.put("generos", hechos).put("populares", nuevo.getJSONArray("populares"))
            .put("nombres", JSONObject().also { n -> lista.forEach { n.put(it.id, it.nombre) } }).put("fecha", System.currentTimeMillis())
        datos.remove("bajando")
        guardar()
        Log.i(TAG, "Catálogo de JKAnime completo")
    }

    // ------------------------------------------------------------ guardado

    private fun aJson(l: List<AnimeJk>) = JSONArray(l.map {
        JSONObject().put("id", it.id).put("t", it.titulo).put("c", it.corto).put("i", it.imagen).put("u", it.url)
            .put("k", it.tipo).put("e", it.estado).put("s", it.sinopsis).put("d", it.estudio)
    })

    private fun leerAnimes(a: JSONArray) = (0 until a.length()).mapNotNull { a.optJSONObject(it) }.map {
        AnimeJk(it.optInt("id"), it.optString("t"), it.optString("c"), it.optString("i"), it.optString("u"),
            it.optString("k"), it.optString("e"), it.optString("s"), it.optString("d"))
    }
}
