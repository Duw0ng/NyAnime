package com.duwongsoftware.nyanime.escritorio.nucleo

import com.duwongsoftware.nyanime.idioma.tr
import java.io.File
import java.io.IOException
import java.net.URI
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Arma un .mp4 con un pedazo de un video. Lo hace el VLC que viene con la app, en un programa aparte: si algo sale mal
 * no cierra NyAnime ni corta lo que se está viendo.
 *
 * VLC solo sabe cortar "más o menos": saca el pedazo con un poco de más y RecorteMp4 lo deja justo.
 */
class Recorte(private val vlc: String, private val carpeta: File, private val leer: (String) -> String) {
    @Volatile private var proceso: Process? = null
    @Volatile private var cancelado = false

    fun cancelar() { cancelado = true; proceso?.destroyForcibly() }

    /** Guarda en [destino] lo que va de [desdeMs] a [hastaMs] de [url]. Tarda unos segundos; tira IOException si no se pudo. */
    fun hacer(url: String, desdeMs: Long, hastaMs: Long, alto: Int, destino: File) {
        val desde = desdeMs.coerceAtLeast(0)
        val dura = hastaMs - desde
        if (dura < 500) throw IOException(tr("El pedazo es demasiado corto"))
        carpeta.mkdirs()
        val lista = File(carpeta, "partes.m3u8")
        val crudo = File(carpeta, "crudo.mp4")
        val listo = File(carpeta, "listo.mp4")
        try {
            borrar(lista, crudo, listo)
            val tramo = if (url.substringBefore('?').endsWith(".m3u8")) runCatching { tramoDe(url, desde, hastaMs) }.getOrNull() else null
            val escala = if (alto > ALTO_MAXIMO) ",height=$ALTO_MAXIMO" else ""
            if (tramo != null) {
                lista.writeText(tramo.lista)
                correr(enlace(lista), crudo, escala)
            } else correr(url, crudo, escala, desde, hastaMs)
            // Con la lista se sabe en qué minuto empieza; si no, se sabe en cuál termina
            RecorteMp4.cortar(crudo, listo, tramo?.let { desde - it.desdeMs }, dura)
            destino.parentFile?.mkdirs()
            listo.copyTo(destino, overwrite = true)
        } finally {
            borrar(lista, crudo, listo)
        }
    }

    private fun borrar(vararg f: File) = f.forEach { it.delete() }
    private fun enlace(f: File) = f.absoluteFile.toURI().toASCIIString().replaceFirst("file:/", "file:///").replace("file:////", "file:///")

    private fun tramoDe(url: String, desde: Long, hasta: Long): Tramo? {
        var link = url
        var texto = leer(link)
        if (texto.contains("#EXT-X-STREAM-INF")) {
            if (texto.lineSequence().any { it.startsWith("#EXT-X-MEDIA") && it.contains("TYPE=AUDIO") && it.contains("URI=") }) return null // el sonido va aparte
            link = mejorVariante(texto, link) ?: return null
            texto = leer(link)
        }
        return recortarLista(texto, link, desde, hasta)
    }

    /** Pasa [entrada] a [salida] (el nombre va suelto, y no la ruta, para que no molesten los espacios ni los acentos). */
    private fun correr(entrada: String, salida: File, escala: String, desde: Long? = null, hasta: Long? = null) {
        if (cancelado) throw IOException(tr("Cancelado"))
        val orden = buildList {
            add(vlc)
            addAll(listOf("-I", "dummy"))
            if (WINDOWS) add("--dummy-quiet")
            // Los tiempos de espera del armado: sin esto, si el sonido llega mucho antes que la imagen queda sin imagen
            addAll(listOf("--quiet", "--ignore-config", "--no-one-instance", "--no-interact", "--avcodec-hw=none", "--codec=dav1d,any",
                "--network-caching=2000", "--sout-mux-caching=20000"))
            if (desde != null && desde > 0) add("--start-time=${segundos(desde)}")
            if (hasta != null) add("--stop-time=${segundos(hasta)}")
            add(entrada)
            add("--sout=#transcode{vcodec=h264,$X264$escala,acodec=mp4a,ab=160,channels=2,samplerate=44100}:standard{access=file,mux=mp4,dst=${salida.name}}")
            add("vlc://quit")
        }
        val p = ProcessBuilder(orden).directory(carpeta).redirectErrorStream(true)
            .redirectOutput(File(carpeta, "vlc.txt")).apply { environment().keys.removeAll { it.equals("http_proxy", true) } }.start()
        proceso = p
        try {
            p.outputStream.close()
            if (!p.waitFor(ESPERA_S, TimeUnit.SECONDS)) throw IOException(tr("Tardó demasiado"))
        } finally {
            if (p.isAlive) { p.destroyForcibly(); p.waitFor(5, TimeUnit.SECONDS) }
            proceso = null
        }
        if (cancelado) throw IOException(tr("Cancelado"))
    }

    /** Un pedazo de una lista HLS y en qué minuto del video empieza. */
    class Tramo(val lista: String, val desdeMs: Long)

    companion object {
        /** Con esto, medio minuto entra en los 10 MB que deja mandar Discord gratis. */
        private const val X264 = "venc=x264{preset=veryfast,crf=21,profile=high,keyint=24,bframes=0,vbv-maxrate=2200,vbv-bufsize=4400}"
        private const val ALTO_MAXIMO = 720
        private const val ESPERA_S = 240L
        private val WINDOWS = System.getProperty("os.name").orEmpty().startsWith("Windows")

        private fun segundos(ms: Long) = String.format(Locale.ROOT, "%.3f", ms / 1000.0)

        private fun absoluto(base: String, link: String) = URI(base).resolve(link.trim()).toString()

        /** De una lista con varias calidades, el link de la que más se acerque a 720p sin pasarse mucho. */
        internal fun mejorVariante(lista: String, base: String): String? {
            val l = lista.lines().map { it.trim() }
            val opciones = l.indices.filter { l[it].startsWith("#EXT-X-STREAM-INF") }.mapNotNull { i ->
                val link = l.drop(i + 1).firstOrNull { it.isNotEmpty() && !it.startsWith("#") } ?: return@mapNotNull null
                val alto = Regex("""RESOLUTION=\d+x(\d+)""").find(l[i])?.groupValues?.get(1)?.toIntOrNull() ?: 0
                val peso = Regex("""[:,]BANDWIDTH=(\d+)""").find(l[i])?.groupValues?.get(1)?.toLongOrNull() ?: 0L
                Triple(link, alto, peso)
            }
            val alcanza = opciones.filter { it.second >= ALTO_MAXIMO }.minWithOrNull(compareBy({ it.second }, { -it.third }))
            return (alcanza ?: opciones.maxWithOrNull(compareBy({ it.second }, { it.third })))?.let { absoluto(base, it.first) }
        }

        /** Una lista nueva solo con las partes que tienen algo entre [desde] y [hasta], o null si no se puede armar. */
        internal fun recortarLista(lista: String, base: String, desde: Long, hasta: Long): Tramo? {
            val uri = Regex("""URI="([^"]+)"""")
            fun conLink(l: String) = uri.replace(l) { "URI=\"" + absoluto(base, it.groupValues[1]) + "\"" }
            val salida = ArrayList<String>()
            val sueltas = ArrayList<String>()
            var clave: String? = null; var mapa: String? = null
            var numero = 0L; var partes = 0L; var objetivo = "#EXT-X-TARGETDURATION:10"; var version = "#EXT-X-VERSION:3"
            var t = 0.0; var dura = 0.0; var inicio = -1.0
            for (cruda in lista.lineSequence()) {
                val l = cruda.trim()
                when {
                    l.isEmpty() || l == "#EXTM3U" || l == "#EXT-X-ENDLIST" -> {}
                    l.startsWith("#EXT-X-MEDIA-SEQUENCE:") -> numero = l.substringAfter(':').trim().toLongOrNull() ?: 0
                    l.startsWith("#EXT-X-TARGETDURATION") -> objetivo = l
                    l.startsWith("#EXT-X-VERSION") -> version = l
                    l.startsWith("#EXT-X-BYTERANGE") && '@' !in l -> return null // depende de la parte anterior
                    l.startsWith("#EXT-X-KEY") -> { clave = conLink(l); if (inicio >= 0) sueltas += clave }
                    l.startsWith("#EXT-X-MAP") -> { mapa = conLink(l); if (inicio >= 0) sueltas += mapa }
                    l.startsWith("#EXTINF:") -> { dura = l.substringAfter(':').substringBefore(',').trim().toDoubleOrNull() ?: return null; sueltas += l }
                    l.startsWith("#EXT-X-BYTERANGE") || l.startsWith("#EXT-X-DISCONTINUITY") && !l.contains("SEQUENCE") -> sueltas += l
                    l.startsWith("#") -> {}
                    else -> {
                        val fin = t + dura
                        if (fin * 1000 > desde && t * 1000 < hasta) {
                            if (inicio < 0) {
                                inicio = t
                                // El número de la primera parte: algunas claves lo usan
                                salida += listOf("#EXTM3U", version, objetivo, "#EXT-X-PLAYLIST-TYPE:VOD", "#EXT-X-MEDIA-SEQUENCE:${numero + partes}")
                                clave?.let { salida += it }
                                mapa?.let { salida += it }
                                sueltas.remove("#EXT-X-DISCONTINUITY")
                            }
                            salida += sueltas
                            salida += absoluto(base, l)
                        }
                        sueltas.clear()
                        t = fin
                        partes++
                        if (t * 1000 >= hasta) break
                    }
                }
            }
            if (inicio < 0) return null
            salida += "#EXT-X-ENDLIST"
            return Tramo(salida.joinToString("\n", postfix = "\n"), (inicio * 1000).toLong())
        }
    }
}
