package com.duwongsoftware.nyanime.escritorio.nucleo

import com.duwongsoftware.nyanime.idioma.tr
import android.util.Log
import com.duwongsoftware.nyanime.api.EpisodioFuente
import com.duwongsoftware.nyanime.api.Fuente
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import kotlin.concurrent.thread

/** Un anime del que se quiere saber cuándo sale un episodio. */
data class AvisoAnime(
    val urlAnime: String,
    val titulo: String,
    val imagen: String,
    /** El último episodio que se conoce. */
    val ultimo: Int,
    /** Salió este episodio y todavía no se abrió la ficha (0 = nada nuevo). */
    val nuevo: Int = 0,
    /** Los episodios nuevos se descargan solos (se elige en cada equipo). */
    val descargar: Boolean = false
)

data class Notificacion(val titulo: String, val texto: String)

/**
 * Avisos de episodios nuevos: mientras NyAnime está abierta (o en la bandeja) revisa una vez por día la lista de
 * episodios de los animes elegidos. Se guardan en avisos.json.
 */
object Avisos {
    private const val TAG = "Avisos"
    private const val ARCHIVO = "avisos.json"
    private const val CADA_MS = 24 * 3_600_000L
    /** Cada cuánto se fija si ya pasó el día (la PC pudo estar suspendida, o la última vez no había internet). */
    private const val CONTROL_MS = 30 * 60_000L
    private const val MAXIMO = 5
    private const val ULTIMA = "avisos_ultima_revision"

    private val _lista by lazy { MutableStateFlow(leer()) }
    val lista: StateFlow<List<AvisoAnime>> get() = _lista
    /** Las que hay que mostrar en Windows. */
    val notificaciones = MutableSharedFlow<Notificacion>(extraBufferCapacity = 16)

    /** Al cerrar la ventana, la app sigue en la bandeja para poder avisar. */
    val enSegundoPlano by lazy { MutableStateFlow(Ajustes.booleano("segundo_plano", false)) }

    private val reloj = Object()
    @Volatile private var pedidoAMano = false
    /** Lo último que se notificó, para abrirlo si se toca la notificación. */
    @Volatile private var ultimoAvisado: Pair<String, Long>? = null

    private fun clave(url: String) = url.trim().trimEnd('/')

    private fun leer(): List<AvisoAnime> {
        val a = Datos.leerLista(ARCHIVO)
        return (0 until a.length()).mapNotNull { a.optJSONObject(it) }
            .map { AvisoAnime(it.optString("url"), it.optString("titulo"), it.optString("imagen"), it.optInt("ultimo"), it.optInt("nuevo"), it.optBoolean("descargar")) }
            .filter { it.urlAnime.isNotBlank() }
    }

    @Synchronized private fun poner(nueva: List<AvisoAnime>) {
        if (nueva == _lista.value) return
        _lista.value = nueva
        Datos.guardarTexto(ARCHIVO, JSONArray(nueva.map {
            JSONObject().put("url", it.urlAnime).put("titulo", it.titulo).put("imagen", it.imagen).put("ultimo", it.ultimo).put("nuevo", it.nuevo).put("descargar", it.descargar)
        }).toString(1))
    }

    @Synchronized private fun cambiar(url: String, f: (AvisoAnime) -> AvisoAnime) =
        poner(_lista.value.map { if (clave(it.urlAnime) == clave(url)) f(it) else it })

    fun tiene(url: String) = _lista.value.any { clave(it.urlAnime) == clave(url) }

    fun descarga(url: String) = _lista.value.any { it.descargar && clave(it.urlAnime) == clave(url) }

    @Synchronized fun activar(url: String, titulo: String, imagen: String, ultimo: Int) {
        if (!tiene(url)) poner(_lista.value + AvisoAnime(url, titulo, imagen, ultimo))
    }

    /** Que los episodios nuevos se descarguen solos, o que solo avise. */
    fun descargarSolos(url: String, si: Boolean) = cambiar(url) { it.copy(descargar = si) }

    @Synchronized fun quitar(url: String) = poner(_lista.value.filter { clave(it.urlAnime) != clave(url) })

    /** Se abrió la ficha: ya se enteró. [ultimo] = el último episodio que muestra la web. */
    fun visto(url: String, ultimo: Int) {
        val a = _lista.value.firstOrNull { clave(it.urlAnime) == clave(url) } ?: return
        cambiar(url) { it.copy(nuevo = 0, ultimo = maxOf(it.ultimo, ultimo)) }
        // Se enteró antes que la revisión diaria: igual hay que descargarlo
        if (a.descargar && ultimo > a.ultimo) thread(isDaemon = true, name = "descarga-automatica") {
            runCatching { Fuentes.paraFicha(url)?.let { f -> bajar(a, f, f.episodios(url)) } }.onFailure { Log.w(TAG, "No se pudo descargar ${a.titulo}", it) }
        }
    }

    /** Lo que salió después de [ultimo] y no se vio. Como mucho los [MAXIMO] últimos, por si pasó mucho tiempo. */
    internal fun paraBajar(ultimo: Int, episodios: List<EpisodioFuente>, vistos: Set<Int>): List<EpisodioFuente> =
        episodios.filter { it.numero > ultimo && it.numero !in vistos }.distinctBy { it.numero }.sortedBy { it.numero }
            // Sin saber cuál era el último, bajar todo sería demasiado
            .let { l -> if (ultimo <= 0) l.takeLast(1) else l.takeLast(MAXIMO) }

    private fun bajar(a: AvisoAnime, f: Fuente, episodios: List<EpisodioFuente>): Int {
        val faltan = paraBajar(a.ultimo, episodios, Biblioteca.vistos(a.urlAnime))
        if (faltan.isNotEmpty()) Descargas.agregar(f.id, a.urlAnime, a.titulo, a.imagen, faltan)
        return faltan.size
    }

    /** Agrega los de un respaldo que no estaban. Devuelve cuántos. */
    @Synchronized fun sumar(nuevos: List<AvisoAnime>): Int {
        val faltan = nuevos.filter { !tiene(it.urlAnime) }.distinctBy { clave(it.urlAnime) }
        poner(_lista.value + faltan)
        return faltan.size
    }

    // ------------------------------------------------------------ revisar

    fun iniciar() {
        thread(isDaemon = true, name = "episodios-nuevos") {
            Thread.sleep(20_000) // primero que cargue la app
            while (true) {
                val aMano = pedidoAMano
                pedidoAMano = false
                runCatching { if (aMano || (Ajustes.booleano("avisos", true) && toca())) revisar(aMano) }.onFailure { Log.w(TAG, "Falló la revisión", it) }
                synchronized(reloj) { if (!pedidoAMano) reloj.wait(CONTROL_MS) }
            }
        }
    }

    /** ¿Pasó un día desde la última revisión? Se guarda, así no se repite cada vez que se abre la app. */
    internal fun toca(ahora: Long = System.currentTimeMillis()) = _lista.value.isNotEmpty() && ahora - Ajustes.numero(ULTIMA) !in 0 until CADA_MS

    fun revisarAhora() = synchronized(reloj) { pedidoAMano = true; reloj.notifyAll() }

    internal fun revisar(aMano: Boolean = false, pausaMs: Long = 1000) {
        val animes = _lista.value
        val nuevos = mutableListOf<AvisoAnime>()
        var fallaron = 0
        for (a in animes) {
            try {
                val fuente = Fuentes.paraFicha(a.urlAnime) ?: continue // sin la extensión de esa web no se puede
                val episodios = fuente.episodios(a.urlAnime)
                val ultimo = episodios.maxOfOrNull { it.numero } ?: continue
                // Se había anotado de más (la web puede mostrar los que va a tener): sin esto no avisaría nunca
                if (ultimo < a.ultimo) cambiar(a.urlAnime) { it.copy(ultimo = ultimo, nuevo = if (it.nuevo > ultimo) 0 else it.nuevo) }
                if (ultimo > a.ultimo) {
                    // Si ya lo vio (por ejemplo, abriéndolo desde el horario) no hace falta avisar
                    val yaVisto = ultimo in Biblioteca.vistos(a.urlAnime)
                    cambiar(a.urlAnime) { it.copy(ultimo = ultimo, nuevo = if (yaVisto) 0 else ultimo) }
                    if (a.descargar) bajar(a, fuente, episodios)
                    if (!yaVisto) nuevos += a.copy(ultimo = ultimo, nuevo = ultimo)
                }
            } catch (e: Throwable) {
                // Si falla uno (página caída, sin internet) se sigue con los demás
                fallaron++
                Log.w(TAG, "No se pudo revisar ${a.titulo}: ${e.message}")
            }
            Thread.sleep(pausaMs)
        }
        // Si fallaron todos (sin internet) no cuenta: se vuelve a probar en un rato
        if (animes.isNotEmpty() && fallaron < animes.size) Ajustes.poner(ULTIMA, System.currentTimeMillis())
        Log.i(TAG, "Revisados ${animes.size} animes: ${nuevos.size} con episodio nuevo")
        when {
            nuevos.size in 1..3 -> nuevos.forEach { notificar(tr("{0}: nuevo episodio", it.titulo), if (it.descargar) tr("El episodio {0} se está descargando", it.nuevo) else tr("El episodio {0} ya está disponible para ver", it.nuevo), it.urlAnime) }
            nuevos.isNotEmpty() -> notificar(tr("{0} animes con episodio nuevo", nuevos.size), nuevos.joinToString { it.titulo }.take(180), null)
            aMano && animes.isNotEmpty() && fallaron == animes.size -> notificar(tr("No se pudo revisar"), tr("Fijate si hay conexión a internet"), null)
            aMano -> notificar(tr("Sin novedades"), tr("No hay episodios nuevos por ahora"), null)
        }
    }

    private fun notificar(titulo: String, texto: String, url: String?) {
        ultimoAvisado = url?.let { it to System.currentTimeMillis() }
        notificaciones.tryEmit(Notificacion(titulo, texto))
    }

    /** Se tocó la notificación o el ícono: el anime que se avisó hace un momento, si hay (una sola vez). */
    fun tomarAvisado(): String? = ultimoAvisado?.takeIf { System.currentTimeMillis() - it.second < 60_000 }?.first.also { ultimoAvisado = null }
}
