package com.duwongsoftware.nyanime.salas

import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.SocketTimeoutException
import kotlin.concurrent.thread

/** Puerto UDP donde las salas locales se anuncian en la red. */
const val PUERTO_ANUNCIOS = 47901

/** Una sala local encontrada en la red. */
data class SalaEnRed(
    val codigo: String,
    val nombre: String,
    val anfitrion: String,
    val miembros: Int,
    val viendo: String,
    /** "http://ip:puerto", para pasarle a [ClienteSala]. */
    val servidor: String,
    val vista: Long
)

/** Anuncia la sala local por la red cada 2 s (broadcast UDP) para que aparezca sola en los demás equipos. */
internal class AnunciadorSala(private val servidor: ServidorSalaLocal) {
    @Volatile private var activo = false

    fun iniciar() {
        activo = true
        thread(isDaemon = true, name = "sala-anuncio") {
            val socket = runCatching { DatagramSocket().apply { broadcast = true } }.getOrNull() ?: return@thread
            socket.use {
                while (activo) {
                    val datos = servidor.anuncio().toString().toByteArray()
                    for (destino in direccionesBroadcast()) {
                        runCatching { it.send(DatagramPacket(datos, datos.size, destino, PUERTO_ANUNCIOS)) }
                    }
                    Thread.sleep(2000)
                }
            }
        }
    }

    fun detener() { activo = false }

    private fun direccionesBroadcast(): List<InetAddress> {
        val lista = mutableListOf<InetAddress>(InetAddress.getByName("255.255.255.255"))
        runCatching {
            NetworkInterface.getNetworkInterfaces().toList()
                .filter { it.isUp && !it.isLoopback }
                .flatMap { it.interfaceAddresses }
                .filter { it.address is Inet4Address && it.address.isSiteLocalAddress }
                .mapNotNull { it.broadcast }
                .forEach { if (it !in lista) lista.add(it) }
        }
        return lista
    }
}

/**
 * Escucha los anuncios de salas locales en la red. En Android hace falta tener tomado un
 * WifiManager.MulticastLock mientras se busca (si no, el sistema descarta los broadcast).
 */
class DescubridorSalas(private val alCambiar: (List<SalaEnRed>) -> Unit) {
    @Volatile private var activo = false
    private val encontradas = LinkedHashMap<String, SalaEnRed>()

    fun iniciar() {
        if (activo) return
        activo = true
        thread(isDaemon = true, name = "sala-busqueda") {
            val socket = runCatching {
                DatagramSocket(null).apply {
                    reuseAddress = true
                    broadcast = true
                    soTimeout = 1000
                    bind(InetSocketAddress(PUERTO_ANUNCIOS))
                }
            }.getOrNull() ?: return@thread
            socket.use {
                val buffer = ByteArray(2048)
                while (activo) {
                    var cambio = false
                    try {
                        val p = DatagramPacket(buffer, buffer.size)
                        it.receive(p)
                        val o = runCatching { JSONObject(String(p.data, 0, p.length)) }.getOrNull()
                        if (o != null && o.has("nyanime") && codigoValido(o.optString("codigo"))) {
                            val ip = p.address.hostAddress
                            val sala = SalaEnRed(
                                o.optString("codigo"), o.optString("nombre"), o.optString("anfitrion"), o.optInt("miembros"),
                                o.optString("viendo"), "http://$ip:${o.optInt("puerto", ServidorSalaLocal.PUERTO)}", System.currentTimeMillis()
                            )
                            synchronized(encontradas) {
                                val antes = encontradas.put(sala.codigo, sala)
                                cambio = antes == null || antes.copy(vista = 0) != sala.copy(vista = 0)
                            }
                        }
                    } catch (e: SocketTimeoutException) {
                        // nada nuevo
                    } catch (e: Exception) {
                        if (activo) Thread.sleep(500)
                    }
                    // Las que dejaron de anunciarse se sacan
                    val ahora = System.currentTimeMillis()
                    synchronized(encontradas) {
                        if (encontradas.values.removeAll { ahora - it.vista > 7000 }) cambio = true
                    }
                    if (cambio) alCambiar(synchronized(encontradas) { encontradas.values.toList() })
                }
            }
        }
    }

    fun detener() { activo = false }
}

/** IP de este equipo en la red local (para mostrar/compartir la sala local a mano). */
fun ipLocal(): String? = runCatching {
    NetworkInterface.getNetworkInterfaces().toList()
        .filter { it.isUp && !it.isLoopback && !(it.displayName.orEmpty().lowercase().let { n -> "virtual" in n || "vethernet" in n || "vmware" in n }) }
        // Primero el wifi/ethernet: en el celular los datos móviles (rmnet) también pueden tener una IP 10.x
        .sortedBy { i -> i.name.orEmpty().lowercase().let { n -> if (n.startsWith("wlan") || n.startsWith("eth") || n.startsWith("en") || n.startsWith("wi")) 0 else 1 } }
        .filter { !it.name.orEmpty().lowercase().startsWith("rmnet") }
        .flatMap { it.inetAddresses.toList() }
        .filterIsInstance<Inet4Address>()
        .firstOrNull { it.isSiteLocalAddress }?.hostAddress
}.getOrNull()
