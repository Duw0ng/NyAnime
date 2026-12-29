package com.duwongsoftware.nyanime.escritorio.nucleo

import com.duwongsoftware.nyanime.idioma.tr
import android.util.Log
import com.duwongsoftware.nyanime.api.EpisodioFuente
import com.duwongsoftware.nyanime.escritorio.transmision.FlujoHls
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.Future
import kotlin.concurrent.thread

enum class EstadoDescarga { EN_COLA, BUSCANDO, BAJANDO, LISTA, ERROR }

data class Descarga(
    val fuenteId: String,
    val urlAnime: String,
    val tituloAnime: String,
    val imagen: String,
    val urlEpisodio: String,
    val numero: Int,
    val tituloEpisodio: String,
    val estado: EstadoDescarga = EstadoDescarga.EN_COLA,
    /** 0 a 1 mientras se baja (negativo: no se sabe cuánto falta). */
    val progreso: Float = 0f,
    /** Qué está haciendo, o por qué falló. */
    val detalle: String = "",
    val archivo: String = "",
    val bytes: Long = 0,
    val duracionMs: Long = 0,
    val fecha: Long = System.currentTimeMillis()
) {
    val id get() = urlEpisodio
    val activa get() = estado == EstadoDescarga.BUSCANDO || estado == EstadoDescarga.BAJANDO
}

/**
 * Episodios guardados en la PC para verlos sin internet, uno detrás de otro.
 *
 * El video se consigue igual que para verlo (ResolverEpisodio) y se guarda sin recodificar: los HLS se bajan por partes
 * y quedan en un solo archivo (.ts o .mp4). Si un servidor falla se prueba el siguiente, y si se corta internet se espera.
 * Una vez descargado, el reproductor y la tele usan el archivo solos (ver ResolverEpisodio.resolver).
 */
object Descargas {
    private const val TAG = "Descargas"
    private const val ARCHIVO = "descargas.json"
    /** Clave de [VideoExtraido] para los videos que salen de un archivo descargado. */
    const val CLAVE = "descarga"
    private const val PARTES_A_LA_VEZ = 4
    private const val ESPACIO_MINIMO = 300L * 1024 * 1024

    private class Cancelada : Exception()
    private class SinEspacio : IOException(tr("No queda espacio en el disco"))

    private val _lista by lazy { MutableStateFlow(leer()) }
    val lista: StateFlow<List<Descarga>> get() = _lista
    private var trabajando = false
    private val canceladas = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    // ------------------------------------------------------------ carpeta

    val carpeta: File
        get() = Ajustes.texto("carpeta_descargas")?.takeIf { it.isNotBlank() }?.let { File(it) }
            ?: File(System.getProperty("user.home"), "Videos/NyAnime")

    fun cambiarCarpeta(nueva: File) = Ajustes.poner("carpeta_descargas", nueva.absolutePath)

    /** Un nombre que Windows acepte como carpeta o archivo. */
    internal fun limpiar(nombre: String): String {
        val n = nombre.replace(Regex("[<>:\"/\\\\|?*\\x00-\\x1f]"), " ").replace(Regex("\\s+"), " ").trim().take(80).trimEnd('.', ' ')
        return when {
            n.isEmpty() -> tr("Anime")
            Regex("(?i)(con|prn|aux|nul|com\\d|lpt\\d)(\\..*)?").matches(n) -> "_$n"
            else -> n
        }
    }

    // ------------------------------------------------------------ lista

    private fun leer(): List<Descarga> {
        val a = Datos.leerLista(ARCHIVO)
        return (0 until a.length()).mapNotNull { a.optJSONObject(it) }.map { o ->
            val estado = runCatching { EstadoDescarga.valueOf(o.optString("estado")) }.getOrDefault(EstadoDescarga.EN_COLA)
            Descarga(o.optString("fuente"), o.optString("anime"), o.optString("titulo"), o.optString("imagen"), o.optString("episodio"),
                o.optInt("numero"), o.optString("tituloEpisodio"),
                // Lo que quedó a medias al cerrar la app vuelve a la cola
                if (estado == EstadoDescarga.BUSCANDO || estado == EstadoDescarga.BAJANDO) EstadoDescarga.EN_COLA else estado,
                0f, if (estado == EstadoDescarga.ERROR) o.optString("detalle") else "", o.optString("archivo"), o.optLong("bytes"),
                o.optLong("duracion"), o.optLong("fecha"))
        }.filter { it.urlEpisodio.isNotBlank() }
    }

    private fun guardar() {
        Datos.guardarTexto(ARCHIVO, JSONArray(_lista.value.map {
            JSONObject().put("fuente", it.fuenteId).put("anime", it.urlAnime).put("titulo", it.tituloAnime).put("imagen", it.imagen)
                .put("episodio", it.urlEpisodio).put("numero", it.numero).put("tituloEpisodio", it.tituloEpisodio)
                .put("estado", it.estado.name).put("detalle", it.detalle).put("archivo", it.archivo).put("bytes", it.bytes)
                .put("duracion", it.duracionMs).put("fecha", it.fecha)
        }).toString(1))
    }

    @Synchronized
    private fun cambiar(id: String, guardar: Boolean = true, f: (Descarga) -> Descarga) {
        _lista.value = _lista.value.map { if (it.id == id) f(it) else it }
        if (guardar) guardar()
    }

    /** Agrega episodios a la cola (los que ya están se saltean; los que fallaron se reintentan). */
    @Synchronized
    fun agregar(fuenteId: String, urlAnime: String, titulo: String, imagen: String, episodios: List<EpisodioFuente>) {
        val actuales = _lista.value.associateBy { it.id }
        val nuevas = episodios.filter { e ->
            val d = actuales[e.urlEpisodio]
            d == null || d.estado == EstadoDescarga.ERROR || (d.estado == EstadoDescarga.LISTA && !File(d.archivo).exists())
        }.map { Descarga(fuenteId, urlAnime, titulo, imagen, it.urlEpisodio, it.numero, it.titulo) }
        if (nuevas.isEmpty()) return
        val ids = nuevas.map { it.id }.toSet()
        canceladas.removeAll(ids)
        _lista.value = _lista.value.filter { it.id !in ids } + nuevas
        guardar()
        trabajar()
    }

    fun reintentar(d: Descarga) = agregar(d.fuenteId, d.urlAnime, d.tituloAnime, d.imagen, listOf(EpisodioFuente(d.numero, d.urlEpisodio, d.tituloEpisodio)))

    /** Cancela si se está bajando, y borra el archivo si ya estaba. Devuelve false si el archivo está en uso y no se pudo borrar. */
    @Synchronized
    fun quitar(d: Descarga): Boolean {
        val actual = _lista.value.firstOrNull { it.id == d.id } ?: return true
        if (actual.estado == EstadoDescarga.LISTA) {
            val f = File(actual.archivo)
            if (f.exists() && !f.delete()) return false
            f.parentFile?.let { c -> if (c != carpeta && c.list()?.isEmpty() == true) c.delete() }
        } else canceladas += d.id
        _lista.value = _lista.value.filter { it.id != d.id }
        guardar()
        return true
    }

    fun hayPendientes() = _lista.value.any { it.activa || it.estado == EstadoDescarga.EN_COLA }

    /** El archivo de un episodio, si está descargado. */
    fun videoDe(urlEpisodio: String): VideoExtraido? {
        val d = _lista.value.firstOrNull { it.id == urlEpisodio && it.estado == EstadoDescarga.LISTA } ?: return null
        val f = File(d.archivo).takeIf { it.exists() } ?: return null
        return VideoExtraido(linkDe(f), emptyMap(), tr("Descargado"), CLAVE, esHls = false)
    }

    /** file:///C:/... con los espacios y acentos codificados, como lo piden VLC y URI. */
    internal fun linkDe(f: File): String = f.absoluteFile.toURI().toASCIIString().replaceFirst(Regex("^file:/+"), "file:///")

    /** Cuánto dura un video descargado, a partir de su link file:// (0 si no se sabe). */
    fun duracionDe(link: String): Long = _lista.value.firstOrNull { it.archivo.isNotEmpty() && linkDe(File(it.archivo)) == link }?.duracionMs ?: 0

    // ------------------------------------------------------------ bajar

    /** Al abrir la app: sigue con lo que había quedado en la cola. */
    fun iniciar() { if (_lista.value.any { it.estado == EstadoDescarga.EN_COLA }) trabajar() }

    @Synchronized
    private fun trabajar() {
        if (trabajando) return
        trabajando = true
        thread(isDaemon = true, name = "descargas") {
            while (true) {
                val d = synchronized(this) {
                    _lista.value.firstOrNull { it.estado == EstadoDescarga.EN_COLA }.also { if (it == null) trabajando = false }
                } ?: break
                try {
                    bajar(d)
                } catch (e: Cancelada) {
                    Log.i(TAG, "Cancelada: ${d.tituloAnime} ${d.numero}")
                } catch (e: Throwable) {
                    Log.w(TAG, "Falló ${d.tituloAnime} ${d.numero}: ${e.message}")
                    cambiar(d.id) { it.copy(estado = EstadoDescarga.ERROR, progreso = 0f, detalle = e.message ?: tr("Error desconocido")) }
                }
            }
        }
    }

    private fun revisarCancelada(d: Descarga) { if (d.id in canceladas) throw Cancelada() }

    private fun bajar(d: Descarga) {
        val fuente = Fuentes.porId(d.fuenteId) ?: throw IOException(tr("Falta la extensión de esta web"))
        val destino = File(carpeta, limpiar(d.tituloAnime))
        if (!destino.isDirectory && !destino.mkdirs()) throw IOException(tr("No se pudo crear la carpeta {0}", destino))
        val saltear = mutableSetOf(CLAVE)
        var motivo = tr("Ningún servidor tiene este episodio")
        var intentos = 0
        while (intentos < 8) {
            revisarCancelada(d)
            cambiar(d.id) { it.copy(estado = EstadoDescarga.BUSCANDO, progreso = -1f, detalle = tr("Buscando el video…")) }
            val v = ResolverEpisodio.resolver(fuente, d.urlEpisodio, saltear) { nombre ->
                cambiar(d.id, guardar = false) { it.copy(detalle = tr("Probando {0}…", nombre)) }
            }
            if (v == null) {
                if (esperarInternet(d)) continue
                break
            }
            val parcial = File(destino, limpiar("Episodio ${numeroLindo(d.numero)}") + ".parcial")
            try {
                val (extension, duracion) = bajarVideo(d, v, parcial)
                if (parcial.length() < 1_000_000) throw IOException(tr("el video llegó vacío"))
                val final = nombreLibre(destino, "Episodio ${numeroLindo(d.numero)}", extension, d)
                if (!parcial.renameTo(final)) throw IOException(tr("no se pudo guardar {0}", final))
                if (d.id in canceladas) { final.delete(); throw Cancelada() }
                cambiar(d.id) { it.copy(estado = EstadoDescarga.LISTA, progreso = 1f, detalle = "", archivo = final.absolutePath, bytes = final.length(), duracionMs = duracion) }
                Log.i(TAG, "Descargado: ${final.name} (${final.length() / 1_000_000} MB) de ${v.servidor}")
                return
            } catch (e: IOException) {
                parcial.delete()
                if (e is SinEspacio) throw e
                Log.w(TAG, "${v.servidor} no sirvió: ${e.message}")
                if (esperarInternet(d)) continue // se cortó la conexión: no es culpa del servidor
                saltear += v.clave
                motivo = tr("No se pudo bajar: {0}", e.message)
                intentos++
            } catch (e: Cancelada) {
                parcial.delete()
                throw e
            }
        }
        throw IOException(motivo)
    }

    private fun numeroLindo(n: Int) = n.toString().padStart(2, '0')

    private fun nombreLibre(carpeta: File, nombre: String, extension: String, d: Descarga): File {
        // Si es el mismo episodio que se vuelve a bajar se pisa; si es de otra web con el mismo nombre, no
        val ocupados = _lista.value.filter { it.id != d.id }.map { File(it.archivo).absolutePath }.toSet()
        for (i in 1..99) {
            val f = File(carpeta, nombre + (if (i == 1) "" else " ($i)") + ".$extension")
            if (!f.exists()) return f
            if (f.absolutePath !in ocupados && f.delete()) return f
        }
        throw IOException(tr("ya hay demasiados archivos con ese nombre"))
    }

    /** Si no hay conexión, espera a que vuelva y devuelve true. Si había conexión, devuelve false enseguida. */
    private fun esperarInternet(d: Descarga): Boolean {
        if (hayInternet()) return false
        cambiar(d.id, guardar = false) { it.copy(estado = EstadoDescarga.BUSCANDO, progreso = -1f, detalle = tr("Sin conexión: sigue sola cuando vuelva")) }
        while (!hayInternet()) {
            repeat(10) { revisarCancelada(d); Thread.sleep(1000) }
        }
        return true
    }

    /** (Variable solo para poder probarlo.) */
    internal var hayInternet: () -> Boolean = {
        listOf("1.1.1.1", "8.8.8.8").any { ip -> runCatching { Socket().use { it.connect(InetSocketAddress(ip, 443), 4000) } }.isSuccess }
    }

    /** Devuelve la extensión del archivo y la duración (0 si no se sabe). */
    private fun bajarVideo(d: Descarga, v: VideoExtraido, destino: File): Pair<String, Long> {
        if (v.esHls || v.url.contains("m3u8", true)) return bajarHls(d, v, destino)
        return bajarDirecto(d, v, destino) ?: bajarHls(d, v, destino)
    }

    private fun bajarHls(d: Descarga, v: VideoExtraido, destino: File): Pair<String, Long> {
        val flujo = FlujoHls.preparar(v.url, v.encabezados)
        if (flujo.audioAparte) throw IOException(tr("{0} manda el audio por separado", v.servidor))
        val total = flujo.segmentos.size
        val pool = Executors.newFixedThreadPool(PARTES_A_LA_VEZ) { Thread(it, "descarga-parte").apply { isDaemon = true } }
        try {
            BufferedOutputStream(FileOutputStream(destino), 1 shl 20).use { salida ->
                flujo.leerInicio()?.let { salida.write(it) }
                val pedidas = ArrayDeque<Future<ByteArray>>()
                var siguiente = 0
                var bytes = 0L
                val avance = Avance(d)
                for (hechas in 1..total) {
                    // Se bajan varias a la vez, pero se escriben en orden
                    while (pedidas.size < PARTES_A_LA_VEZ && siguiente < total) {
                        val i = siguiente++
                        pedidas.addLast(pool.submit(Callable { conReintentos(d) { flujo.leerParte(i) } }))
                    }
                    val parte = try { pedidas.removeFirst().get() } catch (e: ExecutionException) { throw e.cause ?: e }
                    revisarCancelada(d)
                    revisarEspacio(destino)
                    salida.write(parte)
                    bytes += parte.size
                    avance.poner(hechas.toFloat() / total, bytes)
                }
            }
        } finally {
            pool.shutdownNow()
        }
        return flujo.extension to flujo.duracionMs
    }

    /** Un .mp4 común. Si se corta, sigue desde donde quedó. Devuelve null si en realidad era una lista HLS. */
    private fun bajarDirecto(d: Descarga, v: VideoExtraido, destino: File): Pair<String, Long>? {
        var bajado = 0L
        var total = -1L
        var fallas = 0
        destino.delete()
        val avance = Avance(d)
        while (true) {
            revisarCancelada(d)
            try {
                val con = FlujoHls.conectar(v.url, v.encabezados, if (bajado > 0) bajado..Long.MAX_VALUE / 2 else null)
                try {
                    val codigo = con.responseCode
                    if (codigo >= 400) throw IOException("HTTP $codigo")
                    if (bajado > 0 && codigo != HttpURLConnection.HTTP_PARTIAL) bajado = 0 // no deja seguir: de nuevo desde el principio
                    if (con.contentLengthLong > 0) total = bajado + con.contentLengthLong
                    BufferedInputStream(con.inputStream, 1 shl 16).use { entrada ->
                        if (bajado == 0L) {
                            entrada.mark(16)
                            val inicio = String(entrada.readNBytes(7), Charsets.ISO_8859_1)
                            entrada.reset()
                            if (inicio == "#EXTM3U") return null
                            if (inicio.trimStart().startsWith("<")) throw IOException(tr("el servidor mandó una página en vez del video"))
                        }
                        FileOutputStream(destino, bajado > 0).use { salida ->
                            val buffer = ByteArray(1 shl 16)
                            while (true) {
                                val n = entrada.read(buffer)
                                if (n < 0) break
                                revisarCancelada(d)
                                salida.write(buffer, 0, n)
                                bajado += n
                                if (avance.poner(if (total > 0) bajado.toFloat() / total else -1f, bajado)) revisarEspacio(destino)
                            }
                        }
                    }
                } finally {
                    con.disconnect()
                }
                if (total > 0 && bajado < total) throw IOException(tr("se cortó la conexión"))
                val ext = v.url.substringBefore('?').substringAfterLast('.', "").lowercase().takeIf { it in setOf("mkv", "webm") } ?: "mp4"
                return ext to 0L
            } catch (e: IOException) {
                if (e is SinEspacio || bajado == 0L || ++fallas > 5) throw e
                if (!esperarInternet(d)) Thread.sleep(1500L * fallas)
            }
        }
    }

    private fun <T> conReintentos(d: Descarga, tarea: () -> T): T {
        var ultimo: IOException? = null
        for (i in 1..4) {
            revisarCancelada(d)
            try { return tarea() } catch (e: IOException) {
                ultimo = e
                Thread.sleep(1500L * i)
            }
        }
        throw ultimo ?: IOException(tr("error de red"))
    }

    private fun revisarEspacio(f: File) {
        val libre = f.absoluteFile.parentFile.usableSpace
        if (libre in 1 until ESPACIO_MINIMO) throw SinEspacio()
    }

    /** Muestra el progreso, como mucho dos veces por segundo. */
    private class Avance(private val d: Descarga) {
        private var ultimo = 0L
        fun poner(progreso: Float, bytes: Long): Boolean {
            val ahora = System.currentTimeMillis()
            if (ahora - ultimo < 500) return false
            ultimo = ahora
            cambiar(d.id, guardar = false) { it.copy(estado = EstadoDescarga.BAJANDO, progreso = progreso, bytes = bytes, detalle = "") }
            return true
        }
    }
}
