package com.duwongsoftware.nyanime.escritorio.nucleo

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.duwongsoftware.nyanime.sincro.Estadisticas
import com.duwongsoftware.nyanime.sincro.Fichas
import org.json.JSONObject
import java.io.File

/** Lo que miran los logros para saber si se cumplieron. */
class DatosLogros(
    val horas: Long = 0,
    val episodios: Long = 0,
    /** Animes con todos los episodios que hay marcados como vistos. */
    val alDia: Long = 0,
    val racha: Long = 0,
    /** Horas del día en que más se vio. */
    val mejorDia: Long = 0,
    val generos: Long = 0,
    val favoritos: Long = 0,
    val listas: Long = 0,
    val cuentas: Map<String, Long> = emptyMap()
)

class Logro(val id: String, val grupo: String, val nombre: String, val detalle: String, val meta: Long, val valor: (DatosLogros) -> Long)

/** Un logro con lo que falta para conseguirlo. */
class EstadoLogro(val logro: Logro, val valor: Long, val fecha: Long?) {
    val conseguido get() = fecha != null
    val parte get() = if (conseguido) 1f else (valor.toFloat() / logro.meta).coerceIn(0f, 1f)
}

/** Los logros que hay y cuándo se consiguió cada uno. Una vez conseguidos quedan, aunque después se borren las estadísticas. */
class LibroLogros(private val archivo: File, private val reloj: () -> Long = { System.currentTimeMillis() }) {
    private val datos = runCatching { JSONObject(archivo.readText()) }.getOrDefault(JSONObject())
    private val fechas = datos.optJSONObject("fechas") ?: JSONObject().also { datos.put("fechas", it) }
    private val cuentas = datos.optJSONObject("cuentas") ?: JSONObject().also { datos.put("cuentas", it) }

    @Synchronized fun contar(que: String) { cuentas.put(que, cuentas.optLong(que) + 1); guardar() }
    /** Como [contar], pero queda en uno: para lo que alcanza con hacer una vez. */
    @Synchronized fun marcar(que: String) { if (!cuentas.has(que)) { cuentas.put(que, 1); guardar() } }
    @Synchronized fun cuentas(): Map<String, Long> = cuentas.keySet().associate { it as String to cuentas.optLong(it) }

    class Revision(val nuevos: List<Logro>, val primeraVez: Boolean)

    /** Anota los que se cumplieron recién. La primera vez puede haber muchos, por lo que ya se había visto. */
    @Synchronized fun revisar(d: DatosLogros): Revision {
        val primera = !datos.optBoolean("empezado")
        val nuevos = TODOS.filter { !fechas.has(it.id) && it.valor(d) >= it.meta }
        nuevos.forEach { fechas.put(it.id, reloj()) }
        if (primera) datos.put("empezado", true)
        if (primera || nuevos.isNotEmpty()) guardar()
        return Revision(nuevos, primera)
    }

    @Synchronized fun estado(d: DatosLogros): List<EstadoLogro> = TODOS.map { EstadoLogro(it, it.valor(d), if (fechas.has(it.id)) fechas.optLong(it.id) else null) }

    private fun guardar() {
        runCatching {
            val tmp = File(archivo.path + ".tmp")
            tmp.writeText(datos.toString())
            if (!tmp.renameTo(archivo)) { archivo.delete(); tmp.renameTo(archivo) }
        }
    }

    companion object {
        private fun escalera(grupo: String, valor: (DatosLogros) -> Long, vararg l: Triple<Long, String, String>) =
            l.map { (meta, nombre, detalle) -> Logro("$grupo-$meta", grupo, nombre, detalle, meta, valor) }

        val TODOS: List<Logro> =
            escalera("episodios", { it.episodios }, Triple(1, "Primer episodio", "Mirá un episodio"), Triple(50, "Agarrando ritmo", "Mirá 50 episodios"),
                Triple(200, "Otaku en marcha", "Mirá 200 episodios"), Triple(500, "Medio millar", "Mirá 500 episodios"), Triple(1000, "Leyenda", "Mirá 1000 episodios")) +
            escalera("horas", { it.horas }, Triple(10, "Entrada en calor", "Mirá 10 horas de anime"), Triple(50, "Fin de semana largo", "Mirá 50 horas de anime"),
                Triple(100, "Cien horas", "Mirá 100 horas de anime"), Triple(300, "Vida paralela", "Mirá 300 horas de anime")) +
            escalera("aldia", { it.alDia }, Triple(1, "Hasta el final", "Terminá un anime"), Triple(10, "Coleccionista de finales", "Terminá 10 animes"),
                Triple(50, "Nada queda a medias", "Terminá 50 animes")) +
            escalera("racha", { it.racha }, Triple(3, "Tres al hilo", "Mirá anime 3 días seguidos"), Triple(7, "Semana completa", "Mirá anime 7 días seguidos"),
                Triple(30, "Un mes sin faltar", "Mirá anime 30 días seguidos")) +
            escalera("maraton", { it.mejorDia }, Triple(4, "Maratón", "Mirá 4 horas en un mismo día")) +
            escalera("generos", { it.generos }, Triple(5, "Curioso", "Mirá animes de 5 géneros distintos"), Triple(15, "De todo un poco", "Mirá animes de 15 géneros distintos")) +
            escalera("favoritos", { it.favoritos }, Triple(1, "Amor a primera vista", "Agregá un anime a favoritos"), Triple(25, "Corazón grande", "Tené 25 favoritos")) +
            escalera("listas", { it.listas }, Triple(1, "Todo en orden", "Armá una lista propia")) +
            escalera("capturas", { it.cuentas["capturas"] ?: 0 }, Triple(1, "¡Foto!", "Guardá una captura"), Triple(25, "Álbum lleno", "Guardá 25 capturas")) +
            escalera("clips", { it.cuentas["clips"] ?: 0 }, Triple(1, "Director de cine", "Guardá un clip")) +
            escalera("sala", { it.cuentas["sala"] ?: 0 }, Triple(1, "Mejor acompañado", "Mirá un episodio con alguien en una sala")) +
            escalera("buho", { it.cuentas["buho"] ?: 0 }, Triple(1, "Búho", "Mirá anime entre las 2 y las 5 de la mañana"))
    }
}

object Logros {
    private val libro by lazy { LibroLogros(Datos.archivo("logros.json")) }

    /** Lo que falta avisar. Se muestra cuando no se está viendo un episodio. */
    var avisos by mutableStateOf<List<String>>(emptyList())

    fun contar(que: String) = libro.contar(que)
    fun marcar(que: String) = libro.marcar(que)

    private fun datos(): DatosLogros {
        val r = MisEstadisticas.resumen()
        val vistos = Biblioteca.todosLosVistos()
        val porClave = HashMap<String, Set<Int>>()
        for ((u, n) in vistos) Fichas.clave(u)?.let { porClave[it] = porClave[it].orEmpty() + n }
        return DatosLogros(
            horas = r.ms / 3_600_000,
            episodios = maxOf(vistos.values.sumOf { it.size }, r.episodios).toLong(),
            alDia = Biblioteca.historial().count { h -> h.total > 0 && (Fichas.clave(h.urlAnime)?.let { porClave[it] }?.size ?: 0) >= h.total }.toLong(),
            racha = r.racha.toLong(),
            mejorDia = (r.mejorDia?.second ?: 0) / 3_600_000,
            generos = r.animes.flatMapTo(HashSet()) { Recomendaciones.generosDe(it.url, it.titulo) }.size.toLong(),
            favoritos = Biblioteca.favoritos().size.toLong(),
            listas = MisListas.listas.todas().count { !it.fija }.toLong(),
            cuentas = libro.cuentas()
        )
    }

    /** Todos, con lo que falta de cada uno. No usar en el hilo de la ventana. */
    fun estado(): List<EstadoLogro> { val d = datos(); avisar(libro.revisar(d)); return libro.estado(d) }

    fun revisar() = avisar(libro.revisar(datos()))

    private fun avisar(r: LibroLogros.Revision) {
        if (r.nuevos.isEmpty()) return
        val textos = if (r.primeraVez && r.nuevos.size > 1) listOf("Ya tenés ${r.nuevos.size} logros por lo que viste. Están en Biblioteca → Logros")
            else r.nuevos.map { "Logro conseguido: ${it.nombre}" }
        synchronized(this) { avisos = avisos + textos }
    }

    fun avisado() = synchronized(this) { avisos = avisos.drop(1) }
}
