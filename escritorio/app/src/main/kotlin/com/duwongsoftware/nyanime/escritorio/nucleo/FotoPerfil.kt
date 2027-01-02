package com.duwongsoftware.nyanime.escritorio.nucleo

import com.duwongsoftware.nyanime.idioma.tr
import com.duwongsoftware.nyanime.salas.CuentaSala
import com.duwongsoftware.nyanime.salas.ErrorCuenta
import com.duwongsoftware.nyanime.salas.orientacionJpeg
import java.awt.Color
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageWriteParam

/** Prepara la foto de perfil de las salas: recorta el centro, la endereza y la achica. */
object FotoPerfil {
    fun preparar(archivo: File): ByteArray {
        if (archivo.length() > 60_000_000) throw ErrorCuenta(tr("La imagen es demasiado pesada"))
        val datos = runCatching { archivo.readBytes() }.getOrNull() ?: throw ErrorCuenta(tr("No se pudo abrir esa imagen"))
        val img = runCatching { ImageIO.read(ByteArrayInputStream(datos)) }.getOrNull() ?: throw ErrorCuenta(tr("No se pudo abrir esa imagen. Probá con un JPG o un PNG."))
        val final = CuentaSala.LADO_FOTO
        var lado = minOf(img.width, img.height)
        var actual: BufferedImage = img.getSubimage((img.width - lado) / 2, (img.height - lado) / 2, lado, lado)
        // De a mitades: achicar de golpe una foto grande la deja con dientes
        do {
            lado = if (lado / 2 >= final) lado / 2 else final
            actual = achicar(actual, lado)
        } while (lado != final)
        return jpeg(enderezar(actual, orientacionJpeg(datos)))
    }

    private fun achicar(img: BufferedImage, lado: Int) = BufferedImage(lado, lado, BufferedImage.TYPE_INT_RGB).also { r ->
        val g = r.createGraphics()
        g.color = Color(0x1B2332) // debajo de las imágenes transparentes: el JPEG no guarda transparencia
        g.fillRect(0, 0, lado, lado)
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
        g.drawImage(img, 0, 0, lado, lado, null)
        g.dispose()
    }

    private fun enderezar(img: BufferedImage, orientacion: Int): BufferedImage {
        if (orientacion == 1) return img
        val u = img.width - 1
        return BufferedImage(img.width, img.width, BufferedImage.TYPE_INT_RGB).also { r ->
            for (y in 0..u) for (x in 0..u) r.setRGB(x, y, when (orientacion) {
                2 -> img.getRGB(u - x, y)
                3 -> img.getRGB(u - x, u - y)
                4 -> img.getRGB(x, u - y)
                5 -> img.getRGB(y, x)
                6 -> img.getRGB(y, u - x)
                7 -> img.getRGB(u - y, u - x)
                else -> img.getRGB(u - y, x)
            })
        }
    }

    private fun jpeg(img: BufferedImage): ByteArray {
        val escritor = ImageIO.getImageWritersByFormatName("jpeg").next()
        val salida = ByteArrayOutputStream()
        try {
            ImageIO.createImageOutputStream(salida).use { s ->
                escritor.output = s
                val p = escritor.defaultWriteParam.apply { compressionMode = ImageWriteParam.MODE_EXPLICIT; compressionQuality = 0.86f }
                escritor.write(null, IIOImage(img, null, null), p)
            }
        } finally {
            escritor.dispose()
        }
        return salida.toByteArray()
    }
}
