package com.duwongsoftware.nyanime.escritorio.nucleo

import android.util.Log
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.io.BufferedInputStream
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.io.SequenceInputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * Servidor local (solo 127.0.0.1) que hace de intermediario entre VLC y los servidores de video.
 *
 * Los servidores piden encabezados que VLC no sabe mandar (Origin, Sec-Fetch-*, cookies...),
 * así que VLC le pide todo a este proxy y el proxy lo pide afuera con los encabezados correctos.
 * En las listas HLS (.m3u8) se reescriben los links para que las partes también pasen por acá,
 * y a las partes .ts disfrazadas de imagen (bytes basura al principio) se les saca lo que sobra.
 */
object ProxyVideo {
    private const val TAG = "ProxyVideo"

    private class Registro(val url: String, val encabezados: Map<String, String>)

    private val registros = ConcurrentHashMap<String, Registro>()
    /** En modo desarrollo se anota cada pedido. */
    var detallado = false
    private var servidor: HttpServer? = null
    private var puerto = 0

    private val cliente: HttpClient = HttpClient.newBuilder()
        .followRedirects(HttpClient.Redirect.NORMAL)
        .connectTimeout(Duration.ofSeconds(15))
        .version(HttpClient.Version.HTTP_1_1)
        .build()

    /** Encabezados que Java no deja poner a mano (los maneja solo). */
    private val prohibidos = setOf("host", "connection", "content-length", "expect", "upgrade")

    @Synchronized
    fun iniciar() {
        if (servidor != null) return
        val s = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)
        s.executor = Executors.newCachedThreadPool { r -> Thread(r, "proxy-video").apply { isDaemon = true } }
        s.createContext("/") { ex ->
            try {
                atender(ex)
            } catch (e: Throwable) {
                if (e !is IOException) Log.w(TAG, "Error atendiendo ${ex.requestURI}", e)
                runCatching { ex.sendResponseHeaders(502, -1) }
            } finally {
                runCatching { ex.close() }
            }
        }
        s.start()
        servidor = s
        puerto = s.address.port
        Log.i(TAG, "Proxy de video en 127.0.0.1:$puerto")
    }

    /** Devuelve el link local que hay que darle a VLC para [video]. */
    fun registrar(video: VideoExtraido): String {
        if (video.url.startsWith("file:")) return video.url // descargado: VLC lo abre directo
        iniciar()
        val id = UUID.randomUUID().toString().replace("-", "").take(16)
        registros[id] = Registro(video.url, video.encabezados)
        val nombre = if (video.esHls) "video.m3u8" else "video.mp4"
        return "http://127.0.0.1:$puerto/v/$id/$nombre"
    }

    /** [parte]: 0 = lista/clave/otro, 1 = parte de video (TS o a averiguar), 2 = parte fMP4 (la lista tiene #EXT-X-MAP). */
    private fun enlace(id: String, url: String, parte: Int) =
        "http://127.0.0.1:$puerto/r/$id?${if (parte > 0) "s=$parte&" else ""}u=" + URLEncoder.encode(url, Charsets.UTF_8)

    private fun atender(ex: HttpExchange) {
        val partes = ex.requestURI.path.split('/').filter { it.isNotEmpty() }
        val id = partes.getOrNull(1) ?: return ex.sendResponseHeaders(404, -1)
        val registro = registros[id] ?: return ex.sendResponseHeaders(404, -1)
        val query = parametros(ex.requestURI.rawQuery)
        val destino = when (partes.firstOrNull()) {
            "v" -> registro.url
            "r" -> query["u"] ?: return ex.sendResponseHeaders(400, -1)
            else -> return ex.sendResponseHeaders(404, -1)
        }
        val esParte = query["s"] == "1"
        val esFmp4 = query["s"] == "2"

        val pedido = HttpRequest.newBuilder(URI(destino)).GET().timeout(Duration.ofSeconds(30))
        registro.encabezados.forEach { (k, v) -> if (k.lowercase() !in prohibidos) runCatching { pedido.setHeader(k, v) } }
        ex.requestHeaders.getFirst("Range")?.let { pedido.setHeader("Range", it) }
        val r = cliente.send(pedido.build(), HttpResponse.BodyHandlers.ofInputStream())

        val cuerpo = BufferedInputStream(r.body(), 64 * 1024)
        if (detallado) Log.i(TAG, "${ex.requestMethod} ${partes.first()} rango=${ex.requestHeaders.getFirst("Range")} -> ${r.statusCode()} " +
            "${r.headers().firstValue("Content-Type").orElse("?")} ${destino.take(140)}")
        if (r.statusCode() >= 400) {
            cuerpo.close()
            Log.w(TAG, "HTTP ${r.statusCode()} en $destino")
            return ex.sendResponseHeaders(r.statusCode(), -1)
        }

        // ¿Es una lista HLS? Se mira el contenido (Streamwish da listas que terminan en .txt)
        cuerpo.mark(16)
        val inicio = ByteArray(7)
        val leidos = cuerpo.readNBytes(inicio, 0, 7)
        cuerpo.reset()
        if (leidos == 7 && String(inicio, Charsets.ISO_8859_1) == "#EXTM3U") {
            val texto = cuerpo.readBytes().toString(Charsets.UTF_8)
            val nueva = reescribir(texto, r.uri().toString(), id).toByteArray(Charsets.UTF_8)
            ex.responseHeaders.set("Content-Type", "application/vnd.apple.mpegurl")
            ex.sendResponseHeaders(200, nueva.size.toLong())
            ex.responseBody.use { it.write(nueva) }
            return
        }

        var tipo = r.headers().firstValue("Content-Type").orElse("")
        if (esFmp4) tipo = "video/mp4"
        if (esParte) {
            // Las partes suelen venir disfrazadas (.html, .png, .jpg): se mira qué son de verdad,
            // porque VLC elige cómo leerlas según el tipo que le decimos
            cuerpo.mark(16)
            val cabeza = ByteArray(12)
            val n = cuerpo.readNBytes(cabeza, 0, 12)
            cuerpo.reset()
            val caja = if (n >= 8) String(cabeza, 4, 4, Charsets.ISO_8859_1) else ""
            if (caja in setOf("ftyp", "styp", "moof", "sidx", "moov", "emsg")) {
                tipo = "video/mp4"
            } else if (n > 0 && destino.substringBefore('?').substringAfterLast('.').lowercase() !in setOf("aac", "mp3", "vtt", "webvtt", "key")) {
                // MPEG-TS, posiblemente con bytes basura adelante: se limpian y se manda sin largo fijo
                ex.responseHeaders.set("Content-Type", "video/mp2t")
                ex.sendResponseHeaders(200, 0)
                ex.responseBody.use { salida -> limpiarTs(cuerpo).use { it.copyTo(salida, 64 * 1024) } }
                return
            }
        }

        if (tipo.isNotBlank()) ex.responseHeaders.set("Content-Type", tipo)
        for (h in listOf("Content-Range", "Accept-Ranges")) r.headers().firstValue(h).ifPresent { ex.responseHeaders.set(h, it) }
        val largo = r.headers().firstValueAsLong("Content-Length").orElse(-1)
        ex.sendResponseHeaders(r.statusCode(), if (largo > 0) largo else 0)
        ex.responseBody.use { salida -> cuerpo.use { it.copyTo(salida, 64 * 1024) } }
    }

    /** Cambia cada link de la lista por uno que pasa por el proxy. */
    private fun reescribir(texto: String, base: String, id: String): String {
        val baseUri = URI(base)
        fun absoluto(link: String) = runCatching { baseUri.resolve(link.trim()).toString() }.getOrDefault(link)
        val atributoUri = Regex("""URI="([^"]+)"""")
        var siguienteEsLista = false
        val fmp4 = texto.contains("#EXT-X-MAP")
        return texto.lineSequence().joinToString("\n") { linea ->
            val l = linea.trim()
            when {
                l.isEmpty() -> linea
                l.startsWith("#") -> {
                    siguienteEsLista = l.startsWith("#EXT-X-STREAM-INF")
                    atributoUri.replace(linea) { m -> "URI=\"" + enlace(id, absoluto(m.groupValues[1]), parte = if (fmp4 && l.startsWith("#EXT-X-MAP")) 2 else 0) + "\"" }
                }
                else -> {
                    val esLista = siguienteEsLista || l.substringBefore('?').endsWith(".m3u8")
                    siguienteEsLista = false
                    enlace(id, absoluto(l), parte = if (esLista) 0 else if (fmp4) 2 else 1)
                }
            }
        }
    }

    /** Saca los bytes que algunos servidores ponen antes del primer paquete MPEG-TS (0x47). */
    private fun limpiarTs(entrada: InputStream): InputStream {
        val buffer = ByteArray(64 * 1024)
        var n = 0
        while (n < buffer.size) {
            val r = entrada.read(buffer, n, buffer.size - n)
            if (r < 0) break
            n += r
            if (n >= 188 * 3 + 1) break
        }
        var inicio = 0
        val caja = if (n >= 8) String(buffer, 4, 4, Charsets.ISO_8859_1) else ""
        val esMp4 = caja == "ftyp" || caja == "styp" || caja == "moof" || caja == "sidx"
        if (n > 0 && buffer[0] != 0x47.toByte() && !esMp4) {
            inicio = (0 until n).firstOrNull { i ->
                buffer[i] == 0x47.toByte() && (i + 188 >= n || buffer[i + 188] == 0x47.toByte()) &&
                    (i + 376 >= n || buffer[i + 376] == 0x47.toByte())
            } ?: 0
        }
        return SequenceInputStream(ByteArrayInputStream(buffer, inicio, n - inicio), entrada)
    }

    private fun parametros(query: String?): Map<String, String> =
        query.orEmpty().split('&').filter { it.contains('=') }.associate {
            it.substringBefore('=') to URLDecoder.decode(it.substringAfter('='), Charsets.UTF_8)
        }
}
