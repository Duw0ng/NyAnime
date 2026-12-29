package com.duwongsoftware.nyanime.escritorio.nucleo

import com.duwongsoftware.nyanime.idioma.tr
import java.awt.Rectangle

/** Cuentas sueltas del reproductor (velocidad y lugar de la ventana chica), sin pantalla. */
object ReglasReproductor {
    val VELOCIDADES = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f)

    /** La velocidad de al lado (+1 más rápido, -1 más lento). */
    fun otraVelocidad(actual: Float, sentido: Int): Float {
        val i = VELOCIDADES.indices.minByOrNull { kotlin.math.abs(VELOCIDADES[it] - actual) }!!
        return VELOCIDADES[(i + sentido).coerceIn(VELOCIDADES.indices)]
    }

    fun textoVelocidad(v: Float): String = (if (v % 1f == 0f) v.toInt().toString() else v.toString().replace('.', ',')) + "x"

    const val ANCHO_MINIMO = 280
    private const val ANCHO_INICIAL = 480
    private const val MARGEN = 24

    /**
     * Dónde va la ventana chica: donde quedó la última vez, si ese monitor sigue conectado; si no, abajo a la derecha.
     * [pantallas]: el espacio libre de cada monitor (sin la barra de tareas); el primero es el de la app.
     * [forma]: ancho dividido alto del video.
     */
    fun lugar(pantallas: List<Rectangle>, guardado: Rectangle?, forma: Float): Rectangle {
        val donde = guardado?.let { g -> pantallas.firstOrNull { it.contains(g.centerX, g.centerY) } }
        val p = donde ?: pantallas.first()
        val ancho = (guardado?.width?.takeIf { it > 0 } ?: ANCHO_INICIAL).coerceIn(ANCHO_MINIMO, (p.width * 0.8).toInt().coerceAtLeast(ANCHO_MINIMO))
        val alto = alto(ancho, forma)
        if (donde == null) return Rectangle(p.x + p.width - ancho - MARGEN, p.y + p.height - alto - MARGEN, ancho, alto)
        return Rectangle(guardado.x, guardado.y, ancho, alto)
    }

    fun alto(ancho: Int, forma: Float): Int = (ancho / forma.coerceIn(1f, 3f)).toInt()

    /** Los nombres que da VLC ("Track 1 - [Spanish]", "Disable"), en español. */
    fun nombrePista(id: Int, nombre: String?): String =
        if (id < 0) tr("Desactivados") else nombre.orEmpty().replace(Regex("^Track\\b"), tr("Pista")).ifBlank { tr("Pista {0}", id) }
}
