package com.duwongsoftware.nyanime.escritorio.nucleo

import com.duwongsoftware.nyanime.idioma.tr
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer

/**
 * Corta un .mp4 hecho por VLC justo donde se quiere, sin volver a comprimirlo: copia las partes que hacen falta y arma el
 * índice de nuevo. La imagen solo se puede copiar desde un cuadro completo, así que si empieza un poco antes se anota
 * en el archivo desde dónde mostrarla.
 */
internal object RecorteMp4 {
    private class Caja(val tipo: String, val desde: Int, val hasta: Int)

    private class Pista(
        val trak: ByteArray,
        val esVideo: Boolean,
        /** Unidades por segundo de esta pista. */
        val escala: Long,
        /** Cuándo empieza la pista en el video, en segundos. */
        val inicio: Double,
        val duraciones: LongArray, val tamanos: IntArray, val lugares: LongArray, val completos: BooleanArray
    ) {
        /** Cuándo empieza cada muestra, en unidades de la pista. */
        val tiempos = LongArray(duraciones.size + 1).also { t -> for (i in duraciones.indices) t[i + 1] = t[i] + duraciones[i] }
        val dura get() = tiempos.last().toDouble() / escala
        fun segundo(i: Int) = inicio + tiempos[i].toDouble() / escala
    }

    private fun ByteArray.entero(p: Int) = ByteBuffer.wrap(this).getInt(p).toLong() and 0xFFFFFFFFL
    private fun ByteArray.largo(p: Int) = ByteBuffer.wrap(this).getLong(p)

    private fun cajas(b: ByteArray, desde: Int, hasta: Int): List<Caja> {
        val r = ArrayList<Caja>()
        var p = desde
        while (p + 8 <= hasta) {
            val n = b.entero(p)
            if (n < 8 || p + n > hasta) break
            r += Caja(String(b, p + 4, 4, Charsets.ISO_8859_1), p, (p + n).toInt())
            p += n.toInt()
        }
        return r
    }

    private fun ByteArray.dentro(vararg camino: String): Caja? {
        var c: Caja? = Caja("", -8, size)
        for (t in camino) c = c?.let { x -> cajas(this, x.desde + 8, x.hasta).firstOrNull { it.tipo == t } }
        return c
    }

    private fun mal(): Nothing = throw IOException(tr("VLC no pudo pasar el video"))

    private fun leerPista(t: ByteArray, escalaVideo: Long): Pista? {
        val hdlr = t.dentro("mdia", "hdlr") ?: return null
        val clase = String(t, hdlr.desde + 16, 4, Charsets.ISO_8859_1)
        if (clase != "vide" && clase != "soun") return null
        val mdhd = t.dentro("mdia", "mdhd") ?: mal()
        val escala = t.entero(mdhd.desde + (if (t[mdhd.desde + 8].toInt() == 1) 28 else 20))
        fun tabla(n: String) = t.dentro("mdia", "minf", "stbl", n)

        val stts = tabla("stts") ?: mal()
        val stsz = tabla("stsz") ?: mal()
        val n = t.entero(stsz.desde + 16).toInt()
        if (n == 0) return null
        val parejo = t.entero(stsz.desde + 12).toInt()
        val tamanos = IntArray(n) { if (parejo > 0) parejo else t.entero(stsz.desde + 20 + it * 4).toInt() }
        val duraciones = LongArray(n)
        var k = 0
        for (e in 0 until t.entero(stts.desde + 12).toInt()) {
            val cuantas = t.entero(stts.desde + 16 + e * 8).toInt()
            val d = t.entero(stts.desde + 20 + e * 8)
            repeat(cuantas) { if (k < n) duraciones[k++] = d }
        }
        val stco = tabla("stco")
        val co64 = tabla("co64")
        val lugaresTrozo = when {
            stco != null -> LongArray(t.entero(stco.desde + 12).toInt()) { t.entero(stco.desde + 16 + it * 4) }
            co64 != null -> LongArray(t.entero(co64.desde + 12).toInt()) { t.largo(co64.desde + 16 + it * 8) }
            else -> mal()
        }
        val stsc = tabla("stsc") ?: mal()
        val grupos = t.entero(stsc.desde + 12).toInt()
        val lugares = LongArray(n)
        var s = 0
        for (g in 0 until grupos) {
            val p = stsc.desde + 16 + g * 12
            val hasta = if (g + 1 < grupos) t.entero(p + 12).toInt() - 1 else lugaresTrozo.size
            for (trozo in t.entero(p).toInt()..hasta) {
                var lugar = lugaresTrozo[trozo - 1]
                repeat(t.entero(p + 4).toInt()) { if (s < n) { lugares[s] = lugar; lugar += tamanos[s]; s++ } }
            }
        }
        if (s < n) mal()
        val stss = tabla("stss")
        val completos = BooleanArray(n) { stss == null }
        if (stss != null) for (i in 0 until t.entero(stss.desde + 12).toInt()) {
            val c = t.entero(stss.desde + 16 + i * 4).toInt() - 1
            if (c in 0 until n) completos[c] = true
        }
        completos[0] = true // siempre lo es, pero a veces VLC no lo anota

        // Cuánto espera la pista antes de arrancar (o cuánto se saltea del principio)
        var inicio = 0.0
        t.dentro("edts", "elst")?.let { e ->
            val larga = t[e.desde + 8].toInt() == 1
            var p = e.desde + 16
            for (i in 0 until t.entero(e.desde + 12).toInt()) {
                val dur = if (larga) t.largo(p) else t.entero(p)
                val medio = if (larga) t.largo(p + 8) else ByteBuffer.wrap(t).getInt(p + 4).toLong()
                if (medio < 0) inicio += dur.toDouble() / escalaVideo else { inicio -= medio.toDouble() / escala; break }
                p += if (larga) 20 else 12
            }
        }
        // VLC a veces pega los dos primeros cuadros: se vuelven a separar (si no, algunos reproductores se saltean el principio)
        if (n > 2 && duraciones[0] * 1000 < escala && duraciones[1] * 1000 > escala) {
            inicio -= (duraciones[1] - duraciones[0]).toDouble() / escala
            duraciones[0] = duraciones[1]
        }
        return Pista(t, clase == "vide", escala, inicio, duraciones, tamanos, lugares, completos)
    }

    /**
     * Guarda en [salida] lo de [entrada] que dura [duraMs]. [desdeMs] es desde dónde, contando desde el primer cuadro;
     * null: lo del final.
     */
    fun cortar(entrada: File, salida: File, desdeMs: Long?, duraMs: Long) {
        if (!entrada.exists()) throw IOException(tr("VLC no pudo abrir el video"))
        RandomAccessFile(entrada, "r").use { r ->
            var ftyp: ByteArray? = null
            var moov: ByteArray? = null
            var p = 0L
            while (p + 8 <= r.length()) {
                r.seek(p)
                var largo = r.readInt().toLong() and 0xFFFFFFFFL
                val tipo = ByteArray(4).also { r.readFully(it) }.toString(Charsets.ISO_8859_1)
                if (largo == 1L) largo = r.readLong()
                if (largo < 8) break
                if (tipo == "ftyp" || tipo == "moov") {
                    if (largo > 50_000_000 || p + largo > r.length()) mal()
                    r.seek(p)
                    val b = ByteArray(largo.toInt()).also { r.readFully(it) }
                    if (tipo == "ftyp") ftyp = b else moov = b.copyOfRange(8, b.size)
                }
                p += largo
            }
            val m = moov ?: mal()
            val mvhd = m.dentro("mvhd") ?: mal()
            val escala = m.entero(mvhd.desde + (if (m[mvhd.desde + 8].toInt() == 1) 28 else 20))
            val pistas = cajas(m, 0, m.size).filter { it.tipo == "trak" }.mapNotNull { leerPista(m.copyOfRange(it.desde + 8, it.hasta), escala) }
            val video = pistas.firstOrNull { it.esVideo } ?: throw IOException(tr("VLC no pudo pasar la imagen"))
            val finVideo = video.inicio + video.dura
            val dura = duraMs / 1000.0
            val a = if (desdeMs != null) video.inicio + desdeMs / 1000.0 else maxOf(video.inicio, finVideo - dura)
            val b = minOf(a + dura, finVideo)
            // Con algunos videos (AV1) VLC pierde el tiempo de cada cuadro y la imagen queda toda junta
            if (b - a < minOf(dura, 1.0) * 0.8 || video.dura < dura * 0.5) throw ImagenRota()
            escribir(r, salida, ftyp, m.copyOfRange(mvhd.desde, mvhd.hasta), escala, listOfNotNull(video, pistas.firstOrNull { !it.esVideo }), a, b)
        }
    }

    class ImagenRota : IOException(tr("VLC no puede recortar este video"))

    private class Corte(val p: Pista, val primera: Int, val ultima: Int) {
        /** Grupos de muestras de medio segundo, para que la imagen y el sonido queden cerca en el archivo. */
        val trozos = ArrayList<IntRange>().apply {
            var i = primera
            while (i <= ultima) {
                var j = i
                while (j < ultima && p.tiempos[j + 1] - p.tiempos[i] < p.escala / 2) j++
                add(i..j)
                i = j + 1
            }
        }
        val lugares = LongArray(trozos.size)
    }

    private fun escribir(r: RandomAccessFile, salida: File, ftyp: ByteArray?, mvhd: ByteArray, escala: Long, pistas: List<Pista>, a: Double, b: Double) {
        val cortes = pistas.mapNotNull { p ->
            val n = p.tamanos.size
            var i = (0 until n).lastOrNull { p.completos[it] && p.segundo(it) <= a + 0.001 } ?: 0
            var j = (n - 1 downTo 0).firstOrNull { p.segundo(it) < b - 0.001 } ?: return@mapNotNull null
            if (j < i) { i = j; j = i }
            Corte(p, i, j)
        }
        // Primero los lugares y después el índice: su tamaño no depende de los números
        var lugar = 0L
        val orden = cortes.flatMap { c -> c.trozos.indices.map { c to it } }.sortedBy { (c, k) -> c.p.segundo(c.trozos[k].first) }
        fun ubicar(base: Long) {
            lugar = base
            for ((c, k) in orden) { c.lugares[k] = lugar; for (s in c.trozos[k]) lugar += c.p.tamanos[s] }
        }
        ubicar(0)
        val total = lugar
        if (total > 1_500_000_000) throw IOException(tr("El clip es demasiado grande"))
        val cabeza = ftyp ?: caja("ftyp") { writeBytes("isom"); writeInt(512); writeBytes("isomavc1mp42") }
        val base = cabeza.size + indice(mvhd, escala, cortes, a, b).size + 8L
        ubicar(base)
        DataOutputStream(salida.outputStream().buffered(1 shl 16)).use { o ->
            o.write(cabeza)
            o.write(indice(mvhd, escala, cortes, a, b))
            o.writeInt((total + 8).toInt())
            o.writeBytes("mdat")
            for ((c, k) in orden) for (s in c.trozos[k]) {
                val datos = ByteArray(c.p.tamanos[s])
                r.seek(c.p.lugares[s])
                r.readFully(datos)
                o.write(datos)
            }
        }
    }

    private fun caja(tipo: String, contenido: DataOutputStream.() -> Unit): ByteArray {
        val dentro = ByteArrayOutputStream()
        DataOutputStream(dentro).contenido()
        val r = ByteArrayOutputStream()
        DataOutputStream(r).apply { writeInt(dentro.size() + 8); writeBytes(tipo); dentro.writeTo(this) }
        return r.toByteArray()
    }

    /** Cambia la duración escrita en una caja; [corta] y [larga]: dónde está según la versión de la caja. */
    private fun conDuracion(b: ByteArray, corta: Int, larga: Int, dura: Long) = b.copyOf().also {
        if (it[8].toInt() == 1) ByteBuffer.wrap(it).putLong(larga, dura) else ByteBuffer.wrap(it).putInt(corta, dura.toInt())
    }

    private fun indice(mvhd: ByteArray, escala: Long, cortes: List<Corte>, a: Double, b: Double): ByteArray = caja("moov") {
        val dura = ((b - a) * escala).toLong()
        write(conDuracion(mvhd, 24, 32, dura))
        for (c in cortes) {
            val p = c.p
            val t = p.trak
            fun copia(vararg camino: String) = t.dentro(*camino)?.let { t.copyOfRange(it.desde, it.hasta) }
            write(caja("trak") {
                write(conDuracion(copia("tkhd") ?: mal(), 28, 36, dura))
                write(caja("edts") {
                    write(caja("elst") {
                        val falta = p.segundo(c.primera) - a
                        writeInt(0)
                        writeInt(if (falta > 0.002) 2 else 1)
                        if (falta > 0.002) { writeInt((falta * escala).toInt()); writeInt(-1); writeInt(0x10000) }
                        writeInt(if (falta > 0.002) (dura - (falta * escala).toLong()).coerceAtLeast(1).toInt() else dura.toInt())
                        writeInt(if (falta > 0.002) 0 else (-falta * p.escala).toInt().coerceAtLeast(0))
                        writeInt(0x10000)
                    })
                })
                write(caja("mdia") {
                    write(conDuracion(copia("mdia", "mdhd") ?: mal(), 24, 32, p.tiempos[c.ultima + 1] - p.tiempos[c.primera]))
                    write(copia("mdia", "hdlr") ?: mal())
                    write(caja("minf") {
                        copia("mdia", "minf", if (p.esVideo) "vmhd" else "smhd")?.let { write(it) }
                        copia("mdia", "minf", "dinf")?.let { write(it) }
                        write(caja("stbl") {
                            write(copia("mdia", "minf", "stbl", "stsd") ?: mal())
                            write(caja("stts") {
                                val filas = ArrayList<LongArray>()
                                for (s in c.primera..c.ultima) if (filas.lastOrNull()?.get(1) == p.duraciones[s]) filas.last()[0]++ else filas += longArrayOf(1, p.duraciones[s])
                                writeInt(0); writeInt(filas.size)
                                filas.forEach { writeInt(it[0].toInt()); writeInt(it[1].toInt()) }
                            })
                            if (p.esVideo) write(caja("stss") {
                                val l = (c.primera..c.ultima).filter { p.completos[it] }
                                writeInt(0); writeInt(l.size)
                                l.forEach { writeInt(it - c.primera + 1) }
                            })
                            write(caja("stsc") {
                                writeInt(0); writeInt(c.trozos.size)
                                c.trozos.forEachIndexed { i, x -> writeInt(i + 1); writeInt(x.last - x.first + 1); writeInt(1) }
                            })
                            write(caja("stsz") {
                                writeInt(0); writeInt(0); writeInt(c.ultima - c.primera + 1)
                                for (s in c.primera..c.ultima) writeInt(p.tamanos[s])
                            })
                            write(caja("stco") {
                                writeInt(0); writeInt(c.lugares.size)
                                c.lugares.forEach { writeInt(it.toInt()) }
                            })
                        })
                    })
                })
            })
        }
    }
}
