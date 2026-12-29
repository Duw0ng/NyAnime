package com.duwongsoftware.nyanime.escritorio.nucleo

import com.duwongsoftware.nyanime.idioma.tr
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.Closeable
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import kotlin.concurrent.thread
import kotlin.math.abs

/**
 * "Viendo Frieren · Episodio 5" en el perfil de Discord. Habla con la app de Discord de esta PC por su canal local
 * (discord-ipc): no usa internet, ni la cuenta, ni ninguna clave.
 */
object DiscordEstado {
    /** NyAnime en discord.com/developers. No es secreto. */
    private const val APLICACION = "1586685291312193568"
    const val ACTIVO = "discord_estado"
    const val CON_SALA = "discord_sala"
    private const val TAG = "Discord"
    private const val ENTRE_CAMBIOS_MS = 5_000L
    private const val REINTENTO_MS = 30_000L

    data class Viendo(
        val titulo: String, val numero: Int, val total: Int, val imagen: String,
        val posicionMs: Long, val duracionMs: Long, val andando: Boolean, val velocidad: Float = 1f,
        val enLaTele: Boolean = false, val linkSala: String? = null
    )

    /** El canal con la app de Discord. */
    internal interface Canal : Closeable {
        fun escribir(b: ByteArray)
        fun leer(b: ByteArray)
    }

    internal var abrir: (Int) -> Canal? = { n ->
        runCatching {
            val tubo = RandomAccessFile("\\\\.\\pipe\\discord-ipc-$n", "rw")
            object : Canal {
                override fun escribir(b: ByteArray) = tubo.write(b)
                override fun leer(b: ByteArray) = tubo.readFully(b)
                override fun close() = tubo.close()
            }
        }.getOrNull()
    }

    internal var pausaMs = ENTRE_CAMBIOS_MS
    private val reloj = Object()
    private var pedido: Viendo? = null
    private var version = 0
    private var hilo: Thread? = null

    // Solo los usa el hilo
    private var canal: Canal? = null
    private var conNombre = true

    /** Lo que se está viendo, o null si nada. Se puede llamar seguido: solo se manda si cambió algo que se nota. */
    fun poner(v: Viendo?) {
        val nuevo = v?.takeIf { Ajustes.booleano(ACTIVO, false) }
        synchronized(reloj) {
            if (iguales(pedido, nuevo)) return
            pedido = nuevo
            anotadoEn = System.currentTimeMillis()
            version++
            if (hilo == null) {
                if (nuevo == null) return
                hilo = thread(isDaemon = true, name = "discord") { atender() }
            }
            reloj.notifyAll()
        }
    }

    private var anotadoEn = 0L

    /** El minuto avanza solo en Discord: cuenta como cambio únicamente si se saltó a otro lado. */
    private fun iguales(a: Viendo?, b: Viendo?): Boolean {
        if (a == null || b == null) return a === b
        if (a.copy(posicionMs = 0) != b.copy(posicionMs = 0)) return false
        if (!a.andando) return true
        val deberia = a.posicionMs + ((System.currentTimeMillis() - anotadoEn) * a.velocidad).toLong()
        return abs(b.posicionMs - deberia) < 4_000
    }

    private fun atender() {
        var mandada = 0
        while (true) {
            val v: Viendo?
            val desde: Long
            val cual: Int
            synchronized(reloj) {
                while (version == mandada) reloj.wait()
                v = pedido; desde = anotadoEn; cual = version
            }
            val salio = try { mandar(v, desde) } catch (e: Throwable) {
                Log.i(TAG, "Se cortó la conexión con Discord: ${e.message}")
                cerrar()
                false
            }
            if (salio || v == null) mandada = cual
            // Discord acepta pocos cambios seguidos; y si no está abierto, se prueba más tarde
            Thread.sleep(if (salio || v == null) pausaMs else REINTENTO_MS)
        }
    }

    private fun mandar(v: Viendo?, desde: Long): Boolean {
        if (v == null) {
            if (canal != null) runCatching { pedir(null) }
            cerrar()
            return true
        }
        if (canal == null && !conectar()) return false
        val r = pedir(actividad(v, desde, conNombre))
        if (r.optString("evt") == "ERROR") {
            val motivo = r.optJSONObject("data")?.optString("message").orEmpty()
            Log.w(TAG, "Discord no aceptó el estado: $motivo")
            // Las versiones viejas de Discord no conocen ese campo
            if (conNombre) { conNombre = false; pedir(actividad(v, desde, false)) }
        }
        return true
    }

    private fun conectar(): Boolean {
        for (n in 0..9) {
            val c = abrir(n) ?: continue
            canal = c
            escribir(0, JSONObject().put("v", 1).put("client_id", APLICACION))
            val (op, r) = leer()
            if (op == 1 && r.optString("evt") == "READY") { Log.i(TAG, "Conectado con Discord"); return true }
            Log.w(TAG, "Discord rechazó la conexión: ${r.optString("message")}")
            cerrar()
        }
        return false
    }

    private fun cerrar() {
        runCatching { canal?.close() }
        canal = null
    }

    private fun pedir(actividad: JSONObject?): JSONObject {
        escribir(1, JSONObject().put("cmd", "SET_ACTIVITY").put("nonce", UUID.randomUUID().toString())
            .put("args", JSONObject().put("pid", ProcessHandle.current().pid()).put("activity", actividad ?: JSONObject.NULL)))
        while (true) {
            val (op, r) = leer()
            when (op) {
                1 -> return r
                2 -> throw java.io.IOException("cerró Discord")
                3 -> escribir(4, r) // ping
            }
        }
    }

    // Cada mensaje: tipo y largo (4 bytes cada uno, el menos importante primero) y el JSON
    private fun escribir(op: Int, m: JSONObject) {
        val texto = m.toString().toByteArray(Charsets.UTF_8)
        canal!!.escribir(ByteBuffer.allocate(8 + texto.size).order(ByteOrder.LITTLE_ENDIAN).putInt(op).putInt(texto.size).put(texto).array())
    }

    private fun leer(): Pair<Int, JSONObject> {
        val c = canal!!
        val inicio = ByteArray(8)
        c.leer(inicio)
        val b = ByteBuffer.wrap(inicio).order(ByteOrder.LITTLE_ENDIAN)
        val op = b.int
        val largo = b.int
        if (largo !in 0..1_000_000) throw java.io.IOException("respuesta rara")
        val texto = ByteArray(largo)
        c.leer(texto)
        return op to (runCatching { JSONObject(String(texto, Charsets.UTF_8)) }.getOrDefault(JSONObject()))
    }

    internal fun actividad(v: Viendo, desde: Long, conNombre: Boolean): JSONObject {
        val episodio = tr("Episodio {0}", v.numero) + if (v.total > 1 && v.total >= v.numero) tr(" de {0}", v.total) else ""
        val estado = episodio + when { v.enLaTele -> tr(" · en la tele"); !v.andando -> tr(" · en pausa"); v.linkSala != null -> tr(" · en una sala"); else -> "" }
        val a = JSONObject()
            .put("type", 3) // "Viendo"
            .put("details", texto(v.titulo)).put("state", texto(estado))
        if (conNombre) a.put("status_display_type", 2) // en la lista de amigos, el anime en vez de "NyAnime"
        if (v.andando && !v.enLaTele && v.duracionMs > 0) {
            val velocidad = v.velocidad.coerceAtLeast(0.1f)
            val inicio = desde - (v.posicionMs / velocidad).toLong()
            a.put("timestamps", JSONObject().put("start", inicio).put("end", inicio + (v.duracionMs / velocidad).toLong()))
        }
        if (v.imagen.startsWith("https://") && v.imagen.length <= 256)
            a.put("assets", JSONObject().put("large_image", v.imagen).put("large_text", texto(v.titulo)))
        v.linkSala?.takeIf { it.startsWith("https://") }?.let {
            a.put("buttons", JSONArray().put(JSONObject().put("label", tr("Unirme a la sala")).put("url", it)))
        }
        return a
    }

    /** Discord pide entre 2 y 128 letras. */
    private fun texto(t: String): String = t.trim().let { if (it.length > 128) it.take(127) + "…" else it.padEnd(2) }
}
