package com.duwongsoftware.nyanime.escritorio.nucleo

import com.duwongsoftware.nyanime.idioma.tr
import android.util.Log
import com.sun.jna.platform.win32.Crypt32Util
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.SecureRandom
import java.text.Normalizer
import java.util.Base64
import java.util.concurrent.Executors

// Seguimiento en AniList / MyAnimeList: es lo mismo que Utiles/Seguimiento de Android.

/** Un anime en AniList / MyAnimeList. */
data class AnimeRemoto(
    val id: Long,
    val titulo: String,
    /** Todos los nombres conocidos (romaji, inglés, japonés, sinónimos) para compararlo con el de la web. */
    val titulos: List<String>,
    val episodios: Int?,
    val anio: Int?,
    val formato: String?
)

/** Lo que el usuario tiene anotado de ese anime en su lista. */
data class EstadoEnLista(val progreso: Int, val estado: String?)

/** Con qué anime de AniList / MyAnimeList está vinculado uno de la web. */
data class Vinculo(val animeId: Long, val titulo: String, val total: Int?)

/** Una cuenta de seguimiento. Lo que usa la red es bloqueante: llamarlo en segundo plano. */
interface Rastreador {
    val id: String
    val nombre: String
    val paginaClientId: String?
    val redireccion: String
    /** Tiene Client ID (el del usuario o uno por defecto). */
    val configurado: Boolean

    fun urlLogin(): String
    /** Recibe el link nyanime://… con el que vuelve el navegador después de autorizar. */
    fun completarLogin(link: String)
    fun buscar(texto: String): List<AnimeRemoto>
    fun estado(animeId: Long): EstadoEnLista?
    /** Pone [episodios] vistos; si llega al total lo marca como completado. */
    fun actualizar(animeId: Long, episodios: Int, total: Int?, estadoActual: String?)

    val conectado: Boolean get() = CuentasGuardadas.token(id) != null
    val usuario: String? get() = CuentasGuardadas.usuario(id)
    fun desconectar() = CuentasGuardadas.olvidar(id)
}

/**
 * Cuentas, vínculos y pendientes, en seguimiento.json. Los accesos van cifrados con la cuenta de Windows:
 * si alguien copia el archivo a otra PC, no le sirven.
 */
object CuentasGuardadas {
    private const val ARCHIVO = "seguimiento.json"
    private var datos = JSONObject()
    private var leido = -1L

    private val _cambios = MutableStateFlow(0)
    /** Cambia cada vez que se guarda algo, para que las pantallas se actualicen. */
    val cambios: StateFlow<Int> = _cambios

    /** Se vuelve a leer si cambió: puede haberlo escrito otra NyAnime abierta (la instalada y la de desarrollo). */
    private fun actuales(): JSONObject {
        val fecha = Datos.archivo(ARCHIVO).lastModified()
        if (fecha != leido) {
            datos = Datos.leerObjeto(ARCHIVO)
            leido = fecha
        }
        return datos
    }

    private fun seccion(nombre: String): JSONObject =
        actuales().let { d -> d.optJSONObject(nombre) ?: JSONObject().also { d.put(nombre, it) } }

    @Synchronized fun leer(sec: String, clave: String): String? =
        actuales().optJSONObject(sec)?.optString(clave)?.takeIf { it.isNotEmpty() }

    @Synchronized fun leerObjeto(sec: String, clave: String): JSONObject? = actuales().optJSONObject(sec)?.optJSONObject(clave)

    @Synchronized fun claves(sec: String): List<String> = actuales().optJSONObject(sec)?.keySet()?.toList().orEmpty()

    @Synchronized fun poner(sec: String, vararg pares: Pair<String, Any?>) {
        val s = seccion(sec)
        for ((k, v) in pares) if (v == null) s.remove(k) else s.put(k, v)
        Datos.guardarTexto(ARCHIVO, actuales().toString(1))
        leido = Datos.archivo(ARCHIVO).lastModified()
        _cambios.value++
    }

    @Synchronized fun olvidar(sec: String) {
        actuales().remove(sec)
        poner("clientes") // guarda
    }

    // ---- accesos

    fun token(id: String): String? = leer(id, "token")?.let { descifrar(it) }
    fun renovacion(id: String): String? = leer(id, "renovar")?.let { descifrar(it) }
    fun usuario(id: String): String? = leer(id, "usuario")

    fun guardarTokens(id: String, token: String, renovar: String?) =
        poner(id, "token" to cifrar(token), "renovar" to renovar?.takeIf { it.isNotBlank() }?.let { cifrar(it) })

    private const val MARCA = "win:"
    private fun cifrar(texto: String): String = try {
        MARCA + Base64.getEncoder().encodeToString(Crypt32Util.cryptProtectData(texto.toByteArray(Charsets.UTF_8)))
    } catch (e: Throwable) { // fuera de Windows no existe
        texto
    }

    private fun descifrar(texto: String): String? {
        if (!texto.startsWith(MARCA)) return texto
        return try {
            Crypt32Util.cryptUnprotectData(Base64.getDecoder().decode(texto.removePrefix(MARCA))).toString(Charsets.UTF_8)
        } catch (e: Throwable) {
            null // de otra PC u otro usuario: hay que volver a conectar
        }
    }

    // ---- Client ID

    /** El que cargó el usuario (vacío = el de NyAnime). */
    fun clientePropio(id: String): String = leer("clientes", id).orEmpty()

    /** Guarda el Client ID. Si cambió y la cuenta estaba conectada, hay que volver a iniciar sesión. */
    fun ponerCliente(r: Rastreador, valor: String) {
        val limpio = valor.trim()
        if (limpio == clientePropio(r.id)) return
        poner("clientes", r.id to limpio.ifEmpty { null })
        if (r.conectado) r.desconectar()
    }
}

/** Pedidos HTTP sencillos y armado de links. */
private object Api {
    class Error(val codigo: Int, mensaje: String) : IOException(mensaje)

    fun pedir(url: String, metodo: String = "GET", cuerpo: String? = null, tipo: String = "application/json", encabezados: Map<String, String> = emptyMap()): String {
        val con = URI(url).toURL().openConnection() as HttpURLConnection
        try {
            con.requestMethod = metodo
            con.connectTimeout = 12_000
            con.readTimeout = 20_000
            con.setRequestProperty("Accept", "application/json")
            con.setRequestProperty("User-Agent", "NyAnime")
            encabezados.forEach { (k, v) -> con.setRequestProperty(k, v) }
            if (cuerpo != null) {
                con.doOutput = true
                con.setRequestProperty("Content-Type", tipo)
                con.outputStream.use { it.write(cuerpo.toByteArray(Charsets.UTF_8)) }
            }
            val codigo = con.responseCode
            val texto = (if (codigo in 200..299) con.inputStream else con.errorStream)?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty()
            if (codigo !in 200..299) throw Error(codigo, "HTTP $codigo: ${texto.take(200)}")
            return texto
        } finally {
            con.disconnect()
        }
    }

    fun codificar(v: String): String = URLEncoder.encode(v, Charsets.UTF_8)
    fun formulario(vararg pares: Pair<String, String>) = pares.joinToString("&") { (k, v) -> codificar(k) + "=" + codificar(v) }
}

/** Links nyanime://anilist… y nyanime://mal… con los que vuelve el navegador al conectar una cuenta. */
object LinkCuenta {
    fun destino(link: String): String = link.substringAfter("://", "").takeWhile { it !in "/?#" }.lowercase()

    /** Los datos del link, vengan después de "?" o de "#". */
    fun datos(link: String): Map<String, String> {
        val desde = link.indexOfAny(charArrayOf('?', '#'))
        if (desde < 0) return emptyMap()
        return link.substring(desde + 1).split('&', '#', '?').filter { '=' in it }
            .associate { it.substringBefore('=') to URLDecoder.decode(it.substringAfter('='), Charsets.UTF_8) }
    }
}

/** AniList por su API GraphQL. El acceso vuelve en nyanime://anilist#access_token=… */
object AniList : Rastreador {
    /** Client ID de NyAnime. Es público y es el mismo que usa Android (ClavesSeguimiento.kt). */
    private const val CLIENTE = "59202"
    override val id = "anilist"
    override val nombre = "AniList"
    override val paginaClientId: String? = null
    override val redireccion = "nyanime://anilist"
    override val configurado = true


    override fun urlLogin() = "https://anilist.co/api/v2/oauth/authorize?client_id=$CLIENTE&response_type=token"

    override fun completarLogin(link: String) {
        val token = LinkCuenta.datos(link)["access_token"]?.takeIf { it.isNotBlank() } ?: throw IllegalStateException(tr("AniList no devolvió el acceso"))
        CuentasGuardadas.guardarTokens(id, token, null)
        val nombre = runCatching { consulta("query { Viewer { name } }").optJSONObject("Viewer")?.optString("name") }.getOrNull()
        CuentasGuardadas.poner(id, "usuario" to nombre)
    }

    private fun consulta(query: String, variables: JSONObject = JSONObject()): JSONObject {
        val enc = CuentasGuardadas.token(id)?.let { mapOf("Authorization" to "Bearer $it") }.orEmpty()
        val respuesta = try {
            Api.pedir("https://graphql.anilist.co", "POST", JSONObject().put("query", query).put("variables", variables).toString(), encabezados = enc)
        } catch (e: Api.Error) {
            // El acceso dura un año: después hay que volver a conectar
            if (e.codigo == 401 || e.codigo == 400 && e.message.orEmpty().contains("Invalid token")) desconectar()
            throw e
        }
        val json = JSONObject(respuesta)
        json.optJSONArray("errors")?.optJSONObject(0)?.let { throw IllegalStateException(it.optString("message")) }
        return json.optJSONObject("data") ?: JSONObject()
    }

    override fun buscar(texto: String): List<AnimeRemoto> {
        val q = "query (\$q: String) { Page(perPage: 15) { media(search: \$q, type: ANIME) { " +
            "id title { romaji english native } synonyms episodes seasonYear format } } }"
        val lista = consulta(q, JSONObject().put("q", texto)).optJSONObject("Page")?.optJSONArray("media") ?: return emptyList()
        return (0 until lista.length()).mapNotNull { lista.optJSONObject(it) }.map { m ->
            val t = m.optJSONObject("title") ?: JSONObject()
            val titulos = listOf("romaji", "english", "native").map { textoDe(t, it) }.filter { it.isNotBlank() } + textos(m.optJSONArray("synonyms"))
            AnimeRemoto(m.optLong("id"), titulos.firstOrNull() ?: "?", titulos, m.optInt("episodes").takeIf { it > 0 },
                m.optInt("seasonYear").takeIf { it > 0 }, textoDe(m, "format").ifBlank { null })
        }
    }

    override fun estado(animeId: Long): EstadoEnLista? {
        val e = consulta("query (\$id: Int) { Media(id: \$id) { mediaListEntry { progress status } } }", JSONObject().put("id", animeId))
            .optJSONObject("Media")?.optJSONObject("mediaListEntry") ?: return null
        return EstadoEnLista(e.optInt("progress"), e.optString("status"))
    }

    override fun actualizar(animeId: Long, episodios: Int, total: Int?, estadoActual: String?) {
        val estado = when {
            total != null && episodios >= total -> "COMPLETED"
            estadoActual == "REPEATING" -> "REPEATING"
            else -> "CURRENT"
        }
        consulta("mutation (\$id: Int, \$p: Int, \$s: MediaListStatus) { SaveMediaListEntry(mediaId: \$id, progress: \$p, status: \$s) { id } }",
            JSONObject().put("id", animeId).put("p", episodios).put("s", estado))
    }
}

/** MyAnimeList por su API v2, con inicio de sesión OAuth + PKCE (sin secreto). */
object MyAnimeList : Rastreador {
    override val id = "mal"
    override val nombre = "MyAnimeList"
    /** El de NyAnime: sale de local.properties al compilar (ver build.gradle.kts). Si está vacío, cada usuario carga el suyo. */
    val CLIENTE: String = System.getProperty("nyanime.mal").orEmpty()
    override val paginaClientId: String? = "https://myanimelist.net/apiconfig"
    override val redireccion = "nyanime://mal"
    override val configurado get() = cliente.isNotBlank()

    private const val API = "https://api.myanimelist.net/v2"
    private const val TOKEN = "https://myanimelist.net/v1/oauth2/token"
    private const val FORMULARIO = "application/x-www-form-urlencoded"
    private val cliente get() = CuentasGuardadas.clientePropio(id).ifBlank { CLIENTE }

    private fun azar(bytes: Int) = Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(bytes).also { SecureRandom().nextBytes(it) })

    override fun urlLogin(): String {
        // PKCE "plain": el verificador va en el pedido y se repite al canjear el código
        val verificador = azar(48)
        val estado = azar(12)
        CuentasGuardadas.poner("login_mal", "verificador" to verificador, "estado" to estado)
        return "https://myanimelist.net/v1/oauth2/authorize?" + Api.formulario(
            "response_type" to "code", "client_id" to cliente, "code_challenge" to verificador,
            "code_challenge_method" to "plain", "redirect_uri" to redireccion, "state" to estado)
    }

    override fun completarLogin(link: String) {
        val d = LinkCuenta.datos(link)
        val codigo = d["code"]?.takeIf { it.isNotBlank() } ?: throw IllegalStateException(d["error"] ?: tr("MyAnimeList no devolvió el acceso"))
        val verificador = CuentasGuardadas.leer("login_mal", "verificador")
        if (verificador == null || d["state"] != CuentasGuardadas.leer("login_mal", "estado")) throw IllegalStateException(tr("volvé a tocar Conectar"))
        guardarTokens(Api.pedir(TOKEN, "POST", Api.formulario("client_id" to cliente, "grant_type" to "authorization_code",
            "code" to codigo, "code_verifier" to verificador, "redirect_uri" to redireccion), FORMULARIO))
        CuentasGuardadas.olvidar("login_mal")
        val nombre = runCatching { JSONObject(api("$API/users/@me")).optString("name").ifBlank { null } }.getOrNull()
        CuentasGuardadas.poner(id, "usuario" to nombre)
    }

    private fun guardarTokens(respuesta: String) {
        val j = JSONObject(respuesta)
        CuentasGuardadas.guardarTokens(id, j.getString("access_token"), j.optString("refresh_token"))
    }

    /** El acceso dura un mes: si venció, se renueva y se repite el pedido. */
    private fun api(url: String, metodo: String = "GET", cuerpo: String? = null): String {
        fun intento(): String {
            val token = CuentasGuardadas.token(id)
            val enc = if (token != null) mapOf("Authorization" to "Bearer $token") else mapOf("X-MAL-CLIENT-ID" to cliente)
            return Api.pedir(url, metodo, cuerpo, FORMULARIO, enc)
        }
        return try { intento() } catch (e: Api.Error) {
            if (e.codigo != 401) throw e
            val r = CuentasGuardadas.renovacion(id)
            if (r == null) { desconectar(); throw e }
            try {
                guardarTokens(Api.pedir(TOKEN, "POST",
                    Api.formulario("client_id" to cliente, "grant_type" to "refresh_token", "refresh_token" to r), FORMULARIO))
            } catch (e2: Api.Error) { // la rechazó (sin internet, en cambio, la cuenta queda como está)
                desconectar()
                throw e
            }
            intento()
        }
    }

    override fun buscar(texto: String): List<AnimeRemoto> {
        val j = JSONObject(api("$API/anime?q=${Api.codificar(texto.take(60))}&limit=15&fields=num_episodes,alternative_titles,start_season,media_type&nsfw=true"))
        val lista = j.optJSONArray("data") ?: return emptyList()
        return (0 until lista.length()).mapNotNull { lista.optJSONObject(it)?.optJSONObject("node") }.map { n ->
            val alt = n.optJSONObject("alternative_titles") ?: JSONObject()
            val titulos = listOf(n.optString("title"), alt.optString("en"), alt.optString("ja")).filter { it.isNotBlank() } + textos(alt.optJSONArray("synonyms"))
            AnimeRemoto(n.optLong("id"), n.optString("title"), titulos, n.optInt("num_episodes").takeIf { it > 0 },
                n.optJSONObject("start_season")?.optInt("year")?.takeIf { it > 0 }, n.optString("media_type").ifBlank { null }?.uppercase())
        }
    }

    override fun estado(animeId: Long): EstadoEnLista? {
        val s = JSONObject(api("$API/anime/$animeId?fields=my_list_status")).optJSONObject("my_list_status") ?: return null
        return EstadoEnLista(s.optInt("num_episodes_watched"), s.optString("status"))
    }

    override fun actualizar(animeId: Long, episodios: Int, total: Int?, estadoActual: String?) {
        val estado = if (total != null && episodios >= total) "completed" else "watching"
        api("$API/anime/$animeId/my_list_status", "PUT", Api.formulario("status" to estado, "num_watched_episodes" to episodios.toString()))
    }
}

private fun textoDe(o: JSONObject, clave: String) = if (o.isNull(clave)) "" else o.optString(clave)
private fun textos(a: JSONArray?): List<String> = if (a == null) emptyList() else (0 until a.length()).map { a.optString(it) }.filter { it.isNotBlank() }

/**
 * Al marcar episodios vistos se actualiza el progreso de tu lista (nunca lo baja: si allá ibas más adelantado, queda como está).
 *
 * Si el anime no está vinculado se busca solo, y se vincula únicamente si el nombre coincide exacto;
 * si no, se elige a mano desde la ficha.
 */
object Seguimiento {
    private const val TAG = "Seguimiento"
    private const val VINCULOS = "vinculos"
    private const val ENVIADOS = "enviados"
    private const val PENDIENTES = "pendientes"

    val rastreadores: List<Rastreador> = listOf(AniList, MyAnimeList)
    fun conectados() = rastreadores.filter { it.configurado && it.conectado }

    private val cola = Executors.newSingleThreadExecutor { Thread(it, "seguimiento").apply { isDaemon = true } }
    private fun clave(r: Rastreador, urlAnime: String) = r.id + "|" + urlAnime.trim().trimEnd('/')

    fun vinculo(r: Rastreador, urlAnime: String): Vinculo? = CuentasGuardadas.leerObjeto(VINCULOS, clave(r, urlAnime))
        ?.let { Vinculo(it.optLong("id"), it.optString("titulo"), it.optInt("total").takeIf { n -> n > 0 }) }?.takeIf { it.animeId > 0 }

    fun vincular(r: Rastreador, urlAnime: String, anime: AnimeRemoto): Vinculo {
        val k = clave(r, urlAnime)
        CuentasGuardadas.poner(ENVIADOS, k to null)
        CuentasGuardadas.poner(VINCULOS, k to JSONObject().put("id", anime.id).put("titulo", anime.titulo).put("total", anime.episodios ?: 0))
        return Vinculo(anime.id, anime.titulo, anime.episodios)
    }

    /** Todos los vínculos, para el respaldo (la clave es "anilist|link de la ficha", igual que en Android). */
    fun vinculos(): Map<String, JSONObject> = CuentasGuardadas.claves(VINCULOS).mapNotNull { k ->
        CuentasGuardadas.leerObjeto(VINCULOS, k)?.let { k to it }
    }.toMap()

    /** Agrega los vínculos de un respaldo que no estaban. */
    fun sumarVinculos(nuevos: Map<String, JSONObject>) {
        val faltan = nuevos.filterKeys { CuentasGuardadas.leerObjeto(VINCULOS, it) == null }
        if (faltan.isNotEmpty()) CuentasGuardadas.poner(VINCULOS, *faltan.map { it.key to it.value }.toTypedArray())
    }

    fun desvincular(r: Rastreador, urlAnime: String) {
        val k = clave(r, urlAnime)
        CuentasGuardadas.poner(ENVIADOS, k to null)
        CuentasGuardadas.poner(PENDIENTES, k to null)
        CuentasGuardadas.poner(VINCULOS, k to null)
    }

    /** Lo llama Biblioteca cada vez que se marcan episodios como vistos. Vuelve enseguida: el envío va en segundo plano. */
    fun alVer(urlAnime: String, tituloAnime: String, vistos: Set<Int>) {
        val maximo = vistos.maxOrNull() ?: return
        if (urlAnime.isBlank()) return
        cola.execute {
            runCatching {
                for (r in conectados()) CuentasGuardadas.poner(PENDIENTES, clave(r, urlAnime) to
                    JSONObject().put("url", urlAnime).put("titulo", tituloAnime).put("episodios", maximo))
                enviarPendientes()
            }.onFailure { Log.w(TAG, "No se pudo anotar el episodio: ${it.message}") }
        }
    }

    /** Al abrir la app: lo que quedó sin enviar (por ejemplo, porque no había internet). */
    fun reintentar() = cola.execute { runCatching { enviarPendientes() } }

    private fun enviarPendientes() {
        for (r in conectados()) for (k in CuentasGuardadas.claves(PENDIENTES).filter { it.startsWith(r.id + "|") }) {
            val p = CuentasGuardadas.leerObjeto(PENDIENTES, k) ?: continue
            try {
                sincronizar(r, p.optString("url"), p.optString("titulo"), p.optInt("episodios"))
                CuentasGuardadas.poner(PENDIENTES, k to null)
            } catch (e: Exception) {
                Log.w(TAG, "${r.nombre}: no se pudo actualizar ${p.optString("titulo")}: ${e.message}")
                // Un pedido mal hecho no se arregla repitiéndolo; sin internet o con la web caída, se reintenta después
                if (e is IllegalStateException || e is Api.Error && e.codigo in 400..499 && e.codigo != 401 && e.codigo != 429) {
                    CuentasGuardadas.poner(PENDIENTES, k to null)
                } else break
            }
        }
    }

    /** Sube el progreso a [r]. Bloqueante. Devuelve el vínculo usado (null si no se encontró el anime). */
    @Synchronized
    fun sincronizar(r: Rastreador, urlAnime: String, tituloAnime: String, episodios: Int, forzar: Boolean = false): Vinculo? {
        val v = vinculo(r, urlAnime) ?: autoVincular(r, urlAnime, tituloAnime) ?: return null
        val k = clave(r, urlAnime)
        if (!forzar && episodios <= (CuentasGuardadas.leer(ENVIADOS, k)?.toIntOrNull() ?: 0)) return v
        if (v.total != null && episodios > v.total) {
            // La web sigue la numeración de la temporada anterior, o el vínculo no es el correcto
            throw IllegalStateException(tr("{0} tiene {1} episodios y viste el {2}: revisá el vínculo en la ficha", v.titulo, v.total, episodios))
        }
        val actual = r.estado(v.animeId)
        if (episodios > (actual?.progreso ?: 0)) {
            r.actualizar(v.animeId, episodios, v.total, actual?.estado)
            Log.i(TAG, "${r.nombre}: ${v.titulo} -> $episodios episodios")
        }
        CuentasGuardadas.poner(ENVIADOS, k to episodios)
        return v
    }

    /** Busca el anime por su título y lo vincula solo si algún nombre coincide exacto (con el título o con el del link). */
    private fun autoVincular(r: Rastreador, urlAnime: String, tituloAnime: String): Vinculo? {
        val delLink = runCatching { URI(urlAnime).path.trimEnd('/').substringAfterLast('/').replace('-', ' ') }.getOrDefault("")
        for (nombre in listOf(tituloAnime, delLink)) {
            val buscado = normal(nombre)
            if (buscado.length < 2) continue
            val exacto = r.buscar(nombre).firstOrNull { a -> a.titulos.any { normal(it) == buscado } } ?: continue
            Log.i(TAG, "${r.nombre}: \"$tituloAnime\" vinculado solo con ${exacto.titulo}")
            return vincular(r, urlAnime, exacto)
        }
        return null
    }

    /** "Shingeki no Kyojin: Season 3!" -> "shingekinokyojinseason3" (sin acentos ni signos). */
    fun normal(texto: String): String = Normalizer.normalize(texto.lowercase(), Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"), "").replace(Regex("[^\\p{L}\\p{N}]+"), "")

    // ------------------------------------------------------------ conectar

    /** Empieza a conectar [r]: devuelve la página que hay que abrir en el navegador. */
    fun empezarLogin(r: Rastreador): String {
        CuentasGuardadas.poner("login", "cual" to r.id, "desde" to System.currentTimeMillis())
        return r.urlLogin()
    }

    /**
     * Volvió el navegador. Solo se acepta si el usuario tocó "Conectar" hace poco, para que una web cualquiera
     * no pueda meter otra cuenta con un link nyanime://. Bloqueante; devuelve la cuenta conectada.
     */
    fun completarLogin(link: String): Rastreador {
        val r = rastreadores.first { it.id == LinkCuenta.destino(link) }
        val desde = CuentasGuardadas.leer("login", "desde")?.toLongOrNull() ?: 0
        if (CuentasGuardadas.leer("login", "cual") != r.id || System.currentTimeMillis() - desde !in 0..20 * 60_000L) {
            throw IllegalStateException(tr("el pedido venció, volvé a tocar Conectar en Ajustes"))
        }
        CuentasGuardadas.olvidar("login")
        r.completarLogin(link)
        // Puede ser otra cuenta: lo ya enviado a la anterior no cuenta
        CuentasGuardadas.claves(ENVIADOS).filter { it.startsWith(r.id + "|") }.forEach { CuentasGuardadas.poner(ENVIADOS, it to null) }
        reintentar()
        return r
    }

    fun esLinkDeCuenta(link: String) = LinkCuenta.destino(link).let { d -> rastreadores.any { it.id == d } }
}
