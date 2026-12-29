package com.duwongsoftware.nyanime.salas

import com.duwongsoftware.nyanime.idioma.trFrase
import com.duwongsoftware.nyanime.idioma.tr
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/**
 * Conexión a una sala (en línea o local): manda lo que hace este usuario y avisa lo que pasa en la sala.
 *
 * Los avisos al [Oyente] llegan desde un hilo de fondo: la interfaz tiene que pasarlos a su hilo.
 * Si se corta la conexión, se reconecta solo (con el mismo id, así se conserva el rol de anfitrión).
 */
class ClienteSala(
    /** "https://servidor" o "http://192.168.0.10:47900" */
    val servidor: String,
    val codigo: String,
    private val perfil: Perfil,
    private val crear: Boolean = false,
    private val nombreSala: String = "",
    private val oyente: Oyente
) : SalaSincronizable {
    interface Oyente {
        fun alConectar() {}
        fun alCambiarSala(sala: EstadoSala) {}
        /** Play, pausa, adelantar o "esperando a alguien". [accion]: play / pausa / ir / esperar. */
        fun alCambiarReproduccion(rep: Reproduccion, esperando: String?, por: String, accion: String) {}
        fun alChat(msg: MensajeChat) {}
        fun alReaccion(idUsuario: String, nombre: String, emoji: String) {}
        fun alAviso(texto: String) {}
        fun alError(texto: String) {}
        /** El episodio terminó y no hay cola: el anfitrión elige qué sigue. */
        fun alFin(urlEpisodio: String) {}
        /** Se cerró la conexión para siempre ([motivo] para mostrar), por ejemplo si te sacaron o la sala no existe. */
        fun alDesconectar(motivo: String) {}
        /** Se cortó y se está reconectando ([intento] 1, 2, 3...). */
        fun alReconectar(intento: Int) {}
    }

    @Volatile override var sala: EstadoSala? = null
        private set
    /** Mensajes del chat (los últimos que mandó el servidor al entrar + los nuevos). */
    val chat: MutableList<MensajeChat> = java.util.Collections.synchronizedList(ArrayList())
    @Volatile var conectado = false
        private set
    /** Diferencia entre la hora del servidor y la de este equipo (ms). */
    @Volatile var desfaseReloj = 0L
        private set
    private var mejorIdaYVuelta = Long.MAX_VALUE

    val miId get() = perfil.id
    val soyAnfitrion get() = sala?.anfitrion == perfil.id
    override val puedoControlar: Boolean get() = sala?.miembros?.firstOrNull { it.id == perfil.id }?.puedeControlar ?: soyAnfitrion
    fun ahoraServidor() = System.currentTimeMillis() + desfaseReloj

    /** Minuto en que debería estar el video ahora mismo. */
    override fun posicionEsperada(): Long = sala?.rep?.posicionEn(ahoraServidor()) ?: 0L

    private val http = OkHttpClient.Builder()
        .pingInterval(15, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .connectTimeout(12, TimeUnit.SECONDS)
        .build()
    private val reloj = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "sala-reloj").apply { isDaemon = true } }
    private var socket: WebSocket? = null
    private var pings: ScheduledFuture<*>? = null
    @Volatile private var cerrado = false
    @Volatile private var intentos = 0
    @Volatile private var entroAlgunaVez = false

    fun conectar() {
        cerrado = false
        abrir()
    }

    private fun abrir() {
        val base = servidor.trimEnd('/').replaceFirst(Regex("^http"), "ws")
        val primera = !entroAlgunaVez
        val url = "$base/sala/$codigo/ws" + if (crear && primera) "?crear=1" else ""
        socket = http.newWebSocket(Request.Builder().url(url).build(), Escucha())
    }

    private inner class Escucha : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            webSocket.send(
                JSONObject().put("t", "hola").put("id", perfil.id).put("nombre", perfil.nombre)
                    .put("avatar", perfil.avatar).put("cliente", perfil.cliente)
                    .put("version", VERSION_PROTOCOLO).put("nombreSala", nombreSala).toString()
            )
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            if (webSocket !== socket) return
            val m = runCatching { JSONObject(text) }.getOrNull() ?: return
            try {
                recibir(m)
            } catch (e: Exception) {
                oyente.alError("Mensaje raro del servidor: ${e.message}")
            }
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) = cortado(webSocket, trFrase(reason))

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) =
            cortado(webSocket, t.message ?: tr("sin conexión"))
    }

    private fun recibir(m: JSONObject) {
        when (m.optString("t")) {
            "bienvenida" -> {
                conectado = true
                entroAlgunaVez = true
                intentos = 0
                ajustarReloj(System.currentTimeMillis(), System.currentTimeMillis(), m.optLong("ahora"))
                chat.clear()
                chat.addAll(lista(m.optJSONArray("chat")) { MensajeChat.de(it) })
                iniciarPings()
                oyente.alConectar()
            }
            "sala" -> {
                val s = EstadoSala.de(m)
                sala = s
                oyente.alCambiarSala(s)
            }
            "estado" -> {
                val rep = Reproduccion.de(m.optJSONObject("rep"))
                val esperando = if (m.isNull("esperando")) null else m.optString("esperando").ifBlank { null }
                sala = sala?.copy(rep = rep, esperando = esperando)
                oyente.alCambiarReproduccion(rep, esperando, m.optString("por"), m.optString("accion"))
            }
            "chat" -> m.optJSONObject("msg")?.let { MensajeChat.de(it) }?.let {
                chat.add(it)
                while (chat.size > 200) chat.removeAt(0)
                oyente.alChat(it)
            }
            "reaccion" -> oyente.alReaccion(m.optString("id"), m.optString("nombre"), m.optString("emoji"))
            "aviso" -> oyente.alAviso(trFrase(m.optString("texto")))
            "fin" -> oyente.alFin(m.optString("urlEpisodio"))
            "pong" -> ajustarReloj(m.optLong("t0"), System.currentTimeMillis(), m.optLong("ahora"))
            "error" -> {
                val texto = trFrase(m.optString("texto"))
                if (m.optBoolean("fatal")) {
                    cerrado = true
                    oyente.alDesconectar(texto)
                } else oyente.alError(texto)
            }
        }
    }

    /** Estimación del desfase con el servidor: se queda con la medición de menor ida y vuelta. */
    private fun ajustarReloj(t0: Long, t1: Long, ahoraServidor: Long) {
        if (ahoraServidor <= 0) return
        val idaYVuelta = (t1 - t0).coerceAtLeast(0)
        if (idaYVuelta <= mejorIdaYVuelta + 30 || mejorIdaYVuelta == Long.MAX_VALUE) {
            mejorIdaYVuelta = minOf(mejorIdaYVuelta, idaYVuelta)
            desfaseReloj = ahoraServidor - (t0 + idaYVuelta / 2)
        }
    }

    private fun iniciarPings() {
        pings?.cancel(false)
        mejorIdaYVuelta = Long.MAX_VALUE
        // Varios seguidos al principio para afinar el reloj, después cada 20 s
        for (i in 1..4) reloj.schedule({ ping() }, i * 400L, TimeUnit.MILLISECONDS)
        pings = reloj.scheduleWithFixedDelay({ ping() }, 20, 20, TimeUnit.SECONDS)
    }

    private fun ping() = mandar(JSONObject().put("t", "ping").put("t0", System.currentTimeMillis()))

    private fun cortado(ws: WebSocket, motivo: String) {
        if (ws !== socket) return
        conectado = false
        pings?.cancel(false)
        if (cerrado) return
        if (!entroAlgunaVez) {
            cerrado = true
            oyente.alDesconectar(tr("No se pudo conectar con la sala: {0}", motivo))
            return
        }
        intentos++
        if (intentos > 6) {
            cerrado = true
            oyente.alDesconectar(tr("Se perdió la conexión con la sala"))
            return
        }
        oyente.alReconectar(intentos)
        reloj.schedule({ if (!cerrado) abrir() }, minOf(1000L * intentos * intentos, 15_000L), TimeUnit.MILLISECONDS)
    }

    // ---------------------------------------------------------------- acciones

    private fun mandar(m: JSONObject): Boolean = socket?.send(m.toString()) ?: false

    private fun accion(t: String) = JSONObject().put("t", t)

    fun enviarChat(texto: String) = mandar(accion("chat").put("texto", texto))
    fun reaccionar(emoji: String) = mandar(accion("reaccion").put("emoji", emoji))
    fun ponerMedio(medio: Medio, pos: Long = 0) = mandar(accion("medio").put("medio", medio.json()).put("pos", pos))
    override fun play(pos: Long): Boolean = mandar(accion("control").put("accion", "play").put("pos", pos))
    override fun pausa(pos: Long): Boolean = mandar(accion("control").put("accion", "pausa").put("pos", pos))
    override fun irA(pos: Long): Boolean = mandar(accion("control").put("accion", "ir").put("pos", pos))
    override fun avisarCarga(cargando: Boolean): Boolean = mandar(accion("carga").put("cargando", cargando))
    override fun avisarFin(urlEpisodio: String): Boolean = mandar(accion("fin").put("urlEpisodio", urlEpisodio))
    fun colaAgregar(medio: Medio) = mandar(accion("cola_agregar").put("medio", medio.json()))
    fun colaQuitar(indice: Int) = mandar(accion("cola_quitar").put("indice", indice))
    fun colaSiguiente() = mandar(accion("cola_siguiente"))
    /** Propone un anime para votar (y lo vota). Lo puede hacer cualquiera de la sala. */
    fun proponer(medio: Medio) = mandar(accion("proponer").put("medio", medio.json()))
    fun votar(idOpcion: String) = mandar(accion("votar").put("opcion", idOpcion))
    /** Pone la más votada. */
    fun cerrarVotacion() = mandar(accion("votacion_cerrar"))
    fun cancelarVotacion() = mandar(accion("votacion_cancelar"))
    fun ajustes(controlLibre: Boolean? = null, esperarATodos: Boolean? = null, nombre: String? = null) = mandar(
        accion("ajustes").apply {
            controlLibre?.let { put("controlLibre", it) }
            esperarATodos?.let { put("esperarATodos", it) }
            nombre?.let { put("nombre", it) }
        }
    )
    fun darPermiso(idUsuario: String, puede: Boolean) = mandar(accion("permiso").put("id", idUsuario).put("puede", puede))
    fun pasarAnfitrion(idUsuario: String) = mandar(accion("anfitrion").put("id", idUsuario))
    fun expulsar(idUsuario: String) = mandar(accion("expulsar").put("id", idUsuario))

    /** Sale de la sala. */
    fun salir() {
        cerrado = true
        pings?.cancel(false)
        socket?.close(1000, "chau")
        socket = null
        conectado = false
        reloj.shutdown()
        http.dispatcher.executorService.shutdown()
    }
}
