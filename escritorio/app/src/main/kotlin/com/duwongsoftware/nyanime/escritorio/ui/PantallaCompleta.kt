package com.duwongsoftware.nyanime.escritorio.ui

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.awt.ComposeWindow

val LocalVentanaAwt = staticCompositionLocalOf<ComposeWindow?> { null }

/**
 * Pantalla completa del reproductor.
 *
 * WindowPlacement.Fullscreen sobre la ventana normal (con barra de título) en Windows solo la maximiza:
 * queda la barra de título y la de tareas. Por eso el video se pasa a una ventana aparte SIN bordes que
 * entra en pantalla completa exclusiva del monitor (ver PantallaReproductor). Acá se guarda esa ventana
 * mientras está abierta (la usa el modo desarrollo para sacar capturas).
 */
object PantallaCompleta {
    @Volatile
    var ventana: ComposeWindow? = null
}

/**
 * Atajos de teclado del reproductor. Se atienden a nivel de ventana (en la normal y en la de pantalla
 * completa) para que anden aunque el foco esté en otro lado (un botón, la barra de tiempo...).
 */
object AtajosTeclado {
    @Volatile
    var manejador: ((androidx.compose.ui.input.key.KeyEvent) -> Boolean)? = null

    /** true mientras se escribe en un campo de texto del reproductor (el chat de la sala): ahí las teclas son para escribir. */
    @Volatile
    var escribiendo = false

    fun atender(e: androidx.compose.ui.input.key.KeyEvent): Boolean = if (escribiendo) false else manejador?.invoke(e) ?: false
}
