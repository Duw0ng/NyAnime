package com.duwongsoftware.nyanime.escritorio.transmision

import com.duwongsoftware.nyanime.idioma.tr
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.NetworkInterface
import java.net.SocketTimeoutException
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager
import kotlin.concurrent.thread

// =====================================================================================
// Búsqueda: los Chromecast (y las teles con Google TV / Android TV) se anuncian por mDNS
// como "_googlecast._tcp.local"
// =====================================================================================

object BuscadorChromecast {
    private const val TAG = "BuscadorChromecast"
    private const val SERVICIO = "_googlecast._tcp.local"
    private val GRUPO = InetAddress.getByName("224.0.0.251")

    suspend fun buscar(duracionMs: Long, alEncontrar: (Televisor) -> Unit): List<Televisor> = withContext(Dispatchers.IO) {
        val encontrados = linkedMapOf<String, Televisor>()
        val direcciones = runCatching {
            NetworkInterface.getNetworkInterfaces().toList()
                .filter { it.isUp && !it.isLoopback && it.supportsMulticast() }
                .flatMap { it.inetAddresses.toList() }
                .filterIsInstance<Inet4Address>()
                .filter { it.isSiteLocalAddress }
        }.getOrDefault(emptyList())
        // Un socket por adaptador (puerto cualquiera): el Chromecast contesta directo a ese puerto ("unicast heredado").
        val sockets = mutableListOf<DatagramSocket>()
        (if (direcciones.isEmpty()) listOf(null) else direcciones).forEach { dir ->
            runCatching { sockets.add(if (dir == null) DatagramSocket() else DatagramSocket(InetSocketAddress(dir, 0))) }
        }
        // Y además se escucha el puerto 5353 por si alguno contesta al grupo (puede estar ocupado: no importa)
        runCatching {
            val m = MulticastSocket(null).apply { reuseAddress = true; bind(InetSocketAddress(5353)) }
            for (i in NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && it.supportsMulticast() && !it.isLoopback }) {
                runCatching { m.joinGroup(InetSocketAddress(GRUPO, 5353), i) }
            }
            sockets.add(m)
        }
        sockets.forEach { it.soTimeout = 150 }
        val pregunta = consulta()
        try {
            val fin = System.currentTimeMillis() + duracionMs
            var enviados = 0
            var ultimo = 0L
            val buffer = ByteArray(9000)
            while (System.currentTimeMillis() < fin) {
                if (enviados < 3 && System.currentTimeMillis() - ultimo > 900) {
                    sockets.forEach { s -> runCatching { s.send(DatagramPacket(pregunta, pregunta.size, GRUPO, 5353)) } }
                    enviados++
                    ultimo = System.currentTimeMillis()
                }
                for (s in sockets) {
                    try {
                        val p = DatagramPacket(buffer, buffer.size)
                        s.receive(p)
                        val ipOrigen = p.address.hostAddress ?: continue
                        for (tv in interpretar(p.data.copyOf(p.length), ipOrigen)) {
                            if (encontrados.containsKey(tv.clave)) continue
                            encontrados[tv.clave] = tv
                            Log.i(TAG, "Encontrado: ${tv.nombre} (${tv.modelo}) en ${tv.ip}:${tv.puerto}")
                            alEncontrar(tv)
                        }
                    } catch (e: SocketTimeoutException) {
                    } catch (e: Exception) {
                        Log.w(TAG, "Respuesta mDNS rara: ${e.message}")
                    }
                }
            }
        } finally {
            sockets.forEach { runCatching { it.close() } }
        }
        encontrados.values.toList()
    }

    /** Pregunta mDNS: "¿quién es _googlecast._tcp.local?" (PTR), pidiendo respuesta directa. */
    private fun consulta(): ByteArray {
        val b = ByteArrayOutputStream()
        val d = DataOutputStream(b)
        d.writeShort(0); d.writeShort(0); d.writeShort(1); d.writeShort(0); d.writeShort(0); d.writeShort(0)
        for (parte in SERVICIO.split('.')) { d.writeByte(parte.length); d.write(parte.toByteArray()) }
        d.writeByte(0)
        d.writeShort(12)          // PTR
        d.writeShort(0x8001)      // IN, "quiero respuesta unicast"
        return b.toByteArray()
    }

    private class Registro(val nombre: String, val tipo: Int, val datos: Int, val largo: Int)

    /** Lee una respuesta DNS y arma los Chromecast que describe. */
    fun interpretar(p: ByteArray, ipOrigen: String): List<Televisor> {
        if (p.size < 12) return emptyList()
        val flags = u16(p, 2)
        if ((flags and 0x8000) == 0) return emptyList() // es una pregunta, no una respuesta
        val qd = u16(p, 4)
        val total = u16(p, 6) + u16(p, 8) + u16(p, 10)
        var pos = 12
        repeat(qd) { pos = saltarNombre(p, pos) + 4 }
        val registros = mutableListOf<Registro>()
        repeat(total) {
            val (nombre, despues) = leerNombre(p, pos)
            val tipo = u16(p, despues)
            val largo = u16(p, despues + 8)
            registros.add(Registro(nombre.lowercase(), tipo, despues + 10, largo))
            pos = despues + 10 + largo
            if (pos > p.size) return@repeat
        }
        val instancias = registros.filter { it.tipo == 12 && it.nombre == SERVICIO }.map { leerNombre(p, it.datos).first }
            .ifEmpty { registros.filter { it.tipo == 33 && it.nombre.endsWith(SERVICIO) }.map { it.nombre } }
        return instancias.mapNotNull { inst ->
            val clave = inst.lowercase()
            val srv = registros.firstOrNull { it.tipo == 33 && it.nombre == clave }
            val puerto = srv?.let { u16(p, it.datos + 4) } ?: 8009
            val destino = srv?.let { leerNombre(p, it.datos + 6).first.lowercase() }
            val txt = registros.firstOrNull { it.tipo == 16 && it.nombre == clave }?.let { leerTxt(p, it.datos, it.largo) }.orEmpty()
            val ip = registros.firstOrNull { it.tipo == 1 && it.largo == 4 && it.nombre == destino }
                ?.let { r -> (0 until 4).joinToString(".") { (p[r.datos + it].toInt() and 0xff).toString() } } ?: ipOrigen
            val nombre = txt["fn"]?.ifBlank { null } ?: inst.substringBefore("._googlecast").substringBeforeLast('-')
            val modelo = txt["md"].orEmpty()
            Televisor(nombre, ip, TipoTV.CHROMECAST, modelo, puerto = puerto)
        }
    }

    private fun u16(p: ByteArray, i: Int) = if (i + 1 < p.size) ((p[i].toInt() and 0xff) shl 8) or (p[i + 1].toInt() and 0xff) else 0

    private fun saltarNombre(p: ByteArray, inicio: Int): Int {
        var i = inicio
        while (i < p.size) {
            val n = p[i].toInt() and 0xff
            if (n == 0) return i + 1
            if ((n and 0xC0) == 0xC0) return i + 2
            i += n + 1
        }
        return i
    }

    /** Nombre DNS (con los "punteros" de compresión) y dónde termina. */
    private fun leerNombre(p: ByteArray, inicio: Int): Pair<String, Int> {
        val partes = mutableListOf<String>()
        var i = inicio
        var fin = -1
        var saltos = 0
        while (i < p.size && saltos < 20) {
            val n = p[i].toInt() and 0xff
            if (n == 0) { if (fin < 0) fin = i + 1; break }
            if ((n and 0xC0) == 0xC0) {
                if (fin < 0) fin = i + 2
                i = ((n and 0x3f) shl 8) or (p[i + 1].toInt() and 0xff)
                saltos++
                continue
            }
            partes.add(String(p, i + 1, minOf(n, p.size - i - 1), Charsets.UTF_8))
            i += n + 1
        }
        return partes.joinToString(".") to (if (fin < 0) i else fin)
    }

    private fun leerTxt(p: ByteArray, inicio: Int, largo: Int): Map<String, String> {
        val mapa = mutableMapOf<String, String>()
        var i = inicio
        while (i < inicio + largo && i < p.size) {
            val n = p[i].toInt() and 0xff
            val texto = String(p, i + 1, minOf(n, p.size - i - 1), Charsets.UTF_8)
            val igual = texto.indexOf('=')
            if (igual > 0) mapa[texto.substring(0, igual).lowercase()] = texto.substring(igual + 1)
            i += n + 1
        }
        return mapa
    }
}

// =====================================================================================
// Control: protocolo "Cast v2" (mensajes JSON dentro de protobuf, por TLS al puerto 8009).
// Se usa el reproductor estándar de Google ("Default Media Receiver"), que no requiere registrar nada.
// =====================================================================================

class ClienteChromecast(private val ip: String, private val puerto: Int = 8009) {
    companion object {
        private const val TAG = "ClienteChromecast"
        private const val NS_CONEXION = "urn:x-cast:com.google.cast.tp.connection"
        private const val NS_LATIDO = "urn:x-cast:com.google.cast.tp.heartbeat"
        private const val NS_RECEPTOR = "urn:x-cast:com.google.cast.receiver"
        private const val NS_MEDIA = "urn:x-cast:com.google.cast.media"
        private const val APP_REPRODUCTOR = "CC1AD845"   // Default Media Receiver
        private const val ORIGEN = "sender-nyanime"
    }

    private var socket: SSLSocket? = null
    private var salida: DataOutputStream? = null
    private val pedidos = ConcurrentHashMap<Int, CompletableFuture<JSONObject>>()
    private val numero = AtomicInteger(1)
    @Volatile private var abierto = false
    @Volatile private var ultimoMensaje = 0L

    @Volatile private var transporte: String? = null
    @Volatile private var sesion: String? = null
    @Volatile private var sesionMedia = 0

    /** "PLAYING", "PAUSED", "BUFFERING", "IDLE" o "" si todavía no se sabe. */
    @Volatile var estado = ""
        private set
    /** Por qué quedó en IDLE: "FINISHED", "ERROR", "CANCELLED", "INTERRUPTED"... */
    @Volatile var motivoFin = ""
        private set
    @Volatile private var posicionInformada = 0L
    @Volatile private var momentoInformado = 0L
    @Volatile var duracionMs = 0L
        private set
    @Volatile var volumenActual = 0.5
        private set
    /** true si se cerró el reproductor en el Chromecast (se abrió otra app, se cortó desde el celular...). */
    @Volatile var appCerrada = false
        private set

    val conectado: Boolean get() = abierto && System.currentTimeMillis() - ultimoMensaje < 20_000

    /** Minuto actual (se estima con el reloj entre un aviso del Chromecast y el siguiente). */
    val posicionMs: Long get() {
        val base = posicionInformada
        return if (estado == "PLAYING") base + (System.currentTimeMillis() - momentoInformado) else base
    }

    fun conectar() {
        val confiarEnTodo = arrayOf<TrustManager>(object : X509TrustManager {
            override fun checkClientTrusted(c: Array<out X509Certificate>?, a: String?) {}
            override fun checkServerTrusted(c: Array<out X509Certificate>?, a: String?) {}
            override fun getAcceptedIssuers(): Array<X509Certificate> = arrayOf()
        })
        val ctx = SSLContext.getInstance("TLS").apply { init(null, confiarEnTodo, SecureRandom()) }
        val s = ctx.socketFactory.createSocket() as SSLSocket
        s.connect(InetSocketAddress(ip, puerto), 6000)
        s.startHandshake()
        socket = s
        salida = DataOutputStream(s.outputStream)
        abierto = true
        ultimoMensaje = System.currentTimeMillis()
        thread(isDaemon = true, name = "chromecast-lector") { leer(DataInputStream(s.inputStream)) }
        thread(isDaemon = true, name = "chromecast-latido") {
            while (abierto) {
                runCatching { enviar(NS_LATIDO, "receiver-0", JSONObject().put("type", "PING")) }
                Thread.sleep(5000)
            }
        }
        enviar(NS_CONEXION, "receiver-0", JSONObject().put("type", "CONNECT"))
    }

    /** Abre el reproductor de Google en el Chromecast y se conecta a él. */
    private fun abrirReproductor() {
        val r = pedir(NS_RECEPTOR, "receiver-0", JSONObject().put("type", "LAUNCH").put("appId", APP_REPRODUCTOR), 25)
        if (r.optString("type") == "LAUNCH_ERROR") throw IllegalStateException(tr("El Chromecast no pudo abrir el reproductor ({0})", r.optString("reason")))
        repeat(20) {
            if (transporte != null) return@repeat
            Thread.sleep(500)
            runCatching { pedir(NS_RECEPTOR, "receiver-0", JSONObject().put("type", "GET_STATUS"), 5) }
        }
        val t = transporte ?: throw IllegalStateException(tr("El Chromecast no abrió el reproductor"))
        appCerrada = false
        enviar(NS_CONEXION, t, JSONObject().put("type", "CONNECT"))
    }

    /**
     * Manda el video. [segmentosFmp4]: en HLS, si las partes son fMP4 (true) o .ts (false); null si no es HLS.
     */
    fun reproducir(url: String, mime: String, titulo: String, imagen: String?, desdeMs: Long, duracionConocidaMs: Long, segmentosFmp4: Boolean?) {
        if (transporte == null || appCerrada) abrirReproductor()
        val metadatos = JSONObject().put("metadataType", 0).put("title", titulo)
        if (!imagen.isNullOrBlank()) metadatos.put("images", JSONArray().put(JSONObject().put("url", imagen)))
        val media = JSONObject()
            .put("contentId", url).put("contentUrl", url)
            .put("streamType", "BUFFERED")
            .put("contentType", mime)
            .put("metadata", metadatos)
        if (duracionConocidaMs > 0) media.put("duration", duracionConocidaMs / 1000.0)
        if (segmentosFmp4 != null) {
            media.put("hlsSegmentFormat", if (segmentosFmp4) "fmp4" else "ts")
            media.put("hlsVideoSegmentFormat", if (segmentosFmp4) "fmp4" else "mpeg2_ts")
        }
        val pedido = JSONObject().put("type", "LOAD").put("media", media).put("autoplay", true)
            .put("currentTime", desdeMs / 1000.0)
        estado = ""
        motivoFin = ""
        val r = pedir(NS_MEDIA, transporte!!, pedido, 40)
        when (r.optString("type")) {
            "LOAD_FAILED", "LOAD_CANCELLED", "INVALID_REQUEST", "INVALID_PLAYER_STATE" ->
                throw IllegalStateException(tr("El Chromecast no pudo abrir el video ({0}{1})", r.optString("type"), r.optString("reason").let { if (it.isBlank()) "" else ": $it" }))
        }
        if (duracionConocidaMs > 0 && duracionMs <= 0) duracionMs = duracionConocidaMs
    }

    fun play() = controlMedia("PLAY")
    fun pausa() = controlMedia("PAUSE")
    fun irA(ms: Long) = controlMedia("SEEK") { it.put("currentTime", ms / 1000.0).put("resumeState", "PLAYBACK_START") }

    /** Pide el estado (el minuto, si terminó...). */
    fun actualizar() {
        val t = transporte ?: return
        runCatching { pedir(NS_MEDIA, t, JSONObject().put("type", "GET_STATUS"), 6) }
    }

    fun ponerVolumen(nivel: Double) {
        val v = nivel.coerceIn(0.0, 1.0)
        enviar(NS_RECEPTOR, "receiver-0", JSONObject().put("type", "SET_VOLUME").put("volume", JSONObject().put("level", v))
            .put("requestId", numero.getAndIncrement()))
        volumenActual = v
    }

    /** Cierra el reproductor en el Chromecast (vuelve a su pantalla de inicio). */
    fun detener() {
        val s = sesion ?: return
        runCatching { enviar(NS_RECEPTOR, "receiver-0", JSONObject().put("type", "STOP").put("sessionId", s).put("requestId", numero.getAndIncrement())) }
    }

    fun cerrar() {
        abierto = false
        runCatching { transporte?.let { enviar(NS_CONEXION, it, JSONObject().put("type", "CLOSE")) } }
        runCatching { socket?.close() }
        pedidos.values.forEach { it.completeExceptionally(IllegalStateException(tr("Conexión cerrada"))) }
        pedidos.clear()
    }

    private fun controlMedia(tipo: String, extra: (JSONObject) -> Unit = {}) {
        val t = transporte ?: throw IllegalStateException(tr("No hay video en el Chromecast"))
        if (sesionMedia == 0) actualizar()
        val m = JSONObject().put("type", tipo).put("mediaSessionId", sesionMedia)
        extra(m)
        pedir(NS_MEDIA, t, m, 8)
    }

    // ------------------------------------------------------------------ mensajes

    private fun pedir(ns: String, destino: String, mensaje: JSONObject, segundos: Long): JSONObject {
        val id = numero.getAndIncrement()
        val futuro = CompletableFuture<JSONObject>()
        pedidos[id] = futuro
        mensaje.put("requestId", id)
        try {
            enviar(ns, destino, mensaje)
            return futuro.get(segundos, TimeUnit.SECONDS)
        } catch (e: java.util.concurrent.TimeoutException) {
            throw IllegalStateException(tr("El Chromecast no respondió"))
        } catch (e: java.util.concurrent.ExecutionException) {
            throw IllegalStateException(e.cause?.message ?: tr("Error del Chromecast"))
        } finally {
            pedidos.remove(id)
        }
    }

    @Synchronized
    private fun enviar(ns: String, destino: String, mensaje: JSONObject) {
        val o = salida ?: throw IllegalStateException(tr("No hay conexión con el Chromecast"))
        val cuerpo = codificar(ORIGEN, destino, ns, mensaje.toString())
        o.writeInt(cuerpo.size)
        o.write(cuerpo)
        o.flush()
    }

    private fun leer(entrada: DataInputStream) {
        try {
            while (abierto) {
                val largo = entrada.readInt()
                if (largo <= 0 || largo > 4 * 1024 * 1024) throw IllegalStateException(tr("Mensaje inválido ({0})", largo))
                val datos = ByteArray(largo)
                entrada.readFully(datos)
                ultimoMensaje = System.currentTimeMillis()
                val (origen, ns, texto) = decodificar(datos) ?: continue
                val json = runCatching { JSONObject(texto) }.getOrNull() ?: continue
                atender(origen, ns, json)
            }
        } catch (e: Exception) {
            if (abierto) Log.w(TAG, "Se cortó la conexión con el Chromecast: ${e.message}")
        } finally {
            abierto = false
            pedidos.values.forEach { it.completeExceptionally(IllegalStateException(tr("Se cortó la conexión con el Chromecast"))) }
        }
    }

    private fun atender(origen: String, ns: String, json: JSONObject) {
        val tipo = json.optString("type")
        when (ns) {
            NS_LATIDO -> if (tipo == "PING") runCatching { enviar(NS_LATIDO, origen, JSONObject().put("type", "PONG")) }
            NS_CONEXION -> if (tipo == "CLOSE" && origen == transporte) {
                Log.i(TAG, "El Chromecast cerró el reproductor")
                appCerrada = true
                transporte = null
            }
            NS_RECEPTOR -> if (tipo == "RECEIVER_STATUS") {
                val st = json.optJSONObject("status")
                st?.optJSONObject("volume")?.let { v -> if (v.has("level")) volumenActual = v.optDouble("level", volumenActual) }
                val apps = st?.optJSONArray("applications")
                var hallada = false
                if (apps != null) for (i in 0 until apps.length()) {
                    val a = apps.getJSONObject(i)
                    if (a.optString("appId") == APP_REPRODUCTOR) {
                        transporte = a.optString("transportId").ifBlank { null }
                        sesion = a.optString("sessionId").ifBlank { null }
                        hallada = true
                    }
                }
                if (!hallada && transporte != null && apps != null) { appCerrada = true; transporte = null }
            }
            NS_MEDIA -> if (tipo == "MEDIA_STATUS") {
                val lista = json.optJSONArray("status")
                val s = if (lista != null && lista.length() > 0) lista.getJSONObject(0) else null
                if (s != null) {
                    sesionMedia = s.optInt("mediaSessionId", sesionMedia)
                    estado = s.optString("playerState", estado)
                    if (estado == "IDLE") motivoFin = s.optString("idleReason", motivoFin)
                    if (s.has("currentTime")) {
                        posicionInformada = (s.optDouble("currentTime", 0.0) * 1000).toLong()
                        momentoInformado = System.currentTimeMillis()
                    }
                    s.optJSONObject("media")?.optDouble("duration", 0.0)?.let { d -> if (d > 0 && !d.isInfinite()) duracionMs = (d * 1000).toLong() }
                }
            }
        }
        val id = json.optInt("requestId", 0)
        if (id > 0) pedidos[id]?.complete(json)
    }

    // ------------------------------------------------------------------ protobuf CastMessage (a mano: son 6 campos)

    private fun codificar(origen: String, destino: String, ns: String, texto: String): ByteArray {
        val b = ByteArrayOutputStream()
        fun varint(v: Long) { var x = v; while (true) { if ((x and 0x7FL.inv()) == 0L) { b.write(x.toInt()); return }; b.write(((x and 0x7F) or 0x80).toInt()); x = x ushr 7 } }
        fun cadena(campo: Int, s: String) { val d = s.toByteArray(Charsets.UTF_8); varint(((campo shl 3) or 2).toLong()); varint(d.size.toLong()); b.write(d) }
        varint((1 shl 3).toLong()); varint(0)      // protocol_version = CASTV2_1_0
        cadena(2, origen)
        cadena(3, destino)
        cadena(4, ns)
        varint((5 shl 3).toLong()); varint(0)      // payload_type = STRING
        cadena(6, texto)
        return b.toByteArray()
    }

    /** (origen, namespace, texto JSON) de un mensaje recibido. */
    private fun decodificar(d: ByteArray): Triple<String, String, String>? {
        var i = 0
        fun varint(): Long { var r = 0L; var corr = 0; while (i < d.size) { val b = d[i++].toInt() and 0xff; r = r or ((b and 0x7f).toLong() shl corr); if ((b and 0x80) == 0) break; corr += 7 }; return r }
        var origen = ""; var ns = ""; var texto: String? = null
        while (i < d.size) {
            val clave = varint().toInt()
            val campo = clave ushr 3
            when (clave and 7) {
                0 -> varint()
                2 -> {
                    val n = varint().toInt()
                    val s = String(d, i, minOf(n, d.size - i), Charsets.UTF_8)
                    i += n
                    when (campo) { 2 -> origen = s; 4 -> ns = s; 6 -> texto = s }
                }
                else -> return null
            }
        }
        return texto?.let { Triple(origen, ns, it) }
    }
}
