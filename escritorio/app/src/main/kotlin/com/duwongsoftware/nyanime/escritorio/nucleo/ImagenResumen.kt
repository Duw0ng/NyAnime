package com.duwongsoftware.nyanime.escritorio.nucleo

import com.duwongsoftware.nyanime.idioma.tr
import com.duwongsoftware.nyanime.sincro.Dias
import com.duwongsoftware.nyanime.sincro.Estadisticas
import java.awt.BasicStroke
import java.awt.Color
import java.awt.Font
import java.awt.GradientPaint
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.geom.Ellipse2D
import java.awt.geom.RoundRectangle2D
import java.awt.image.BufferedImage

/** La imagen del resumen (la del año o la de un mes), para guardar o compartir. */
object ImagenResumen {
    private const val ANCHO = 1080
    private const val ALTO = 1350
    private const val MARGEN = 72
    private val TEXTO = Color(0xECEEF2)
    private val SUAVE = Color(0xA9AFBB)
    private val TARJETA = Color(0x1C2029)

    /** [portadas]: las de los primeros animes del resumen, en orden (null si no hay). */
    fun dibujar(titulo: String, r: Estadisticas.Resumen, generos: List<String>, portadas: List<BufferedImage?>, acento: Color): BufferedImage {
        val img = BufferedImage(ANCHO, ALTO, BufferedImage.TYPE_INT_RGB) // sin transparencia: Windows no la copia bien
        val g = img.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
        g.paint = GradientPaint(0f, 0f, Color(14 + acento.red * 11 / 100, 16 + acento.green * 9 / 100, 21 + acento.blue * 9 / 100), 500f, 760f, Color(0x0E1015))
        g.fillRect(0, 0, ANCHO, ALTO)
        g.stroke = BasicStroke(3f)
        g.color = Color(acento.red, acento.green, acento.blue, 38)
        for (radio in listOf(170, 250, 330)) g.draw(Ellipse2D.Float(ANCHO - 90f - radio, 90f - radio, radio * 2f, radio * 2f))

        g.texto(titulo, MARGEN, 128, 40, SUAVE, true)
        val horas = r.ms / 3_600_000
        val numero = if (horas > 0) "$horas" else "${r.ms / 60_000}"
        g.texto(numero, MARGEN - 6, 318, 200, acento, true)
        val x = MARGEN + g.fontMetrics.stringWidth(numero) + 22
        g.texto(if (horas > 0) (if (horas == 1L) tr("hora") else tr("horas")) else tr("minutos"), x, 262, 54, TEXTO, true)
        g.texto("de anime", x, 316, 40, SUAVE)

        val cajas = listOf(
            "${r.episodios}" to (if (r.episodios == 1) tr("episodio") else tr("episodios")),
            "${r.animes.size}" to (if (r.animes.size == 1) "anime" else "animes"),
            "${r.racha}" to (if (r.racha == 1) tr("día seguido") else tr("días seguidos"))
        )
        val ancho = (ANCHO - MARGEN * 2 - 48) / 3
        cajas.forEachIndexed { i, (n, que) ->
            val cx = MARGEN + i * (ancho + 24)
            g.color = TARJETA
            g.fill(RoundRectangle2D.Float(cx.toFloat(), 372f, ancho.toFloat(), 156f, 36f, 36f))
            g.texto(n, cx + 28, 452, 64, TEXTO, true)
            g.texto(que, cx + 28, 498, 30, SUAVE)
        }

        g.texto(tr("Lo que más viste"), MARGEN, 606, 38, TEXTO, true)
        val mas = r.animes.take(5)
        val mayor = mas.firstOrNull()?.ms?.coerceAtLeast(1) ?: 1
        mas.forEachIndexed { i, a ->
            val y = 636 + i * 106
            val marco = RoundRectangle2D.Float(MARGEN.toFloat(), y.toFloat(), 66f, 92f, 16f, 16f)
            g.color = TARJETA
            g.fill(marco)
            portadas.getOrNull(i)?.let { p ->
                val antes = g.clip
                g.clip(marco)
                val escala = maxOf(66.0 / p.width, 92.0 / p.height)
                val w = (p.width * escala).toInt() + 1
                val h = (p.height * escala).toInt() + 1
                g.drawImage(p, MARGEN + (66 - w) / 2, y + (92 - h) / 2, w, h, null)
                g.clip = antes
            }
            val tiempo = Estadisticas.tiempo(a.ms)
            val derecha = ANCHO - MARGEN
            g.font = fuente(30, true)
            val anchoTiempo = g.fontMetrics.stringWidth(tiempo)
            g.texto(tiempo, derecha - anchoTiempo, y + 42, 30, acento, true)
            g.texto(g.cortar(a.titulo, derecha - anchoTiempo - 30 - (MARGEN + 92), 32, true), MARGEN + 92, y + 42, 32, TEXTO, true)
            g.color = TARJETA
            g.fill(RoundRectangle2D.Float(MARGEN + 92f, y + 62f, (derecha - MARGEN - 92).toFloat(), 12f, 12f, 12f))
            g.color = acento
            g.fill(RoundRectangle2D.Float(MARGEN + 92f, y + 62f, ((derecha - MARGEN - 92) * (a.ms.toFloat() / mayor)).coerceAtLeast(12f), 12f, 12f, 12f))
        }

        val datos = ArrayList<String>()
        if (generos.isNotEmpty()) datos += tr("Tus géneros: ") + generos.take(3).joinToString(", ")
        r.mejorDia?.let { (d, t) -> datos += tr("Tu día con más anime: {0}, {1}", Dias.texto(d), Estadisticas.tiempo(t)) }
        datos.forEachIndexed { i, t -> g.texto(g.cortar(t, ANCHO - MARGEN * 2, 30), MARGEN, 1206 + i * 44, 30, SUAVE) }
        g.font = fuente(30, true)
        g.texto("NyAnime", ANCHO - MARGEN - g.fontMetrics.stringWidth("NyAnime"), ALTO - 40, 30, acento, true)
        g.dispose()
        return img
    }

    private fun fuente(tam: Int, negrita: Boolean) = Font("Segoe UI", if (negrita) Font.BOLD else Font.PLAIN, tam)
        .let { if (it.canDisplayUpTo(tr("Año")) == -1) it else Font(Font.SANS_SERIF, it.style, tam) }

    private fun Graphics2D.texto(t: String, x: Int, y: Int, tam: Int, color: Color, negrita: Boolean = false) {
        font = fuenteDe(t, tam, negrita)
        this.color = color
        drawString(t, x, y)
    }

    /** Con títulos en japonés se usa la fuente general, que los tiene. */
    private fun fuenteDe(t: String, tam: Int, negrita: Boolean) =
        fuente(tam, negrita).let { if (it.canDisplayUpTo(t) == -1) it else Font(Font.SANS_SERIF, it.style, tam) }

    private fun Graphics2D.cortar(t: String, ancho: Int, tam: Int, negrita: Boolean = false): String {
        val m = getFontMetrics(fuenteDe(t, tam, negrita))
        if (m.stringWidth(t) <= ancho) return t
        var n = t.length
        while (n > 1 && m.stringWidth(t.take(n).trimEnd() + "…") > ancho) n--
        return t.take(n).trimEnd() + "…"
    }
}
