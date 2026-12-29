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

    var servidorEnLinea: String
        get() = prefs.getString("servidor", null)?.ifBlank { null } ?: SERVIDOR_EN_LINEA
        set(v) = prefs.edit().putString("servidor", v.trim().trimEnd('/')).apply()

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

    fun unirse(servidor: String, codigo: String, local: Boolean = servidor.startsWith("http://")) =
        entrar(servidor, codigo.uppercase().trim(), false, "", local)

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

    private fun entrar(servidor: String, codigo: String?, crear: Boolean, nombreSala: String, local: Boolean, salirAntes: Boolean = true) {
        if (salirAntes) salir()
        ultimoError = null
        conectando = true
        esLocal = local
        avisarCambio()
        thread(isDaemon = true, name = "sala-entrar") {
            try {
                val cod = codigo ?: pedirCodigoNuevo(servidor)
                val c = ClienteSala(servidor, cod, perfil(), crear, nombreSala, Oyente())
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

        override fun alReconectar(intento: Int) = enPrincipal { aviso(tr("Reconectando con la sala… ({0})", intento)) }
    }
}
