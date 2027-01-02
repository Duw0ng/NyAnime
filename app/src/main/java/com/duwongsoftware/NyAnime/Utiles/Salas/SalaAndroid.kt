package com.duwongsoftware.NyAnime.Utiles.Salas

import com.duwongsoftware.nyanime.idioma.tr
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.Toast
import com.duwongsoftware.NyAnime.Actividades.ExoPlayerActivity
import com.duwongsoftware.NyAnime.Actividades.VideoExtractor
import com.duwongsoftware.NyAnime.Clases.Anime_Episodes
import com.duwongsoftware.NyAnime.Utiles.Fuentes.EpisodiosActuales
import com.duwongsoftware.NyAnime.Utiles.Fuentes.Fuentes
import com.duwongsoftware.nyanime.salas.*
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.lang.ref.WeakReference
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

/**
 * La sala en la que está este celular ("ver juntos"), compartida con NyAnime para PC.
 * Todo lo que llega del servidor se pasa al hilo principal antes de avisar a las pantallas.
 */
object SalaAndroid {
    private const val TAG = "Sala"
    val AVATARES = listOf("🐱", "🐶", "🦊", "🐼", "🐸", "🐧", "🦉", "🐙", "🐲", "👻", "🤖", "👾", "🍙", "🍥", "⭐", "🌸")
    val REACCIONES = listOf("😂", "😮", "😍", "😭", "👏", "🔥")

    /** Las pantallas que muestran algo de la sala se anotan acá. Todo se llama en el hilo principal. */
    interface Escucha {
        fun alCambiar() {}
        fun alChat(msg: MensajeChat) {}
        fun alReaccion(nombre: String, emoji: String) {}
    }

    private val principal = Handler(Looper.getMainLooper())
    private val escuchas = CopyOnWriteArrayList<Escucha>()
    private lateinit var app: Context

    fun escuchar(e: Escucha) { escuchas.addIfAbsent(e) }
    fun dejarDeEscuchar(e: Escucha) { escuchas.remove(e) }
    private fun enPrincipal(bloque: () -> Unit) { principal.post(bloque) }
    private fun avisarCambio() = escuchas.forEach { it.alCambiar() }

    fun iniciar(context: Context) { if (!::app.isInitialized) app = context.applicationContext }

    // ---------------------------------------------------------------- perfil

    private val prefs get() = app.getSharedPreferences("salas", Context.MODE_PRIVATE)
    val perfilListo: Boolean get() = !prefs.getString("nombre", null).isNullOrBlank()

    fun perfil(): Perfil {
        val id = prefs.getString("id", null) ?: UUID.randomUUID().toString().also { prefs.edit().putString("id", it).apply() }
        return Perfil(id, prefs.getString("nombre", null) ?: tr("Anónimo"), prefs.getString("avatar", null) ?: "🐱", "android")
    }

    fun guardarPerfil(nombre: String, avatar: String) {
        prefs.edit().putString("nombre", nombre.trim().take(24)).putString("avatar", avatar).apply()
    }

    // ---------------------------------------------------------------- cuenta de las salas (opcional)

    // Fuera de las copias de seguridad de Android: la sesión vale como una contraseña
    private val archivoCuenta get() = java.io.File(app.noBackupFilesDir, "cuenta-sala.json")
    var cuenta: CuentaSala? = null
        private set
    private var cuentaLeida = false

    private fun ponerCuenta(c: CuentaSala?) {
        cuenta = c
        runCatching { CuentaSala.guardar(archivoCuenta, c) }.onFailure { Log.w(TAG, "No se pudo guardar la cuenta", it) }
        avisarCambio()
    }

    /** La primera vez la lee de este equipo; después mira en el servidor si cambió algo desde la web. */
    fun cargarCuenta() {
        if (!cuentaLeida) { cuentaLeida = true; cuenta = CuentaSala.leer(archivoCuenta) }
        val c = cuenta ?: return
        thread(isDaemon = true, name = "sala-cuenta") {
            val r = runCatching { c.actualizada() }
            enPrincipal {
                if (cuenta !== c) return@enPrincipal
                r.onSuccess { if (it != c) ponerCuenta(it) }
                    .onFailure { if ((it as? ErrorCuenta)?.vencida == true) { ponerCuenta(null); aviso(it.message.orEmpty()) } }
            }
        }
    }

    /** Hace algo con la cuenta en otro hilo y guarda cómo quedó. [alTerminar] recibe null, o el error para mostrar. */
    fun conCuenta(trabajo: () -> CuentaSala?, alTerminar: (String?) -> Unit = { it?.let { e -> aviso(e) } }) {
        val antes = cuenta
        thread(isDaemon = true, name = "sala-cuenta") {
            val r = runCatching(trabajo)
            enPrincipal {
                if (cuenta?.sesion != antes?.sesion) { alTerminar(null); return@enPrincipal } // la cerró mientras tanto
                r.onSuccess { ponerCuenta(it); alTerminar(null) }.onFailure {
                    if ((it as? ErrorCuenta)?.vencida == true) ponerCuenta(null)
                    alTerminar((it as? ErrorCuenta)?.message ?: tr("No se pudo completar"))
                }
            }
        }
    }

    fun cerrarCuenta() {
        val c = cuenta ?: return
        ponerCuenta(null)
        thread(isDaemon = true, name = "sala-cuenta") { c.cerrar() }
    }

    /** La dirección de la foto de alguien de la sala, o null si no tiene. */
    fun foto(ruta: String): String? = cliente?.let { CuentaSala.urlDeFoto(it.servidor, ruta) }

    var servidorEnLinea: String
        get() = prefs.getString("servidor", null)?.ifBlank { null } ?: SERVIDOR_EN_LINEA
        set(v) = prefs.edit().putString("servidor", v.trim().trimEnd('/')).apply()

    // ---------------------------------------------------------------- la página web de la sala (SyncRoom)

    /** Mostrar solo cada episodio en la página web. */
    var webAutomatica: Boolean
        get() = prefs.getBoolean("web_automatica", false)
        set(v) = prefs.edit().putBoolean("web_automatica", v).apply()

    /** La pantalla que muestra la búsqueda de servidores, si está abierta. */
    var alCambiarVideoWeb: (() -> Unit)? = null
    val videoWeb = VideoDeLaSala({ enPrincipal { alCambiarVideoWeb?.invoke() } }) { f ->
        enPrincipal {
            // Con la lista a la vista ya se ve el resultado
            if (alCambiarVideoWeb == null) aviso(if (f != null) tr("En la web se ve con {0}", f.nombre) else tr("Ningún servidor de este episodio se puede ver en la web"))
        }
    }

    private fun numeroDe(e: Anime_Episodes) = Regex("\\d+").findAll(e.Cap).lastOrNull()?.value?.toIntOrNull()

    /** Los episodios del anime de la sala. Aparte de EpisodiosActuales, que cambia si se mira la ficha de otro. */
    private var episodiosSala: Pair<String, List<Anime_Episodes>> = "" to emptyList()

    /** Le da a la página web la lista para elegir, si este celular tiene la del anime de la sala. */
    private fun ofrecerEpisodios() {
        val anime = medio?.urlAnime ?: return
        if (EpisodiosActuales.urlAnime == anime && EpisodiosActuales.lista.isNotEmpty()) episodiosSala = anime to EpisodiosActuales.lista
        if (episodiosSala.first == anime) cliente?.ofrecerEpisodios(anime, episodiosSala.second.mapNotNull { numeroDe(it) })
    }

    // ---------------------------------------------------------------- estado

    @Volatile var cliente: ClienteSala? = null
        private set
    var sala: EstadoSala? = null
        private set
    var conectando = false
        private set
    var esLocal = false
        private set
    var ultimoError: String? = null
    val chat = ArrayList<MensajeChat>()
    var mensajesNuevos = 0

    private var servidorLocal: ServidorSalaLocal? = null
    private var servidorEnRed: String? = null
    private var ultimoMedio: String? = null

    val activa: Boolean get() = cliente != null
    val medio: Medio? get() = sala?.medio
    val soyAnfitrion: Boolean get() = sala != null && sala?.anfitrion == cliente?.miId
    val puedoControlar: Boolean get() = sala?.miembros?.firstOrNull { it.id == cliente?.miId }?.puedeControlar ?: soyAnfitrion

    fun linkInvitacion(): String? {
        val c = cliente ?: return null
        if (!esLocal) return "${c.servidor}/s/${c.codigo}"
        // Link http: WhatsApp solo marca como link lo que empieza con http(s). La página del servidor abre la app.
        return "${servidorEnRed ?: c.servidor}/s/${c.codigo}"
    }

    /** Invitación abierta desde un link, esperando que el usuario acepte (servidor, código). */
    var invitacion: Pair<String, String>? = null

    /** Una sala que pide contraseña, esperando que la escriban. [equivocada]: ya se probó una y no es. */
    class PedidoClave(val servidor: String, val codigo: String, val local: Boolean, val equivocada: Boolean)
    var pedidoClave: PedidoClave? = null
    private var conClave = false

    /** Entiende un código suelto, un link https://.../s/CODIGO o nyanime://sala/CODIGO?servidor=... */
    fun interpretar(texto: String): Pair<String, String>? {
        val t = texto.trim()
        if (codigoValido(t.uppercase())) return servidorEnLinea to t.uppercase()
        val uri = runCatching { java.net.URI(t) }.getOrNull() ?: return null
        val partes = uri.path.orEmpty().split('/').filter { it.isNotBlank() }
        return when (uri.scheme?.lowercase()) {
            "nyanime" -> {
                val codigo = (if (uri.host.equals("sala", true)) partes.firstOrNull() else partes.getOrNull(1))?.uppercase() ?: return null
                val servidor = uri.rawQuery.orEmpty().split('&').firstOrNull { it.startsWith("servidor=") }
                    ?.removePrefix("servidor=")?.let { java.net.URLDecoder.decode(it, "UTF-8") }?.trimEnd('/') ?: servidorEnLinea
                if (codigoValido(codigo) && (servidor.startsWith("http://") || servidor.startsWith("https://"))) servidor to codigo else null
            }
            "http", "https" -> {
                val i = partes.indexOf("s").takeIf { it >= 0 } ?: partes.indexOf("sala")
                val codigo = partes.getOrNull(i + 1)?.uppercase() ?: return null
                if (i < 0 || !codigoValido(codigo)) null else "${uri.scheme}://${uri.authority}" to codigo
            }
            else -> null
        }
    }

    // ---------------------------------------------------------------- multicast (buscar / anunciar salas en el wifi)

    private var multicast: WifiManager.MulticastLock? = null
    private var usosMulticast = 0

    /** Android descarta los broadcast de la red si nadie tiene tomado este "lock". */
    fun tomarMulticast() {
        if (usosMulticast++ > 0) return
        runCatching {
            val wifi = app.getSystemService(Context.WIFI_SERVICE) as WifiManager
            multicast = wifi.createMulticastLock("nyanime-salas").apply { setReferenceCounted(false); acquire() }
        }.onFailure { Log.w(TAG, "Sin MulticastLock", it) }
    }

    fun soltarMulticast() {
        if (usosMulticast == 0 || --usosMulticast > 0) return
        runCatching { multicast?.release() }
        multicast = null
    }

    // ---------------------------------------------------------------- entrar / salir

    fun crearEnLinea(nombreSala: String) = entrar(servidorEnLinea, null, true, nombreSala, false)

    fun unirse(servidor: String, codigo: String, local: Boolean = servidor.startsWith("http://"), clave: String = "") =
        entrar(servidor, codigo.uppercase().trim(), false, "", local, clave = clave)

    fun crearLocal(nombreSala: String) {
        salir()
        try {
            val codigo = codigoAleatorio()
            val servidor = ServidorSalaLocal(codigo, nombreSala.ifBlank { tr("Sala de {0}", perfil().nombre) })
            tomarMulticast()
            servidor.iniciar()
            servidorLocal = servidor
            servidorEnRed = ipLocal()?.let { "http://$it:${servidor.puertoReal}" }
            entrar("http://127.0.0.1:${servidor.puertoReal}", codigo, false, "", true, salirAntes = false)
        } catch (e: Throwable) {
            Log.w(TAG, "No se pudo crear la sala local", e)
            soltarMulticast()
            ultimoError = tr("No se pudo crear la sala en tu wifi: {0}", e.message)
            avisarCambio()
        }
    }

    private fun entrar(servidor: String, codigo: String?, crear: Boolean, nombreSala: String, local: Boolean, salirAntes: Boolean = true, clave: String = "") {
        if (salirAntes) salir()
        ultimoError = null
        pedidoClave = null
        conClave = clave.isNotEmpty()
        conectando = true
        esLocal = local
        avisarCambio()
        thread(isDaemon = true, name = "sala-entrar") {
            try {
                val cod = codigo ?: pedirCodigoNuevo(servidor)
                val c = ClienteSala(servidor, cod, perfil(), crear, nombreSala, Oyente(), clave, cuenta)
                enPrincipal { cliente = c; avisarCambio() }
                c.conectar()
            } catch (e: Throwable) {
                Log.w(TAG, "No se pudo entrar a la sala", e)
                enPrincipal {
                    conectando = false
                    cliente = null
                    cerrarServidorLocal()
                    ultimoError = tr("No se pudo conectar con el servidor de salas: {0}", e.message)
                    avisarCambio()
                }
            }
        }
    }

    private fun pedirCodigoNuevo(servidor: String): String {
        OkHttpClient().newCall(Request.Builder().url("${servidor.trimEnd('/')}/nuevo").build()).execute().use {
            val cuerpo = it.body?.string().orEmpty()
            if (!it.isSuccessful) throw IllegalStateException(tr("el servidor respondió {0}", it.code))
            return JSONObject(cuerpo).getString("codigo")
        }
    }

    private fun cerrarServidorLocal() {
        if (servidorLocal != null) {
            servidorLocal?.detener()
            servidorLocal = null
            soltarMulticast()
        }
        servidorEnRed = null
    }

    fun salir() {
        cliente?.salir()
        cliente = null
        sala = null
        conectando = false
        chat.clear()
        mensajesNuevos = 0
        ultimoMedio = null
        videoWeb.limpiar()
        cerrarServidorLocal()
        avisarCambio()
    }

    // ---------------------------------------------------------------- acciones

    fun aviso(texto: String) {
        if (::app.isInitialized) Toast.makeText(app, texto, Toast.LENGTH_SHORT).show()
    }

    /** El "medio" de la sala para un episodio abierto en este celular (null si ninguna extensión lo reconoce). */
    fun medioDe(linkEpisodio: String, tituloAnime: String = ExoPlayerActivity.NombreAnime): Medio? {
        val fuente = Fuentes.porUrl(linkEpisodio) ?: return null
        val enLista = EpisodiosActuales.lista.firstOrNull { it.Link.trimEnd('/') == linkEpisodio.trimEnd('/') }
        val numero = Regex("\\d+").findAll(enLista?.Cap ?: ExoPlayerActivity.EpisodioAnime).lastOrNull()?.value?.toIntOrNull()
            ?: Regex("(\\d+)\\D*$").find(linkEpisodio)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        val urlAnime = if (enLista != null) EpisodiosActuales.urlAnime else ""
        return Medio(
            fuente.id, fuente.nombre, urlAnime,
            tituloAnime.ifBlank { enLista?.Titulo_Anime.orEmpty() }, enLista?.img.orEmpty(),
            linkEpisodio, numero, "Episodio $numero"
        )
    }

    fun ponerEpisodio(medio: Medio): Boolean {
        val c = cliente ?: return false
        if (!puedoControlar) { aviso(tr("Solo el anfitrión (o quien tenga permiso) elige el episodio")); return false }
        c.ponerMedio(medio, 0)
        return true
    }

    /** Propone un anime para que la sala vote. No hace falta permiso. */
    fun proponer(medio: Medio) { cliente?.proponer(medio) }

    fun agregarACola(medio: Medio) {
        val c = cliente ?: return
        if (!puedoControlar) { aviso(tr("No tenés permiso para armar la cola")); return }
        c.colaAgregar(medio)
        aviso(tr("Agregado a la cola: {0}", medio.descripcion))
    }

    // ---------------------------------------------------------------- el reproductor abierto

    private var reproductor: WeakReference<Activity>? = null
    /** Episodio que tiene abierto el reproductor ("" si no hay). */
    var linkReproductor = ""
        private set

    fun registrarReproductor(actividad: Activity, link: String) {
        reproductor = WeakReference(actividad)
        linkReproductor = link
    }

    fun quitarReproductor(actividad: Activity) {
        if (reproductor?.get() === actividad) { reproductor = null; linkReproductor = "" }
    }

    /** Abre el episodio que está viendo la sala (cierra el reproductor si tenía otro). */
    fun irAlMedio(context: Context? = null) {
        val m = medio ?: return
        if (linkReproductor.trimEnd('/') == m.urlEpisodio.trimEnd('/')) return
        val fuente = Fuentes.porId(m.fuenteId) ?: Fuentes.porUrl(m.urlEpisodio)
        if (fuente == null) {
            aviso(tr("La sala está viendo {0} con {1}: instalá esa extensión para verlo", m.descripcion, m.fuenteNombre))
            return
        }
        val pedido = m.urlEpisodio
        thread(isDaemon = true, name = "sala-episodios") {
            // La lista de episodios sirve para el botón "siguiente" y para marcar vistos
            if (m.urlAnime.isNotBlank() && EpisodiosActuales.urlAnime != m.urlAnime) {
                runCatching { fuente.episodios(m.urlAnime) }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { eps ->
                    EpisodiosActuales.guardar(m.urlAnime, eps.map { e ->
                        Anime_Episodes().apply {
                            Link = e.urlEpisodio; Cap = "Capitulo ${e.numero}"; img = m.imagen
                            Titulo_Anime = m.tituloAnime; url = m.urlAnime
                        }
                    })
                }
            }
            enPrincipal {
                if (medio?.urlEpisodio != pedido) return@enPrincipal // cambió mientras tanto
                ofrecerEpisodios()
                reproductor?.get()?.finishAndRemoveTask()
                reproductor = null
                linkReproductor = pedido
                VideoExtractor.Descargar = "No"
                VideoExtractor.CapActual = "Capitulo ${m.numero}"
                VideoExtractor.CapsMax = EpisodiosActuales.lista.size.takeIf { EpisodiosActuales.urlAnime == m.urlAnime && it > 0 }?.toString() ?: ""
                VideoExtractor.NombreAnime = m.tituloAnime
                VideoExtractor.url = pedido
                val ctx = context ?: app
                ctx.startActivity(Intent(ctx, VideoExtractor::class.java).apply {
                    if (ctx !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                })
            }
        }
    }

    private class Oyente : ClienteSala.Oyente {
        override fun alConectar() = enPrincipal {
            conectando = false
            chat.clear()
            chat.addAll(cliente?.chat?.toList().orEmpty())
            avisarCambio()
        }

        override fun alCambiarSala(sala: EstadoSala) = enPrincipal {
            SalaAndroid.sala = sala
            val url = sala.medio?.urlEpisodio
            if (url != null && url != ultimoMedio) {
                ultimoMedio = url
                irAlMedio()
            }
            ofrecerEpisodios()
            avisarCambio()
        }

        override fun alCambiarReproduccion(rep: Reproduccion, esperando: String?, por: String, accion: String) = enPrincipal {
            sala = cliente?.sala
            val yo = perfil().nombre
            if (por.isNotBlank() && por != yo) when (accion) {
                "play" -> aviso(tr("{0} puso play", por))
                "pausa" -> aviso(tr("{0} pausó", por))
                "ir" -> aviso("$por adelantó/atrasó")
            }
            avisarCambio()
        }

        override fun alChat(msg: MensajeChat) = enPrincipal {
            chat.add(msg)
            while (chat.size > 200) chat.removeAt(0)
            mensajesNuevos++
            escuchas.forEach { it.alChat(msg) }
        }

        override fun alReaccion(idUsuario: String, nombre: String, emoji: String) = enPrincipal {
            escuchas.forEach { it.alReaccion(nombre, emoji) }
        }

        override fun alAviso(texto: String) = enPrincipal { aviso(texto) }
        override fun alError(texto: String) = enPrincipal { aviso(texto) }

        override fun alElegirEpisodio(urlAnime: String, numero: Int, por: String) = enPrincipal {
            val m = medio ?: return@enPrincipal
            if (!puedoControlar || m.urlAnime != urlAnime || episodiosSala.first != urlAnime) return@enPrincipal
            val e = episodiosSala.second.firstOrNull { numeroDe(it) == numero } ?: return@enPrincipal
            aviso(tr("{0} eligió el episodio {1} desde la web", por, numero))
            cliente?.ponerMedio(m.copy(urlEpisodio = e.Link, numero = numero, tituloEpisodio = "Episodio $numero"), 0)
        }

        override fun alFin(urlEpisodio: String) = enPrincipal {
            // Sin cola: el anfitrión pasa solo al episodio siguiente
            if (!soyAnfitrion) return@enPrincipal
            val sig = EpisodiosActuales.siguiente(urlEpisodio) ?: return@enPrincipal
            medioDe(sig.Link, sig.Titulo_Anime)?.let { cliente?.ponerMedio(it, 0) }
        }

        override fun alDesconectar(motivo: String) = enPrincipal {
            ultimoError = motivo
            aviso(motivo)
            cliente = null
            sala = null
            conectando = false
            ultimoMedio = null
            cerrarServidorLocal()
            avisarCambio()
        }

        override fun alPedirClave(motivo: String) = enPrincipal {
            val c = cliente ?: return@enPrincipal
            val pedido = PedidoClave(c.servidor, c.codigo, esLocal, conClave)
            if (sala != null) aviso(tr("La sala pide la contraseña de nuevo")) // estaba adentro y se cortó
            salir()
            pedidoClave = pedido
            avisarCambio()
        }

        override fun alReconectar(intento: Int) = enPrincipal { aviso(tr("Reconectando con la sala… ({0})", intento)) }
    }
}
