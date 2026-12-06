package com.duwongsoftware.NyAnime.Utiles.Transmision

import android.util.Log
import java.net.HttpURLConnection
import java.net.URL

/**
 * Control de un televisor DLNA / UPnP (MediaRenderer) por SOAP:
 * se le manda el link del video (SetAVTransportURI) y después play, pausa, posición, volumen.
 * Todas las funciones son bloqueantes: llamarlas en segundo plano.
 */
class ClienteDLNA(private val tv: Televisor) {

    companion object {
        private const val TAG = "ClienteDLNA"
        private const val AV = "urn:schemas-upnp-org:service:AVTransport:1"
        private const val RC = "urn:schemas-upnp-org:service:RenderingControl:1"
        /** Permite adelantar (OP=01) y pide transmisión continua. */
        const val FLAGS_DLNA = "DLNA.ORG_OP=01;DLNA.ORG_CI=0;DLNA.ORG_FLAGS=01700000000000000000000000000000"

        fun escapar(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
            .replace("\"", "&quot;").replace("'", "&apos;")

        /** Metadatos DIDL-Lite que muchos televisores necesitan para aceptar el video. */
        fun didl(url: String, titulo: String, mime: String, imagen: String?): String =
            "<DIDL-Lite xmlns=\"urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/\" " +
                "xmlns:dc=\"http://purl.org/dc/elements/1.1/\" " +
                "xmlns:upnp=\"urn:schemas-upnp-org:metadata-1-0/upnp/\" " +
                "xmlns:dlna=\"urn:schemas-dlna-org:metadata-1-0/\">" +
                "<item id=\"0\" parentID=\"-1\" restricted=\"1\">" +
                "<dc:title>${escapar(titulo)}</dc:title>" +
                "<upnp:class>object.item.videoItem</upnp:class>" +
                (if (!imagen.isNullOrBlank()) "<upnp:albumArtURI>${escapar(imagen)}</upnp:albumArtURI>" else "") +
                "<res protocolInfo=\"http-get:*:$mime:$FLAGS_DLNA\">${escapar(url)}</res>" +
                "</item></DIDL-Lite>"

        fun sobre(servicio: String, accion: String, argumentos: List<Pair<String, String>>): String =
            "<?xml version=\"1.0\" encoding=\"utf-8\"?>" +
                "<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" " +
                "s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\"><s:Body>" +
                "<u:$accion xmlns:u=\"$servicio\">" +
                argumentos.joinToString("") { (k, v) -> "<$k>${escapar(v)}</$k>" } +
                "</u:$accion></s:Body></s:Envelope>"

        /** "01:02:03" -> milisegundos. */
        fun aMs(tiempo: String?): Long {
            val p = tiempo?.substringBefore('.')?.split(':')?.mapNotNull { it.toLongOrNull() } ?: return 0
            return p.fold(0L) { acc, n -> acc * 60 + n } * 1000
        }

        fun aTiempo(ms: Long): String {
            val s = (ms / 1000).coerceAtLeast(0)
            return "%02d:%02d:%02d".format(s / 3600, (s / 60) % 60, s % 60)
        }

        fun valor(xml: String, etiqueta: String): String? =
            Regex("<(?:\\w+:)?$etiqueta>([^<]*)</(?:\\w+:)?$etiqueta>").find(xml)?.groupValues?.get(1)
    }

    private fun soap(control: String, servicio: String, accion: String, args: List<Pair<String, String>>): String {
        val cuerpo = sobre(servicio, accion, args).toByteArray(Charsets.UTF_8)
        val con = (URL(control).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 5000
            readTimeout = 8000
            doOutput = true
            setRequestProperty("Content-Type", "text/xml; charset=\"utf-8\"")
            setRequestProperty("SOAPACTION", "\"$servicio#$accion\"")
            setRequestProperty("Content-Length", cuerpo.size.toString())
        }
        con.outputStream.use { it.write(cuerpo) }
        val codigo = con.responseCode
        val texto = (if (codigo in 200..299) con.inputStream else con.errorStream)?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty()
        if (codigo !in 200..299) {
            Log.w(TAG, "$accion respondió $codigo: ${texto.take(300)}")
            throw IllegalStateException("La tele rechazó $accion (error $codigo)")
        }
        return texto
    }

    private fun av(accion: String, vararg extra: Pair<String, String>) =
        soap(tv.avTransport ?: error("Sin AVTransport"), AV, accion, listOf("InstanceID" to "0") + extra)

    fun reproducir(url: String, titulo: String, mime: String, imagen: String?) {
        try { av("Stop") } catch (e: Exception) { }   // algunas teles no aceptan un video nuevo sin parar el anterior
        av("SetAVTransportURI", "CurrentURI" to url, "CurrentURIMetaData" to didl(url, titulo, mime, imagen))
        av("Play", "Speed" to "1")
    }

    fun play() { av("Play", "Speed" to "1") }
    fun pausa() { av("Pause") }
    fun detener() { av("Stop") }
    fun irA(ms: Long) { av("Seek", "Unit" to "REL_TIME", "Target" to aTiempo(ms)) }

    /** (posición, duración) en milisegundos. */
    fun posicion(): Pair<Long, Long> {
        val r = av("GetPositionInfo")
        return aMs(valor(r, "RelTime")) to aMs(valor(r, "TrackDuration"))
    }

    /** PLAYING, PAUSED_PLAYBACK, STOPPED, TRANSITIONING... */
    fun estado(): String = valor(av("GetTransportInfo"), "CurrentTransportState").orEmpty()

    fun volumen(): Int? {
        val rc = tv.renderingControl ?: return null
        return valor(soap(rc, RC, "GetVolume", listOf("InstanceID" to "0", "Channel" to "Master")), "CurrentVolume")?.toIntOrNull()
    }

    fun ponerVolumen(v: Int) {
        val rc = tv.renderingControl ?: return
        soap(rc, RC, "SetVolume", listOf("InstanceID" to "0", "Channel" to "Master", "DesiredVolume" to v.coerceIn(0, 100).toString()))
    }
}
