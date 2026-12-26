package com.duwongsoftware.nyanime.escritorio.nucleo

import android.util.Base64
import android.util.Log
import com.duwongsoftware.nyanime.api.RedFuente as Red
import org.json.JSONObject
import org.jsoup.Connection
import org.jsoup.Jsoup
import java.net.URI

/**
 * Un video listo para el reproductor: el link y los encabezados que hay que mandar al pedirlo.
 * [clave] identifica de dónde salió (el link del servidor o el id de la extensión), para no
 * volver a probar el mismo cuando falla y se busca otro.
 */
data class VideoExtraido(
    val url: String,
    val encabezados: Map<String, String>,
    val servidor: String,
    val clave: String,
    /** true si es HLS aunque el link no diga "m3u8" (ej. Streamwish da listas que terminan en .txt). */
    val esHls: Boolean = url.contains("m3u8", ignoreCase = true)
)

/**
 * Extractores propios para los servidores de video que usan las webs de anime
 * (VOE, Streamwish/Vidhide/Lulustream, Mixdrop, MP4Upload, Streamtape, Doodstream, Uqload, Mediafire...).
 *
 * En vez de abrir el reproductor del servidor en un WebView y esperar a que pida el video,
 * se baja la página del reproductor y se saca el link directo de ahí. Es más rápido y no depende
 * de que el usuario toque "play".
 *
 * Se detecta por el CONTENIDO de la página y no solo por el dominio, porque estos servidores
 * cambian de dominio seguido (voe.sx redirige a dominios al azar, streamwish usa hgcloud, hanerix, etc.).
 *
 * Todo se llama desde un hilo de fondo.
 */
object Extractores {
    private const val TAG = "Extractores"
    private const val TIMEOUT_MS = 15_000

    /**
     * Servidores que NO se pueden sacar sin el navegador:
     *  - Filemoon / Byse: piden una prueba anti‑bots (proof of work y a veces captcha de imágenes).
     *  - Mega: el video viene cifrado y lo descifra su propio reproductor.
     *  - 1Fichier / TransferIt: son páginas de descarga con espera.
     * Para estos la app sigue usando el WebView (el usuario lo ve y lo resuelve él).
     */
    private val SOLO_NAVEGADOR = listOf("filemoon", "byse", "mega.nz", "mega", "1fichier", "transfer.it", "transferit")

    /** ¿Vale la pena intentar sacar el video de este servidor sin navegador? */
    fun puedeExtraer(url: String, nombre: String = ""): Boolean {
        val texto = (nombre + " " + host(url)).lowercase()
        return url.startsWith("http") && SOLO_NAVEGADOR.none { texto.contains(it) }
    }

    /**
     * Orden en que se prueban los servidores cuando la extensión no da el video directo:
     * primero los que suelen andar mejor y más rápido. Menor = antes.
     */
    fun prioridad(url: String, nombre: String = ""): Int {
        val t = (nombre + " " + host(url)).lowercase()
        return when {
            listOf("desu", "magi", "hls", "zilla").any { t.contains(it) } -> 0
            listOf("streamwish", "vidhide", "lulu", "hgcloud", "filelions", "swish", "wish").any { t.contains(it) } -> 1
            t.contains("voe") -> 2
            t.contains("mp4upload") -> 3
            listOf("mixdrop", "mxdrop").any { t.contains(it) } -> 4
            t.contains("streamtape") -> 5
            listOf("dood", "dsvplay", "d000d", "ds2play").any { t.contains(it) } -> 6
            t.contains("mediafire") -> 8
            else -> 7
        }
    }

    /**
     * Saca el link directo del reproductor [urlServidor], o null si no se pudo
     * (archivo borrado, servidor caído, formato desconocido).
     * @param referer la página del episodio (algunos servidores solo responden si venís de la web).
     */
    fun extraer(urlServidor: String, nombre: String = "", referer: String? = null): VideoExtraido? {
        if (!puedeExtraer(urlServidor, nombre)) return null
        return try {
            extraerSinAtrapar(urlServidor, nombre.ifBlank { host(urlServidor) }, referer)
        } catch (e: Throwable) {
            Log.w(TAG, "No se pudo sacar el video de $nombre ($urlServidor): ${e.message}")
            null
        }
    }

    private fun extraerSinAtrapar(urlServidor: String, nombre: String, referer: String?): VideoExtraido? {
        // zilla-networks (AnimeAV1): /play/ID es el reproductor, /m3u8/ID la lista
        if (urlServidor.contains("zilla-networks.com/play/")) {
            val link = urlServidor.replace("/play/", "/m3u8/")
            // Cloudflare de zilla rechaza (403) los segmentos que no parecen pedidos del propio reproductor
            val enc = encabezadosPara("https://player.zilla-networks.com/") + mapOf(
                "Sec-Fetch-Dest" to "empty", "Sec-Fetch-Mode" to "cors", "Sec-Fetch-Site" to "same-origin"
            ) - "Origin"
            return VideoExtraido(link, enc, nombre, urlServidor, esHls = true)
        }

        var pagina = pedir(urlServidor, referer) ?: return null

        // VOE: la primera página solo redirige con JavaScript a un dominio al azar
        Regex("""window\.location\.href\s*=\s*['"](https?://[^'"]+)['"]""").find(pagina.html)?.let {
            if (pagina.html.length < 5000) pagina = pedir(it.groupValues[1], urlServidor) ?: return null
        }

        return analizar(pagina.html, pagina.url, nombre, urlServidor)
    }

    /** Busca el video en el HTML ya bajado de un reproductor (separado de la red para poder probarlo). */
    internal fun analizar(html: String, urlPagina: String, nombre: String, urlServidor: String): VideoExtraido? {
        val pagina = Pagina(html, urlPagina)
        if (archivoBorrado(html)) {
            Log.i(TAG, "$nombre: el archivo ya no existe")
            return null
        }
        val desempaquetado = Desempaquetador.todos(html)
        val todo = if (desempaquetado.isEmpty()) html else html + "\n" + desempaquetado
        fun listo(link: String, hls: Boolean = link.contains("m3u8", true)) =
            VideoExtraido(absoluto(link, pagina.url), encabezadosPara(pagina.url, hls), nombre, urlServidor, esHls = hls)

        voe(html)?.let { (link, hls) -> return listo(link, hls) }
        streamtape(html)?.let { return listo(it, hls = false) }
        dood(html, pagina.url)?.let { return listo(it, hls = false) }

        // Mixdrop: MDCore.wurl="//servidor/v2/ID.mp4?..."
        Regex("""MDCore\.wurl\s*=\s*"([^"]+)"""").find(todo)?.groupValues?.get(1)?.let {
            return listo(if (it.startsWith("//")) "https:$it" else it, hls = false)
        }

        // Streamwish / Vidhide / Lulustream: var links={"hls4":"/stream/..","hls3":"https://...txt","hls2":"https://...m3u8"}
        for (clave in listOf("hls2", "hls4", "hls3")) {
            Regex(""""$clave"\s*:\s*"([^"]+)"""").find(todo)?.groupValues?.get(1)?.takeIf { it.isNotBlank() }?.let {
                return listo(it, hls = true)
            }
        }

        // Reproductores de jkanime (Desu): url: atob('aHR0cHM6Ly...')
        Regex("""atob\(\s*['"]([A-Za-z0-9+/=_-]{20,})['"]\s*\)""").findAll(todo).forEach { m ->
            val texto = runCatching { String(Base64.decode(m.groupValues[1], Base64.DEFAULT)).trim() }.getOrNull()
            if (texto != null && texto.startsWith("http") && esVideo(texto)) return listo(texto)
        }

        // JWPlayer y parecidos: file:"..." / sources:["..."] / src:"..."
        Regex("""(?:file|src)\s*:\s*["'](https?:)?(//[^"']+?\.(?:m3u8|mp4)(?=[?"'&#])[^"']*)["']""").find(todo)?.let {
            return listo((it.groupValues[1].ifBlank { "https:" }) + it.groupValues[2])
        }
        Regex("""sources\s*:\s*\[\s*["'](https?://[^"']+)["']""").find(todo)?.let {
            return listo(it.groupValues[1])
        }

        // Cualquier .m3u8 o .mp4 suelto en la página (Magi de jkanime, MP4Upload, Uqload...)
        Regex("""https?://[^"'\s<>\\]+\.m3u8(?=["'\s<>\\?&#]|$)[^"'\s<>\\]*""").find(todo)?.let { return listo(it.value, hls = true) }
        Regex("""https?://[^"'\s<>\\]+\.mp4(?=["'\s<>\\?&#]|$)(?:\?[^"'\s<>\\]*)?""").findAll(todo)
            .map { it.value }
            .firstOrNull { !it.contains("test-videos") && !it.contains("/thumb") }
            ?.let { return listo(it, hls = false) }

        // Mediafire: botón de descarga directa
        Regex("""href="(https?://download[^"]+)"""").find(html)?.let { return listo(it.groupValues[1], hls = false) }

        Log.i(TAG, "$nombre: no se reconoció el reproductor (${pagina.url})")
        return null
    }

    // ------------------------------------------------------------------ servidores puntuales

    /**
     * VOE guarda los datos del reproductor en <script type="application/json">["..."]</script>,
     * mezclados así: ROT13 -> separadores basura -> base64 -> cada letra corrida 3 lugares ->
     * texto al revés -> base64 -> JSON con "source" (HLS) y "direct_access_url" (MP4).
     */
    private fun voe(html: String): Pair<String, Boolean>? {
        val codificado = Regex("""<script[^>]+type=["']application/json["'][^>]*>\s*\[\s*"([^"]+)"""")
            .find(html)?.groupValues?.get(1) ?: return null
        return try {
            var s = rot13(codificado)
            for (basura in listOf("@$", "^^", "~@", "%?", "*~", "!!", "#&")) s = s.replace(basura, "_")
            s = s.replace("_", "")
            s = String(Base64.decode(s, Base64.DEFAULT), Charsets.ISO_8859_1)
            s = String(CharArray(s.length) { (s[it].code - 3).toChar() })
            s = s.reversed()
            val json = JSONObject(String(Base64.decode(s, Base64.DEFAULT), Charsets.UTF_8))
            val hls = json.optString("source")
            val mp4 = json.optString("direct_access_url")
            when {
                hls.startsWith("http") -> hls to true
                mp4.startsWith("http") -> mp4 to false
                else -> null
            }
        } catch (e: Exception) {
            Log.w(TAG, "VOE cambió la forma de esconder el video", e)
            null
        }
    }

    private fun rot13(s: String) = String(CharArray(s.length) {
        val c = s[it]
        when (c) {
            in 'a'..'z' -> 'a' + (c - 'a' + 13) % 26
            in 'A'..'Z' -> 'A' + (c - 'A' + 13) % 26
            else -> c
        }
    })

    /**
     * Streamtape arma el link con JavaScript para esquivar bots que leen el HTML:
     * innerHTML = '//streamtape.com/get_video?id' + ('xcd=ID&expires=..&token=..').substring(2).substring(1);
     * (el div "robotlink" que ya viene en el HTML tiene un token falso)
     */
    private fun streamtape(html: String): String? {
        val m = Regex("""getElementById\('robotlink'\)\.innerHTML\s*=\s*'([^']+)'\s*\+\s*\('([^']+)'\)((?:\.substring\(\d+\))*)""")
            .find(html) ?: return null
        var resto = m.groupValues[2]
        Regex("""\.substring\((\d+)\)""").findAll(m.groupValues[3]).forEach {
            resto = resto.drop(it.groupValues[1].toInt())
        }
        val link = (m.groupValues[1] + resto).let { if (it.startsWith("//")) "https:$it" else it }
        return "$link&stream=1"
    }

    /**
     * Doodstream: la página pide /pass_md5/... (con la misma página como Referer) y al resultado le
     * agrega 10 letras al azar + ?token=...&expiry=<hora>.
     */
    private fun dood(html: String, urlPagina: String): String? {
        val ruta = Regex("""/pass_md5/[^'"\s]+""").find(html)?.value ?: return null
        val token = Regex("""[?&]token=([^&'"\s]+)""").find(html.substringAfter("makePlay", html))?.groupValues?.get(1)
            ?: ruta.substringAfterLast("/")
        val base = conexion(absoluto(ruta, urlPagina), urlPagina).execute().body().trim()
        if (!base.startsWith("http")) return null
        val letras = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789"
        val azar = String(CharArray(10) { letras.random() })
        return "$base$azar?token=$token&expiry=${System.currentTimeMillis()}"
    }

    // ------------------------------------------------------------------ red y utilidades

    private class Pagina(val html: String, val url: String)

    private fun conexion(url: String, referer: String?): Connection =
        Jsoup.connect(url)
            .userAgent(Red.USER_AGENT)
            .timeout(TIMEOUT_MS)
            .maxBodySize(0)
            .ignoreContentType(true)
            .ignoreHttpErrors(true)
            .followRedirects(true)
            .header("Accept-Language", "es-ES,es;q=0.9,en;q=0.8")
            .apply { if (!referer.isNullOrBlank()) referrer(referer) }

    private fun pedir(url: String, referer: String?): Pagina? {
        val r = conexion(url, referer).execute()
        if (r.statusCode() !in 200..299) {
            Log.i(TAG, "HTTP ${r.statusCode()} en $url")
            return null
        }
        return Pagina(r.body(), r.url().toString())
    }

    private fun archivoBorrado(html: String): Boolean {
        val corto = html.length < 3000
        val t = html.lowercase()
        return (corto && (t.contains("no longer available") || t.contains("file not found") || t.contains("was deleted"))) ||
                t.contains("<title>file not found") || t.contains("video not found") && corto
    }

    private fun esVideo(url: String) = url.contains(".m3u8", true) || url.contains(".mp4", true) || url.contains("/stream", true)

    private fun host(url: String): String = runCatching { URI(url.trim()).host.orEmpty() }.getOrDefault("")

    private fun origen(url: String): String = runCatching {
        val u = URI(url.trim()); "${u.scheme}://${u.host}${if (u.port > 0) ":${u.port}" else ""}"
    }.getOrDefault("")

    private fun absoluto(link: String, base: String): String = when {
        link.startsWith("http") -> link
        link.startsWith("//") -> "https:$link"
        else -> runCatching { URI(base).resolve(link).toString() }.getOrDefault(link)
    }

    /**
     * Los servidores revisan que el video se pida "desde" su propio reproductor.
     * Origin solo va en HLS: el navegador lo manda al pedir listas por JavaScript,
     * pero no al reproducir un .mp4 directo (y algunos servidores rechazan lo que no cuadra).
     */
    private fun encabezadosPara(urlReproductor: String, hls: Boolean = true): Map<String, String> {
        val o = origen(urlReproductor)
        val base = mapOf("User-Agent" to Red.USER_AGENT, "Referer" to "$o/", "Accept" to "*/*")
        return if (hls) base + ("Origin" to o) else base
    }
}

/**
 * Desarma el JavaScript "empaquetado" (eval(function(p,a,c,k,e,d){...})) que usan muchos
 * reproductores para esconder el link. No ejecuta nada: es solo reemplazar palabras.
 */
object Desempaquetador {
    private const val DIGITOS = "0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ"
    private const val INICIO = "eval(function(p,a,c,k,e,"

    /** Todos los bloques empaquetados de la página, ya desarmados y unidos. */
    fun todos(html: String): String {
        val partes = mutableListOf<String>()
        var desde = 0
        while (true) {
            val i = html.indexOf(INICIO, desde)
            if (i < 0) break
            desempaquetar(html, i)?.let { partes += it }
            desde = i + INICIO.length
        }
        return partes.joinToString("\n")
    }

    /**
     * Lee a mano los argumentos }('codigo', base, cantidad, 'pal|abras'.split('|')
     * (con expresiones regulares se cuelga con códigos largos).
     */
    private fun desempaquetar(html: String, inicio: Int): String? {
        val abre = html.indexOf("}('", inicio).takeIf { it >= 0 } ?: return null
        val (codigo, finCodigo) = leerTexto(html, abre + 3) ?: return null
        val numeros = Regex("""^\s*,\s*(\d+)\s*,\s*(\d+)\s*,\s*'""").find(html.substring(finCodigo + 1, minOf(html.length, finCodigo + 40)))
            ?: return null
        val base = numeros.groupValues[1].toInt()
        val cantidad = numeros.groupValues[2].toInt()
        val (palabrasTexto, _) = leerTexto(html, finCodigo + 1 + numeros.range.last + 1) ?: return null
        val palabras = palabrasTexto.split('|')
        if (base !in 2..62) return null

        val diccionario = HashMap<String, String>(cantidad * 2)
        for (n in 0 until cantidad) {
            val clave = enBase(n, base)
            diccionario[clave] = palabras.getOrNull(n)?.takeIf { it.isNotEmpty() } ?: clave
        }
        return Regex("""\b\w+\b""").replace(codigo) { diccionario[it.value] ?: it.value }
    }

    /** Lee un texto entre comillas simples de JavaScript desde [desde]; devuelve (texto, posición de la comilla final). */
    private fun leerTexto(s: String, desde: Int): Pair<String, Int>? {
        val sb = StringBuilder()
        var i = desde
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && i + 1 < s.length) {
                when (val sig = s[i + 1]) {
                    'n' -> sb.append('\n')
                    't' -> sb.append('\t')
                    else -> sb.append(sig)
                }
                i += 2
                continue
            }
            if (c == '\'') return sb.toString() to i
            sb.append(c)
            i++
        }
        return null
    }

    private fun enBase(numero: Int, base: Int): String {
        if (numero == 0) return "0"
        var n = numero
        val sb = StringBuilder()
        while (n > 0) {
            sb.append(DIGITOS[n % base])
            n /= base
        }
        return sb.reverse().toString()
    }
}
