package com.duwongsoftware.nyanime.salas

import com.duwongsoftware.nyanime.idioma.tr
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URI
import java.util.concurrent.TimeUnit

/**
 * ¿Se puede ver este video desde la página web de la sala?
 *
 * La app manda los encabezados que pide cada servidor, pero una página no puede: el navegador pone los suyos.
 * Muchos servidores igual lo permiten y otros no, y la única forma de saberlo es pedir el video como lo pediría
 * el navegador. Acá no se esquiva nada: si el servidor dice que no, ese no sirve y se prueba el siguiente.
 */
object VideoEnWeb {
    class Enlace(val url: String, val esHls: Boolean)

    class Respuesta(val codigo: Int, val url: String, val encabezados: Map<String, String>, val cuerpo: ByteArray) {
        fun encabezado(nombre: String) = encabezados.entries.firstOrNull { it.key.equals(nombre, true) }?.value.orEmpty()
        val texto get() = String(cuerpo, Charsets.UTF_8).trimStart('\uFEFF', ' ', '\r', '\n')
    }

    private const val NAVEGADOR =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/140.0.0.0 Safari/537.36"
    private const val MAXIMO = 512 * 1024L

    private val http by lazy {
        OkHttpClient.Builder().connectTimeout(8, TimeUnit.SECONDS).readTimeout(8, TimeUnit.SECONDS)
            .callTimeout(15, TimeUnit.SECONDS).build()
    }

    private fun pedir(url: String, encabezados: Map<String, String>): Respuesta {
        val pedido = Request.Builder().url(url).apply { encabezados.forEach { (k, v) -> header(k, v) } }.build()
        return http.newCall(pedido).execute().use { r ->
            // Solo el principio: alcanza para saber si lo da, y no se baja el video
            val fuente = r.body?.source()
            fuente?.request(MAXIMO)
            val cuerpo = fuente?.buffer?.let { it.readByteArray(minOf(it.size, MAXIMO)) } ?: ByteArray(0)
            Respuesta(r.code, r.request.url.toString(), r.headers.toMap(), cuerpo)
        }
    }

    /**
     * null si un navegador lo puede abrir desde la página [origen]; si no, el motivo para mostrar.
     * Se llama desde un hilo de fondo.
     */
    fun motivo(enlace: Enlace, origen: String, pedir: (String, Map<String, String>) -> Respuesta = ::pedir): String? = try {
        when {
            !seguro(enlace.url) -> tr("no usa https")
            enlace.esHls -> lista(enlace.url, origen, pedir, 0)
            else -> archivo(enlace.url, pedir)
        }
    } catch (e: Exception) {
        tr("no responde")
    }

    /** El servidor de salas solo acepta estos. */
    fun seguro(url: String): Boolean {
        val u = runCatching { URI(url) }.getOrNull() ?: return false
        return url.length <= 4096 && u.scheme.equals("https", true) && !u.host.isNullOrBlank() && u.userInfo == null
    }

    /** Un archivo suelto (.mp4): el navegador lo abre sin pedir permiso para leerlo, pero el servidor lo tiene que dar. */
    private fun archivo(url: String, pedir: (String, Map<String, String>) -> Respuesta): String? {
        val r = pedir(url, mapOf("User-Agent" to NAVEGADOR, "Accept" to "*/*", "Range" to "bytes=0-65535",
            "Sec-Fetch-Dest" to "video", "Sec-Fetch-Mode" to "no-cors", "Sec-Fetch-Site" to "cross-site"))
        return rechazo(r) ?: when {
            !seguro(r.url) -> tr("no usa https")
            r.encabezado("Cross-Origin-Resource-Policy").trim().lowercase() in setOf("same-origin", "same-site") -> tr("solo deja verlo en su página")
            else -> null
        }
    }

    /** HLS: la página lee la lista, la clave y los pedazos, y para todos el servidor tiene que permitir a otras webs (CORS). */
    private fun lista(url: String, origen: String, pedir: (String, Map<String, String>) -> Respuesta, nivel: Int): String? {
        val r = leer(url, origen, pedir).let { (r, no) -> if (no != null) return no; r }
        val texto = r.texto
        if (!texto.startsWith("#EXTM3U")) return tr("no dio el video")
        val renglones = texto.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        fun completo(x: String) = URI(r.url).resolve(x.replace(" ", "%20")).toString()

        val calidad = renglones.indexOfFirst { it.startsWith("#EXT-X-STREAM-INF") }
        if (calidad >= 0) {
            val siguiente = renglones.drop(calidad + 1).firstOrNull { !it.startsWith("#") }
            if (siguiente == null || nivel > 0) return tr("no dio el video")
            return lista(completo(siguiente), origen, pedir, nivel + 1)
        }
        if (renglones.any { it.startsWith("#EXT-X-KEY") && it.contains("SAMPLE-AES") }) return tr("tiene protección")
        val clave = renglones.firstOrNull { it.startsWith("#EXT-X-KEY") }?.let { Regex("URI=\"([^\"]+)\"").find(it)?.groupValues?.get(1) }
        val pedazo = renglones.firstOrNull { !it.startsWith("#") } ?: return tr("no dio el video")
        for (x in listOfNotNull(clave, pedazo)) leer(completo(x), origen, pedir).second?.let { return it }
        return null
    }

    private fun leer(url: String, origen: String, pedir: (String, Map<String, String>) -> Respuesta): Pair<Respuesta, String?> {
        if (!seguro(url)) return Respuesta(0, url, emptyMap(), ByteArray(0)) to tr("no usa https")
        val r = pedir(url, mapOf("User-Agent" to NAVEGADOR, "Accept" to "*/*", "Origin" to origen,
            "Sec-Fetch-Dest" to "empty", "Sec-Fetch-Mode" to "cors", "Sec-Fetch-Site" to "cross-site"))
        val permitido = r.encabezado("Access-Control-Allow-Origin").trim()
        return r to (rechazo(r) ?: if (permitido == "*" || permitido.equals(origen, true)) null else tr("no deja verlo en otra web"))
    }

    private fun rechazo(r: Respuesta): String? = when {
        r.codigo !in 200..299 -> tr("lo rechazó ({0})", r.codigo)
        r.cuerpo.isEmpty() || r.encabezado("Content-Type").contains("text/html", true) && r.texto.startsWith("<") -> tr("no dio el video")
        else -> null
    }
}

/**
 * Prueba uno por uno los servidores de un episodio y recuerda cuáles sirven para la web.
 * [servidores] y cada [Servidor.obtener] se llaman en un hilo de fondo; [alCambiar] también avisa desde ahí.
 */
class PruebaWeb(
    val urlEpisodio: String,
    private val origen: String,
    private val servidores: () -> List<Servidor>,
    private val revisar: (VideoEnWeb.Enlace, String) -> String? = { e, o -> VideoEnWeb.motivo(e, o) },
    private val alCambiar: (PruebaWeb) -> Unit
) {
    class Servidor(val nombre: String, val obtener: () -> VideoEnWeb.Enlace?)
    enum class Estado { ESPERA, PROBANDO, SIRVE, NO }
    class Fila(val nombre: String, val estado: Estado, val motivo: String = "", val enlace: VideoEnWeb.Enlace? = null)

    @Volatile var filas: List<Fila> = emptyList()
        private set
    @Volatile var trabajando = false
        private set
    /** La que se está mostrando en la web. */
    @Volatile var elegida: Fila? = null
    @Volatile private var cancelada = false
    private var lista: List<Servidor>? = null

    val terminada get() = !trabajando && filas.none { it.estado == Estado.ESPERA }

    /** Sigue desde donde quedó hasta encontrar uno que sirva, o hasta el final si [todos]. */
    @Synchronized
    fun probar(todos: Boolean, alEncontrar: (Fila) -> Unit = {}) {
        if (trabajando || cancelada) return
        trabajando = true
        Thread({
            try {
                val s = lista ?: servidores().also { nuevos ->
                    lista = nuevos
                    filas = nuevos.map { Fila(it.nombre, Estado.ESPERA) }
                }
                avisar()
                for (i in s.indices) {
                    if (cancelada) break
                    if (filas[i].estado != Estado.ESPERA) continue
                    cambiar(i, Fila(s[i].nombre, Estado.PROBANDO))
                    val enlace = runCatching { s[i].obtener() }.getOrNull()
                    if (cancelada) break
                    val no = if (enlace == null) tr("no dio el video") else revisar(enlace, origen)
                    val fila = if (no == null) Fila(s[i].nombre, Estado.SIRVE, enlace = enlace) else Fila(s[i].nombre, Estado.NO, no)
                    cambiar(i, fila)
                    if (no == null && !cancelada) {
                        alEncontrar(fila)
                        if (!todos) break
                    }
                }
            } catch (e: Exception) {
                // sin servidores: queda la lista vacía
            } finally {
                trabajando = false
                avisar()
            }
        }, "prueba-web").apply { isDaemon = true }.start()
    }

    fun cancelar() { cancelada = true }

    private fun cambiar(i: Int, f: Fila) { filas = filas.toMutableList().also { it[i] = f }; avisar() }
    private fun avisar() { if (!cancelada) alCambiar(this) }
}

/**
 * El video de la sala en la página web: busca un servidor que sirva y se lo manda a la sala.
 * Guarda la última búsqueda, así la pantalla la puede mostrar aunque haya empezado sola.
 * [alCambiar] y [alMostrar] llegan desde un hilo de fondo; [alMostrar] recibe null si ninguno sirvió.
 */
class VideoDeLaSala(private val alCambiar: () -> Unit, private val alMostrar: (PruebaWeb.Fila?) -> Unit) {
    @Volatile var prueba: PruebaWeb? = null
        private set

    @Synchronized
    fun buscar(c: ClienteSala, urlEpisodio: String, servidores: () -> List<PruebaWeb.Servidor>) {
        prueba?.cancelar()
        val p = PruebaWeb(urlEpisodio, c.origenWeb, servidores) { p ->
            alCambiar()
            if (p === prueba && p.terminada && p.filas.none { it.estado == PruebaWeb.Estado.SIRVE }) alMostrar(null)
        }
        prueba = p
        p.probar(todos = false) { usar(c, p, it) }
        alCambiar()
    }

    /** Para llamar seguido: si [urlEpisodio] es lo que ve la sala y la web todavía no tiene video, lo busca una vez. */
    @Synchronized
    fun revisar(c: ClienteSala, urlEpisodio: String, servidores: () -> List<PruebaWeb.Servidor>) {
        val s = c.sala ?: return
        if (!c.conectado || !c.permiteVideoWeb || !c.puedoControlar || s.enWeb) return
        if (s.medio?.urlEpisodio?.trimEnd('/') != urlEpisodio.trimEnd('/') || prueba?.urlEpisodio == urlEpisodio) return
        buscar(c, urlEpisodio, servidores)
    }

    /** Muestra ese en la web. false si la sala ya no está en ese episodio. */
    fun usar(c: ClienteSala, p: PruebaWeb, f: PruebaWeb.Fila): Boolean {
        val enlace = f.enlace ?: return false
        if (p !== prueba || !c.mostrarEnWeb(p.urlEpisodio, enlace)) return false
        p.elegida = f
        alCambiar()
        alMostrar(f)
        return true
    }

    @Synchronized
    fun limpiar() { prueba?.cancelar(); prueba = null; alCambiar() }
}
