package com.duwongsoftware.nyanime.escritorio.ui

import com.duwongsoftware.nyanime.idioma.tr
import android.util.Log
import com.sun.jna.Pointer
import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.WinDef
import java.awt.BasicStroke
import java.awt.Color
import java.awt.Cursor
import java.awt.Dimension
import java.awt.Graphics
import java.awt.Graphics2D
import java.awt.Point
import java.awt.RenderingHints
import java.awt.Toolkit
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import java.awt.image.BufferedImage
import javax.swing.JComponent
import javax.swing.JWindow

/** La ventana chica traslúcida y que deja pasar los clicks a lo que tiene atrás. */
internal object VentanaAtravesable {
    private const val TAG = "VentanaChica"
    private const val ESTILO_EXTRA = -20 // GWL_EXSTYLE
    private const val PASAR_CLICKS = 0x20 // WS_EX_TRANSPARENT

    /** Solo Windows sabe hacer que los clicks sigan de largo. */
    val sePuede = System.getProperty("os.name").orEmpty().startsWith("Windows")

    /**
     * [opacidad]: de 0 a 1. Para que Windows deje pasar los clicks la ventana tiene que ser aunque sea un poquito
     * traslúcida, así que con [atravesar] nunca llega a 1.
     */
    fun aplicar(ventana: androidx.compose.ui.awt.ComposeWindow, opacidad: Float, atravesar: Boolean) {
        try {
            if (!atravesar) pasarClicks(ventana, false)
            ventana.opacity = opacidad.coerceIn(0.1f, if (atravesar) 0.99f else 1f)
            if (atravesar) pasarClicks(ventana, true)
        } catch (e: Throwable) {
            Log.w(TAG, "No se pudo cambiar la transparencia", e)
        }
    }

    private fun pasarClicks(ventana: androidx.compose.ui.awt.ComposeWindow, si: Boolean) {
        if (!sePuede) return
        val w = WinDef.HWND(Pointer(ventana.windowHandle))
        val antes = User32.INSTANCE.GetWindowLong(w, ESTILO_EXTRA)
        val nuevo = if (si) antes or PASAR_CLICKS else antes and PASAR_CLICKS.inv()
        if (nuevo != antes) User32.INSTANCE.SetWindowLong(w, ESTILO_EXTRA, nuevo)
    }
}

/** Un cursor sin dibujo, para esconder el mouse mientras se mira. */
internal val CURSOR_INVISIBLE: Cursor by lazy {
    runCatching { Toolkit.getDefaultToolkit().createCustomCursor(BufferedImage(32, 32, BufferedImage.TYPE_INT_ARGB), Point(0, 0), "invisible") }
        .getOrDefault(Cursor.getDefaultCursor())
}

/**
 * El candado que queda en la esquina mientras los clicks atraviesan la ventana chica: como a ella no se la puede tocar,
 * es una ventanita aparte.
 */
internal class CandadoFlotante(private val color: Color, alTocar: () -> Unit) : JWindow() {
    init {
        isAlwaysOnTop = true
        focusableWindowState = false
        contentPane = object : JComponent() {
            override fun getPreferredSize() = Dimension(LADO, LADO)
            override fun paintComponent(g: Graphics) = dibujar(g as Graphics2D, color)
        }.apply {
            toolTipText = tr("Volver a tocar la ventana")
            cursor = Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
            addMouseListener(object : MouseAdapter() { override fun mousePressed(e: MouseEvent) = alTocar() })
        }
        pack()
        runCatching { opacity = 0.8f }
    }

    fun seguir(v: java.awt.Window) {
        val x = v.x + v.width - LADO - 6
        val y = v.y + 6
        if (x != this.x || y != this.y) setLocation(x, y)
    }

    companion object {
        const val LADO = 34

        fun dibujar(g: Graphics2D, color: Color) {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE)
            g.color = Color(0x20242D)
            g.fillRect(0, 0, LADO, LADO)
            g.color = color
            g.stroke = BasicStroke(2.4f)
            g.drawArc(12, 7, 10, 12, 0, 180)
            g.drawLine(12, 13, 12, 16)
            g.drawLine(22, 13, 22, 16)
            g.fillRoundRect(9, 15, 16, 12, 4, 4)
            g.color = Color(0x20242D)
            g.fillOval(15, 19, 4, 4)
        }
    }
}
