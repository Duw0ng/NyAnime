package com.duwongsoftware.nyanime.escritorio.nucleo

import com.duwongsoftware.nyanime.idioma.tr
import android.util.Log
import com.duwongsoftware.nyanime.salas.SERVIDOR_EN_LINEA
import com.duwongsoftware.nyanime.sincro.Almacen
import com.duwongsoftware.nyanime.sincro.ErrorSincro
import com.duwongsoftware.nyanime.sincro.Estadisticas
import com.duwongsoftware.nyanime.sincro.Fichas
import com.duwongsoftware.nyanime.sincro.Listas
import com.duwongsoftware.nyanime.sincro.Motor
import com.duwongsoftware.nyanime.sincro.Numeros
import com.duwongsoftware.nyanime.sincro.Registro
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import org.json.JSONObject
import kotlin.concurrent.thread

/** Cuánto se vio, qué días y qué (lo anota el reproductor). */
val MisEstadisticas: Estadisticas by lazy { Estadisticas(Datos.archivo("estadisticas.json")) }

/** "Para ver", "Pausados", "Abandonados" y las listas propias. */
object MisListas {
    private val _cambios = MutableStateFlow(0)
    val cambios: StateFlow<Int> = _cambios
    val listas: Listas by lazy { Listas(Datos.archivo("listas.json")) { _cambios.value++ } }
}

/**
 * Sincronización con el celular (u otra PC): al abrir, a los pocos segundos de cambiar algo, cada unos minutos y al cerrar.
 * Lo que hace el trabajo está en salas-nucleo (Sincro.kt), que es el mismo código en Android.
 */
object SincroPC {
    data class Estado(val vinculado: Boolean, val trabajando: Boolean = false, val ultima: Long = 0, val error: String? = null)

    private const val TAG = "Sincro"
    private const val CADA_MS = 3 * 60_000L

    val motor by lazy { Motor(Datos.archivo("sincro.json"), { SERVIDOR_EN_LINEA }, AlmacenPC) }
    private val _estado by lazy { MutableStateFlow(Estado(motor.vinculado, ultima = motor.ultimaVez)) }
    val estado: StateFlow<Estado> get() = _estado

    /** Hay un episodio en marcha: el minuto cambia todo el tiempo, y alcanza con mandarlo cada tanto (y al pausar o salir). */
    @Volatile var viendo = false

    private val reloj = Object()
    private var proxima = 0L

    fun iniciar() {
        thread(isDaemon = true, name = "sincro") {
            pedir(2_000)
            while (true) {
                synchronized(reloj) {
                    while (true) {
                        val falta = proxima - System.currentTimeMillis()
                        if (falta <= 0) break
                        reloj.wait(falta)
                    }
                    proxima = System.currentTimeMillis() + CADA_MS
                }
                if (motor.vinculado) sincronizar()
            }
        }
        val alcance = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        alcance.launch { Biblioteca.cambios.drop(1).collect { pedir(if (viendo) 60_000 else 15_000) } }
        alcance.launch { MisListas.cambios.drop(1).collect { pedir(15_000) } }
        alcance.launch { Avisos.lista.drop(1).collect { pedir(15_000) } }
    }

    /** Sincroniza dentro de [enMs], o antes si ya estaba previsto. */
    fun pedir(enMs: Long = 0) = synchronized(reloj) {
        val cuando = System.currentTimeMillis() + enMs
        if (proxima == 0L || cuando < proxima) { proxima = cuando; reloj.notifyAll() }
    }

    /** Se volvió a la ventana: puede haber algo nuevo del celular. */
    fun alVolver() { if (_estado.value.vinculado && System.currentTimeMillis() - _estado.value.ultima > 30_000) pedir() }

    private fun sincronizar() {
        _estado.value = _estado.value.copy(trabajando = true)
        try {
            val r = motor.sincronizar()
            if (r.recibidos + r.enviados > 0) Log.i(TAG, "Sincronizado: ${r.recibidos} recibidos, ${r.enviados} enviados")
            actualizar()
        } catch (e: Exception) {
            Log.w(TAG, "No se pudo sincronizar: ${e.message}")
            actualizar(if (e is ErrorSincro) e.message else tr("Algo falló al sincronizar. El detalle está en el registro"))
        }
    }

    /** Vuelve a leer cómo quedó (después de vincular o desvincular). */
    fun actualizar(error: String? = null) { _estado.value = Estado(motor.vinculado, false, motor.ultimaVez, error) }

    /** Al cerrar la app: manda por dónde quedó el episodio, sin demorar el cierre más de unos segundos. */
    fun alSalir() {
        MisEstadisticas.guardar()
        if (_estado.value.vinculado) thread(isDaemon = true) { runCatching { motor.sincronizar() } }.join(4_000)
    }
}

private object AlmacenPC : Almacen {
    override fun leer(): List<Registro> {
        val salida = LinkedHashMap<String, Registro>()
        fun poner(tipo: Char, url: String, valor: JSONObject, fecha: Long = 0) {
            val k = Fichas.clave(url) ?: return
            salida.putIfAbsent("$tipo|$k", Registro("$tipo|$k", valor.put("url", url), fecha))
        }
        for (e in Biblioteca.historial()) {
            val d = e.duracionMs / 1000 * 1000
            val terminado = d > 0 && e.posicionMs >= e.duracionMs - 120_000
            poner('h', e.urlAnime, JSONObject().put("t", e.titulo).put("i", e.imagen).put("e", e.urlEpisodio).put("c", e.numero)
                .put("p", if (terminado) d else e.posicionMs / 1000 * 1000).put("d", d).put("m", e.total), e.fecha)
        }
        for (a in Biblioteca.favoritos()) poner('f', a.urlAnime, JSONObject().put("t", a.titulo).put("i", a.imagen))
        for ((url, n) in Biblioteca.todosLosVistos()) poner('v', url, JSONObject().put("n", Numeros.texto(n)))
        for (a in Avisos.lista.value) poner('a', a.urlAnime, JSONObject().put("t", a.titulo).put("i", a.imagen).put("u", a.ultimo))
        for (r in MisEstadisticas.registros() + MisListas.listas.registros()) salida[r.clave] = r
        return salida.values.toList()
    }

    override fun aplicar(cambios: List<Registro>) {
        MisEstadisticas.aplicar(cambios)
        MisListas.listas.aplicar(cambios)
        Biblioteca.aplicarSincro(cambios)
        for (c in cambios) if (c.tipo == 'a') {
            val v = c.valor
            val mio = Avisos.lista.value.filter { Fichas.clave(it.urlAnime) == c.clave.drop(2) }
            if (v == null) mio.forEach { Avisos.quitar(it.urlAnime) }
            else if (mio.isEmpty()) Avisos.activar(v.optString("url"), v.optString("t"), v.optString("i"), v.optInt("u"))
        }
    }
}
