package com.duwongsoftware.nyanime.escritorio.transmision

import com.duwongsoftware.nyanime.idioma.tr
import android.util.Base64
import android.util.Log
import com.duwongsoftware.nyanime.escritorio.nucleo.Descargas
import fi.iki.elonen.NanoHTTPD
import java.io.BufferedInputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.URI
import java.net.URL
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Mini servidor HTTP dentro de la PC para que el televisor pueda reproducir los videos.
 *
 * El televisor no puede abrir directamente los links de los servidores de anime, porque
 * esos servidores exigen encabezados (Referer, Origin, User-Agent) que la tele no manda.
 * Entonces la tele le pide el video a la PC, y la PC se lo pide al servidor
 * con los encabezados correctos y se lo pasa:
 *
 *   TV  --->  http://IP_DEL_CELULAR:PUERTO/p/<token>/<link en base64>/video.mp4  --->  servidor real
 *
 * Con HLS (.m3u8) la lista se reescribe para que cada parte (segmento, clave, subtítulo)
 * también pase por acá. Los episodios descargados (content:// o archivos) se sirven directo.
 */
object ServidorTransmision {
    private const val TAG = "ServidorTransmision"

    private var servidor: Servidor? = null
    /** IP de la tele a la que se transmite: se usa la IP de la PC que esté en su misma red. */
    @Volatile var ipTele: String? = null

    /** Encabezados de cada video que se está transmitiendo (por token). */
    private val origenes = ConcurrentHashMap<String, Map<String, String>>()
    /** Archivos locales (descargas) por token. */
    private val locales = ConcurrentHashMap<String, String>()
    /** Listas HLS convertidas en un video continuo, por token. */
    private val flujos = ConcurrentHashMap<String, FlujoHls>()
    /** Videos que VLC convierte para la tele: link local (por el proxy de la app), por token. */
    private val conversiones = ConcurrentHashMap<String, String>()

    /** Bytes que ya se le mandaron a la tele (para saber si de verdad está recibiendo el video). */
    private val enviados = java.util.concurrent.atomic.AtomicLong()
    val bytesEnviados: Long get() = enviados.get()

    /** Cuenta lo que la tele va leyendo. */
    private fun contando(entrada: InputStream): InputStream = object : java.io.FilterInputStream(entrada) {
        override fun read(): Int = super.read().also { if (it >= 0) enviados.incrementAndGet() }
        override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).also { if (it > 0) enviados.addAndGet(it.toLong()) }
    }

    /**
     * Lo que se le manda a la tele.
     * @param continuo true si es un HLS convertido a un solo video: para adelantar hay que pedirlo de nuevo con [desde].
     */
    data class Enlace(val url: String, val mime: String, val duracionMs: Long, val continuo: Boolean, val flujo: FlujoHls? = null,
                      val convertido: Boolean = false,
                      /** Chromecast: se le pasa la lista HLS (por el proxy). true si las partes son fMP4, false si .ts; null si no es HLS. */
                      val hlsFmp4: Boolean? = null) {
        /** Link para empezar en [ms] (que debe venir de [indiceInicio]). */
        fun desde(ms: Long): String = if (continuo && ms > 0) "$url?ms=$ms" else url
        /** Comienzo real de la parte donde cae [ms] (la tele va a empezar ahí). */
        fun indiceInicio(ms: Long): Long = if (convertido) ms else flujo?.indiceDesde(ms)?.second ?: 0L
    }

    val activo get() = servidor?.isAlive == true

    /** Cuántas veces la tele terminó de recibir un video armado desde HLS (para detectar el final). */
    @Volatile var finDelFlujo = 0L
        private set

    @Synchronized
    fun iniciar() {
        if (activo) return
        // Puerto fijo si está libre (más fácil de reconocer en logs), si no cualquiera
        for (puerto in listOf(48720, 48721, 48722, 0)) {
            try {
                val s = Servidor(puerto)
                s.start(NanoHTTPD.SOCKET_READ_TIMEOUT, true)
                servidor = s
                Log.i(TAG, "Servidor de transmisión en el puerto ${s.listeningPort}")
                return
            } catch (e: Exception) {
                Log.w(TAG, "No se pudo abrir el puerto $puerto: ${e.message}")
            }
        }
        throw IllegalStateException(tr("No se pudo iniciar el servidor de transmisión"))
    }

    @Synchronized
    fun detener() {
        servidor?.stop()
        servidor = null
        origenes.clear()
        locales.clear()
        flujos.clear()
        conversiones.clear()
        ConversorVlc.detener()
    }

    /**
     * Prepara el video para la tele y comprueba que de verdad se pueda bajar.
     * Los HLS se convierten en un solo video (.ts o .mp4) porque casi ninguna tele acepta .m3u8.
     * Bloqueante: llamar en segundo plano. Tira una excepción con un mensaje entendible si falla.
     */
    fun preparar(video: String, encabezados: Map<String, String>, esHls: Boolean, convertirSiempre: Boolean = false): Enlace {
        iniciar()
        val base = base() ?: throw IllegalStateException(tr("La PC no está conectada a una red local"))
        val local = video.startsWith("content://") || video.startsWith("file://") || video.startsWith("/")
        if (!local && (esHls || video.contains("m3u8", true))) {
            val flujo = try { FlujoHls.preparar(video, encabezados) } catch (e: Exception) {
                throw IllegalStateException(tr("No se pudo leer el video: {0}. Probá con otro servidor.", e.message))
            }
            val token = UUID.randomUUID().toString().take(8)
            flujos[token] = flujo
            if (convertirSiempre || flujo.necesitaConvertir) return prepararConversion(token, video, encabezados, true, flujo)
            val enlace = Enlace("$base/s/$token/video.${flujo.extension}", flujo.mime, flujo.duracionMs, true, flujo)
            probar(enlace.url)
            return enlace
        }
        if (convertirSiempre || local && descargaNecesitaConvertir(video, paraCast = false)) {
            return prepararConversion(UUID.randomUUID().toString().take(8), video, encabezados, false, null)
        }
        val url = urlPara(video, encabezados, false)
        probar(url)
        return Enlace(url, if (local) mimeLocal(video) else "video/mp4", if (local) Descargas.duracionDe(video) else 0, false)
    }

    /**
     * Igual que [preparar] pero para Chromecast: el Chromecast sí entiende HLS (y así se puede adelantar
     * normalmente), así que se le pasa la lista por el proxy (con CORS, que su reproductor exige).
     * Los AV1/HEVC/VP9 se convierten igual que para las teles.
     */
    fun prepararCast(video: String, encabezados: Map<String, String>, esHls: Boolean, convertirSiempre: Boolean = false): Enlace {
        iniciar()
        val local = video.startsWith("content://") || video.startsWith("file://") || video.startsWith("/")
        if (!local && (esHls || video.contains("m3u8", true))) {
            val flujo = try { FlujoHls.preparar(video, encabezados) } catch (e: Exception) {
                throw IllegalStateException(tr("No se pudo leer el video: {0}. Probá con otro servidor.", e.message))
            }
            if (convertirSiempre || flujo.necesitaConvertir) {
                val token = UUID.randomUUID().toString().take(8)
                flujos[token] = flujo
                return prepararConversion(token, video, encabezados, true, flujo)
            }
            val url = urlPara(video, encabezados, true)
            probar(url)
            return Enlace(url, "application/x-mpegurl", flujo.duracionMs, false, flujo, hlsFmp4 = flujo.fmp4)
        }
        if (convertirSiempre || local && descargaNecesitaConvertir(video, paraCast = true)) {
            return prepararConversion(UUID.randomUUID().toString().take(8), video, encabezados, false, null)
        }
        val url = urlPara(video, encabezados, false)
        probar(url)
        return Enlace(url, "video/mp4", if (local) Descargas.duracionDe(video) else 0, false)
    }

    private fun mimeLocal(ruta: String) = if (ruta.substringBefore('?').endsWith(".ts", true)) "video/mp2t" else "video/mp4"

    /** Un episodio descargado en AV1/HEVC/VP9 no lo reproduce casi ninguna tele; y el Chromecast tampoco abre los .ts. */
    private fun descargaNecesitaConvertir(video: String, paraCast: Boolean): Boolean {
        val archivo = if (video.startsWith("file:")) java.io.File(URI(video)) else java.io.File(video)
        val nombre = archivo.name.lowercase()
        if (nombre.endsWith(".ts")) return paraCast
        if (nombre.endsWith(".mkv") || nombre.endsWith(".webm")) return true
        val inicio = runCatching { archivo.inputStream().use { it.readNBytes(256 * 1024) } }.getOrDefault(ByteArray(0)).toString(Charsets.ISO_8859_1)
        return listOf("av01", "hvc1", "hev1", "vp09", "dvh1", "dvhe").any { it in inicio }
    }

    /** El video lo convierte VLC (H.264 + AAC en .ts), para teles que no conocen el formato original. */
    private fun prepararConversion(token: String, video: String, encabezados: Map<String, String>, esHls: Boolean, flujo: FlujoHls?): Enlace {
        val base = base() ?: throw IllegalStateException(tr("La PC no está conectada a una red local"))
        if (!com.duwongsoftware.nyanime.escritorio.nucleo.VideoVlc.disponible) {
            throw IllegalStateException(tr("No se pudo cargar el motor de VLC, que hace falta para convertir el video"))
        }
        val local = com.duwongsoftware.nyanime.escritorio.nucleo.ProxyVideo.registrar(
            com.duwongsoftware.nyanime.escritorio.nucleo.VideoExtraido(video, encabezados, "TV", "tv", esHls)
        )
        conversiones[token] = local
        Log.i(TAG, "El video se convierte para la tele (códec ${flujo?.codec ?: "?"})")
        // Se prueba de verdad que VLC arranque la conversión antes de mandárselo a la tele
        val enlace = Enlace("$base/t/$token/video.ts", "video/mp2t", flujo?.duracionMs ?: Descargas.duracionDe(video), true, flujo, convertido = true)
        probar(enlace.url)
        return enlace
    }

    /** Se pide a sí mismo el comienzo del video, tal como lo va a pedir la tele. */
    private fun probar(url: String) {
        val con = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 40_000
            setRequestProperty("Range", "bytes=0-2047")
        }
        try {
            val codigo = con.responseCode
            if (codigo >= 400) {
                val detalle = con.errorStream?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty().take(120)
                throw IllegalStateException(tr("El servidor del video no dejó bajarlo ({0}). Probá con otro servidor.", detalle))
            }
            val leido = con.inputStream.use { val b = ByteArray(2048); it.read(b) }
            if (leido <= 0) throw IllegalStateException(tr("El video llegó vacío. Probá con otro servidor."))
        } finally {
            con.disconnect()
        }
    }

    /**
     * Link que hay que pasarle al televisor para [video].
     * @param esHls true si es una lista HLS aunque el link no diga m3u8.
     */
    fun urlPara(video: String, encabezados: Map<String, String>, esHls: Boolean): String {
        iniciar()
        val base = base() ?: throw IllegalStateException(tr("La PC no está conectada a una red local"))
        if (video.startsWith("content://") || video.startsWith("file://") || video.startsWith("/")) {
            val token = UUID.randomUUID().toString().take(8)
            locales[token] = video
            return "$base/l/$token/video.mp4"
        }
        val token = UUID.randomUUID().toString().take(8)
        origenes[token] = encabezados
        val nombre = if (esHls || video.contains("m3u8", true)) "lista.m3u8" else "video.mp4"
        return "$base/p/$token/${codificar(video)}/$nombre"
    }

    /** http://192.168.x.x:puerto del celular en la red local. */
    fun base(): String? {
        val s = servidor ?: return null
        val ip = ipLocal() ?: return null
        return "http://$ip:${s.listeningPort}"
    }

    /**
     * IPv4 privada de la PC en la red local. Si ya se sabe la IP de la tele, se elige la de su misma red
     * (las PCs suelen tener adaptadores virtuales de VirtualBox, Hyper-V, VPN... que la tele no ve).
     */
    fun ipLocal(): String? = try {
        val virtuales = listOf("virtual", "vmware", "hyper-v", "vethernet", "vbox", "loopback", "tap", "tun", "vpn", "wsl", "docker")
        val candidatas = NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback }
            .sortedBy { i ->
                val n = (i.displayName.orEmpty() + " " + i.name).lowercase()
                when {
                    virtuales.any { it in n } -> 3
                    i.name.startsWith("wlan") || "wi-fi" in n || "wireless" in n -> 0
                    i.name.startsWith("eth") -> 1
                    else -> 2
                }
            }
            .flatMap { it.inetAddresses.toList() }
            .filterIsInstance<Inet4Address>()
            .filter { it.isSiteLocalAddress }
            .map { it.hostAddress }
        val tele = ipTele
        val misma = tele?.substringBeforeLast('.')?.let { red -> candidatas.firstOrNull { it.substringBeforeLast('.') == red } }
        misma ?: candidatas.firstOrNull()
    } catch (e: Exception) {
        null
    }

    // ------------------------------------------------------------------ servidor

    private class Servidor(puerto: Int) : NanoHTTPD(puerto) {
        override fun serve(session: IHTTPSession): Response = try {
            atender(session)
        } catch (e: Throwable) {
            Log.w(TAG, "Error sirviendo ${session.uri}", e)
            newFixedLengthResponse(Response.Status.INTERNAL_ERROR, MIME_PLAINTEXT, "${e.javaClass.simpleName}: ${e.message}")
        }
    }

    private fun atender(session: NanoHTTPD.IHTTPSession): NanoHTTPD.Response {
        // El reproductor del Chromecast es una página web: antes de pedir partes con "Range" pregunta por CORS
        if (session.method == NanoHTTPD.Method.OPTIONS) {
            return NanoHTTPD.newFixedLengthResponse(NanoHTTPD.Response.Status.OK, NanoHTTPD.MIME_PLAINTEXT, "").also {
                it.addHeader("Access-Control-Allow-Origin", "*")
                it.addHeader("Access-Control-Allow-Methods", "GET, HEAD, OPTIONS")
                it.addHeader("Access-Control-Allow-Headers", "*")
                it.addHeader("Access-Control-Max-Age", "86400")
            }
        }
        val partes = session.uri.trim('/').split('/')
        return when (partes.getOrNull(0)) {
            "p" -> {
                val token = partes.getOrNull(1).orEmpty()
                val encabezados = origenes[token] ?: return noEncontrado()
                val destino = decodificar(partes.getOrNull(2).orEmpty()) ?: return noEncontrado()
                reenviar(session, token, destino, encabezados, partes.getOrNull(3).orEmpty())
            }
            "s" -> {
                val flujo = flujos[partes.getOrNull(1).orEmpty()] ?: return noEncontrado()
                val ms = session.parameters["ms"]?.firstOrNull()?.toLongOrNull() ?: 0L
                val (indice, _) = flujo.indiceDesde(ms)
                NanoHTTPD.newChunkedResponse(NanoHTTPD.Response.Status.OK, flujo.mime, contando(flujo.abrir(indice) { finDelFlujo++ })).also {
                    it.addHeader("transferMode.dlna.org", "Streaming")
                    it.addHeader("contentFeatures.dlna.org", ClienteDLNA.FLAGS_DLNA_FLUJO)
                    it.addHeader("Access-Control-Allow-Origin", "*")
                }
            }
            "t" -> {
                val local = conversiones[partes.getOrNull(1).orEmpty()] ?: return noEncontrado()
                val ms = session.parameters["ms"]?.firstOrNull()?.toLongOrNull() ?: 0L
                val entrada = try { ConversorVlc.abrir(local, ms) } catch (e: Exception) {
                    Log.w(TAG, "No se pudo convertir: ${e.message}")
                    return NanoHTTPD.newFixedLengthResponse(NanoHTTPD.Response.Status.INTERNAL_ERROR, NanoHTTPD.MIME_PLAINTEXT, e.message ?: "error")
                }
                val conFin = object : java.io.FilterInputStream(entrada) {
                    private var avisado = false
                    private fun fin(n: Int): Int { if (n < 0 && !avisado) { avisado = true; finDelFlujo++ }; return n }
                    override fun read(): Int = fin(super.read())
                    override fun read(b: ByteArray, off: Int, len: Int): Int = fin(super.read(b, off, len))
                }
                NanoHTTPD.newChunkedResponse(NanoHTTPD.Response.Status.OK, "video/mp2t", contando(conFin)).also {
                    it.addHeader("transferMode.dlna.org", "Streaming")
                    it.addHeader("contentFeatures.dlna.org", ClienteDLNA.FLAGS_DLNA_FLUJO)
                    it.addHeader("Access-Control-Allow-Origin", "*")
                }
            }
            "l" -> {
                val token = partes.getOrNull(1).orEmpty()
                val local = locales[token] ?: return noEncontrado()
                servirLocal(session, local)
            }
            else -> noEncontrado()
        }
    }

    private fun noEncontrado() =
        NanoHTTPD.newFixedLengthResponse(NanoHTTPD.Response.Status.NOT_FOUND, NanoHTTPD.MIME_PLAINTEXT, tr("No encontrado"))

    /** Pide [destino] al servidor real con los encabezados correctos y se lo pasa a la TV. */
    private fun reenviar(session: NanoHTTPD.IHTTPSession, token: String, destino: String, encabezados: Map<String, String>, nombre: String = ""): NanoHTTPD.Response {
        val con = (URL(destino).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            instanceFollowRedirects = true
            for ((k, v) in encabezados) setRequestProperty(k, v)
            if (encabezados.keys.none { it.equals("User-Agent", true) }) setRequestProperty("User-Agent", USER_AGENT)
            session.headers["range"]?.let { setRequestProperty("Range", it) }
        }
        val codigo = con.responseCode
        if (codigo >= 400) {
            Log.w(TAG, "El servidor respondió $codigo a $destino")
            con.disconnect()
            return NanoHTTPD.newFixedLengthResponse(estado(codigo), NanoHTTPD.MIME_PLAINTEXT, "HTTP $codigo")
                .also { it.addHeader("Access-Control-Allow-Origin", "*") }
        }
        val tipo = con.contentType.orEmpty()
        val entrada = BufferedInputStream(con.inputStream, 64 * 1024)
        entrada.mark(16)
        val inicio = ByteArray(7)
        val leidos = leerHasta(entrada, inicio)
        entrada.reset()
        val textoInicio = String(inicio, 0, maxOf(leidos, 0), Charsets.ISO_8859_1)

        val esLista = tipo.contains("mpegurl", true) || textoInicio.startsWith("#EXTM3U")
        if (esLista) {
            val texto = entrada.use { it.readBytes().toString(Charsets.UTF_8) }
            val baseReal = con.url.toString()
            val reescrita = reescribirLista(texto, baseReal) { absoluta, lista, fmp4 ->
                "${base()}/p/$token/${codificar(absoluta)}/${nombreParte(absoluta, lista, fmp4)}"
            }
            return NanoHTTPD.newFixedLengthResponse(NanoHTTPD.Response.Status.OK, "application/vnd.apple.mpegurl", reescrita)
                .also { it.addHeader("Access-Control-Allow-Origin", "*") }
        }

        // Parte .ts disfrazada de imagen (PNG/JPG adelante): se limpia, si no el reproductor del Chromecast la rechaza
        if (nombre == "parte.ts" && leidos > 0 && inicio[0] != 0x47.toByte() && session.headers["range"] == null) {
            return NanoHTTPD.newChunkedResponse(NanoHTTPD.Response.Status.OK, "video/mp2t", contando(FlujoHls.limpiarTs(entrada)))
                .also { agregarDlna(it) }
        }

        // Video o segmento: se pasa tal cual. Algunos servidores disfrazan los segmentos
        // de .html / .jpg / .txt: se les pone el tipo correcto para que la TV no los rechace.
        val mime = when {
            leidos > 0 && inicio[0] == 0x47.toByte() -> "video/mp2t"
            tipo.startsWith("video/") || tipo.startsWith("audio/") -> tipo.substringBefore(';')
            tipo.contains("vtt", true) || textoInicio.startsWith("WEBVTT") -> "text/vtt"
            else -> "video/mp4"
        }
        val largo = con.getHeaderField("Content-Length")?.toLongOrNull() ?: -1L
        val respuesta = if (largo >= 0) NanoHTTPD.newFixedLengthResponse(estado(codigo), mime, contando(entrada), largo)
            else NanoHTTPD.newChunkedResponse(estado(codigo), mime, contando(entrada))
        con.getHeaderField("Content-Range")?.let { respuesta.addHeader("Content-Range", it) }
        respuesta.addHeader("Accept-Ranges", con.getHeaderField("Accept-Ranges") ?: "bytes")
        agregarDlna(respuesta)
        return respuesta
    }

    /** Sirve un episodio descargado, con soporte de Range (para adelantar en la tele). */
    private fun servirLocal(session: NanoHTTPD.IHTTPSession, ruta: String): NanoHTTPD.Response {
        val archivo = if (ruta.startsWith("file://")) java.io.File(URI(ruta)) else java.io.File(ruta)
        if (!archivo.exists()) return noEncontrado()
        val total = archivo.length()
        val rango = session.headers["range"]?.let { Regex("""bytes=(\d*)-(\d*)""").find(it) }
        val entrada: InputStream = archivo.inputStream()
        if (rango != null && total > 0) {
            val desde = rango.groupValues[1].toLongOrNull() ?: 0L
            val hasta = rango.groupValues[2].toLongOrNull()?.coerceAtMost(total - 1) ?: (total - 1)
            var saltar = desde
            while (saltar > 0) { val s = entrada.skip(saltar); if (s <= 0) break; saltar -= s }
            val largo = hasta - desde + 1
            return NanoHTTPD.newFixedLengthResponse(NanoHTTPD.Response.Status.PARTIAL_CONTENT, mimeLocal(ruta), entrada, largo).also {
                it.addHeader("Content-Range", "bytes $desde-$hasta/$total")
                it.addHeader("Accept-Ranges", "bytes")
                agregarDlna(it)
            }
        }
        return NanoHTTPD.newFixedLengthResponse(NanoHTTPD.Response.Status.OK, mimeLocal(ruta), entrada, total).also {
            it.addHeader("Accept-Ranges", "bytes")
            agregarDlna(it)
        }
    }

    /** Encabezados que muchos televisores DLNA (Samsung, LG, Sony) esperan ver. */
    private fun agregarDlna(r: NanoHTTPD.Response) {
        r.addHeader("transferMode.dlna.org", "Streaming")
        r.addHeader("contentFeatures.dlna.org", ClienteDLNA.FLAGS_DLNA)
        r.addHeader("Access-Control-Allow-Origin", "*")
    }

    private fun estado(codigo: Int): NanoHTTPD.Response.IStatus =
        NanoHTTPD.Response.Status.lookup(codigo) ?: object : NanoHTTPD.Response.IStatus {
            override fun getDescription() = "$codigo Estado"
            override fun getRequestStatus() = codigo
        }

    private fun leerHasta(entrada: InputStream, destino: ByteArray): Int {
        var total = 0
        while (total < destino.size) {
            val n = entrada.read(destino, total, destino.size - total)
            if (n < 0) break
            total += n
        }
        return total
    }

    // ------------------------------------------------------------------ listas HLS

    /**
     * Reescribe una lista .m3u8 para que todos los links pasen por el servidor.
     * [proxificar] recibe (link absoluto, si es otra lista, si los segmentos son fMP4).
     */
    fun reescribirLista(texto: String, base: String, proxificar: (String, Boolean, Boolean) -> String): String {
        val fmp4 = texto.contains("#EXT-X-MAP")
        var siguienteEsLista = false
        val atributoUri = Regex("""URI="([^"]+)"""")
        return texto.lineSequence().joinToString("\n") { cruda ->
            val linea = cruda.trim()
            when {
                linea.isEmpty() -> cruda
                linea.startsWith("#") -> {
                    if (linea.startsWith("#EXT-X-STREAM-INF")) siguienteEsLista = true
                    val esLista = linea.startsWith("#EXT-X-MEDIA") || linea.startsWith("#EXT-X-I-FRAME-STREAM-INF")
                    atributoUri.replace(cruda) { m ->
                        "URI=\"${proxificar(resolver(base, m.groupValues[1]), esLista, fmp4)}\""
                    }
                }
                else -> {
                    val esLista = siguienteEsLista || linea.contains(".m3u8", true)
                    siguienteEsLista = false
                    proxificar(resolver(base, linea), esLista, fmp4)
                }
            }
        }
    }

    /** Nombre "de mentira" al final del link (algunas teles miran la extensión). */
    fun nombreParte(link: String, esLista: Boolean, fmp4: Boolean): String = when {
        esLista -> "lista.m3u8"
        link.substringBefore('?').endsWith(".vtt", true) -> "sub.vtt"
        link.substringBefore('?').endsWith(".key", true) -> "clave.key"
        fmp4 -> "parte.m4s"
        else -> "parte.ts"
    }

    private fun resolver(base: String, link: String): String = when {
        link.startsWith("http://") || link.startsWith("https://") -> link
        link.startsWith("//") -> "https:$link"
        else -> try { URI(base).resolve(link).toString() } catch (e: Exception) { link }
    }

    private fun codificar(texto: String): String =
        Base64.encodeToString(texto.toByteArray(Charsets.UTF_8), Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)

    private fun decodificar(texto: String): String? = try {
        String(Base64.decode(texto, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING), Charsets.UTF_8)
    } catch (e: Exception) {
        null
    }

    const val USER_AGENT = "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36"
}
