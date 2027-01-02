package com.duwongsoftware.nyanime.escritorio.ui

import com.duwongsoftware.nyanime.idioma.tr
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.duwongsoftware.nyanime.api.EpisodioFuente
import com.duwongsoftware.nyanime.api.Fuente
import com.duwongsoftware.nyanime.escritorio.nucleo.Ajustes
import com.duwongsoftware.nyanime.escritorio.nucleo.Datos
import com.duwongsoftware.nyanime.salas.*
import java.util.UUID
import javax.swing.SwingUtilities

/** Una reacción flotando sobre el video. */
data class ReaccionFlotante(val id: Long, val emoji: String, val nombre: String, val x: Float, val hora: Long)

/** Aviso corto de la sala ("Beto entró", "Ana adelantó a 12:30"...). */
data class AvisoSala(val id: Long, val texto: String, val error: Boolean = false, val hora: Long = System.currentTimeMillis())

/**
 * La sala en la que está este usuario (una a la vez), con su estado listo para la interfaz.
 * Todo lo que llega del servidor se pasa al hilo de la interfaz antes de tocar el estado.
 */
object SalaActiva {
    private const val TAG = "Sala"

    // ---------------------------------------------------------------- perfil

    val perfilListo: Boolean get() = !Ajustes.texto("sala_nombre").isNullOrBlank()

    fun perfil(): Perfil {
        // En modo desarrollo se usa otro id: así se puede probar una sala con la app instalada y la de desarrollo a la vez
        val dev = com.duwongsoftware.nyanime.escritorio.Desarrollo.carpeta != null
        val clave = if (dev) "sala_id_dev" else "sala_id"
        val id = Ajustes.texto(clave) ?: UUID.randomUUID().toString().also { Ajustes.poner(clave, it) }
        val nombre = Ajustes.texto("sala_nombre") ?: tr("Anónimo")
        return Perfil(id, if (dev) "$nombre (dev)" else nombre, Ajustes.texto("sala_avatar") ?: "🐱", "pc")
    }

    fun guardarPerfil(nombre: String, avatar: String) {
        Ajustes.poner("sala_nombre", nombre.trim().take(24))
        Ajustes.poner("sala_avatar", avatar)
    }

    // ---------------------------------------------------------------- cuenta de las salas (opcional)

    // Aparte de los ajustes: la sesión vale como una contraseña
    private val archivoCuenta get() = Datos.archivo("cuenta-sala.json")
    var cuenta by mutableStateOf<CuentaSala?>(null)
        private set
    var cuentaOcupada by mutableStateOf(false)
        private set
    var errorCuenta by mutableStateOf<String?>(null)
    private var cuentaLeida = false

    private fun ponerCuenta(c: CuentaSala?) {
        cuenta = c
        runCatching { CuentaSala.guardar(archivoCuenta, c) }.onFailure { Log.w(TAG, "No se pudo guardar la cuenta", it) }
    }

    /** La primera vez la lee de este equipo; después mira en el servidor si cambió algo desde la web. */
    fun cargarCuenta() {
        if (!cuentaLeida) { cuentaLeida = true; cuenta = CuentaSala.leer(archivoCuenta) }
        val c = cuenta ?: return
        enOtroHilo {
            val r = runCatching { c.actualizada() }
            enUi {
                if (cuenta === c) r.onSuccess { if (it != c) ponerCuenta(it) }
                    .onFailure { if ((it as? ErrorCuenta)?.vencida == true) { ponerCuenta(null); errorCuenta = it.message } }
            }
        }
    }

    /** Hace algo con la cuenta en otro hilo y guarda cómo quedó. */
    fun conCuenta(trabajo: () -> CuentaSala?) {
        if (cuentaOcupada) return
        val antes = cuenta
        cuentaOcupada = true
        errorCuenta = null
        enOtroHilo {
            val r = runCatching(trabajo)
            enUi {
                cuentaOcupada = false
                if (cuenta?.sesion != antes?.sesion) return@enUi // la cerró mientras tanto
                r.onSuccess { ponerCuenta(it) }.onFailure {
                    if ((it as? ErrorCuenta)?.vencida == true) ponerCuenta(null)
                    errorCuenta = (it as? ErrorCuenta)?.message ?: tr("No se pudo completar")
                }
            }
        }
    }

    fun cerrarCuenta() {
        val c = cuenta ?: return
        ponerCuenta(null)
        enOtroHilo { c.cerrar() }
    }

    private fun enOtroHilo(bloque: () -> Unit) = Thread(bloque, "sala-cuenta").apply { isDaemon = true }.start()

    /** La dirección de la foto de alguien de la sala, o null si no tiene. */
    fun foto(ruta: String): String? = cliente?.let { CuentaSala.urlDeFoto(it.servidor, ruta) }

    /** Una sala que pide contraseña, esperando que la escriban. [equivocada]: ya se probó una y no es. */
    class PedidoClave(val servidor: String, val codigo: String, val local: Boolean, val equivocada: Boolean)
    var pedidoClave by mutableStateOf<PedidoClave?>(null)
    private var conClave = false

    /** Servidor de salas en línea. Se puede cambiar en Ajustes. */
    var servidorEnLinea: String
        get() = Ajustes.texto("sala_servidor")?.ifBlank { null } ?: SERVIDOR_EN_LINEA
        set(v) = Ajustes.poner("sala_servidor", v.trim().trimEnd('/'))

    // ---------------------------------------------------------------- estado para la interfaz

    var cliente by mutableStateOf<ClienteSala?>(null)
        private set
    var sala by mutableStateOf<EstadoSala?>(null)
        private set
    var conectando by mutableStateOf(false)
        private set
    var reconectando by mutableStateOf(0)
        private set
    /** true si la sala es local (este equipo hace de servidor o se entró por la red de la casa). */
    var esLocal by mutableStateOf(false)
        private set
    var ultimoError by mutableStateOf<String?>(null)
    val chat = mutableStateListOf<MensajeChat>()
    val reacciones = mutableStateListOf<ReaccionFlotante>()
    val avisos = mutableStateListOf<AvisoSala>()
    /** Cambia cuando llega algo al chat (para el contador de no leídos). */
    var mensajesNuevos by mutableStateOf(0)

    private var servidorLocal: ServidorSalaLocal? = null
    private var contador = 0L

    val activa: Boolean get() = cliente != null
    val medio: Medio? get() = sala?.medio
    val soyAnfitrion: Boolean get() = sala != null && sala?.anfitrion == cliente?.miId
    val puedoControlar: Boolean get() = sala?.miembros?.firstOrNull { it.id == cliente?.miId }?.puedeControlar ?: soyAnfitrion

    /** Dirección de la sala local para los demás equipos de la red ("http://192.168.0.10:47900"). */
    private var servidorEnRed: String? = null

    /** Link para invitar: la página del servidor en línea, o el link directo a la sala local. */
    fun linkInvitacion(): String? {
        val c = cliente ?: return null
        if (!esLocal) return "${c.servidor}/s/${c.codigo}"
        // Link http (WhatsApp solo marca como link lo que empieza con http). La página del servidor local abre la app.
        return "${servidorEnRed ?: c.servidor}/s/${c.codigo}"
    }

    // ---------------------------------------------------------------- links de invitación

    /** Invitación abierta desde un link (nyanime://sala/CODIGO?servidor=...) esperando que el usuario acepte. */
    var invitacion by mutableStateOf<Pair<String, String>?>(null)
    /** Sube cada vez que hay que mostrar la pantalla de salas (por ejemplo, al abrir un link). */
    var pedirPantalla by mutableStateOf(0)
    /** Sube cuando el usuario pide volver a lo que está viendo la sala. */
    var irAlMedio by mutableStateOf(0)

    /**
     * Entiende un código suelto ("ABC234"), un link de invitación (https://.../s/ABC234)
     * o un link de la app (nyanime://sala/ABC234?servidor=...). Devuelve (servidor, código).
     */
    fun interpretar(texto: String): Pair<String, String>? {
        val t = texto.trim()
        val soloCodigo = t.uppercase()
        if (codigoValido(soloCodigo)) return servidorEnLinea to soloCodigo
        val uri = runCatching { java.net.URI(t) }.getOrNull() ?: return null
        val partes = uri.path.orEmpty().split('/').filter { it.isNotBlank() }
        return when (uri.scheme?.lowercase()) {
            "nyanime" -> {
                val codigo = (if (uri.host.equals("sala", true)) partes.firstOrNull() else partes.getOrNull(1))?.uppercase() ?: return null
                val servidor = uri.rawQuery.orEmpty().split('&')
                    .firstOrNull { it.startsWith("servidor=") }?.removePrefix("servidor=")
                    ?.let { java.net.URLDecoder.decode(it, "UTF-8") }?.trimEnd('/') ?: servidorEnLinea
                if (codigoValido(codigo) && (servidor.startsWith("http://") || servidor.startsWith("https://"))) servidor to codigo else null
            }
            "http", "https" -> {
                val i = partes.indexOf("s").takeIf { it >= 0 } ?: partes.indexOf("sala")
                val codigo = partes.getOrNull(i + 1)?.uppercase() ?: return null
                if (i < 0 || !codigoValido(codigo)) null
                else "${uri.scheme}://${uri.authority}" to codigo
            }
            else -> null
        }
    }

    /** Llegó un link de invitación (al abrir la app o con la app ya abierta). */
    fun abrirLink(link: String) {
        val inv = interpretar(link) ?: return
        if (cliente?.codigo == inv.second) { pedirPantalla++; return }
        invitacion = inv
        pedirPantalla++
    }

    // ---------------------------------------------------------------- entrar / salir

    fun crearEnLinea(nombreSala: String) {
        entrar(servidorEnLinea, null, crear = true, nombreSala = nombreSala, local = false)
    }

    fun unirse(servidor: String, codigo: String, local: Boolean = servidor.startsWith("http://"), clave: String = "") {
        entrar(servidor, codigo.uppercase().trim(), crear = false, nombreSala = "", local = local, clave = clave)
    }

    /** Crea una sala en la red de la casa: este equipo hace de servidor. */
    fun crearLocal(nombreSala: String) {
        salir()
        try {
            val codigo = codigoAleatorio()
            val servidor = ServidorSalaLocal(codigo, nombreSala.ifBlank { tr("Sala de {0}", perfil().nombre) })
            servidor.iniciar()
            servidorLocal = servidor
            servidorEnRed = ipLocal()?.let { "http://$it:${servidor.puertoReal}" }
            entrar("http://127.0.0.1:${servidor.puertoReal}", codigo, crear = false, nombreSala = "", local = true, salirAntes = false)
        } catch (e: Exception) {
            Log.w(TAG, "No se pudo crear la sala local", e)
            ultimoError = tr("No se pudo crear la sala en tu red: {0}", e.message)
        }
    }

    private fun entrar(servidor: String, codigo: String?, crear: Boolean, nombreSala: String, local: Boolean, salirAntes: Boolean = true, clave: String = "") {
        if (salirAntes) salir()
        ultimoError = null
        pedidoClave = null
        conClave = clave.isNotEmpty()
        val cuenta = cuenta
        conectando = true
        esLocal = local
        Thread {
            try {
                val cod = codigo ?: pedirCodigoNuevo(servidor)
                val c = ClienteSala(servidor, cod, perfil(), crear, nombreSala, Oyente(), clave, cuenta)
                enUi { cliente = c }
                c.conectar()
            } catch (e: Throwable) {
                Log.w(TAG, "No se pudo entrar a la sala", e)
                enUi {
                    conectando = false
                    cliente = null
                    servidorLocal?.detener() // si era una sala local recién creada, no queda anunciada vacía
                    servidorLocal = null
                    ultimoError = tr("No se pudo conectar con el servidor de salas: {0}", e.message)
                }
            }
        }.apply { isDaemon = true }.start()
    }

    private fun pedirCodigoNuevo(servidor: String): String {
        val r = okhttp3.OkHttpClient().newCall(okhttp3.Request.Builder().url("${servidor.trimEnd('/')}/nuevo").build()).execute()
        r.use {
            val cuerpo = it.body?.string().orEmpty()
            if (!it.isSuccessful) throw IllegalStateException(tr("el servidor respondió {0}", it.code))
            return org.json.JSONObject(cuerpo).getString("codigo")
        }
    }

    fun salir() {
        cliente?.salir()
        cliente = null
        sala = null
        conectando = false
        reconectando = 0
        chat.clear()
        reacciones.clear()
        servidorLocal?.detener()
        servidorLocal = null
        servidorEnRed = null
        videoWeb.limpiar()
        pedidoDeLaWeb = null
    }

    // ---------------------------------------------------------------- la página web de la sala (SyncRoom)

    /** Mostrar solo cada episodio en la página web. */
    var webAutomatica by mutableStateOf(Ajustes.booleano("sala_web_auto", false))
        private set
    fun ponerWebAutomatica(si: Boolean) { webAutomatica = si; Ajustes.poner("sala_web_auto", si) }

    /** Sube cuando cambia [videoWeb], que avisa desde otro hilo. */
    var cambiosWeb by mutableStateOf(0)
        private set
    val videoWeb = VideoDeLaSala({ enUi { cambiosWeb++ } }) { f ->
        enUi {
            if (f != null) avisar(tr("En la web se ve con {0}", f.nombre))
            else avisar(tr("Ningún servidor de este episodio se puede ver en la web"), true)
        }
    }

    /** Episodio pedido desde la página web (anime, número); lo pone el reproductor, que tiene la lista. */
    var pedidoDeLaWeb by mutableStateOf<Pair<String, Int>?>(null)

    // ---------------------------------------------------------------- acciones de la interfaz

    fun medioDe(fuente: Fuente, urlAnime: String, titulo: String, imagen: String, ep: EpisodioFuente) =
        Medio(fuente.id, fuente.nombre, urlAnime, titulo, imagen, ep.urlEpisodio, ep.numero, ep.titulo)

    /** Pide a la sala que se vea este episodio. Devuelve false (y avisa) si no hay permiso. */
    fun ponerEpisodio(medio: Medio, pos: Long = 0): Boolean {
        val c = cliente ?: return false
        if (!puedoControlar) { avisar(tr("El anfitrión elige el episodio (no tenés permiso)"), true); return false }
        c.ponerMedio(medio, pos)
        return true
    }

    fun agregarACola(medio: Medio) {
        val c = cliente ?: return
        if (!puedoControlar) { avisar(tr("No tenés permiso para armar la cola"), true); return }
        c.colaAgregar(medio)
        avisar(tr("Agregado a la cola: {0}", medio.descripcion))
    }

    /** Propone un anime para que la sala vote. No hace falta permiso. */
    fun proponer(medio: Medio) { cliente?.proponer(medio) }

    fun reaccionar(emoji: String) { cliente?.reaccionar(emoji) }
    fun enviarChat(texto: String) { if (texto.isNotBlank()) cliente?.enviarChat(texto.trim()) }

    fun avisar(texto: String, error: Boolean = false) {
        val a = AvisoSala(++contador, texto, error)
        avisos.add(a)
        while (avisos.size > 4) avisos.removeAt(0)
        Thread {
            Thread.sleep(5000)
            enUi { avisos.remove(a) }
        }.apply { isDaemon = true }.start()
    }

    private fun enUi(bloque: () -> Unit) = SwingUtilities.invokeLater(bloque)

    private class Oyente : ClienteSala.Oyente {
        override fun alConectar() = enUi {
            conectando = false
            reconectando = 0
            chat.clear()
            chat.addAll(cliente?.chat?.toList().orEmpty())
        }

        override fun alCambiarSala(sala: EstadoSala) = enUi { SalaActiva.sala = sala }

        override fun alCambiarReproduccion(rep: Reproduccion, esperando: String?, por: String, accion: String) = enUi {
            sala = cliente?.sala
            val yo = cliente?.miId
            val propio = sala?.miembros?.firstOrNull { it.id == yo }?.nombre == por
            if (!propio && por.isNotBlank()) when (accion) {
                "play" -> avisar(tr("{0} puso play", por))
                "pausa" -> avisar(tr("{0} pausó", por))
                "ir" -> avisar(tr("{0} fue a {1}", por, minuto(rep.pos)))
            }
            if (accion == "esperar" && esperando != null && esperando != "todos") avisar(tr("Esperando a {0}…", esperando))
        }

        override fun alChat(msg: MensajeChat) = enUi {
            chat.add(msg)
            while (chat.size > 200) chat.removeAt(0)
            mensajesNuevos++
        }

        override fun alReaccion(idUsuario: String, nombre: String, emoji: String) = enUi {
            val r = ReaccionFlotante(++contador, emoji, nombre, 0.15f + Math.random().toFloat() * 0.7f, System.currentTimeMillis())
            reacciones.add(r)
            Thread {
                Thread.sleep(3200)
                enUi { reacciones.remove(r) }
            }.apply { isDaemon = true }.start()
        }

        override fun alAviso(texto: String) = enUi { avisar(texto) }
        override fun alError(texto: String) = enUi { avisar(texto, true) }

        override fun alElegirEpisodio(urlAnime: String, numero: Int, por: String) = enUi {
            pedidoDeLaWeb = urlAnime to numero
            avisar(tr("{0} eligió el episodio {1} desde la web", por, numero))
        }

        override fun alFin(urlEpisodio: String) = enUi {
            // Sin cola: el anfitrión pasa solo al episodio siguiente (lo resuelve el reproductor)
            finSinCola = urlEpisodio
        }

        override fun alDesconectar(motivo: String) = enUi {
            ultimoError = motivo
            avisar(motivo, true)
            val local = servidorLocal
            cliente = null
            sala = null
            conectando = false
            local?.detener()
            servidorLocal = null
        }

        override fun alPedirClave(motivo: String) = enUi {
            val c = cliente ?: return@enUi
            val pedido = PedidoClave(c.servidor, c.codigo, esLocal, conClave)
            val estabaAdentro = sala != null
            salir()
            pedidoClave = pedido
            if (estabaAdentro) avisar(tr("La sala pide la contraseña de nuevo"), true) // se cortó
            pedirPantalla++
        }

        override fun alReconectar(intento: Int) = enUi { reconectando = intento }
    }

    /** Episodio que terminó sin nada en la cola (el anfitrión decide si sigue con el próximo). */
    var finSinCola by mutableStateOf<String?>(null)

    fun minuto(ms: Long): String {
        val s = ms / 1000
        return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, (s % 3600) / 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
    }
}
