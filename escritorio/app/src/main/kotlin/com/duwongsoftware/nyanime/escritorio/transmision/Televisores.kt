package com.duwongsoftware.nyanime.escritorio.transmision

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.SocketTimeoutException
import java.net.URI
import java.net.URL

enum class TipoTV(val etiqueta: String) { DLNA("DLNA"), WEBOS("LG webOS"), CHROMECAST("Chromecast") }

/** Un televisor (o decodificador) encontrado en la red. */
data class Televisor(
    val nombre: String,
    val ip: String,
    val tipo: TipoTV,
    val modelo: String = "",
    /** DLNA: dirección de control de AVTransport (reproducir, pausar, adelantar). */
    val avTransport: String? = null,
    /** DLNA: dirección de control de RenderingControl (volumen). */
    val renderingControl: String? = null,
    /** Chromecast: puerto del protocolo Cast (8009, o otro en los grupos de parlantes/teles). */
    val puerto: Int = 0
) {
    val clave get() = "${tipo.name}@$ip" + if (puerto > 0) ":$puerto" else ""
}

/**
 * Busca televisores en la red con SSDP (lo mismo que usan para anunciarse):
 *  - DLNA / UPnP "MediaRenderer" (Samsung, Sony, Philips, LG, Xiaomi, decodificadores, Kodi...)
 *  - LG webOS ("webos-second-screen")
 * Y en paralelo los Chromecast / Google TV (por mDNS, ver [BuscadorChromecast]).
 */
object BuscadorTelevisores {
    private const val TAG = "BuscadorTelevisores"
    private const val ST_RENDERER = "urn:schemas-upnp-org:device:MediaRenderer:1"
    private const val ST_WEBOS = "urn:lge-com:service:webos-second-screen:1"

    /**
     * Busca durante [duracionMs] y avisa cada televisor nuevo con [alEncontrar] (desde segundo plano).
     *
     * En la PC se manda la búsqueda desde cada adaptador de red local por separado (Wi‑Fi, cable...):
     * si no, Windows puede mandarla por un adaptador virtual (VirtualBox, Hyper‑V, VPN) y la tele no la ve.
     */
    suspend fun buscar(duracionMs: Long = 5000, alEncontrar: (Televisor) -> Unit): List<Televisor> = kotlinx.coroutines.coroutineScope {
        val chromecast = async { runCatching { BuscadorChromecast.buscar(duracionMs, alEncontrar) }.getOrDefault(emptyList()) }
        buscarSsdp(duracionMs, alEncontrar) + chromecast.await()
    }

    private suspend fun buscarSsdp(duracionMs: Long, alEncontrar: (Televisor) -> Unit): List<Televisor> =
        withContext(Dispatchers.IO) {
            val encontrados = linkedMapOf<String, Televisor>()
            val ubicacionesVistas = mutableSetOf<String>()
            val direcciones = runCatching {
                NetworkInterface.getNetworkInterfaces().toList()
                    .filter { it.isUp && !it.isLoopback && it.supportsMulticast() }
                    .flatMap { it.inetAddresses.toList() }
                    .filterIsInstance<Inet4Address>()
                    .filter { it.isSiteLocalAddress }
            }.getOrDefault(emptyList())
            val sockets = (if (direcciones.isEmpty()) listOf(DatagramSocket())
                else direcciones.mapNotNull { runCatching { DatagramSocket(InetSocketAddress(it, 0)) }.getOrNull() })
                .onEach { it.soTimeout = 150 }
            Log.i(TAG, "Buscando televisores desde: " + direcciones.joinToString { it.hostAddress })
            try {
                val grupo = InetAddress.getByName("239.255.255.250")
                fun enviar(socket: DatagramSocket, st: String) {
                    val msg = "M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\nMAN: \"ssdp:discover\"\r\nMX: 2\r\nST: $st\r\n\r\n"
                    val datos = msg.toByteArray()
                    runCatching { socket.send(DatagramPacket(datos, datos.size, grupo, 1900)) }
                }
                val fin = System.currentTimeMillis() + duracionMs
                var enviados = 0
                var ultimoEnvio = 0L
                val buffer = ByteArray(4096)
                while (System.currentTimeMillis() < fin) {
                    // Se repite el pedido un par de veces: el UDP a veces se pierde
                    if (enviados < 3 && System.currentTimeMillis() - ultimoEnvio > 800) {
                        sockets.forEach { enviar(it, ST_RENDERER); enviar(it, ST_WEBOS) }
                        enviados++
                        ultimoEnvio = System.currentTimeMillis()
                    }
                    for (socket in sockets) {
                        try {
                            val paquete = DatagramPacket(buffer, buffer.size)
                            socket.receive(paquete)
                            val respuesta = String(paquete.data, 0, paquete.length)
                            val enc = leerEncabezados(respuesta)
                            val ubicacion = enc["location"] ?: continue
                            val st = enc["st"].orEmpty()
                            val ip = paquete.address.hostAddress ?: continue
                            if (!ubicacionesVistas.add("$st|$ubicacion")) continue
                            val tv = describir(ubicacion, st, ip, enc["server"].orEmpty()) ?: continue
                            if (encontrados.containsKey(tv.clave)) continue
                            encontrados[tv.clave] = tv
                            alEncontrar(tv)
                        } catch (e: SocketTimeoutException) {
                            // seguir esperando
                        }
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Error buscando televisores", e)
            } finally {
                sockets.forEach { runCatching { it.close() } }
            }
            encontrados.values.toList()
        }

    /** Encabezados de una respuesta SSDP, con las claves en minúscula. */
    fun leerEncabezados(respuesta: String): Map<String, String> =
        respuesta.lines().drop(1).mapNotNull { linea ->
            val i = linea.indexOf(':')
            if (i <= 0) null else linea.substring(0, i).trim().lowercase() to linea.substring(i + 1).trim()
        }.toMap()

    /** Lee la descripción XML del dispositivo para saber nombre y direcciones de control. */
    private fun describir(ubicacion: String, st: String, ip: String, server: String): Televisor? = try {
        val xml = (URL(ubicacion).openConnection().apply { connectTimeout = 3000; readTimeout = 3000 })
            .getInputStream().use { it.readBytes().toString(Charsets.UTF_8) }
        val tv = interpretarDescripcion(xml, ubicacion, st, ip)
        if (tv == null) Log.i(TAG, "Ignorado ($server): $ubicacion")
        tv
    } catch (e: Exception) {
        Log.w(TAG, "No se pudo leer $ubicacion: ${e.message}")
        // Algunos LG no publican la descripción en el puerto webOS: igual sirve la IP
        if (st.contains("webos", true)) Televisor("LG webOS ($ip)", ip, TipoTV.WEBOS) else null
    }

    fun interpretarDescripcion(xml: String, ubicacion: String, st: String, ip: String): Televisor? {
        val doc = Jsoup.parse(xml, "", Parser.xmlParser())
        val nombre = doc.selectFirst("friendlyName")?.text()?.trim().orEmpty().ifBlank { ip }
        val modelo = listOfNotNull(doc.selectFirst("manufacturer")?.text(), doc.selectFirst("modelName")?.text())
            .joinToString(" ").trim()
        if (st.contains("webos", true)) return Televisor(nombre, ip, TipoTV.WEBOS, modelo)

        val base = doc.selectFirst("URLBase")?.text()?.trim().takeUnless { it.isNullOrBlank() } ?: ubicacion
        var av: String? = null
        var rc: String? = null
        for (s in doc.select("service")) {
            val tipo = s.selectFirst("serviceType")?.text().orEmpty()
            val control = s.selectFirst("controlURL")?.text()?.trim().orEmpty()
            if (control.isBlank()) continue
            val absoluto = try { URI(base).resolve(control).toString() } catch (e: Exception) { continue }
            if (tipo.contains("AVTransport", true) && av == null) av = absoluto
            if (tipo.contains("RenderingControl", true) && rc == null) rc = absoluto
        }
        if (av == null) return null   // sin AVTransport no se le puede mandar video
        return Televisor(nombre, ip, TipoTV.DLNA, modelo, av, rc)
    }
}
