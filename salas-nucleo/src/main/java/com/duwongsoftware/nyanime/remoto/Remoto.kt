package com.duwongsoftware.nyanime.remoto

import com.duwongsoftware.nyanime.idioma.tr
import com.duwongsoftware.nyanime.sincro.Cifrado
import com.duwongsoftware.nyanime.sincro.deHex
import com.duwongsoftware.nyanime.sincro.hex
import com.duwongsoftware.nyanime.sincro.objetos
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import kotlin.concurrent.thread

/*
 * El celular como control remoto de la PC, los dos en el mismo wifi (no pasa por internet).
 *
 * La PC escucha en PUERTO. Se conversa por TCP con un JSON por renglón; lo que importa va en "v", cifrado (AES-GCM) con un
 * secreto que tienen solo esos dos equipos:
 *   celular -> PC   {"id": celular, "v": {"c": orden, "n": número, "k": cuenta, "s": sesión}}
 *   PC -> celular   {"v": {"k": la misma cuenta, "s": sesión, ...estado del reproductor}}   o   {"e": "por qué no"}
 * La sesión (cambia cada vez que se abre la PC) y la cuenta (siempre sube) hacen que repetir un mensaje copiado no sirva.
 *
 * Para vincularlos, la PC muestra un código que dura unos minutos y sirve una vez: de él sale la llave con la que el
 * celular manda el secreto. Para encontrarse, el celular pregunta por UDP en el mismo puerto.
 */
const val PUERTO_REMOTO = 47902
private const val PREGUNTA = "nyanime-remoto?"
private const val MAXIMO_RENGLON = 8192

class ErrorRemoto(mensaje: String, val sinVincular: Boolean = false) : Exception(mensaje)

/** Lo que se está viendo en la PC. Se llama desde otros hilos. */
interface Aparato {
    fun estado(): JSONObject
    fun orden(orden: String, numero: Long)
}

object Ordenes {
    const val ESTADO = "estado"
    const val PAUSA = "pausa"
    const val SIGUIENTE = "siguiente"
    const val ANTERIOR = "anterior"
    /** Tantos milisegundos para adelante o para atrás. */
    const val MOVER = "mover"
    /** A ese milisegundo. */
    const val IR = "ir"
    /** Tanto más o menos. */
    const val VOLUMEN = "volumen"
    const val SALTAR = "saltar"
    const val PANTALLA = "pantalla"
}

private fun leerRenglon(e: InputStream): String? {
    val b = java.io.ByteArrayOutputStream()
    while (true) {
        val c = e.read()
        if (c < 0) return null
        if (c == '\n'.code) return b.toString("UTF-8")
        if (b.size() >= MAXIMO_RENGLON) throw IOException("mensaje demasiado largo")
        b.write(c)
    }
}

private fun guardarEn(archivo: File, texto: String) {
    val tmp = File(archivo.path + ".tmp")
    tmp.writeText(texto)
    if (!tmp.renameTo(archivo)) { archivo.delete(); tmp.renameTo(archivo) }
}

// ------------------------------------------------------------ la PC

class ServidorRemoto(private val archivo: File, private val nombre: String, private val puerto: Int = PUERTO_REMOTO, private val aparato: () -> Aparato?) {
    class Celular(val id: String, val nombre: String, internal val secreto: ByteArray)
    private class Oferta(val id: String, val llave: ByteArray, val vence: Long) { var fallos = 0 }

    private val celulares = LinkedHashMap<String, Celular>()
    private val cuentas = HashMap<String, Long>()
    private val sesion = Cifrado.azar(8).hex()
    private val conexiones = java.util.Collections.synchronizedSet(HashSet<Pair<Socket, String?>>())
    private var oferta: Oferta? = null
    private var tcp: ServerSocket? = null
    private var udp: DatagramSocket? = null
    /** Se llama (desde otro hilo) cuando se vincula o se quita un celular. */
    @Volatile var alCambiar: () -> Unit = {}
    val puertoReal: Int get() = tcp?.localPort ?: puerto

    init {
        val a = runCatching { JSONObject(archivo.readText()).optJSONArray("celulares") }.getOrNull() ?: JSONArray()
        for (o in a.objetos()) if (o.optString("secreto").length == 64) celulares[o.optString("id")] = Celular(o.optString("id"), o.optString("nombre"), o.optString("secreto").deHex())
    }

    @Synchronized fun vinculados(): List<Celular> = celulares.values.toList()

    private fun guardar() = guardarEn(archivo, JSONObject().put("celulares", JSONArray().also { a ->
        celulares.values.forEach { a.put(JSONObject().put("id", it.id).put("nombre", it.nombre).put("secreto", it.secreto.hex())) }
    }).toString())

    /** Un código para escribir en el celular. Dura 5 minutos y sirve una vez. Tarda un instante: no llamar desde la pantalla. */
    fun ofrecer(): String {
        val codigo = Cifrado.codigo()
        val (id, llave) = Cifrado.deCodigo(codigo)
        synchronized(this) { oferta = Oferta(id, llave, System.currentTimeMillis() + 5 * 60_000) }
        return codigo.chunked(4).joinToString("-")
    }

    @Synchronized fun dejarDeOfrecer() { oferta = null }

    fun quitar(id: String) {
        synchronized(this) { celulares.remove(id); cuentas.remove(id); guardar() }
        synchronized(conexiones) { conexiones.filter { it.second == id } }.forEach { runCatching { it.first.close() } }
        alCambiar()
    }

    @Synchronized fun iniciar() {
        if (tcp != null) return
        for (intento in 1..5) {
            val s = ServerSocket()
            try {
                // En Windows dejaría que dos programas usen el mismo puerto; en los demás, sin esto queda ocupado un rato al cerrar
                s.reuseAddress = !System.getProperty("os.name").orEmpty().startsWith("Windows")
                s.bind(InetSocketAddress(puerto))
                tcp = s
                break
            } catch (e: IOException) {
                s.close()
                Thread.sleep(100) // si se acaba de apagar, tarda un instante en soltarlo
            }
        }
        // Si lo usa otro programa (u otra NyAnime abierta) se toma cualquiera: el celular lo averigua al preguntar
        if (tcp == null) tcp = ServerSocket(0)
        val escucha = tcp!!
        thread(isDaemon = true, name = "remoto") {
            while (!escucha.isClosed) {
                val c = try { escucha.accept() } catch (e: IOException) { break }
                if (!deLaRed(c.inetAddress) || conexiones.size >= 12) { runCatching { c.close() }; continue }
                thread(isDaemon = true, name = "remoto-celular") { atender(c, escucha) }
            }
        }
        val u = runCatching { DatagramSocket(null).apply { reuseAddress = true; bind(InetSocketAddress(puerto)) } }.getOrNull() ?: return
        udp = u
        thread(isDaemon = true, name = "remoto-busqueda") {
            val b = ByteArray(64)
            while (!u.isClosed) {
                try {
                    val p = DatagramPacket(b, b.size)
                    u.receive(p)
                    if (String(p.data, 0, p.length) != PREGUNTA || !deLaRed(p.address)) continue
                    val r = JSONObject().put("nyanime", "remoto").put("puerto", escucha.localPort).toString().toByteArray()
                    u.send(DatagramPacket(r, r.size, p.socketAddress))
                } catch (e: IOException) {
                    if (!u.isClosed) Thread.sleep(200)
                }
            }
        }
    }

    @Synchronized fun detener() {
        runCatching { tcp?.close() }
        runCatching { udp?.close() }
        tcp = null
        udp = null
        oferta = null
        synchronized(conexiones) { conexiones.toList() }.forEach { runCatching { it.first.close() } }
    }

    private fun deLaRed(a: InetAddress) = a.isSiteLocalAddress || a.isLoopbackAddress || a.isLinkLocalAddress

    private fun atender(c: Socket, escucha: ServerSocket) {
        var anotada: Pair<Socket, String?> = c to null
        conexiones += anotada
        try {
            c.tcpNoDelay = true
            c.soTimeout = 60_000
            val entrada = c.getInputStream().buffered()
            while (true) {
                val o = JSONObject(leerRenglon(entrada) ?: break)
                if (escucha.isClosed) break // se apagó: una conexión que entró justo en ese momento no cuenta
                val id = o.optString("id")
                val r = if (o.optBoolean("vincular")) vincular(id, o.optString("v")) else responder(id, o.optString("v"))
                if (!r.has("e") && anotada.second != id) { conexiones -= anotada; anotada = c to id; conexiones += anotada }
                c.getOutputStream().run { write((r.toString() + "\n").toByteArray()); flush() }
                if (r.has("e")) break
            }
        } catch (e: Exception) {
            // Se fue del wifi, tardó demasiado o mandó cualquier cosa
        } finally {
            conexiones -= anotada
            runCatching { c.close() }
        }
    }

    private fun no(motivo: String) = JSONObject().put("e", motivo)

    private fun vincular(id: String, v: String): JSONObject {
        val nuevo = synchronized(this) {
            val f = oferta?.takeIf { System.currentTimeMillis() < it.vence } ?: return no("espera")
            val claro = Cifrado.descifrar(f.llave, v, f.id + id)
            if (claro == null) {
                if (++f.fallos >= 5) oferta = null // alguien está probando códigos
                return no("codigo")
            }
            val o = JSONObject(String(claro, Charsets.UTF_8))
            val secreto = o.optString("secreto")
            if (id.isBlank() || id.length > 64 || !secreto.matches(Regex("[0-9a-f]{64}"))) return no("codigo")
            oferta = null
            Celular(id, o.optString("nombre").take(40).ifBlank { tr("Celular") }, secreto.deHex()).also { celulares[id] = it; cuentas.remove(id); guardar() }
        }
        alCambiar()
        return JSONObject().put("v", Cifrado.cifrar(nuevo.secreto, JSONObject().put("nombre", nombre).put("s", sesion).toString().toByteArray(), "vinculado$id"))
    }

    private fun responder(id: String, v: String): JSONObject {
        val cel = synchronized(this) { celulares[id] } ?: return no("vincular")
        val m = JSONObject(String(Cifrado.descifrar(cel.secreto, v, "orden$id") ?: return no("vincular"), Charsets.UTF_8))
        val k = m.optLong("k")
        val vale = synchronized(this) { m.optString("s") == sesion && k > (cuentas[id] ?: 0) }
        if (vale) synchronized(this) { cuentas[id] = k }
        val a = aparato()
        val orden = m.optString("c")
        if (vale && orden != Ordenes.ESTADO) a?.orden(orden, m.optLong("n"))
        val r = (if (vale) runCatching { a?.estado() }.getOrNull() else null) ?: JSONObject()
        r.put("k", k).put("s", sesion).put("vale", vale).put("pc", nombre)
        return JSONObject().put("v", Cifrado.cifrar(cel.secreto, r.toString().toByteArray(Charsets.UTF_8), "estado$id"))
    }
}

// ------------------------------------------------------------ el celular

/** Usa la red: llamar en segundo plano. */
class ClienteRemoto(private val archivo: File, private val puerto: Int = PUERTO_REMOTO) {
    private var datos: JSONObject = runCatching { JSONObject(archivo.readText()) }.getOrDefault(JSONObject())
    private var conexion: Socket? = null
    private var entrada: InputStream? = null
    private var sesion = ""
    private var cuenta = 0L

    // Sin @Synchronized: se leen desde la pantalla, que no puede esperar a la red
    @Volatile var vinculada = false
        private set
    @Volatile var nombrePC = tr("la PC")
        private set

    init { anotar() }

    private fun anotar() {
        vinculada = datos.has("secreto")
        nombrePC = datos.optString("nombre").ifBlank { tr("la PC") }
    }

    /** [ip]: solo si no la encuentra sola ("192.168.0.5" o "192.168.0.5:47902"). */
    @Synchronized fun vincular(escrito: String, nombreCelular: String, ip: String = "") {
        val codigo = Cifrado.limpiarCodigo(escrito) ?: throw ErrorRemoto(tr("El código tiene 8 letras y números"))
        val (idCodigo, llave) = Cifrado.deCodigo(codigo)
        val id = Cifrado.azar(12).hex()
        val secreto = Cifrado.azar(32)
        val pcs = if (ip.isNotBlank()) listOf(direccion(ip) ?: throw ErrorRemoto(tr("Esa dirección no es válida. Es algo como 192.168.0.5"))) else buscar()
        if (pcs.isEmpty()) throw ErrorRemoto(tr("No encontré ninguna PC. Fijate que estén en el mismo wifi y que la opción esté activada en NyAnime de la PC"))
        val v = Cifrado.cifrar(llave, JSONObject().put("secreto", secreto.hex()).put("nombre", nombreCelular).toString().toByteArray(Charsets.UTF_8), idCodigo + id)
        var motivo = tr("No se pudo conectar con la PC. Puede que el firewall de Windows la esté bloqueando")
        for (pc in pcs) {
            cerrar()
            try {
                conectar(pc)
                val r = mandar(JSONObject().put("vincular", true).put("id", id).put("v", v))
                when (r.optString("e")) {
                    "espera" -> { motivo = tr("La PC no está mostrando un código. Tocá \"Vincular un celular\" en la PC"); continue }
                    "codigo" -> { motivo = tr("El código no es el que muestra la PC"); continue }
                }
                val claro = Cifrado.descifrar(secreto, r.optString("v"), "vinculado$id") ?: continue
                val o = JSONObject(String(claro, Charsets.UTF_8))
                sesion = o.optString("s")
                datos = JSONObject().put("id", id).put("secreto", secreto.hex()).put("nombre", o.optString("nombre")).put("donde", "${pc.address.hostAddress}:${pc.port}")
                guardarEn(archivo, datos.toString())
                anotar()
                return
            } catch (e: IOException) {
                continue
            }
        }
        cerrar()
        throw ErrorRemoto(motivo)
    }

    @Synchronized fun desvincular() {
        cerrar()
        datos = JSONObject()
        archivo.delete()
        anotar()
    }

    @Synchronized fun cerrar() {
        runCatching { conexion?.close() }
        conexion = null
        entrada = null
    }

    /** Manda una orden y devuelve cómo está la PC. */
    @Synchronized fun pedir(orden: String, numero: Long = 0): JSONObject {
        if (!vinculada) throw ErrorRemoto(tr("Este celular no está vinculado"), sinVincular = true)
        val nueva = conexion == null
        return try {
            if (nueva) reconectar()
            conversar(orden, numero)
        } catch (e: IOException) {
            cerrar()
            if (nueva) throw ErrorRemoto(tr("No encuentro {0}. ¿Está prendida, con NyAnime abierta y en el mismo wifi?", nombrePC))
            // La conexión se había cortado: se prueba una vez más. Una orden no se repite, porque pudo haber llegado
            try { reconectar(); conversar(Ordenes.ESTADO, 0) } catch (e2: IOException) {
                cerrar()
                throw ErrorRemoto(tr("Se perdió la conexión con {0}", nombrePC))
            }
        }
    }

    private fun conversar(orden: String, numero: Long): JSONObject {
        val id = datos.getString("id")
        val secreto = datos.getString("secreto").deHex()
        for (intento in 0..1) {
            cuenta = maxOf(cuenta + 1, System.currentTimeMillis())
            val m = JSONObject().put("c", orden).put("n", numero).put("k", cuenta).put("s", sesion)
            val r = mandar(JSONObject().put("id", id).put("v", Cifrado.cifrar(secreto, m.toString().toByteArray(Charsets.UTF_8), "orden$id")))
            if (r.has("e")) { cerrar(); throw ErrorRemoto(tr("{0} ya no tiene vinculado este celular", nombrePC), sinVincular = true) }
            val claro = Cifrado.descifrar(secreto, r.optString("v"), "estado$id") ?: throw IOException("respuesta ajena")
            val o = JSONObject(String(claro, Charsets.UTF_8))
            if (o.optLong("k") != cuenta) throw IOException("respuesta vieja")
            sesion = o.optString("s")
            if (o.optBoolean("vale")) return o
            // Se volvió a abrir la PC: con la sesión nueva sí vale
        }
        throw IOException(tr("la PC no aceptó la orden"))
    }

    private fun mandar(o: JSONObject): JSONObject {
        val c = conexion ?: throw IOException(tr("sin conexión"))
        c.getOutputStream().run { write((o.toString() + "\n").toByteArray()); flush() }
        return runCatching { JSONObject(leerRenglon(entrada!!) ?: throw IOException("se cortó")) }.getOrElse { throw if (it is IOException) it else IOException("respuesta rara") }
    }

    private fun conectar(a: InetSocketAddress) {
        val s = Socket()
        try {
            s.connect(a, 2_500)
            s.tcpNoDelay = true
            s.soTimeout = 4_000
        } catch (e: IOException) {
            s.close()
            throw e
        }
        conexion = s
        entrada = s.getInputStream().buffered()
    }

    /** Primero donde estaba la última vez. Si cambió de dirección, la busca y se queda con la que reconoce este celular. */
    private fun reconectar() {
        val antes = direccion(datos.optString("donde"))
        if (antes != null) try { conectar(antes); conversar(Ordenes.ESTADO, 0); return } catch (e: IOException) { cerrar() } catch (e: ErrorRemoto) {
            // En esa dirección hay otra PC, o esta ya no lo tiene vinculado
            val otras = buscar().filter { it != antes }
            if (otras.isEmpty() || !probar(otras)) throw e
            return
        }
        if (!probar(buscar())) throw IOException("no está")
    }

    private fun probar(pcs: List<InetSocketAddress>): Boolean {
        for (pc in pcs) try {
            conectar(pc)
            conversar(Ordenes.ESTADO, 0)
            datos.put("donde", "${pc.address.hostAddress}:${pc.port}")
            guardarEn(archivo, datos.toString())
            return true
        } catch (e: IOException) { cerrar() } catch (e: ErrorRemoto) { cerrar() }
        return false
    }

    private fun direccion(t: String): InetSocketAddress? {
        val m = Regex("^\\s*(\\d{1,3}(?:\\.\\d{1,3}){3})(?::(\\d{1,5}))?\\s*$").find(t) ?: return null
        val a = runCatching { InetAddress.getByName(m.groupValues[1]) }.getOrNull() ?: return null
        val p = m.groupValues[2].toIntOrNull() ?: puerto
        return if (p in 1..65535) InetSocketAddress(a, p) else null
    }

    /** Pregunta en la red qué PC tienen el control activado. Tarda un segundo y medio. */
    private fun buscar(): List<InetSocketAddress> {
        val salida = LinkedHashSet<InetSocketAddress>()
        runCatching {
            DatagramSocket().use { s ->
                s.broadcast = true
                s.soTimeout = 300
                val b = PREGUNTA.toByteArray()
                val fin = System.currentTimeMillis() + 1_500
                var proxima = 0L
                while (System.currentTimeMillis() < fin) {
                    if (System.currentTimeMillis() >= proxima) {
                        destinos().forEach { d -> runCatching { s.send(DatagramPacket(b, b.size, d, puerto)) } }
                        proxima = System.currentTimeMillis() + 500
                    }
                    try {
                        val p = DatagramPacket(ByteArray(256), 256)
                        s.receive(p)
                        val o = runCatching { JSONObject(String(p.data, 0, p.length)) }.getOrNull() ?: continue
                        if (o.optString("nyanime") == "remoto" && o.optInt("puerto") in 1..65535) salida += InetSocketAddress(p.address, o.optInt("puerto"))
                    } catch (e: SocketTimeoutException) {
                        // se vuelve a preguntar
                    }
                }
            }
        }
        return salida.toList()
    }

    private fun destinos(): List<InetAddress> {
        val l = LinkedHashSet<InetAddress>()
        l += InetAddress.getByName("255.255.255.255")
        runCatching {
            NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp }.flatMap { it.interfaceAddresses }
                .filter { it.address is Inet4Address && (it.address.isSiteLocalAddress || it.address.isLoopbackAddress) }
                .forEach { a -> l += a.broadcast ?: a.address }
        }
        return l.toList()
    }
}
