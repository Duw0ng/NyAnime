package com.duwongsoftware.nyanime.idioma

import java.util.Locale

/**
 * El idioma de las dos apps. Los textos se escriben en español en el código, dentro de [tr], y el inglés sale de Ingles.kt.
 * Un texto que no está ahí se ve en español: nunca falla.
 *
 * Para sumar un texto: escribirlo con tr("Hola {0}", nombre) y agregar su renglón en Ingles.kt.
 * El idioma se elige una vez al abrir la app; para cambiarlo hay que reiniciarla.
 */
object Idioma {
    enum class Opcion { AUTOMATICO, ESPANOL, INGLES }

    @Volatile var ingles = false
        private set

    /** Para fechas y números. */
    val local: Locale get() = if (ingles) Locale.ENGLISH else Locale("es")

    /** Automático: español si el equipo está en español (o en catalán, gallego o euskera); si no, inglés. */
    fun iniciar(elegido: String?, delEquipo: Locale = Locale.getDefault()) {
        ingles = when (elegido) {
            Opcion.ESPANOL.name -> false
            Opcion.INGLES.name -> true
            else -> delEquipo.language !in setOf("es", "ca", "gl", "eu")
        }
    }

    private val textos: Map<String, String> by lazy {
        fun sinEscapes(t: String) = t.replace("\\n", "\n").replace("\\t", "\t")
        val m = HashMap<String, String>(4096)
        for (parte in INGLES) for (renglon in parte.lineSequence()) {
            val i = renglon.indexOf('\t')
            if (i > 0) m[sinEscapes(renglon.substring(0, i))] = sinEscapes(renglon.substring(i + 1))
        }
        m
    }

    internal fun traducir(es: String) = if (ingles) textos[es] ?: es else es

    private val vacios = Regex("\\{\\d\\}")

    internal fun completar(plantilla: String, datos: Array<out Any?>): String {
        if (datos.isEmpty()) return plantilla
        return vacios.replace(plantilla) { m -> datos.getOrNull(m.value[1] - '0').let { if (it == null && m.value[1] - '0' >= datos.size) m.value else it.toString() } }
    }

    // Para textos que llegan armados: se busca qué plantilla es y se traduce, dejando los datos como están
    private class Plantilla(val es: Regex, val en: String, val orden: List<Int>)
    private val plantillas by lazy {
        textos.entries.filter { (es, _) -> vacios.containsMatchIn(es) && vacios.replace(es, "").count { it.isLetter() } >= 5 }
            .sortedByDescending { it.key.length }
            .map { (es, en) ->
                val orden = vacios.findAll(es).map { it.value[1] - '0' }.toList()
                Plantilla(Regex(vacios.split(es).joinToString("(.+?)") { Regex.escape(it) }, RegexOption.DOT_MATCHES_ALL), en, orden)
            }
    }
    private val vistas = java.util.concurrent.ConcurrentHashMap<String, String>()

    internal fun frase(t: String): String {
        if (!ingles || t.isBlank()) return t
        textos[t]?.let { return it }
        return vistas.getOrPut(t) {
            if (vistas.size > 500) vistas.clear()
            for (p in plantillas) {
                val m = p.es.matchEntire(t) ?: continue
                val datos = arrayOfNulls<Any?>((p.orden.maxOrNull() ?: 0) + 1)
                p.orden.forEachIndexed { i, n -> datos[n] = m.groupValues[i + 1] }
                return@getOrPut completar(p.en, datos)
            }
            t
        }
    }
}

/** El texto en el idioma de la app. {0}, {1}… se cambian por [datos]. */
fun tr(es: String, vararg datos: Any?): String = Idioma.completar(Idioma.traducir(es), datos)

/** Para un texto en español que ya viene armado (de la sala, de una extensión o de los datos guardados). */
fun trFrase(texto: String): String = Idioma.frase(texto)

/** Un dato de la ficha como lo da la web: "Tipo: Serie", "Acción, Comedia"… Lo que no conoce queda igual. */
fun trDato(texto: String): String {
    if (!Idioma.ingles) return texto
    trFrase(texto).let { if (it != texto) return it }
    val i = texto.indexOf(": ")
    val (clave, valor) = if (i in 1..25) texto.substring(0, i) to texto.substring(i + 2) else "" to texto
    val partes = valor.split(", ").joinToString(", ") { trFrase(it.trim()) }
    return if (clave.isEmpty()) partes else trFrase(clave) + ": " + partes
}
