package com.duwongsoftware.nyanime.escritorio.nucleo

import kotlin.math.pow
import kotlin.math.roundToInt

/** Cuentas para los colores que elige el usuario, para que siempre se pueda leer. Los colores van como 0xRRGGBB. */
object ReglasTema {
    private fun canal(c: Int, n: Int) = (c shr n) and 255
    private fun armar(f: (Int) -> Double) = listOf(16, 8, 0).fold(0) { t, n -> t or (f(n).roundToInt().coerceIn(0, 255) shl n) }

    /** Cuánta luz tiene un color, de 0 (negro) a 1 (blanco). */
    fun luz(c: Int): Double {
        fun l(n: Int): Double { val v = canal(c, n) / 255.0; return if (v <= 0.04045) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4) }
        return 0.2126 * l(16) + 0.7152 * l(8) + 0.0722 * l(0)
    }

    /** Diferencia entre dos colores: 1 (iguales) a 21 (blanco y negro). Desde 4,5 se lee bien. */
    fun contraste(a: Int, b: Int): Double { val x = luz(a); val y = luz(b); return (maxOf(x, y) + 0.05) / (minOf(x, y) + 0.05) }

    /** [parte] de [b] mezclada en [a]. */
    fun mezclar(a: Int, b: Int, parte: Double) = armar { canal(a, it) * (1 - parte) + canal(b, it) * parte }

    /** El mismo color, aclarado si hace falta: lleva texto negro encima y se usa como texto sobre el fondo. */
    fun acento(c: Int): Int { var r = c and 0xFFFFFF; while (luz(r) < 0.25) r = mezclar(r, 0xFFFFFF, 0.04).let { if (it == r) r + 0x010101 else it }; return r }

    fun acentoOscuro(c: Int) = mezclar(c, 0, 0.24)

    /** El mismo color, oscurecido si hace falta: encima va texto claro. */
    fun fondo(c: Int): Int { var r = c and 0xFFFFFF; while (luz(r) > 0.014) r = mezclar(r, 0, 0.05); return r }

    /** Tarjetas, botones y bordes para un fondo. */
    fun superficies(fondo: Int) = Triple(mezclar(fondo, 0xFFFFFF, 0.045), mezclar(fondo, 0xFFFFFF, 0.09), mezclar(fondo, 0xFFFFFF, 0.15))

    fun texto(c: Int) = "#%06X".format(c and 0xFFFFFF)

    /** "#FF9D00" o "ff9d00"; null si no es un color. */
    fun leer(t: String?): Int? = t?.trim()?.removePrefix("#")?.takeIf { x -> x.length == 6 && x.all { it in '0'..'9' || it.lowercaseChar() in 'a'..'f' } }?.toInt(16)
}
