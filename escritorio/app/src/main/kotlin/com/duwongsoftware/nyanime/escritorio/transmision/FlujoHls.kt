package com.duwongsoftware.nyanime.escritorio.transmision

import com.duwongsoftware.nyanime.idioma.tr
import android.util.Log
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.io.SequenceInputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.util.Enumeration
import javax.crypto.Cipher
import javax.crypto.CipherInputStream
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Convierte una lista HLS (.m3u8) en UN solo video continuo para la tele.
 *
 * Muchos televisores (LG, Samsung, Sony por DLNA y el visor de webOS) no aceptan HLS y
 * responden "error 500". Pero sí reproducen un .ts (MPEG-TS) o un .mp4 fragmentado de corrido.
 * Entonces el celular baja las partes una tras otra (descifrándolas si vienen con AES-128,
 * y limpiando las que vienen disfrazadas de imagen) y se las pasa a la tele como un solo archivo.
 * Para "adelantar" se vuelve a pedir el video desde otro segundo (?t=segundos).
 */
class FlujoHls private constructor(
    val encabezados: Map<String, String>,
    val segmentos: List<Segmento>,
    val inicio: String?,          // #EXT-X-MAP (fMP4)
    val inicioRango: LongRange?,
) {
    data class Clave(val url: String, val iv: ByteArray?)
    data class Segmento(val url: String, val duracion: Double, val clave: Clave?, val secuencia: Long, val rango: LongRange?)

    val fmp4 get() = inicio != null
    val mime get() = if (fmp4) "video/mp4" else "video/mp2t"
    val extension get() = if (fmp4) "mp4" else "ts"
    val duracionMs: Long = (segmentos.sumOf { it.duracion } * 1000).toLong()

    private val claves = HashMap<String, ByteArray>()

    /** Códec de video que se detectó ("av01", "hvc1", "avc1"...), o null si no se sabe. */
    var codec: String? = null
        private set

    /**
     * true si el video viene en un formato que casi ninguna tele reproduce (AV1, HEVC, VP9):
     * entonces hay que convertirlo con VLC antes de mandarlo.
     */
    val necesitaConvertir: Boolean
        get() = codec?.lowercase()?.split(',')?.map { it.trim() }
            ?.any { c -> listOf("av01", "hvc1", "hev1", "vp09", "vp9", "dvh1", "dvhe").any { c.startsWith(it) } } ?: false

    /** true si la lista trae el audio en otra lista aparte: juntando solo las partes de video quedaría mudo. */
    var audioAparte: Boolean = false
        private set

    /** La parte de inicio (#EXT-X-MAP), si tiene. Para las descargas. */
    fun leerInicio(): ByteArray? = inicio?.let { url -> pedir(url, inicioRango).use { it.readBytes() } }

    /** Una parte entera, descifrada y limpia. Para las descargas. */
    fun leerParte(i: Int): ByteArray = abrirSegmento(segmentos[i]).use { it.readBytes() }

    /** Mira el comienzo del video (la parte de inicio del fMP4) para saber el códec. */
    internal fun detectarCodec(desdeLista: String?) {
        codec = desdeLista
        val urlInicio = inicio
        if (codec != null || urlInicio == null) return
        codec = runCatching {
            val bytes = pedir(urlInicio, inicioRango).use { it.readNBytes(64 * 1024) }
            val texto = String(bytes, Charsets.ISO_8859_1)
            listOf("av01", "hvc1", "hev1", "vp09", "dvh1", "dvhe", "avc1", "avc3").firstOrNull { texto.contains(it) }
        }.getOrNull()
    }

    /** Índice del segmento que contiene el segundo [ms], y cuántos ms antes empieza ese segmento. */
    fun indiceDesde(ms: Long): Pair<Int, Long> {
        var acumulado = 0.0
        for ((i, s) in segmentos.withIndex()) {
            if ((acumulado + s.duracion) * 1000 > ms) return i to (acumulado * 1000).toLong()
            acumulado += s.duracion
        }
        return (segmentos.size - 1).coerceAtLeast(0) to 0L
    }

    /** Todo el video desde el segmento [desde], como un solo InputStream que se va bajando de a partes. */
    fun abrir(desde: Int, alTerminar: () -> Unit = {}): InputStream {
        val partes = ArrayList<() -> InputStream>()
        inicio?.let { url -> partes += { pedir(url, inicioRango) } }
        for (i in desde until segmentos.size) partes += { abrirSegmento(segmentos[i]) }
        val iterador = partes.iterator()
        val todo = SequenceInputStream(object : Enumeration<InputStream> {
            override fun hasMoreElements() = iterador.hasNext()
            override fun nextElement(): InputStream = iterador.next().invoke()
        })
        // Avisa cuando la tele ya recibió el video completo (sirve para saber que el episodio termina)
        return object : java.io.FilterInputStream(todo) {
            private var avisado = false
            private fun fin(n: Int): Int { if (n < 0 && !avisado) { avisado = true; alTerminar() }; return n }
            override fun read(): Int = fin(super.read())
            override fun read(b: ByteArray, off: Int, len: Int): Int = fin(super.read(b, off, len))
        }
    }

    private fun abrirSegmento(s: Segmento): InputStream {
        var ultimo: Exception? = null
        repeat(3) { intento ->
            try {
                var entrada = pedir(s.url, s.rango)
                s.clave?.let { clave ->
                    val bytesClave = synchronized(claves) {
                        claves.getOrPut(clave.url) { pedir(clave.url, null).use { it.readBytes() } }
                    }
                    val iv = clave.iv ?: ByteArray(16).also { b ->
                        var n = s.secuencia
                        for (k in 15 downTo 8) { b[k] = (n and 0xFF).toByte(); n = n shr 8 }
                    }
                    val cifrado = Cipher.getInstance("AES/CBC/PKCS5Padding")
                    cifrado.init(Cipher.DECRYPT_MODE, SecretKeySpec(bytesClave, "AES"), IvParameterSpec(iv))
                    entrada = CipherInputStream(entrada, cifrado)
                }
                return if (fmp4) entrada else limpiarTs(entrada)
            } catch (e: Exception) {
                ultimo = e
                Log.w(TAG, "Parte falló (intento ${intento + 1}): ${e.message}")
            }
        }
        throw IOException(tr("No se pudo bajar una parte del video: {0}", ultimo?.message))
    }

    private fun pedir(url: String, rango: LongRange?): InputStream {
        val con = conectar(url, encabezados, rango)
        val codigo = con.responseCode
        if (codigo >= 400) { con.disconnect(); throw IOException("HTTP $codigo") }
        return con.inputStream
    }

    companion object {
        private const val TAG = "FlujoHls"

        /** Baja la lista (y la sub-lista de mejor calidad si es maestra) y arma el flujo. */
        fun preparar(url: String, encabezados: Map<String, String>): FlujoHls {
            var (texto, base) = bajarTexto(url, encabezados)
            var codecs: String? = null
            val conAudioAparte = Regex("#EXT-X-MEDIA:[^\n]*TYPE=AUDIO[^\n]*URI=").containsMatchIn(texto)
            if (texto.contains("#EXT-X-STREAM-INF")) {
                codecs = Regex("""CODECS="([^"]+)"""").find(texto)?.groupValues?.get(1)
                val variante = elegirVariante(texto, base) ?: throw IOException(tr("La lista no tiene calidades"))
                val r = bajarTexto(variante, encabezados)
                texto = r.first; base = r.second
            }
            if (!texto.trimStart().startsWith("#EXTM3U")) throw IOException(tr("El servidor no devolvió una lista HLS"))
            return interpretar(texto, base, encabezados).also {
                if (it.segmentos.isEmpty()) throw IOException(tr("La lista HLS está vacía"))
                it.audioAparte = conAudioAparte
                it.detectarCodec(codecs)
                Log.i(TAG, "HLS ${if (it.fmp4) "fMP4" else "TS"}, códec ${it.codec ?: "desconocido"}, ${it.segmentos.size} partes")
            }
        }

        private fun elegirVariante(texto: String, base: String): String? {
            val lineas = texto.lines()
            var mejor: String? = null
            var mejorBw = -1L
            for ((i, l) in lineas.withIndex()) {
                if (!l.startsWith("#EXT-X-STREAM-INF")) continue
                val bw = Regex("""(?<![-A-Z])BANDWIDTH=(\d+)""").find(l)?.groupValues?.get(1)?.toLongOrNull() ?: 0
                val enlace = lineas.drop(i + 1).firstOrNull { it.isNotBlank() && !it.startsWith("#") } ?: continue
                if (bw > mejorBw) { mejorBw = bw; mejor = resolver(base, enlace.trim()) }
            }
            return mejor
        }

        fun interpretar(texto: String, base: String, encabezados: Map<String, String>): FlujoHls {
            val segmentos = ArrayList<Segmento>()
            var secuencia = 0L
            var duracion = 0.0
            var clave: Clave? = null
            var rango: LongRange? = null
            var finRango = 0L
            var inicio: String? = null
            var inicioRango: LongRange? = null
            val uri = Regex("""URI="([^"]+)"""")
            for (cruda in texto.lines()) {
                val l = cruda.trim()
                when {
                    l.isEmpty() -> {}
                    l.startsWith("#EXT-X-MEDIA-SEQUENCE:") -> secuencia = l.substringAfter(':').trim().toLongOrNull() ?: 0
                    l.startsWith("#EXTINF:") -> duracion = l.substringAfter(':').substringBefore(',').trim().toDoubleOrNull() ?: 0.0
                    l.startsWith("#EXT-X-BYTERANGE:") -> {
                        val (largo, desde) = l.substringAfter(':').split('@').let { it[0].toLong() to it.getOrNull(1)?.toLongOrNull() }
                        val ini = desde ?: finRango
                        rango = ini until ini + largo
                        finRango = ini + largo
                    }
                    l.startsWith("#EXT-X-KEY:") -> {
                        val metodo = Regex("""METHOD=([A-Z0-9-]+)""").find(l)?.groupValues?.get(1)
                        clave = when (metodo) {
                            null, "NONE" -> null
                            "AES-128" -> Clave(
                                resolver(base, uri.find(l)?.groupValues?.get(1) ?: throw IOException(tr("Clave sin URI"))),
                                Regex("""IV=0[xX]([0-9a-fA-F]+)""").find(l)?.groupValues?.get(1)?.let { hexA16(it) },
                            )
                            else -> throw IOException(tr("Este video viene cifrado con {0} y la tele no puede leerlo", metodo))
                        }
                    }
                    l.startsWith("#EXT-X-MAP:") -> {
                        inicio = uri.find(l)?.groupValues?.get(1)?.let { resolver(base, it) }
                        inicioRango = Regex("""BYTERANGE="(\d+)(?:@(\d+))?"""").find(l)?.let {
                            val desde = it.groupValues[2].toLongOrNull() ?: 0L
                            desde until desde + it.groupValues[1].toLong()
                        }
                    }
                    l.startsWith("#") -> {}
                    else -> {
                        segmentos += Segmento(resolver(base, l), duracion, clave, secuencia, rango)
                        secuencia++; duracion = 0.0; rango = null
                    }
                }
            }
            return FlujoHls(encabezados, segmentos, inicio, inicioRango)
        }

        private fun hexA16(hex: String): ByteArray {
            val limpio = hex.padStart(32, '0').takeLast(32)
            return ByteArray(16) { i -> limpio.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
        }

        fun conectar(url: String, encabezados: Map<String, String>, rango: LongRange? = null): HttpURLConnection =
            (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 30_000
                instanceFollowRedirects = true
                for ((k, v) in encabezados) if (!k.equals("Range", true) && !k.equals("Accept-Encoding", true)) setRequestProperty(k, v)
                if (encabezados.keys.none { it.equals("User-Agent", true) }) setRequestProperty("User-Agent", ServidorTransmision.USER_AGENT)
                rango?.let { setRequestProperty("Range", "bytes=${it.first}-${it.last}") }
            }

        /** (texto, link final después de redirecciones). */
        fun bajarTexto(url: String, encabezados: Map<String, String>): Pair<String, String> {
            val con = conectar(url, encabezados)
            val codigo = con.responseCode
            if (codigo >= 400) { con.disconnect(); throw IOException(tr("el servidor del video respondió HTTP {0}", codigo)) }
            val texto = con.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
            return texto to con.url.toString()
        }

        fun resolver(base: String, link: String): String = when {
            link.startsWith("http://") || link.startsWith("https://") -> link
            link.startsWith("//") -> "https:$link"
            else -> try { URI(base).resolve(link).toString() } catch (e: Exception) { link }
        }

        /**
         * Algunos servidores disfrazan las partes .ts de imagen (le ponen un PNG/JPG adelante).
         * Se busca el primer byte de sincronía MPEG-TS (0x47 cada 188 bytes) y se descarta lo anterior.
         */
        fun limpiarTs(entrada: InputStream): InputStream {
            val buffer = ByteArray(64 * 1024)
            var n = 0
            while (n < buffer.size) {
                val r = entrada.read(buffer, n, buffer.size - n)
                if (r < 0) break
                n += r
                if (n >= 188 * 3 + 1) break
            }
            var inicio = 0
            if (n > 0 && buffer[0] != 0x47.toByte()) {
                inicio = (0 until n).firstOrNull { i ->
                    buffer[i] == 0x47.toByte() && (i + 188 >= n || buffer[i + 188] == 0x47.toByte()) &&
                        (i + 376 >= n || buffer[i + 376] == 0x47.toByte())
                } ?: 0
            }
            return SequenceInputStream(ByteArrayInputStream(buffer, inicio, n - inicio), entrada)
        }
    }
}
