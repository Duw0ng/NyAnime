package com.duwongsoftware.nyanime.salas

import fi.iki.elonen.NanoHTTPD
import fi.iki.elonen.NanoWSD
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/**
 * Sala local: el equipo del anfitrión hace de servidor en la red de la casa (sin internet).
 * Habla exactamente el mismo protocolo que el servidor en línea (ver PROTOCOLO.md), así que
 * Android y PC se conectan igual. Además se anuncia en la red para aparecer solo en la lista.
 */
class ServidorSalaLocal(
    val codigo: String,
    private val nombreInicial: String,
    puerto: Int = PUERTO
) : NanoWSD(puerto) {

    companion object {
        const val PUERTO = 47900
        private const val MAX_MIEMBROS = 20
        private const val MAX_CHAT = 60
        private const val MAX_OPCIONES = 10
        private const val OPCIONES_POR_PERSONA = 3
        /** Al abrir un episodio se espera a que todos lo carguen; si a alguien se le corta a mitad, menos. */
        private const val ESPERA_CARGA_MS = 25_000L
        private const val ESPERA_CORTE_MS = 10_000L
        /** Quien ya frenó a la sala hace poco no la vuelve a frenar: la alcanza solo. */
        private const val ENTRE_FRENOS_MS = 60_000L
    }

    private val candado = Any()
    private val conexiones = mutableListOf<Conexion>()
    private val temporizador = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "sala-local").apply { isDaemon = true } }
    private var esperaCarga: ScheduledFuture<*>? = null
    private var anunciador: AnunciadorSala? = null

    // --- estado de la sala (igual que en el servidor en línea)
    private var nombre = nombreInicial
    private var anfitrion: String? = null
    private var controlLibre = false
    private var esperarATodos = true
    private val permisos = HashMap<String, Boolean>()
    private var medio: Medio? = null
    private var rep = Reproduccion(0, true, System.currentTimeMillis())
    private val cola = ArrayList<Medio>()
    private var opciones: List<Opcion> = emptyList()
    private var esperando: String? = null
    private val chat = ArrayList<MensajeChat>()
    private val finesProcesados = ArrayList<String>()

    val puertoReal: Int get() = listeningPort

    fun iniciar(anunciar: Boolean = true) {
        start(0, true) // sin límite de tiempo en los sockets (las salas duran horas)
        if (anunciar) anunciador = AnunciadorSala(this).also { it.iniciar() }
    }

    fun detener() {
        anunciador?.detener()
        synchronized(candado) { conexiones.toList() }.forEach { runCatching { it.close(fi.iki.elonen.NanoWSD.WebSocketFrame.CloseCode.GoingAway, "La sala se cerró", false) } }
        temporizador.shutdownNow()
        stop()
    }

    /** Datos para el anuncio en la red. */
    internal fun anuncio(): JSONObject = synchronized(candado) {
        JSONObject().put("nyanime", VERSION_PROTOCOLO).put("codigo", codigo).put("nombre", nombre)
            .put("puerto", listeningPort).put("miembros", miembros().size)
            .put("anfitrion", miembros().firstOrNull { it.id == anfitrion }?.nombre ?: "")
            .put("viendo", medio?.descripcion ?: "")
    }

    // ---------------------------------------------------------------- HTTP (info) y WebSocket

    override fun serveHttp(session: NanoHTTPD.IHTTPSession): NanoHTTPD.Response {
        val partes = session.uri.trim('/').split('/').filter { it.isNotEmpty() }
        // Página de invitación: WhatsApp y demás solo convierten en link lo que empieza con http(s)://,
        // así que se comparte este link y la página abre la app (nyanime://sala/...)
        if (partes.firstOrNull() == "s") {
            val host = session.headers["host"]?.takeIf { it.isNotBlank() } ?: "127.0.0.1:$listeningPort"
            return NanoHTTPD.newFixedLengthResponse(NanoHTTPD.Response.Status.OK, "text/html; charset=utf-8", paginaInvitacion("http://$host"))
        }
        val datos = when {
            partes.isEmpty() -> JSONObject().put("servicio", "NyAnime Salas (local)").put("version", VERSION_PROTOCOLO)
            partes[0] == "sala" -> JSONObject().put("existe", partes.getOrNull(1) == codigo).put("codigo", codigo)
                .put("nombre", nombre).put("miembros", synchronized(candado) { miembros().size })
                .put("viendo", medio?.descripcion)
            else -> return NanoHTTPD.newFixedLengthResponse(NanoHTTPD.Response.Status.NOT_FOUND, "application/json", """{"error":"No encontrado"}""")
        }
        return NanoHTTPD.newFixedLengthResponse(NanoHTTPD.Response.Status.OK, "application/json; charset=utf-8", datos.toString())
    }

    private fun paginaInvitacion(servidor: String): String {
        val servidorCodificado = java.net.URLEncoder.encode(servidor, "UTF-8")
        val linkApp = "nyanime://sala/$codigo?servidor=$servidorCodificado"
        // Chrome en Android abre mejor las apps con intent:// (y si no está instalada no muestra error)
        val linkAndroid = "intent://sala/$codigo?servidor=$servidorCodificado#Intent;scheme=nyanime;package=com.duwongsoftware.NyAnime;end"
        val nombreHtml = nombre.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        return """<!DOCTYPE html><html lang="es"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1"><title>Sala de NyAnime</title>
<style>body{margin:0;min-height:100vh;display:flex;align-items:center;justify-content:center;background:#101217;color:#f1f1f4;font-family:system-ui,sans-serif}
.c{background:#1a1d24;border-radius:18px;padding:28px;max-width:360px;text-align:center}h1{font-size:22px;margin:0 0 6px}
.cod{color:#ff9800;font-size:34px;font-weight:700;letter-spacing:5px;margin:14px 0}
a.b{display:block;background:#ff9800;color:#000;text-decoration:none;font-weight:700;padding:14px;border-radius:24px;margin-top:10px}
p{color:#9ea3ae;font-size:14px}</style></head><body><div class="c">
<h1>Te invitaron a ver anime</h1><p>$nombreHtml</p><div class="cod">$codigo</div>
<a class="b" id="abrir" href="$linkApp">Abrir en NyAnime</a>
<p>Tenés que estar en el mismo wifi. Si no se abre, en NyAnime entrá a Salas y poné el código.</p></div>
<script>if(/android/i.test(navigator.userAgent)){document.getElementById('abrir').href="$linkAndroid";}
setTimeout(function(){location.href=document.getElementById('abrir').href},300);</script></body></html>"""
    }

    override fun openWebSocket(handshake: NanoHTTPD.IHTTPSession): NanoWSD.WebSocket {
        val partes = handshake.uri.trim('/').split('/')
        return Conexion(handshake, partes.getOrNull(1)?.uppercase() == codigo)
    }

    private inner class Conexion(handshake: NanoHTTPD.IHTTPSession, val codigoCorrecto: Boolean) : NanoWSD.WebSocket(handshake) {
        @Volatile var miembro: MiembroLocal? = null

        override fun onOpen() {
            if (!codigoCorrecto) {
                enviar(this, JSONObject().put("t", "error").put("texto", "La sala no existe (¿se escribió bien el código?)").put("fatal", true))
                runCatching { close(NanoWSD.WebSocketFrame.CloseCode.PolicyViolation, "codigo", false) }
            }
        }

        override fun onMessage(frame: NanoWSD.WebSocketFrame) {
            val m = runCatching { JSONObject(frame.textPayload) }.getOrNull() ?: return
            synchronized(candado) { recibir(this, m) }
        }

        override fun onClose(code: NanoWSD.WebSocketFrame.CloseCode?, reason: String?, initiatedByRemote: Boolean) {
            synchronized(candado) { salio(this) }
        }

        override fun onPong(pong: NanoWSD.WebSocketFrame?) {}

        override fun onException(exception: IOException?) {
            synchronized(candado) { salio(this) }
        }
    }

    private data class MiembroLocal(val id: String, val nombre: String, val avatar: String, val cliente: String,
                                    var cargando: Boolean, val unido: Long, var freno: Long = 0)

    // ---------------------------------------------------------------- lógica (igual que src/index.ts)

    private fun recibir(c: Conexion, m: JSONObject) {
        val yo = c.miembro
        if (yo == null) {
            if (m.optString("t") != "hola") return error(c, "Primero hay que saludar (hola)", true)
            return hola(c, m)
        }
        val ahora = System.currentTimeMillis()
        when (m.optString("t")) {
            "ping" -> return enviar(c, JSONObject().put("t", "pong").put("t0", m.optLong("t0")).put("ahora", ahora))
            "chat" -> {
                val texto = m.optString("texto").trim().take(500)
                if (texto.isEmpty()) return
                val msg = MensajeChat(UUID.randomUUID().toString(), yo.id, yo.nombre, yo.avatar, texto, ahora)
                chat.add(msg)
                while (chat.size > MAX_CHAT) chat.removeAt(0)
                return todos(JSONObject().put("t", "chat").put("msg", msg.json()))
            }
            "reaccion" -> {
                val emoji = m.optString("emoji").take(16)
                if (emoji.isEmpty()) return
                return todos(JSONObject().put("t", "reaccion").put("id", yo.id).put("nombre", yo.nombre).put("emoji", emoji))
            }
            "carga" -> {
                yo.cargando = m.optBoolean("cargando")
                revisarCarga(yo.nombre)
                return todos(foto())
            }
            "proponer" -> {
                val nuevo = Medio.de(m.optJSONObject("medio")) ?: return error(c, "Episodio inválido")
                // El mismo anime propuesto dos veces es un voto más, no otra opción
                val mismo = opciones.firstOrNull { it.medio.urlEpisodio == nuevo.urlEpisodio || (nuevo.urlAnime.isNotEmpty() && it.medio.urlAnime == nuevo.urlAnime) }
                if (mismo == null) {
                    if (opciones.size >= MAX_OPCIONES) return error(c, "Ya hay muchas propuestas: votá alguna")
                    if (opciones.count { it.de == yo.id } >= OPCIONES_POR_PERSONA) return error(c, "Podés proponer hasta 3 animes")
                }
                val opcion = mismo ?: Opcion(UUID.randomUUID().toString(), nuevo, yo.id, emptyList()).also { opciones = opciones + it }
                votar(opcion.id, yo.id)
                todos(aviso(if (mismo != null) "${yo.nombre} votó ${opcion.medio.tituloAnime}" else "${yo.nombre} propuso ${nuevo.tituloAnime}"))
                return todos(foto())
            }
            "votar" -> {
                if (opciones.none { it.id == m.optString("opcion") }) return error(c, "Esa propuesta ya no está")
                votar(m.optString("opcion"), yo.id)
                return todos(foto())
            }
            "fin" -> {
                val url = m.optString("urlEpisodio")
                val actual = medio ?: return
                if (actual.urlEpisodio != url || url in finesProcesados) return
                finesProcesados.add(url)
                if (finesProcesados.size > 20) finesProcesados.removeAt(0)
                if (cola.isNotEmpty()) ponerMedio(cola.removeAt(0), 0, yo.nombre)
                else todos(JSONObject().put("t", "fin").put("urlEpisodio", url))
                return
            }
        }
        val t = m.optString("t")
        if (t in setOf("medio", "control", "cola_agregar", "cola_quitar", "cola_siguiente", "votacion_cerrar", "votacion_cancelar") && !puedeControlar(yo.id)) {
            return error(c, "El anfitrión no te dio permiso para controlar la reproducción")
        }
        when (t) {
            "medio" -> {
                val nuevo = Medio.de(m.optJSONObject("medio")) ?: return error(c, "Episodio inválido")
                return ponerMedio(nuevo, m.optLong("pos").coerceAtLeast(0), yo.nombre)
            }
            "control" -> {
                val accion = m.optString("accion")
                val pos = m.optLong("pos").coerceAtLeast(0)
                val tienePos = m.has("pos")
                rep = when (accion) {
                    "play" -> { esperando = null; rep.copy(pos = if (tienePos) pos else rep.posicionEn(ahora), pausado = false, actualizado = ahora) }
                    "pausa" -> rep.copy(pos = if (tienePos) pos else rep.posicionEn(ahora), pausado = true, actualizado = ahora)
                    "ir" -> rep.copy(pos = pos, actualizado = ahora)
                    else -> return error(c, "Acción desconocida")
                }
                return todos(estado(yo.nombre, accion))
            }
            "cola_agregar" -> {
                val nuevo = Medio.de(m.optJSONObject("medio")) ?: return error(c, "Episodio inválido")
                if (cola.size >= 50) return error(c, "La cola está llena")
                cola.add(nuevo)
                return todos(foto())
            }
            "cola_quitar" -> {
                val i = m.optInt("indice", -1)
                if (i in cola.indices) cola.removeAt(i)
                return todos(foto())
            }
            "votacion_cerrar" -> {
                // Si hay empate gana la que se propuso primero
                val gana = opciones.maxByOrNull { it.votos.size } ?: return error(c, "No hay ninguna propuesta")
                val empate = opciones.count { it.votos.size == gana.votos.size } > 1
                opciones = emptyList()
                val votos = if (gana.votos.size == 1) "1 voto" else "${gana.votos.size} votos"
                todos(aviso("Ganó ${gana.medio.tituloAnime} con $votos" + if (empate) " (empate: se propuso primero)" else ""))
                return ponerMedio(gana.medio, 0, yo.nombre)
            }
            "votacion_cancelar" -> { opciones = emptyList(); return todos(foto()) }
            "cola_siguiente" -> {
                if (cola.isEmpty()) return error(c, "La cola está vacía")
                return ponerMedio(cola.removeAt(0), 0, yo.nombre)
            }
        }
        if (t in setOf("ajustes", "permiso", "anfitrion", "expulsar") && anfitrion != yo.id) {
            return error(c, "Eso solo lo puede hacer el anfitrión")
        }
        when (t) {
            "ajustes" -> {
                if (m.has("controlLibre")) controlLibre = m.optBoolean("controlLibre")
                if (m.has("esperarATodos")) {
                    esperarATodos = m.optBoolean("esperarATodos")
                    if (!esperarATodos && esperando != null) reanudar(ahora)
                }
                m.optString("nombre").trim().take(40).takeIf { it.isNotEmpty() }?.let { nombre = it }
                todos(foto())
            }
            "permiso" -> { permisos[m.optString("id")] = m.optBoolean("puede"); todos(foto()) }
            "anfitrion" -> {
                val nuevo = miembros().firstOrNull { it.id == m.optString("id") } ?: return error(c, "Esa persona no está en la sala")
                anfitrion = nuevo.id
                todos(aviso("${nuevo.nombre} ahora es el anfitrión"))
                todos(foto())
            }
            "expulsar" -> {
                val id = m.optString("id")
                if (id == yo.id) return
                conexiones.filter { it.miembro?.id == id }.forEach {
                    enviar(it, JSONObject().put("t", "error").put("texto", "El anfitrión te sacó de la sala").put("fatal", true))
                    runCatching { it.close(NanoWSD.WebSocketFrame.CloseCode.PolicyViolation, "expulsado", false) }
                }
            }
            else -> error(c, "Tipo desconocido: $t")
        }
    }

    private fun hola(c: Conexion, m: JSONObject) {
        val id = m.optString("id").take(64)
        val nombreUsuario = m.optString("nombre").trim().take(24)
        if (id.isEmpty() || nombreUsuario.isEmpty()) return error(c, "Falta el nombre", true)
        // Reconexión: se cierra la conexión vieja de la misma persona
        conexiones.filter { it !== c && it.miembro?.id == id }.forEach {
            it.miembro = null
            conexiones.remove(it)
            runCatching { it.close(NanoWSD.WebSocketFrame.CloseCode.NormalClosure, "reemplazado", false) }
        }
        if (miembros().size >= MAX_MIEMBROS) return error(c, "La sala está llena", true)
        val ahora = System.currentTimeMillis()
        if (anfitrion == null) anfitrion = id // el primero que entra (el que la creó) es el anfitrión
        val yo = MiembroLocal(id, nombreUsuario, m.optString("avatar", "🐱").take(16), m.optString("cliente", "?").take(16), false, ahora)
        c.miembro = yo
        if (c !in conexiones) conexiones.add(c)
        enviar(c, JSONObject().put("t", "bienvenida").put("tu", id).put("ahora", ahora)
            .put("chat", JSONArray(chat.takeLast(40).map { it.json() })).put("version", VERSION_PROTOCOLO))
        todos(aviso("${yo.avatar} $nombreUsuario entró a la sala"), excepto = c)
        todos(foto())
    }

    private fun salio(c: Conexion) {
        val yo = c.miembro ?: run { conexiones.remove(c); return }
        c.miembro = null
        conexiones.remove(c)
        val quedan = miembros()
        if (quedan.isEmpty()) return
        todos(aviso("${yo.nombre} salió de la sala"))
        if (anfitrion == yo.id) {
            val siguiente = quedan.minByOrNull { it.unido }!!
            anfitrion = siguiente.id
            todos(aviso("${siguiente.nombre} ahora es el anfitrión"))
        }
        revisarCarga(null)
        todos(foto())
    }

    /** Un voto por persona: elegir otra opción lo cambia. */
    private fun votar(id: String, quien: String) {
        opciones = opciones.map { o -> o.copy(votos = (o.votos - quien).let { if (o.id == id) it + quien else it }) }
    }

    private fun ponerMedio(nuevo: Medio, pos: Long, por: String) {
        val ahora = System.currentTimeMillis()
        medio = nuevo
        rep = Reproduccion(pos, esperarATodos, ahora)
        esperando = if (esperarATodos) "todos" else null
        miembros().forEach { it.cargando = true }
        if (esperarATodos) programarEspera(ESPERA_CARGA_MS)
        todos(aviso("$por puso ${nuevo.descripcion}"))
        todos(foto())
    }

    private fun revisarCarga(nombreQueCarga: String?) {
        if (!esperarATodos || medio == null) return
        val ahora = System.currentTimeMillis()
        val cargando = miembros().filter { it.cargando }
        val frenan = cargando.filter { ahora - it.freno > ENTRE_FRENOS_MS }
        if (frenan.isNotEmpty() && !rep.pausado) {
            cargando.forEach { it.freno = ahora }
            rep = rep.copy(pos = rep.posicionEn(ahora), pausado = true, actualizado = ahora)
            esperando = nombreQueCarga?.takeIf { n -> frenan.any { it.nombre == n } } ?: frenan.first().nombre
            programarEspera(ESPERA_CORTE_MS)
            todos(estado(esperando ?: "", "esperar"))
        } else if (cargando.isEmpty() && esperando != null) {
            reanudar(ahora)
            todos(estado("", "play"))
        }
    }

    /** Si alguien tarda demasiado en cargar, se arranca igual. */
    private fun programarEspera(ms: Long) {
        esperaCarga?.cancel(false)
        esperaCarga = temporizador.schedule({
            synchronized(candado) {
                if (esperando != null) {
                    reanudar(System.currentTimeMillis())
                    todos(estado("", "play"))
                }
            }
        }, ms, TimeUnit.MILLISECONDS)
    }

    private fun reanudar(ahora: Long) {
        esperando = null
        rep = rep.copy(pausado = false, actualizado = ahora)
    }

    private fun puedeControlar(id: String) = anfitrion == id || controlLibre || permisos[id] == true

    private fun miembros(): List<MiembroLocal> = conexiones.mapNotNull { it.miembro }

    private fun estado(por: String, accion: String) = JSONObject().put("t", "estado").put("rep", rep.json())
        .put("esperando", esperando ?: JSONObject.NULL).put("por", por).put("accion", accion).put("ahora", System.currentTimeMillis())

    private fun aviso(texto: String) = JSONObject().put("t", "aviso").put("texto", texto)

    private fun foto(): JSONObject = JSONObject().put("t", "sala").put("codigo", codigo).put("nombre", nombre)
        .put("anfitrion", anfitrion ?: "").put("controlLibre", controlLibre).put("esperarATodos", esperarATodos)
        .put("miembros", JSONArray(miembros().map {
            JSONObject().put("id", it.id).put("nombre", it.nombre).put("avatar", it.avatar).put("cliente", it.cliente)
                .put("cargando", it.cargando).put("anfitrion", it.id == anfitrion).put("puedeControlar", puedeControlar(it.id))
        }))
        .put("medio", medio?.json() ?: JSONObject.NULL).put("rep", rep.json())
        .put("cola", JSONArray(cola.map { it.json() })).put("opciones", JSONArray(opciones.map { it.json() })).put("esperando", esperando ?: JSONObject.NULL)
        .put("ahora", System.currentTimeMillis())

    private fun todos(datos: JSONObject, excepto: Conexion? = null) {
        val texto = datos.toString()
        conexiones.filter { it.miembro != null && it !== excepto }.forEach { runCatching { it.send(texto) } }
    }

    private fun enviar(c: Conexion, datos: JSONObject) { runCatching { c.send(datos.toString()) } }

    private fun error(c: Conexion, texto: String, fatal: Boolean = false) {
        enviar(c, JSONObject().put("t", "error").put("texto", texto).put("fatal", fatal))
        if (fatal) runCatching { c.close(NanoWSD.WebSocketFrame.CloseCode.PolicyViolation, texto.take(100), false) }
    }
}
