package com.duwongsoftware.nyanime.sugerir

import java.text.Normalizer

/**
 * Reconoce el mismo anime en dos webs distintas por el título. Cada web escribe las temporadas a su manera
 * ("X 2nd Season", "X Segunda Temporada", "X II", "X 2"), y confundir una temporada con otra sería peor que no encontrarlo:
 * por eso la temporada y la parte se comparan aparte y tienen que ser iguales.
 */
object Titulos {
    data class Clave(val base: String, val temporada: Int, val parte: Int) {
        /** Los números que quedan en el título ("Mob Psycho 100", "86") también tienen que coincidir. */
        val numeros: List<String> = Regex("\\d+").findAll(base).map { it.value }.toList()
        val junto: String = base.replace(" ", "")
        /** "X" y "X OVA" se escriben casi igual y no son lo mismo. */
        val clase: Set<String> = base.split(" ").mapNotNull { CLASES[it] }.toSet()
        val pares: Set<String> = if (junto.length < 2) setOf(junto) else junto.windowed(2).toSet()
    }

    private val ORDINALES = mapOf("primera" to 1, "segunda" to 2, "tercera" to 3, "cuarta" to 4, "quinta" to 5, "sexta" to 6, "septima" to 7,
        "first" to 1, "second" to 2, "third" to 3, "fourth" to 4, "fifth" to 5, "sixth" to 6)
    private val CLASES = mapOf("ova" to "ova", "ovas" to "ova", "oad" to "ova", "movie" to "pelicula", "pelicula" to "pelicula", "film" to "pelicula",
        "gekijouban" to "pelicula", "special" to "especial", "specials" to "especial", "especial" to "especial", "especiales" to "especial")
    private val ROMANOS = mapOf("ii" to 2, "iii" to 3, "iv" to 4, "vi" to 6, "vii" to 7)
    /** Aclaraciones de la web que no son parte del nombre. */
    private val SOBRAN = setOf("tv", "sub", "subtitulado", "espanol", "latino", "castellano", "online", "hd", "doblaje")

    private fun numero(p: String): Int? = ORDINALES[p] ?: Regex("(\\d{1,2})(st|nd|rd|th|ra|da|ta|a)?").matchEntire(p)?.groupValues?.get(1)?.toInt()

    fun palabras(titulo: String): List<String> = Normalizer.normalize(titulo.lowercase().replace('×', 'x'), Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")
        .replace(Regex("['’`]"), "").split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotBlank() }

    fun clave(titulo: String): Clave {
        val p = palabras(titulo).filter { it !in SOBRAN }.toMutableList()
        var temporada = 1
        var parte = 1
        /** Saca "season 2" o "2nd season" (la palabra y el número que tiene al lado). */
        fun sacar(nombres: Set<String>): Int? {
            for (i in p.indices) {
                if (p[i] !in nombres) continue
                val despues = p.getOrNull(i + 1)?.takeIf { it.all(Char::isDigit) || it in ROMANOS }?.let { ROMANOS[it] ?: numero(it) }
                if (despues != null) { p.removeAt(i + 1); p.removeAt(i); return despues }
                val antes = p.getOrNull(i - 1)?.let { numero(it) }
                if (antes != null && i - 1 > 0) { p.removeAt(i); p.removeAt(i - 1); return antes }
            }
            return null
        }
        sacar(setOf("part", "parte", "cour"))?.let { parte = it }
        val conPalabra = sacar(setOf("season", "temporada"))
        if (conPalabra != null) temporada = conPalabra
        else if (p.size > 1) {
            val u = p.last()
            val n = ROMANOS[u] ?: Regex("s?([2-9])").matchEntire(u)?.groupValues?.get(1)?.toInt()
            if (n != null) { temporada = n; p.removeAt(p.lastIndex) }
        }
        return Clave(p.joinToString(" "), temporada, parte)
    }

    /** De una lista ordenada, deja uno solo de los que se llaman igual o casi (el mismo anime visto en varias webs). */
    fun <T> sinRepetir(lista: List<T>, titulo: (T) -> String): List<T> {
        val vistos = ArrayList<Clave>()
        return lista.filter { x ->
            val c = clave(titulo(x))
            // "Ito Junji" y "Itou Junji" también son el mismo
            (vistos.none { mismo(it, c) }).also { nuevo -> if (nuevo) vistos += c }
        }
    }

    fun mismo(a: Clave, b: Clave): Boolean {
        if (a.junto.isEmpty() || a.temporada != b.temporada || a.parte != b.parte) return false
        if (a.junto == b.junto) return true
        if (a.numeros != b.numeros || a.clase != b.clase || minOf(a.junto.length, b.junto.length) < 8) return false
        // Diferencias chicas de escritura ("Shippuuden" / "Shippuden")
        return 2.0 * a.pares.count { it in b.pares } / (a.pares.size + b.pares.size) >= 0.88 && soloEscritura(a, b)
    }

    private val PARTICULAS = setOf("no", "wo", "o", "wa", "ha", "ga", "ni", "to", "e", "the", "a", "an", "of", "de", "la", "el", "los", "las", "y", "and")
    private fun sinLargas(p: String) = p.replace("ou", "o").replace("oo", "o").replace("uu", "u")

    /** Una palabra de más ("Dragon Ball" y "Dragon Ball Z") es otro anime, aunque el resto sea igual. */
    private fun soloEscritura(a: Clave, b: Clave): Boolean {
        val x = a.base.split(" ").filter { it !in PARTICULAS }.map(::sinLargas).toMutableList()
        val y = b.base.split(" ").filter { it !in PARTICULAS }.map(::sinLargas).toMutableList()
        for (p in x.toList()) if (y.remove(p)) x.remove(p)
        val r = x.joinToString("")
        val t = y.joinToString("")
        return r == t || distancia(r, t) <= maxOf(r.length, t.length) * 0.3
    }

    private fun distancia(a: String, b: String): Int {
        var fila = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val nueva = IntArray(b.length + 1)
            nueva[0] = i
            for (j in 1..b.length) nueva[j] = minOf(fila[j] + 1, nueva[j - 1] + 1, fila[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
            fila = nueva
        }
        return fila[b.length]
    }
}

/** Encuentra algo guardado por el título de su anime. Con cientos de cosas alcanza: solo compara las que empiezan parecido. */
class PorTitulo<T>(cosas: List<Pair<String, T>>) {
    private val grupos = cosas.map { Titulos.clave(it.first) to it.second }.filter { it.first.junto.isNotEmpty() }.groupBy { it.first.junto.take(3) }

    /** [titulos]: los nombres del mismo anime (japonés, inglés). */
    fun buscar(vararg titulos: String): T? {
        for (t in titulos) {
            val c = Titulos.clave(t)
            val g = grupos[c.junto.take(3)] ?: continue
            (g.firstOrNull { it.first == c } ?: g.firstOrNull { Titulos.mismo(it.first, c) })?.let { return it.second }
        }
        return null
    }

    companion object {
        /** Qué escribir en el buscador de una web: las primeras palabras, sin la temporada ni los signos. */
        fun consulta(titulo: String): String = Titulos.clave(titulo).base.split(" ").take(4).joinToString(" ")
    }
}
