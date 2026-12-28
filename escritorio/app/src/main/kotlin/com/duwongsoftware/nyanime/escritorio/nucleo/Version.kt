package com.duwongsoftware.nyanime.escritorio.nucleo

/** Compara versiones tipo "1.0.9" número por número ("1.0.10" es más nueva que "1.0.9"). */
object Version {
    private fun partes(v: String): List<Int> = Regex("\\d+").findAll(v).map { it.value.toIntOrNull() ?: 0 }.toList()

    fun esMasNueva(nueva: String, actual: String): Boolean {
        val a = partes(nueva)
        val b = partes(actual)
        if (a.isEmpty() || b.isEmpty()) return false
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }
}
