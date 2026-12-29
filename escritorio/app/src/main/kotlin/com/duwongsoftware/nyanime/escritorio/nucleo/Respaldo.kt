package com.duwongsoftware.nyanime.escritorio.nucleo

import com.duwongsoftware.nyanime.idioma.tr
import android.util.Log
import com.duwongsoftware.nyanime.api.ResultadoBusqueda
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.text.Normalizer
import kotlin.concurrent.thread

/**
 * Copia de seguridad en un .json con el mismo formato que la app de Android (Utiles/RespaldoDatos.kt), para pasar
 * las cosas entre el celular y la PC: favoritos, avisos de episodios nuevos, historial con el minuto visto, episodios vistos y los vínculos
 * con AniList / MyAnimeList. No incluye las cuentas ni los ajustes de cada equipo.
 *
 * Importar SUMA lo del archivo a lo que ya hay: no borra nada.
 */
object Respaldo {
    private const val VERSION = 1
    private const val PREFS_VISTOS = "episodios_vistos"
    private const val PREFS_MINUTOS = "Actividades.ExoPlayerActivity"
    private const val PREFS_VINCULOS = "seguimiento_vinculos"
    /** Copia que se guarda sola antes de cada importación, por si hay que volver atrás. */
    const val ANTES_DE_IMPORTAR = "respaldo-antes-de-importar.json"

    // ------------------------------------------------------------ exportar

    fun exportar(): String {
        val favoritos = Biblioteca.favoritos()
        val historial = Biblioteca.historial().sortedBy { it.fecha }
        val vistos = Biblioteca.todosLosVistos()

        val raiz = JSONObject().put("app", "NyAnime").put("version", VERSION).put("fecha", System.currentTimeMillis())
        raiz.put("favoritos", JSONArray(favoritos.sortedBy { it.fecha }.map {
            JSONObject().put("name", it.titulo).put("url", it.urlAnime).put("img", it.imagen).put("isDone", true)
        }))
        raiz.put("historial", JSONArray(historial.map {
            // Sin el total (historial viejo) se pone uno más, para que Android ofrezca el siguiente
            val total = if (it.total > 0) it.total else it.numero + 1
            JSONObject().put("name", "${it.titulo} Capitulo ${it.numero}").put("url", it.urlEpisodio).put("NombreAnime", it.titulo)
                .put("CapAnime", "Capitulo ${it.numero}").put("CapMax", total.toString()).put("isDone", false)
        }))
        raiz.put("vistos", JSONArray())
        raiz.put("notificaciones", JSONArray(Avisos.lista.value.map {
            JSONObject().put("nombreAnime", it.titulo).put("animeUrl", it.urlAnime).put("ultimoEpisodio", it.ultimo)
        }))

        val prefs = JSONObject()
        fun valor(tipo: String, v: Any) = JSONObject().put("t", tipo).put("v", v)
        prefs.put(PREFS_VISTOS, JSONObject().also { o -> vistos.forEach { (url, n) -> o.put(url, valor("ss", JSONArray(n.sorted().map { it.toString() }))) } })
        prefs.put(PREFS_MINUTOS, JSONObject().also { o ->
            historial.filter { it.duracionMs > 0 }.forEach {
                // Android pone 0 cuando el episodio está terminado (faltan menos de 2 minutos)
                o.put(it.urlEpisodio, valor("l", if (it.posicionMs >= it.duracionMs - 120_000) 0L else maxOf(0L, it.posicionMs)))
                o.put(it.urlEpisodio + "_dur", valor("l", it.duracionMs))
            }
        })
        // "Último episodio visto" de la ficha: un archivo por anime, con el título limpio
        val titulos = (favoritos.map { it.urlAnime to it.titulo } + historial.map { it.urlAnime to it.titulo }).associate { clave(it.first) to (it.first to it.second) }
        vistos.forEach { (k, n) ->
            val (url, titulo) = titulos[k] ?: return@forEach
            val maximo = n.maxOrNull() ?: return@forEach
            if (titulo.isBlank()) return@forEach
            val nombre = titulo.replace(".", "").replace("//", " ").replace("/", " ")
            if (!prefs.has(nombre)) prefs.put(nombre, JSONObject().put(url, valor("i", maximo - 1)))
        }
        prefs.put(PREFS_VINCULOS, JSONObject().also { o -> Seguimiento.vinculos().forEach { (k, v) -> o.put(k, valor("s", v.toString())) } })
        raiz.put("preferencias", prefs)
        raiz.put("archivos", JSONObject())
        raiz.put("listas", MisListas.listas.exportar())

        // Lo propio de la PC, completo: Android no guarda la ficha ni la portada en su historial
        raiz.put("escritorio", JSONObject().put("historial", JSONArray(historial.map { it.aJson() })))
        return raiz.toString(1)
    }

    // ------------------------------------------------------------ importar

    class Leido(
        val favoritos: List<AnimeGuardado>,
        val historial: List<EntradaHistorial>,
        /** true si las fechas del historial son las verdaderas (respaldo hecho en una PC). */
        val fechasReales: Boolean,
        val vistos: Map<String, Set<Int>>,
        val vinculos: Map<String, JSONObject>,
        val avisos: List<AvisoAnime>,
        /** Animes del historial que no se pudieron pasar porque el archivo no trae el link de su ficha. */
        val sinFicha: Int
    )

    /** Importa y devuelve el resumen para mostrar. */
    fun importar(texto: String): String {
        var busquedas = 0
        val r = leer(texto) { nombre, url -> if (++busquedas > 30) null else buscarFicha(nombre, url) }
        Datos.guardarTexto(ANTES_DE_IMPORTAR, exportar())
        val s = Biblioteca.sumar(r.favoritos, r.historial, r.fechasReales, r.vistos)
        Seguimiento.sumarVinculos(r.vinculos)
        val avisos = Avisos.sumar(r.avisos)
        val enListas = runCatching { JSONObject(texto).optJSONObject("listas") }.getOrNull()?.let { MisListas.listas.sumar(it) } ?: 0
        completarPortadas()
        val extra = if (r.sinFicha > 0) tr(" Sin pasar: {0} del historial, porque el archivo no trae el link de su ficha.", r.sinFicha) else ""
        return tr("Listo. Favoritos nuevos: {0}. Animes actualizados en el historial: {1}. Animes con más episodios vistos: {2}. Avisos de episodios nuevos: {3}. Animes nuevos en tus listas: {4}.{5}", s.favoritos, s.historial, s.vistos, avisos, enListas, extra)
    }

    /** Último recurso para una web que no se conoce: buscar el anime en ella por su nombre exacto. */
    private fun buscarFicha(nombre: String, urlEpisodio: String): ResultadoBusqueda? = try {
        Fuentes.porUrl(urlEpisodio)?.buscar(nombre)?.firstOrNull { normal(it.titulo) == normal(nombre) }
    } catch (e: Throwable) {
        Log.w("Respaldo", "No se pudo buscar $nombre: ${e.message}")
        null
    }

    /** Las portadas que el respaldo no traía se piden a la web, de a una y en segundo plano. */
    private fun completarPortadas() {
        val faltan = Biblioteca.historial().filter { it.imagen.isBlank() }.take(60)
        if (faltan.isEmpty()) return
        thread(isDaemon = true, name = "portadas") {
            for (e in faltan) {
                try {
                    Fuentes.paraFicha(e.urlAnime)?.ficha(e.urlAnime)?.imagen?.let { Biblioteca.ponerPortada(e.urlAnime, it) }
                } catch (t: Throwable) {
                    Log.w("Respaldo", "Sin portada para ${e.titulo}: ${t.message}")
                }
                Thread.sleep(500)
            }
        }
    }

    /**
     * La ficha de un anime a partir del link de un episodio, en las webs que tienen extensión. null si [url] no es de un episodio.
     *   jkanime.net/naruto/8  ·  animeav1.com/media/x/4  ·  latanime.org/ver/x-episodio-2  ·  henaojara.com/ver/x-5
     *   animeflv.or.at/2026/11/29/x-episodio-9
     */
    internal fun fichaDeEpisodio(url: String, numero: Int? = null): String? {
        val limpio = url.trim().substringBefore('?').substringBefore('#').trimEnd('/')
        val base = Regex("^https?://[^/]+").find(limpio)?.value ?: return null
        val ruta = limpio.removePrefix(base)
        if ("jkanime.net" in base) return Regex("^/([^/]+)/[^/]+$").find(ruta)?.let { "$base/${it.groupValues[1]}/" }
        Regex("^/media/([^/]+)/\\d+$").find(ruta)?.let { return "$base/media/${it.groupValues[1]}" }
        Regex("^/ver/([^/]+)-episodio-[\\d.]+$").find(ruta)?.let { return "$base/anime/${it.groupValues[1]}" }
        Regex("^/\\d{4}/\\d{2}/\\d{2}/([^/]+)-episodio-[\\d.]+$").find(ruta)?.let { return "$base/anime/${it.groupValues[1]}/" }
        // /ver/nombre-NÚMERO, a veces con un código detrás
        Regex("^/ver/([^/]+)-${numero ?: "\\d+"}(?:-[A-Za-z0-9]+)?$").find(ruta)?.let { return "$base/anime/${it.groupValues[1]}" }
        return null
    }

    fun leer(texto: String, buscar: (nombre: String, urlEpisodio: String) -> ResultadoBusqueda? = { _, _ -> null }): Leido {
        val raiz = runCatching { JSONObject(texto) }.getOrElse { throw IllegalArgumentException(tr("el archivo no se puede leer")) }
        require(raiz.optString("app") == "NyAnime") { "este archivo no es un respaldo de NyAnime" }
        val fecha = raiz.optLong("fecha").takeIf { it > 0 } ?: System.currentTimeMillis()
        val prefs = raiz.optJSONObject("preferencias") ?: JSONObject()

        val favoritosJson = objetos(raiz.optJSONArray("favoritos")).filter { it.optString("url").isNotBlank() }
        val favoritos = favoritosJson.mapIndexed { i, o ->
            val url = o.optString("url")
            AnimeGuardado(url, o.optString("name"), o.optString("img"), Fuentes.porUrl(url)?.id ?: "", fecha - (favoritosJson.size - i) * 1000L)
        }

        // Episodios vistos: el formato nuevo, y el viejo ("último visto", empieza en 0) para los que no se volvieron a abrir
        val vistos = mutableMapOf<String, Set<Int>>()
        prefs.optJSONObject(PREFS_VISTOS)?.let { o ->
            for (url in o.keySet()) {
                val a = o.optJSONObject(url)?.optJSONArray("v") ?: continue
                val n = (0 until a.length()).mapNotNull { a.optString(it).toIntOrNull() }.toSet()
                if (n.isNotEmpty()) vistos[clave(url)] = n
            }
        }
        val porNombre = mutableMapOf<String, String>()
        val conocidas = mutableListOf<String>()
        val nuevos = prefs.optJSONObject(PREFS_VISTOS)?.keySet().orEmpty().map { clave(it) }.toSet()
        for (nombre in prefs.keySet()) {
            val o = prefs.optJSONObject(nombre) ?: continue
            for (url in o.keySet()) {
                val v = o.optJSONObject(url) ?: continue
                if (!url.startsWith("http") || v.optString("t") != "i") continue
                conocidas += url
                porNombre.putIfAbsent(normal(nombre), url)
                val ultimo = v.optInt("v", -1)
                if (ultimo >= 0 && clave(url) !in nuevos) vistos[clave(url)] = (1..ultimo + 1).toSet()
            }
        }

        val propio = raiz.optJSONObject("escritorio")?.optJSONArray("historial")
        var sinFicha = 0
        val historial = if (propio != null) objetos(propio).map { entradaDe(it) }.filter { it.urlAnime.isNotBlank() && it.urlEpisodio.isNotBlank() } else {
            // El historial de Android solo trae el link del episodio: la ficha y la portada se buscan en el resto del archivo
            val imagenes = mutableMapOf<String, String>()
            val fichas = mutableMapOf<String, String>()
            fun anotar(link: String, nombre: String, imagen: String) {
                if (!link.startsWith("http")) return
                val url = fichaDeEpisodio(link) ?: link // el perfil a veces guarda el link de un episodio
                fichas.putIfAbsent(slug(url), url)
                if (nombre.isNotBlank()) porNombre.putIfAbsent(normal(nombre), url)
                if (imagen.isNotBlank()) imagenes.putIfAbsent(clave(url), imagen)
            }
            favoritos.forEach { anotar(it.urlAnime, it.titulo, it.imagen) }
            perfil(raiz).forEach { anotar(it.optString("url"), it.optString("titulo"), it.optString("imagen")) }
            (nuevos.toList() + conocidas).forEach { anotar(it, "", "") }

            val minutos = prefs.optJSONObject(PREFS_MINUTOS) ?: JSONObject()
            fun minuto(k: String) = minutos.optJSONObject(k)?.optLong("v") ?: 0L
            // Viene del más viejo al más nuevo y con un registro por episodio: queda el último de cada anime
            val ultimos = LinkedHashMap<String, JSONObject>()
            for (h in objetos(raiz.optJSONArray("historial"))) {
                val url = h.optString("url")
                if (!url.startsWith("http")) continue
                val k = slug(url)
                ultimos.remove(k)
                ultimos[k] = h
            }
            val lista = ultimos.entries.toList()
            lista.mapIndexedNotNull { i, (k, h) ->
                val url = h.optString("url")
                val numero = Regex("\\d+").find(h.optString("CapAnime"))?.value?.toIntOrNull()
                    ?: Regex("\\d+").findAll(h.optString("name")).lastOrNull()?.value?.toIntOrNull() ?: return@mapIndexedNotNull null
                val nombre = h.optString("NombreAnime").ifBlank { h.optString("name").replace(Regex("\\s*(capitulo|episodio)?\\s*\\d+\\s*$", RegexOption.IGNORE_CASE), "") }
                val armada = fichaDeEpisodio(url, numero)
                val ficha = (if ("jkanime.net/" in url) "https://jkanime.net/$k/" else null)
                    ?: fichas[k] ?: armada?.let { a -> fichas[slug(a)] ?: a } ?: porNombre[normal(nombre)]
                    ?: buscar(nombre, url)?.let { r -> anotar(r.urlAnime, nombre, r.imagen); r.urlAnime }
                if (ficha == null) { sinFicha++; return@mapIndexedNotNull null }
                val duracion = minuto(url + "_dur")
                val visto = minuto(url)
                EntradaHistorial(ficha, nombre, imagenes[clave(ficha)].orEmpty(), url, numero,
                    posicionMs = if (visto == 0L && duracion > 0) duracion else visto, // 0 con duración = terminado
                    duracionMs = duracion, fecha = fecha - (lista.size - i) * 60_000L, total = h.optString("CapMax").toIntOrNull() ?: 0)
            }
        }

        val vinculos = mutableMapOf<String, JSONObject>()
        prefs.optJSONObject(PREFS_VINCULOS)?.let { o ->
            for (k in o.keySet()) {
                if (k.startsWith("enviado|")) continue
                val v = runCatching { JSONObject(o.getJSONObject(k).getString("v")) }.getOrNull() ?: continue
                if (v.optLong("id") > 0) vinculos[k] = v
            }
        }
        // Android no guarda la portada del aviso: se busca en lo demás
        val portadas = (favoritos.map { it.urlAnime to it.imagen } + historial.map { it.urlAnime to it.imagen }).filter { it.second.isNotBlank() }.associate { clave(it.first) to it.second }
        val avisos = objetos(raiz.optJSONArray("notificaciones")).filter { it.optString("animeUrl").isNotBlank() }.map {
            AvisoAnime(it.optString("animeUrl"), it.optString("nombreAnime"), portadas[clave(it.optString("animeUrl"))].orEmpty(), it.optInt("ultimoEpisodio"))
        }
        return Leido(favoritos, historial, propio != null, vistos, vinculos, avisos, sinFicha)
    }

    /** Las entradas de perfil_usuario.json (gustos de Android), que traen el link de la ficha y la portada. */
    private fun perfil(raiz: JSONObject): List<JSONObject> {
        val texto = raiz.optJSONObject("archivos")?.optString("perfil_usuario.json").orEmpty()
        if (texto.isBlank()) return emptyList()
        fun juntar(v: Any?): List<JSONObject> = when (v) {
            is JSONArray -> (0 until v.length()).flatMap { juntar(v.opt(it)) }
            is JSONObject -> if (v.has("url")) listOf(v) else v.keySet().flatMap { juntar(v.opt(it)) }
            else -> emptyList()
        }
        return runCatching { juntar(if (texto.trimStart().startsWith("[")) JSONArray(texto) else JSONObject(texto)) }.getOrDefault(emptyList())
    }

    private fun objetos(a: JSONArray?): List<JSONObject> = if (a == null) emptyList() else (0 until a.length()).mapNotNull { a.optJSONObject(it) }
    private fun clave(url: String) = url.trim().trimEnd('/')
    private fun normal(s: String) = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").replace(Regex("[^\\p{L}\\p{N}]+"), "")

    /** Igual que IndiceAnimes.slugDe de Android: el mismo valor para la ficha y para los episodios de un anime. */
    internal fun slug(url: String): String {
        if ("jkanime.net/" in url) return url.substringAfter("jkanime.net/").trim('/').substringBefore('/')
        val web = runCatching { URI(url.trim()).host.orEmpty().removePrefix("www.") }.getOrDefault("")
        if (web.isEmpty()) return url
        val ultimo = url.substringAfter(web).substringBefore('?').split('/').lastOrNull { it.isNotBlank() && it.toIntOrNull() == null } ?: return url
        return "$web:" + ultimo.replace(Regex("-(episodio|capitulo|cap|ep)-?\\d+$", RegexOption.IGNORE_CASE), "")
    }
}

internal fun EntradaHistorial.aJson(): JSONObject = JSONObject().put("url", urlAnime).put("titulo", titulo).put("imagen", imagen)
    .put("episodio", urlEpisodio).put("numero", numero).put("posicion", posicionMs)
    .put("duracion", duracionMs).put("fecha", fecha).put("total", total)

internal fun entradaDe(o: JSONObject) = EntradaHistorial(
    o.optString("url"), o.optString("titulo"), o.optString("imagen"), o.optString("episodio"),
    o.optInt("numero"), o.optLong("posicion"), o.optLong("duracion"), o.optLong("fecha"), o.optInt("total")
)
