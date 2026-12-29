package com.duwongsoftware.NyAnime.Utiles

import com.duwongsoftware.nyanime.idioma.tr
import android.content.Context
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
import org.jsoup.HttpStatusException
import org.jsoup.Jsoup
import java.io.File
import java.text.Normalizer
import java.util.Locale

/**
 * Índice propio de TODOS los animes del directorio de jkanime, para buscar
 * de forma dinámica (mientras escribís), con páginas y filtros propios.
 *
 * - La primera vez descarga las ~171 páginas del directorio (unos 11 MB) DE A UNA y con
 *   pausas, porque jkanime bloquea (error 429) si se le piden muchas páginas juntas.
 *   Tarda unos minutos, se hace en segundo plano y guarda el avance: si se cierra la app,
 *   sigue desde donde quedó. Después abre al instante.
 * - Una vez por día revisa solo las primeras páginas para sumar los animes nuevos
 *   y actualizar los que cambiaron de estado. Cada 7 días lo rearma completo.
 */
object IndiceAnimes {

    data class Anime(
        val id: Int,
        val titulo: String,
        val tituloCorto: String,
        val imagen: String,
        val url: String,
        val tipo: String,      // Serie, Pelicula, OVA, ONA, Especial
        val estado: String,    // Concluido, En emision, ...
        val clave: String,     // título normalizado para buscar (sin tildes, minúsculas)
        val sinopsis: String = "",
        val estudio: String = ""
    ) {
        /** "https://jkanime.net/boku-no-hero/" -> "boku-no-hero" */
        val slug: String get() = slugDe(url)
    }

    /** Saca el slug de cualquier link de jkanime (de la ficha o de un episodio). */
    fun slugDe(url: String): String {
        if (url.contains("jkanime.net/"))
            return url.substringAfter("jkanime.net/").trim('/').substringBefore('/')
        // Otras webs: el último tramo del link sin el "-episodio-N" del final, con la web delante
        // (así no se mezclan animes de webs distintas con el mismo nombre).
        //   https://animeflv.or.at/anime/dark-summoner/                -> animeflv.or.at:dark-summoner
        //   https://animeflv.or.at/2026/11/29/dark-summoner-episodio-9/ -> animeflv.or.at:dark-summoner
        val web = com.duwongsoftware.NyAnime.Utiles.Fuentes.Fuentes.webDe(url)
        if (web.isEmpty()) return ""
        val tramos = url.substringAfter(web).substringBefore('?').split('/').filter { it.isNotBlank() }
        // Si el link termina en el número del episodio (ej. /anime/x/9/), se usa el tramo anterior
        val ultimo = tramos.lastOrNull { it.toIntOrNull() == null } ?: return ""
        val slug = ultimo.replace(Regex("-(episodio|capitulo|cap|ep)-?\\d+$", RegexOption.IGNORE_CASE), "")
        return if (slug.isBlank()) "" else "$web:$slug"
    }

    /** Link de la ficha que corresponde a [slug] (solo se puede armar en jkanime). */
    fun fichaDeSlug(slug: String): String? =
        if (slug.isNotBlank() && !slug.contains(':')) "https://jkanime.net/$slug/" else null

    /** Busca un anime del índice por su link (o el de uno de sus episodios). */
    fun porUrl(url: String): Anime? {
        val s = slugDe(url)
        if (s.isEmpty()) return null
        return _estado.value.animes.firstOrNull { it.slug == s }
    }

    /** Estado del índice que observa la pantalla de Explorar. */
    data class Estado(val listo: Boolean, val progreso: Int, val animes: List<Anime>, val error: Boolean = false)

    private const val TAG = "IndiceAnimes"
    // v2: ahora también guarda sinopsis y estudio (para las recomendaciones)
    private const val ARCHIVO = "indice_animes_v2.json"
    private const val ARCHIVO_VIEJO = "indice_animes.json"
    private const val UN_DIA = 24L * 60 * 60 * 1000
    private const val UNA_SEMANA = 7 * UN_DIA
    private const val ARCHIVO_PARCIAL = "indice_animes_parcial.json"
    private const val PAUSA_ENTRE_PAGINAS = 1500L      // ms entre página y página
    private const val PAUSA_SI_BLOQUEA = 30_000L       // ms de espera si jkanime responde 429
    private const val USER_AGENT = Red.USER_AGENT

    private val alcance = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var trabajo: Job? = null

    private val _estado = MutableStateFlow(Estado(listo = false, progreso = 0, animes = emptyList()))
    val estado: StateFlow<Estado> = _estado

    /** Id de la fuente con la que se armó el índice que está en memoria. */
    @Volatile private var fuenteDelIndice: String? = null

    /** Id de la fuente principal actual ("" si no hay ninguna). */
    private fun fuenteActual(): String =
        com.duwongsoftware.NyAnime.Utiles.Fuentes.Fuentes.principal()?.id.orEmpty()

    /**
     * Cada fuente tiene su propio índice: antes había uno solo (el de jkanime) y al cambiar
     * de extensión la búsqueda y las recomendaciones seguían mostrando animes de jkanime,
     * cuyas fichas la otra extensión no sabe abrir.
     * jkanime conserva los nombres de antes para no volver a descargar su índice.
     */
    private fun archivoDe(app: Context, fuente: String, nombre: String): File =
        File(app.filesDir, if (fuente == "jkanime") nombre else nombre.replace(".json", "_$fuente.json"))

    /** Arranca la carga (si no estaba hecha). Se puede llamar muchas veces. */
    fun preparar(context: Context) {
        val fuente = fuenteActual()
        if (fuente != fuenteDelIndice) {
            // Cambió la extensión principal: el índice en memoria es de otra web
            trabajo?.cancel()
            trabajo = null
            fuenteDelIndice = fuente
            sinDirectorio = false
            _estado.value = Estado(listo = false, progreso = 0, animes = emptyList())
        }
        if (trabajo?.isActive == true) return
        if (_estado.value.listo && !necesitaActualizar(context)) return
        // Sin directorio (ya se probó y vino vacío): Explorar usa la búsqueda de la extensión
        if (_estado.value.error && sinDirectorio) return
        if (fuente.isEmpty()) return
        val app = context.applicationContext
        trabajo = alcance.launch {
            try {
                val archivo = archivoDe(app, fuente, ARCHIVO)
                val viejo = archivoDe(app, fuente, ARCHIVO_VIEJO)
                val parcial = archivoDe(app, fuente, ARCHIVO_PARCIAL)
                val esViejo = !archivo.exists() && viejo.exists()
                val guardado = leer(if (esViejo) viejo else archivo)
                val edad = System.currentTimeMillis() - archivo.lastModified()

                if (guardado.isNotEmpty()) {
                    // Hay índice guardado: se usa al instante
                    _estado.value = Estado(true, 100, guardado)
                    IndiceGeneros.cargarGuardado(app)   // solo lo guardado; la descarga va después
                    val actualizado = when {
                        // El índice viejo no tiene sinopsis: se rearma en segundo plano (se sigue usando mientras)
                        esViejo || edad > UNA_SEMANA -> descargarTodo(parcial)
                        edad > UN_DIA -> actualizarNovedades(guardado)
                        else -> null
                    }
                    if (actualizado != null && actualizado.isNotEmpty()) {
                        guardar(archivo, actualizado)
                        if (esViejo) viejo.delete()
                        _estado.value = Estado(true, 100, actualizado)
                    }
                    // Los géneros se descargan DESPUÉS, para no pedirle a jkanime dos cosas a la vez
                    IndiceGeneros.preparar(app)
                } else {
                    // Primera vez: descargar todo mostrando el progreso
                    val todo = descargarTodo(parcial) { p -> _estado.value = Estado(false, p, emptyList()) }
                    if (todo.isEmpty()) {
                        // La extensión no tiene directorio (ej. AnimeFLV): no hay índice que armar.
                        // Queda "no listo" con error, así Explorar hace "Búsqueda básica" con Fuente.buscar
                        Log.i(TAG, "La fuente $fuente no tiene directorio: se usa su búsqueda")
                        sinDirectorio = true
                        _estado.value = Estado(false, 0, emptyList(), error = true)
                        return@launch
                    }
                    guardar(archivo, todo)
                    _estado.value = Estado(true, 100, todo)
                    IndiceGeneros.preparar(app)
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "No se pudo preparar el índice", e)
                if (!_estado.value.listo) _estado.value = Estado(false, 0, emptyList(), error = true)
            }
        }
    }

    /** La fuente actual devolvió un directorio vacío (se vuelve a probar al cambiar de fuente). */
    @Volatile private var sinDirectorio = false

    private fun necesitaActualizar(context: Context): Boolean {
        val archivo = archivoDe(context.applicationContext, fuenteActual(), ARCHIVO)
        return !archivo.exists() || System.currentTimeMillis() - archivo.lastModified() > UN_DIA
    }

    // ----------------------------------------------------------------------
    // Búsqueda
    // ----------------------------------------------------------------------

    /**
     * - 1 letra/número: los títulos que EMPIEZAN con eso (como un índice A-Z).
     * - Más texto: los títulos que CONTIENEN todas las palabras, primero los que empiezan igual.
     * - tipo / estado: "" = todos.
     * - orden: "recientes", "az" o "za".
     */
    fun buscar(animes: List<Anime>, texto: String, filtros: FiltrosBusqueda,
               idsPermitidos: Set<Int>? = null): List<Anime> {
        val consulta = normalizar(texto)
        val palabras = consulta.split(" ").filter { it.isNotBlank() }
        val orden = filtros.orden

        // Géneros / demografía / categoría: con los géneros descargados (IndiceGeneros)
        val conGenero = listOf(filtros.genero, filtros.demografia, filtros.categoria)
            .filter { it.isNotEmpty() }
            .map { IndiceGeneros.idsDe(it) }

        var resultado = animes.asSequence()
            .filter { coincideTipo(it, filtros.tipo) && coincideEstado(it, filtros.estado) }
            .filter { a -> conGenero.all { a.id in it } }
            .filter { a -> idsPermitidos == null || a.id in idsPermitidos }

        if (consulta.length == 1) {
            resultado = resultado.filter { it.clave.startsWith(consulta) }
        } else if (palabras.isNotEmpty()) {
            resultado = resultado.filter { a -> palabras.all { a.clave.contains(it) } }
        }

        val lista = resultado.toList()
        return when {
            orden == "az" -> lista.sortedBy { it.clave }
            orden == "za" -> lista.sortedByDescending { it.clave }
            orden == "antiguos" -> lista.reversed()
            orden == "populares" -> {
                // Los más populares que conocemos primero; el resto, por relevancia/recientes
                val ranking = IndiceGeneros.rankingPopularidad()
                lista.withIndex().sortedWith(compareBy(
                    { ranking[it.value.id] ?: Int.MAX_VALUE },
                    { if (consulta.length > 1) relevancia(it.value, consulta) else 0 },
                    { it.index })).map { it.value }
            }
            consulta.length > 1 ->
                // Relevancia: empieza igual > alguna palabra empieza igual > lo contiene. Desempate: más reciente.
                lista.withIndex().sortedWith(compareBy({ relevancia(it.value, consulta) }, { it.index })).map { it.value }
            else -> lista  // "recientes": el índice ya está ordenado del más nuevo al más viejo
        }
    }

    private fun relevancia(a: Anime, consulta: String): Int = when {
        a.clave.startsWith(consulta) -> 0
        a.clave.contains(" $consulta") -> 1
        else -> 2
    }

    private fun coincideTipo(a: Anime, tipo: String) = when (tipo) {
        "animes" -> a.tipo.equals("Serie", true)
        "peliculas" -> a.tipo.startsWith("Pel", true)
        "ovas" -> a.tipo.equals("OVA", true)
        "onas" -> a.tipo.equals("ONA", true)
        "especiales" -> a.tipo.startsWith("Especial", true)
        else -> true
    }

    private fun coincideEstado(a: Anime, estado: String) = when (estado) {
        "emision" -> a.estado.contains("emision", true)
        "finalizados" -> a.estado.contains("Concluido", true)
        else -> true
    }

    fun normalizar(texto: String): String =
        Normalizer.normalize(texto, Normalizer.Form.NFD)
            .replace(Regex("\\p{M}"), "")
            .lowercase(Locale.ROOT)
            .replace(Regex("[^a-z0-9]+"), " ")
            .trim()

    // ----------------------------------------------------------------------
    // Descarga
    // ----------------------------------------------------------------------

    /** Una página del directorio (más nuevo primero). Devuelve (animes, última página). */
    private fun pagina(p: Int): Pair<List<Anime>, Int> = desdeFuente(emptyMap(), p)

    /**
     * El directorio lo da la extensión principal (Fuente.directorio). Si no tiene directorio,
     * el índice queda vacío y Explorar usa la búsqueda normal de la extensión.
     */
    private fun desdeFuente(filtros: Map<String, String>, p: Int): Pair<List<Anime>, Int> {
        val fuente = com.duwongsoftware.NyAnime.Utiles.Fuentes.Fuentes.principal()
            ?: throw java.io.IOException(tr("No hay ninguna extensión activa"))
        // Una extensión vieja o rota no debe cerrar la app: sin directorio, el índice queda vacío
        val pagina = try { fuente.directorio(filtros, p) } catch (e: LinkageError) {
            Log.e(TAG, "${fuente.nombre} no tiene directorio compatible", e)
            com.duwongsoftware.nyanime.api.PaginaResultados(emptyList(), 0)
        }
        val lista = pagina.animes.mapNotNull { r ->
            if (r.titulo.isBlank() || r.urlAnime.isBlank()) return@mapNotNull null
            Anime(
                id = r.idFuente.toIntOrNull() ?: r.urlAnime.hashCode(),
                titulo = r.titulo.trim(),
                tituloCorto = r.tituloCorto.trim(),
                imagen = r.imagen,
                url = r.urlAnime,
                tipo = r.tipo,
                estado = r.estado,
                clave = normalizar("${r.titulo} ${r.tituloCorto}"),
                sinopsis = r.sinopsis.replace(Regex("\\s+"), " ").take(500),
                estudio = r.estudio
            )
        }
        return lista to pagina.ultimaPagina.coerceAtLeast(if (lista.isEmpty()) 0 else 1)
    }

    /**
     * Descarga todas las páginas DE A UNA, con pausas, guardando el avance cada 5 páginas
     * en [parcial] para poder continuar si se corta.
     */
    private suspend fun descargarTodo(parcial: File, alAvanzar: (Int) -> Unit = {}): List<Anime> {
        val acumulado = mutableListOf<Anime>()
        var desde = 1
        var ultima = Int.MAX_VALUE

        // ¿Había una descarga a medias (de menos de 2 días)? Se sigue desde ahí
        try {
            if (parcial.exists() && System.currentTimeMillis() - parcial.lastModified() < 2 * UN_DIA) {
                val o = JSONObject(parcial.readText())
                val arr = o.getJSONArray("animes")
                (0 until arr.length()).mapNotNullTo(acumulado) { desdeJson(arr.getJSONObject(it), deDirectorio = false) }
                desde = o.getInt("siguiente")
                ultima = o.getInt("ultima")
                Log.i(TAG, "Continuando descarga desde la página $desde de $ultima")
            }
        } catch (e: Exception) {
            acumulado.clear(); desde = 1; ultima = Int.MAX_VALUE
        }

        var p = desde
        while (p <= ultima) {
            val (lista, ultimaReal) = paginaConEspera(p)
            ultima = ultimaReal
            // Fuente sin directorio: devuelve 0 páginas (antes dividía por cero y quedaba en error)
            if (ultima <= 0) break
            acumulado += lista
            alAvanzar((p * 100 / ultima).coerceIn(1, 99))
            if (p % 5 == 0) guardarParcial(parcial, acumulado, p + 1, ultima)
            p++
            if (p <= ultima) delay(PAUSA_ENTRE_PAGINAS)
        }
        parcial.delete()
        return acumulado.distinctBy { it.id }
    }

    /** Pide una página; si jkanime bloquea (429) o falla la red, espera y vuelve a intentar. */
    private suspend fun paginaConEspera(p: Int): Pair<List<Anime>, Int> = conEspera { pagina(p) }

    /**
     * Una página del directorio con filtros (ej. "genero=accion&p=2"), con reintentos.
     * Lo usan los géneros, la popularidad y Explorar.
     */
    suspend fun paginaFiltrada(parametros: String, paciente: Boolean = true): Pair<List<Anime>, Int> = conEspera(paciente) {
        // "genero=accion&p=2" -> filtros {genero: accion} y página 2
        val pares = parametros.split('&').filter { it.contains('=') }.associate {
            java.net.URLDecoder.decode(it.substringBefore('='), "UTF-8") to java.net.URLDecoder.decode(it.substringAfter('='), "UTF-8")
        }
        val p = pares["p"]?.toIntOrNull() ?: 1
        val (lista, ultima) = desdeFuente(pares - "p", p)
        lista to ultima.coerceAtLeast(1)
    }

    /**
     * paciente = true (descargas en segundo plano): ante un 429 espera hasta varios minutos.
     * paciente = false (el usuario está mirando la pantalla): reintenta una vez y si no, avisa.
     */
    private suspend fun <T> conEspera(paciente: Boolean = true, pedido: () -> T): T {
        var intentos = 0
        while (true) {
            try {
                return pedido()
            } catch (e: HttpStatusException) {
                intentos++
                if (e.statusCode != 429 || intentos > (if (paciente) 6 else 1)) throw e
                Log.w(TAG, "jkanime pidió frenar (429), esperando...")
                delay(if (paciente) PAUSA_SI_BLOQUEA * intentos else 4000L)
            } catch (e: Exception) {
                intentos++
                if (intentos > (if (paciente) 3 else 1)) throw e
                delay(3000L * intentos)
            }
        }
    }

    private fun guardarParcial(archivo: File, lista: List<Anime>, siguiente: Int, ultima: Int) {
        val arr = JSONArray()
        for (a in lista) arr.put(aJson(a))
        archivo.writeText(JSONObject().put("siguiente", siguiente).put("ultima", ultima).put("animes", arr).toString())
    }

    /** Revisa las primeras páginas: suma los nuevos y actualiza los que cambiaron. */
    private suspend fun actualizarNovedades(guardado: List<Anime>): List<Anime> {
        val porId = guardado.associateBy { it.id }
        val novedades = mutableListOf<Anime>()
        for (p in 1..10) {
            if (p > 1) delay(PAUSA_ENTRE_PAGINAS)
            val (lista, ultima) = paginaConEspera(p)
            novedades += lista
            // Cuando una página entera ya era conocida, no hace falta seguir
            if (lista.all { porId.containsKey(it.id) } || p >= ultima) break
        }
        val idsNovedades = novedades.map { it.id }.toSet()
        return (novedades + guardado.filter { it.id !in idsNovedades }).distinctBy { it.id }
    }

    // ----------------------------------------------------------------------
    // Guardado en el celular
    // ----------------------------------------------------------------------

    private fun desdeJson(o: JSONObject, deDirectorio: Boolean): Anime? {
        val id = if (deDirectorio) o.optString("id").toIntOrNull() else o.optInt("id")
        val titulo = o.optString(if (deDirectorio) "title" else "titulo").trim()
        if (id == null || titulo.isBlank()) return null
        val corto = o.optString(if (deDirectorio) "short_title" else "corto").trim()
        return Anime(
            id = id,
            titulo = titulo,
            tituloCorto = corto,
            imagen = o.optString(if (deDirectorio) "image" else "imagen"),
            url = o.optString("url"),
            tipo = o.optString("tipo"),
            estado = o.optString("estado"),
            clave = normalizar("$titulo $corto"),
            // La sinopsis se recorta: alcanza para comparar de qué trata cada anime
            sinopsis = o.optString(if (deDirectorio) "synopsis" else "sinopsis").let {
                if (it == "null") "" else it.replace(Regex("\\s+"), " ").take(500)
            },
            estudio = o.optString(if (deDirectorio) "studios" else "estudio").let { if (it == "null") "" else it.trim() }
        )
    }

    private fun aJson(a: Anime): JSONObject = JSONObject()
        .put("id", a.id).put("titulo", a.titulo).put("corto", a.tituloCorto)
        .put("imagen", a.imagen).put("url", a.url)
        .put("tipo", a.tipo).put("estado", a.estado)
        .put("sinopsis", a.sinopsis).put("estudio", a.estudio)

    private fun guardar(archivo: File, lista: List<Anime>) {
        val arr = JSONArray()
        for (a in lista) arr.put(aJson(a))
        val temporal = File(archivo.parentFile, archivo.name + ".tmp")
        temporal.writeText(arr.toString())
        temporal.renameTo(archivo)
    }

    private fun leer(archivo: File): List<Anime> = try {
        if (!archivo.exists()) emptyList() else {
            val arr = JSONArray(archivo.readText())
            (0 until arr.length()).mapNotNull { desdeJson(arr.getJSONObject(it), deDirectorio = false) }
        }
    } catch (e: Exception) {
        Log.e(TAG, "Índice guardado dañado, se vuelve a descargar", e)
        emptyList()
    }
}
