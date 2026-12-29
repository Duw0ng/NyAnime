package com.duwongsoftware.nyanime.sugerir

import com.duwongsoftware.nyanime.idioma.tr
import java.text.Normalizer
import kotlin.random.Random

/** De dónde sale una propuesta. */
enum class Origen { SEGUIR, PARA_VER, NUEVO }

enum class Tiempo(val nombre: String, val minutos: Int) {
    POCO(tr("Media hora"), 30), MEDIO(tr("Una o dos horas"), 90), MUCHO(tr("Toda la tarde"), 240)
}

/** Un anime que se puede proponer. Lo que no se sabe va en null (o vacío). */
class Propuesta(
    val url: String, val titulo: String, val imagen: String, val origen: Origen,
    val generos: Collection<String> = emptyList(),
    val tipo: String = "",
    val motivo: String = "",
    /** El episodio que toca. */
    val episodio: Int? = null,
    /** Minutos que faltan de ese episodio, si quedó por la mitad. */
    val faltan: Int? = null,
    val total: Int? = null,
    val duracion: Int? = null,
    /** Entre las nuevas, cuánto se recomienda (0 a 1). */
    val peso: Double = 1.0
) {
    val pelicula: Boolean get() = QueMiro.normal(tipo).let { it.startsWith("pel") || it == "movie" }
}

/** "¿Qué miro?": elige un anime según el tiempo que hay y las ganas. Lo usan Android y la PC. */
object QueMiro {
    /** Los géneros para elegir. Cada web los escribe distinto: se comparan con [genero]. */
    val GENEROS = listOf("Acción", "Romance", "Comedia", "Fantasía", "Isekai", "Drama", "Misterio", "Sobrenatural",
        "Ciencia ficción", "Recuentos de la vida", "Deportes", "Terror", "Psicológico", "Escolares")

    private val IGUALES = mapOf("scifi" to "cienciaficcion", "colegial" to "escolares", "escolar" to "escolares", "vidaescolar" to "escolares",
        "cosasdelavida" to "recuentosdelavida", "recuerdosdelavida" to "recuentosdelavida", "sliceoflife" to "recuentosdelavida",
        "horror" to "terror", "misterios" to "misterio", "deporte" to "deportes")

    internal fun normal(s: String): String = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).filter { it.isLetterOrDigit() }
    fun genero(s: String): String = normal(s).let { IGUALES[it] ?: it }

    private fun dura(p: Propuesta) = p.duracion?.takeIf { it > 0 } ?: if (p.pelicula) 100 else 24
    private fun primero(p: Propuesta) = p.faltan?.takeIf { it > 0 } ?: dura(p)
    /** Cuántos episodios quedan, contando el que toca. */
    private fun quedan(p: Propuesta): Int? = p.total?.takeIf { it > 0 }?.let { (it - (p.episodio ?: 1) + 1).coerceAtLeast(1) }

    /** Cuántas chances tiene. null si no sirve para ese tiempo. */
    internal fun chances(p: Propuesta, tiempo: Tiempo?): Double? {
        var n = when (p.origen) { Origen.SEGUIR -> 3.0; Origen.PARA_VER -> 3.0; Origen.NUEVO -> 1.5 * p.peso.coerceIn(0.1, 1.0) }
        when (tiempo) {
            null -> {}
            Tiempo.POCO -> {
                if (primero(p) > 40) return null
                if (p.origen == Origen.SEGUIR) n *= 1.5
            }
            Tiempo.MEDIO -> {
                if (primero(p) > 135) return null
                if (p.pelicula) n *= 1.6
            }
            Tiempo.MUCHO -> if (p.pelicula) n *= 0.8 else if ((quedan(p) ?: 0) in 3..13) n *= 1.6 // se termina en una tarde
        }
        return n
    }

    fun sirven(todas: List<Propuesta>, tiempo: Tiempo?, genero: String?): List<Propuesta> {
        val g = genero?.let { genero(it) }
        return todas.filter { p -> (g == null || p.generos.any { genero(it) == g }) && chances(p, tiempo) != null }
    }

    /** Una al azar entre las que sirven, sin repetir las de [salieron] (sus url). null si no queda ninguna. */
    fun elegir(todas: List<Propuesta>, tiempo: Tiempo?, genero: String?, salieron: Set<String> = emptySet(), azar: Random = Random.Default): Propuesta? {
        val l = sirven(todas, tiempo, genero).filter { it.url !in salieron }
        if (l.isEmpty()) return null
        var n = azar.nextDouble() * l.sumOf { chances(it, tiempo)!! }
        for (p in l) { n -= chances(p, tiempo)!!; if (n <= 0) return p }
        return l.last()
    }

    /** Por qué se propone. */
    fun porQue(p: Propuesta): String = when (p.origen) {
        Origen.SEGUIR -> if (p.faltan != null) tr("Lo dejaste por la mitad del episodio {0}", p.episodio) else tr("Te toca el episodio {0}", p.episodio)
        Origen.PARA_VER -> tr("Lo guardaste en Para ver")
        Origen.NUEVO -> p.motivo.ifBlank { tr("Recomendado para vos") }
    }

    /** Para qué alcanza el tiempo. null si no hay nada para decir. */
    fun alcanza(p: Propuesta, tiempo: Tiempo?): String? {
        if (p.pelicula) return p.duracion?.let { tr("Es una película de {0} minutos", it) } ?: tr("Es una película")
        if (tiempo == null) return p.faltan?.let { tr("Quedan {0} min de ese episodio", it) }
        val n = 1 + ((tiempo.minutos - primero(p)) / dura(p)).coerceAtLeast(0)
        val q = quedan(p)
        return when {
            q != null && n >= q -> if (q == 1) tr("Es el último episodio que hay") else tr("Te da para ver los {0} que hay", q)
            n <= 1 -> if (p.faltan != null) tr("Quedan {0} min de ese episodio", p.faltan) else tr("Te da para un episodio")
            else -> tr("Te da para unos {0} episodios", n)
        }
    }
}
