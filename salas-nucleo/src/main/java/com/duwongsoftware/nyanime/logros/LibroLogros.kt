package com.duwongsoftware.nyanime.logros

import com.duwongsoftware.nyanime.idioma.tr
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
class LibroLogros(
    private val archivo: File,
    /** Grupos que en esta versión de la app no se pueden conseguir (en el celular no hay capturas ni clips). */
    sin: Set<String> = emptySet(),
    private val reloj: () -> Long = { System.currentTimeMillis() }
) {
    private val mios = TODOS.filter { it.grupo !in sin }
    private val datos = runCatching { JSONObject(archivo.readText()) }.getOrDefault(JSONObject())
    private val fechas = datos.optJSONObject("fechas") ?: JSONObject().also { datos.put("fechas", it) }
    private val cuentas = datos.optJSONObject("cuentas") ?: JSONObject().also { datos.put("cuentas", it) }

    @Synchronized fun contar(que: String) { cuentas.put(que, cuentas.optLong(que) + 1); guardar() }
    /** Como [contar], pero queda en uno: para lo que alcanza con hacer una vez. */
    @Synchronized fun marcar(que: String) { if (!cuentas.has(que)) { cuentas.put(que, 1); guardar() } }
    @Synchronized fun cuentas(): Map<String, Long> = cuentas.keys().asSequence().map { it.toString() }.associateWith { cuentas.optLong(it) }

    class Revision(val nuevos: List<Logro>, val primeraVez: Boolean)

    /** Anota los que se cumplieron recién. La primera vez puede haber muchos, por lo que ya se había visto. */
    @Synchronized fun revisar(d: DatosLogros): Revision {
        val primera = !datos.optBoolean("empezado")
        val nuevos = mios.filter { !fechas.has(it.id) && it.valor(d) >= it.meta }
        nuevos.forEach { fechas.put(it.id, reloj()) }
        if (primera) datos.put("empezado", true)
        if (primera || nuevos.isNotEmpty()) guardar()
        return Revision(nuevos, primera)
    }

    @Synchronized fun estado(d: DatosLogros): List<EstadoLogro> = mios.map { EstadoLogro(it, it.valor(d), if (fechas.has(it.id)) fechas.optLong(it.id) else null) }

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
            escalera("episodios", { it.episodios }, Triple(1, tr("Primer episodio"), tr("Mirá un episodio")), Triple(50, tr("Agarrando ritmo"), tr("Mirá 50 episodios")),
                Triple(200, tr("Otaku en marcha"), tr("Mirá 200 episodios")), Triple(500, tr("Medio millar"), tr("Mirá 500 episodios")), Triple(1000, tr("Leyenda"), tr("Mirá 1000 episodios"))) +
            escalera("horas", { it.horas }, Triple(10, tr("Entrada en calor"), tr("Mirá 10 horas de anime")), Triple(50, tr("Fin de semana largo"), tr("Mirá 50 horas de anime")),
                Triple(100, tr("Cien horas"), tr("Mirá 100 horas de anime")), Triple(300, tr("Vida paralela"), tr("Mirá 300 horas de anime"))) +
            escalera("aldia", { it.alDia }, Triple(1, tr("Hasta el final"), tr("Terminá un anime")), Triple(10, tr("Coleccionista de finales"), tr("Terminá 10 animes")),
                Triple(50, tr("Nada queda a medias"), tr("Terminá 50 animes"))) +
            escalera("racha", { it.racha }, Triple(3, tr("Tres al hilo"), tr("Mirá anime 3 días seguidos")), Triple(7, tr("Semana completa"), tr("Mirá anime 7 días seguidos")),
                Triple(30, tr("Un mes sin faltar"), tr("Mirá anime 30 días seguidos"))) +
            escalera("maraton", { it.mejorDia }, Triple(4, tr("Maratón"), tr("Mirá 4 horas en un mismo día"))) +
            escalera("generos", { it.generos }, Triple(5, tr("Curioso"), tr("Mirá animes de 5 géneros distintos")), Triple(15, tr("De todo un poco"), tr("Mirá animes de 15 géneros distintos"))) +
            escalera("favoritos", { it.favoritos }, Triple(1, tr("Amor a primera vista"), tr("Agregá un anime a favoritos")), Triple(25, tr("Corazón grande"), tr("Tené 25 favoritos"))) +
            escalera("listas", { it.listas }, Triple(1, tr("Todo en orden"), tr("Armá una lista propia"))) +
            escalera("capturas", { it.cuentas["capturas"] ?: 0 }, Triple(1, tr("¡Foto!"), tr("Guardá una captura")), Triple(25, tr("Álbum lleno"), tr("Guardá 25 capturas"))) +
            escalera("clips", { it.cuentas["clips"] ?: 0 }, Triple(1, tr("Director de cine"), tr("Guardá un clip"))) +
            escalera("sala", { it.cuentas["sala"] ?: 0 }, Triple(1, tr("Mejor acompañado"), tr("Mirá un episodio con alguien en una sala"))) +
            escalera("buho", { it.cuentas["buho"] ?: 0 }, Triple(1, tr("Búho"), tr("Mirá anime entre las 2 y las 5 de la mañana")))
    }
}
