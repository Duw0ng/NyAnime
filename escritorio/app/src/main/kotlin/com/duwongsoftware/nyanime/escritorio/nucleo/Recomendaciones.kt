package com.duwongsoftware.nyanime.escritorio.nucleo

import android.util.Log
import com.duwongsoftware.nyanime.api.Fuente
import com.duwongsoftware.nyanime.api.FuenteConFiltros
import com.duwongsoftware.nyanime.api.ResultadoBusqueda
import org.json.JSONArray
import org.json.JSONObject
import java.text.Normalizer
import kotlin.math.pow
import kotlin.math.sqrt

data class Recomendado(val anime: ResultadoBusqueda, val motivo: String)

/**
 * Recomendaciones a partir de lo que se vio y los favoritos. Todo se calcula en la PC. Hay dos formas:
 *
 * PRECISA: la de Android, sobre el catálogo completo de JKAnime ([CatalogoJk], [RecomendadorPreciso]). Se usa con JKAnime y,
 * si está activada la beta, con las demás webs: cada recomendado se busca por título en la web elegida y se muestran los que están.
 *
 * BÁSICA: mientras no esté ese catálogo. De cada anime que viste se toman los géneros de su ficha (lo reciente pesa más), y se le piden a la web los animes de tus géneros preferidos.
 * Suben los que coinciden en varios de tus géneros y los populares, y se sacan los que ya viste o marcaste "No me interesa".
 */
object Recomendaciones {
    private const val TAG = "Recomendaciones"
    private const val ARCHIVO = "gustos.json"
    private const val VALE_MS = 3 * 3_600_000L
    private const val VIDA_MEDIA_DIAS = 30.0
    private const val CANTIDAD = 20

    class Resultado(val paraVos: List<Recomendado>, val porqueViste: Pair<String, List<Recomendado>>?, val loMejorDe: Pair<String, List<Recomendado>>? = null)

    /** Un anime que se vio o está en favoritos, con cuánto pesa en los gustos. */
    data class Gusto(val url: String, val titulo: String, val peso: Double, val fecha: Long)
    private class Datos1(val generos: List<String>, val relacionados: List<ResultadoBusqueda>)

    private val datos: JSONObject by lazy { Datos.leerObjeto(ARCHIVO) }
    private val guardados = HashMap<String, Triple<Int, Long, Resultado>>()

    private fun clave(url: String) = url.trim().trimEnd('/')

    // ------------------------------------------------------------ lo que se sabe de cada anime

    /** Guarda los géneros de una ficha (lo llama la pantalla de la ficha, que ya los tiene). */
    @Synchronized fun anotar(url: String, generos: List<String>, relacionados: List<ResultadoBusqueda>) {
        if (generos.isEmpty() && relacionados.isEmpty()) return
        val fichas = datos.optJSONObject("fichas") ?: JSONObject().also { datos.put("fichas", it) }
        val nuevo = JSONObject().put("g", JSONArray(generos)).put("r", JSONArray(relacionados.take(12).map {
            JSONObject().put("t", it.titulo).put("u", it.urlAnime).put("i", it.imagen)
        }))
        if (fichas.optJSONObject(clave(url))?.toString() == nuevo.toString()) return
        fichas.put(clave(url), nuevo)
        Datos.guardarTexto(ARCHIVO, datos.toString())
    }

    @Synchronized private fun datosDe(url: String): Datos1? {
        val o = datos.optJSONObject("fichas")?.optJSONObject(clave(url)) ?: return null
        val g = o.optJSONArray("g") ?: JSONArray()
        val r = o.optJSONArray("r") ?: JSONArray()
        return Datos1((0 until g.length()).map { g.optString(it) },
            (0 until r.length()).mapNotNull { r.optJSONObject(it) }.map { ResultadoBusqueda(it.optString("t"), it.optString("u"), it.optString("i")) })
    }

    /** Los géneros de un anime, si se conocen sin usar la red (para las estadísticas). */
    fun generosDe(url: String, titulo: String): List<String> {
        val cat = CatalogoJk.catalogo
        val deJk = cat?.buscar(url, titulo)?.let { a -> cat.generosDe[a.id]?.mapNotNull { cat.nombres[it] } }.orEmpty()
        return deJk.ifEmpty { datosDe(url)?.generos.orEmpty() }
    }

    /** Los más populares de un género en [f] que no se vieron. Usa la red. */
    fun popularesDe(f: Fuente, nombre: String): List<Recomendado> {
        val fuera = conocidos(gustos(200))
        val lista = generosDeLaWeb(f)[genero(nombre)]?.second?.invoke().orEmpty()
        return lista.filter { clave(it.urlAnime) !in fuera && normal(it.titulo) !in fuera }.map { Recomendado(it, nombre) }
    }

    // ------------------------------------------------------------ "No me interesa"

    @Synchronized fun ocultar(a: ResultadoBusqueda) {
        val o = datos.optJSONObject("ocultos") ?: JSONObject().also { datos.put("ocultos", it) }
        o.put(clave(a.urlAnime), a.titulo)
        Datos.guardarTexto(ARCHIVO, datos.toString())
        guardados.clear()
    }

    @Synchronized private fun ocultos(): Set<String> =
        datos.optJSONObject("ocultos")?.let { o -> o.keySet().flatMap { listOf(it, normal(o.optString(it))) }.toSet() }.orEmpty()

    @Synchronized fun cuantosOcultos(): Int = datos.optJSONObject("ocultos")?.length() ?: 0

    @Synchronized fun mostrarOcultos() {
        datos.remove("ocultos")
        Datos.guardarTexto(ARCHIVO, datos.toString())
        guardados.clear()
    }

    // ------------------------------------------------------------ cálculo preciso

    /**
     * Las mejores que se pueda. Usa la red: llamar en segundo plano. Si hay que buscar muchos títulos en la web elegida,
     * mientras tanto entrega las básicas por [mientras].
     */
    fun calcular(f: Fuente, forzar: Boolean = false, mientras: (Resultado) -> Unit = {}): Resultado {
        val cat = CatalogoJk.catalogo
        if (cat == null || (f.id != CatalogoJk.ID && !CatalogoJk.beta)) return para(f, forzar)
        if (f.id != CatalogoJk.ID && Equivalencias.cuantas(f.id) < CANTIDAD) runCatching { para(f) }.onSuccess(mientras)
        return precisas(f, cat, forzar, mientras).takeIf { it.paraVos.size >= 4 } ?: para(f, forzar)
    }

    private fun precisas(f: Fuente, cat: CatalogoJk.Catalogo, forzar: Boolean, mientras: (Resultado) -> Unit): Resultado {
        val gustos = gustos(200)
        if (gustos.isEmpty()) return Resultado(emptyList(), null)
        val clave = "preciso:" + f.id
        val firma = gustos.map { it.url }.hashCode() * 31 + System.identityHashCode(cat)
        if (!forzar) synchronized(this) { guardados[clave] }?.let { (fi, t, r) -> if (fi == firma && System.currentTimeMillis() - t < VALE_MS) return r }

        val enCatalogo = gustos.associateWith { cat.buscar(it.url, it.titulo) }
        // De lo que JKAnime no tiene se usan los géneros de su propia ficha
        completarFichas(gustos.take(25).filter { enCatalogo[it] == null })
        val porNombre = cat.nombres.entries.associate { genero(it.value) to it.key }
        val senales = gustos.map { g ->
            val a = enCatalogo[g]
            val generos = a?.let { cat.generosDe[it.id] }?.ifEmpty { null } ?: datosDe(g.url)?.generos.orEmpty().mapNotNull { porNombre[genero(it)] }.toSet()
            RecomendadorPreciso.Senal(g.titulo, a, g.peso, generos, g.fecha)
        }.filter { it.peso > 0.01 }
        val fuera = conocidos(gustos)
        val vistos = enCatalogo.values.mapNotNull { it?.id }.toMutableSet()
        ocultosConTitulo().forEach { (url, titulo) -> cat.buscar(url, titulo)?.let { vistos += it.id } }
        cat.animes.forEach { if (clave(it.url) in fuera || normal(it.titulo) in fuera) vistos += it.id }

        val s = RecomendadorPreciso.calcular(cat, senales, vistos)
        val web = Equivalencias.Buscador(f)
        /** Se queda con los que están en la web elegida, sin repetir demasiado una saga. */
        fun disponibles(l: List<RecomendadorPreciso.Candidato>, cantidad: Int, porSaga: Int): List<Recomendado> {
            val sagas = HashMap<String, Int>()
            val salida = LinkedHashMap<String, Recomendado>()
            for (c in l) {
                if (salida.size >= cantidad) break
                val saga = RecomendadorPreciso.saga(c.anime)
                if ((sagas[saga] ?: 0) >= porSaga) continue
                val r = web.buscar(c.anime) ?: continue
                if (clave(r.urlAnime) in fuera || normal(r.titulo) in fuera || clave(r.urlAnime) in salida) continue
                sagas[saga] = (sagas[saga] ?: 0) + 1
                salida[clave(r.urlAnime)] = Recomendado(r, c.motivo)
            }
            return salida.values.toList()
        }
        val paraVos = disponibles(s.paraVos, CANTIDAD, 2)
        if (paraVos.size >= 4) mientras(Resultado(paraVos, null))
        val porque = s.porqueViste?.let { (t, l) -> t to disponibles(l, 15, 3) }?.takeIf { it.second.size >= 4 }
        val mejor = s.loMejorDe?.let { (t, l) -> t to disponibles(l, 15, 2) }?.takeIf { it.second.size >= 4 }
        web.guardar()
        return Resultado(paraVos, porque, mejor).also {
            // Si se cortó antes de terminar, la próxima vez sigue buscando los que faltan
            if (!web.incompleto) synchronized(this) { guardados[clave] = Triple(firma, System.currentTimeMillis(), it) }
        }
    }

    @Synchronized private fun ocultosConTitulo(): List<Pair<String, String>> =
        datos.optJSONObject("ocultos")?.let { o -> o.keySet().map { it to o.optString(it) } }.orEmpty()

    // ------------------------------------------------------------ cálculo básico

    /** Usa la red: llamar en segundo plano. Se guarda unas horas mientras no cambie lo que se vio. */
    fun para(f: Fuente, forzar: Boolean = false): Resultado {
        val gustos = gustos()
        if (gustos.isEmpty()) return Resultado(emptyList(), null)
        val firma = gustos.map { it.url }.hashCode()
        if (!forzar) synchronized(this) { guardados[f.id] }?.let { (fi, t, r) -> if (fi == firma && System.currentTimeMillis() - t < VALE_MS) return r }

        completarFichas(gustos)
        val conGeneros = gustos.map { it to datosDe(it.url)?.generos.orEmpty().map(::genero).filter { g -> g.isNotEmpty() }.toSet() }
        val perfil = perfil(conGeneros)
        val opciones = runCatching { generosDeLaWeb(f) }.onFailure { Log.w(TAG, "Sin géneros en ${f.nombre}: ${it.message}") }.getOrDefault(emptyMap())
        val preferidos = perfil.entries.sortedByDescending { it.value }.map { it.key }.filter { it in opciones && it != "hentai" }.take(5)

        val listas = preferidos.associateWith { g ->
            runCatching { opciones.getValue(g).second() }.onFailure { Log.w(TAG, "No se pudo pedir ${opciones.getValue(g).first}: ${it.message}") }.getOrDefault(emptyList())
        }
        val populares = runCatching { f.populares(1) }.getOrDefault(emptyList())
        val fuera = conocidos(gustos)
        val nombres = opciones.mapValues { it.value.first }
        val paraVos = elegir(listas, populares, perfil, fuera, nombres)

        // "Porque viste X": lo último que se vio, con sus relacionados y lo que más se le parece
        val base = conGeneros.filter { it.second.isNotEmpty() }.maxByOrNull { it.first.fecha }
        val porque = base?.let { (g, generos) ->
            val relacionados = datosDe(g.url)?.relacionados.orEmpty()
                .filter { f.esDeEstaFuente(it.urlAnime) && clave(it.urlAnime) !in fuera && normal(it.titulo) !in fuera }.map { Recomendado(it, "Relacionado") }
            val yaEstan = (relacionados + paraVos.take(8)).map { clave(it.anime.urlAnime) }.toSet()
            val parecidos = elegir(listas.filterKeys { it in generos }, emptyList(), generos.associateWith { 1.0 }, fuera + yaEstan, nombres, minimo = 2)
            (g.titulo to (relacionados + parecidos).distinctBy { clave(it.anime.urlAnime) }.take(15)).takeIf { it.second.size >= 4 }
        }
        return Resultado(paraVos, porque).also { synchronized(this) { guardados[f.id] = Triple(firma, System.currentTimeMillis(), it) } }
    }

    /** Los mismos pesos que Android: 3 por episodio visto y 6 por favorito (hasta 40); lo de hace un mes cuenta la mitad. */
    private fun gustos(cuantos: Int = 25): List<Gusto> {
        val ahora = System.currentTimeMillis()
        val historial = Biblioteca.historial().map { Gusto(it.urlAnime, it.titulo, 3.0 * Biblioteca.vistos(it.urlAnime).size.coerceAtLeast(1), it.fecha) to it.fecha }
        val favoritos = Biblioteca.favoritos().map { Gusto(it.urlAnime, it.titulo, 6.0, 0) to it.fecha }
        return (historial + favoritos).groupBy { clave(it.first.url) }.values.map { l ->
            val dias = (ahora - l.maxOf { it.second }).coerceAtLeast(0) / 86_400_000.0
            l.first().first.copy(peso = l.sumOf { it.first.peso }.coerceAtMost(40.0) * 0.5.pow(dias / VIDA_MEDIA_DIAS), fecha = l.maxOf { it.first.fecha })
        }.sortedByDescending { it.peso }.take(cuantos)
    }

    /** Pide las fichas de las que no se saben los géneros (pocas por vez). */
    private fun completarFichas(gustos: List<Gusto>) {
        for (g in gustos.filter { datosDe(it.url) == null }.take(10)) {
            try {
                val ficha = Fuentes.paraFicha(g.url)?.ficha(g.url) ?: continue
                anotar(g.url, ficha.generos, ficha.relacionados)
            } catch (e: Throwable) {
                Log.w(TAG, "Sin ficha de ${g.titulo}: ${e.message}")
            }
        }
    }

    private fun conocidos(gustos: List<Gusto>): Set<String> = buildSet {
        addAll(ocultos())
        gustos.forEach { add(clave(it.url)); add(normal(it.titulo)) }
        Biblioteca.historial().forEach { add(clave(it.urlAnime)); add(normal(it.titulo)) }
        Biblioteca.favoritos().forEach { add(clave(it.urlAnime)); add(normal(it.titulo)) }
        addAll(Biblioteca.todosLosVistos().keys)
        remove("")
    }

    /** Los géneros que la web deja filtrar: género normalizado -> (nombre, cómo pedir sus animes). */
    private fun generosDeLaWeb(f: Fuente): Map<String, Pair<String, () -> List<ResultadoBusqueda>>> {
        if (f is FuenteConFiltros) {
            val filtros = f.filtros()
            val porGenero = filtros.firstOrNull { genero(it.titulo).startsWith("genero") || it.clave in setOf("genero", "genre", "generos") } ?: return emptyMap()
            // Si la web deja ordenar por popularidad, mejor
            val orden = filtros.firstNotNullOfOrNull { x -> x.opciones.firstOrNull { it.valor.startsWith("popular") }?.let { x.clave to listOf(it.valor) } }
            return porGenero.opciones.associate { o ->
                genero(o.nombre) to (o.nombre to { f.buscarConFiltros("", mapOf(porGenero.clave to listOf(o.valor)) + listOfNotNull(orden), 1).animes })
            }
        }
        return f.generos().associate { g -> genero(g.nombre) to (g.nombre to { f.porGenero(g.id, 1) }) }
    }

    // ------------------------------------------------------------ cuentas (sin red)

    /** Cuánto gusta cada género, de 0 a 1. Los que tiene casi todo ("Comedia") dicen menos. */
    internal fun perfil(gustos: List<Pair<Gusto, Set<String>>>): Map<String, Double> {
        val p = HashMap<String, Double>()
        for ((g, generos) in gustos) for (x in generos) {
            p[x] = (p[x] ?: 0.0) + g.peso / sqrt(generos.size.toDouble()) * (if (x in COMUNES) 0.6 else 1.0)
        }
        val maximo = p.values.maxOrNull() ?: return emptyMap()
        return p.mapValues { it.value / maximo }
    }

    /** Ordena los animes de [listas] (género -> sus animes) según [perfil]. [minimo]: en cuántos géneros tiene que coincidir. */
    internal fun elegir(
        listas: Map<String, List<ResultadoBusqueda>>, populares: List<ResultadoBusqueda>, perfil: Map<String, Double>,
        fuera: Set<String>, nombres: Map<String, String>, minimo: Int = 1
    ): List<Recomendado> {
        class Candidato(val anime: ResultadoBusqueda) { val generos = LinkedHashSet<String>(); var puesto = 0.0 }
        val candidatos = LinkedHashMap<String, Candidato>()
        for ((g, lista) in listas) lista.forEachIndexed { i, a ->
            if (clave(a.urlAnime) in fuera || normal(a.titulo) in fuera) return@forEachIndexed
            val c = candidatos.getOrPut(clave(a.urlAnime)) { Candidato(a) }
            c.generos += g
            c.puesto = maxOf(c.puesto, 1.0 - i / 40.0) // los primeros de cada lista
        }
        val rank = populares.withIndex().associate { clave(it.value.urlAnime) to 1.0 - it.index / 40.0 }
        val ordenados = candidatos.values.filter { it.generos.size >= minimo }.sortedByDescending { c ->
            c.generos.sumOf { perfil[it] ?: 0.0 } + 0.3 * c.puesto + 0.25 * (rank[clave(c.anime.urlAnime)] ?: 0.0)
        }
        // Como mucho 2 de la misma saga, para que haya variedad
        val porSaga = HashMap<String, Int>()
        val salida = ArrayList<Recomendado>()
        for (c in ordenados) {
            val s = saga(c.anime.titulo)
            if ((porSaga[s] ?: 0) >= 2) continue
            porSaga[s] = (porSaga[s] ?: 0) + 1
            val gustan = c.generos.sortedByDescending { perfil[it] ?: 0.0 }.take(2).map { nombres[it] ?: it }
            salida += Recomendado(c.anime, gustan.joinToString(" y "))
            if (salida.size >= CANTIDAD) break
        }
        return salida
    }

    private val COMUNES = setOf("comedia", "accion", "aventura", "shounen", "drama", "fantasia")

    /** El mismo género se llama distinto en cada web. */
    private val IGUALES = mapOf(
        "scifi" to "cienciaficcion", "colegial" to "escolares", "escolar" to "escolares", "vidaescolar" to "escolares", "cosasdelavida" to "recuentosdelavida",
        "recuerdosdelavida" to "recuentosdelavida", "thriller" to "suspenso", "horror" to "terror", "historico" to "historico", "harem" to "harem",
        "yuri" to "shoujoai", "yaoi" to "shounenai", "superpoderes" to "superpoderes", "superpoder" to "superpoderes", "misterios" to "misterio"
    )

    internal fun normal(s: String): String = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"), "").replace(Regex("[^\\p{L}\\p{N}]+"), "")

    internal fun genero(s: String): String = normal(s).let { IGUALES[it] ?: it }

    /** "Boku no Hero Academia 3" y "Boku no Hero Academia" son la misma. */
    private fun saga(titulo: String): String {
        val palabras = Normalizer.normalize(titulo.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")
            .split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotBlank() }
        return palabras.take(2).joinToString(" ")
    }
}
