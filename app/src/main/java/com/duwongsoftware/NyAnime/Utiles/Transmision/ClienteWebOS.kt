package com.duwongsoftware.NyAnime.Utiles.Transmision

import com.duwongsoftware.nyanime.idioma.tr
import android.annotation.SuppressLint
import android.content.Context
import android.util.Log
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager

/**
 * Control de un televisor LG webOS por su API de "segunda pantalla" (SSAP sobre WebSocket),
 * la misma que usan la app LG ThinQ y las apps de transmisión.
 *
 * La primera vez la tele muestra un aviso para aceptar a NyAnime; la "client-key" que devuelve
 * se guarda para no volver a preguntar.
 */
class ClienteWebOS(context: Context, private val ip: String) {

    companion object {
        private const val TAG = "ClienteWebOS"
        private const val PREFS = "transmision_webos"

        private val PERMISOS = listOf(
            "LAUNCH", "LAUNCH_WEBAPP", "APP_TO_APP", "CLOSE", "CONTROL_AUDIO", "CONTROL_DISPLAY",
            "CONTROL_INPUT_MEDIA_PLAYBACK", "CONTROL_POWER", "READ_APP_STATUS", "READ_RUNNING_APPS",
            "READ_NETWORK_STATE", "READ_POWER_STATE", "WRITE_NOTIFICATION_TOAST"
        )
    }

    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private var socket: WebSocket? = null
    private val contador = AtomicInteger(1)
    private val pendientes = ConcurrentHashMap<String, CompletableDeferred<JSONObject>>()
    private var registro: CompletableDeferred<String>? = null
    private var avisoPermiso: (() -> Unit)? = null
    private var appMedia: String? = null
    private var sesionMedia: String? = null

    val conectado get() = socket != null && registro?.isCompleted == true

    /**
     * Se conecta y se registra. [alPedirPermiso] se llama si la tele muestra el aviso para aceptar.
     * Devuelve false si no se pudo (tele apagada, aviso rechazado...).
     */
    suspend fun conectar(alPedirPermiso: () -> Unit): Boolean {
        avisoPermiso = alPedirPermiso
        // Las teles nuevas solo aceptan wss (puerto 3001, certificado propio); las viejas ws (3000)
        for (direccion in listOf("wss://$ip:3001", "ws://$ip:3000")) {
            val abierto = CompletableDeferred<Boolean>()
            val ws = clienteHttp().newWebSocket(Request.Builder().url(direccion).build(), Oyente(abierto))
            val ok = withTimeoutOrNull(6000) { abierto.await() } ?: false
            if (!ok) { ws.cancel(); continue }
            socket = ws
            Log.i(TAG, "Conectado a $direccion")
            return try {
                registrar()
                true
            } catch (e: Exception) {
                Log.w(TAG, "No se pudo registrar en la tele: ${e.message}")
                cerrar()
                false
            }
        }
        return false
    }

    private suspend fun registrar() {
        val espera = CompletableDeferred<String>()
        registro = espera
        val manifiesto = JSONObject()
            .put("manifestVersion", 1)
            .put("appVersion", "1.0")
            .put("permissions", JSONArray(PERMISOS))
        val payload = JSONObject()
            .put("forcePairing", false)
            .put("pairingType", "PROMPT")
            .put("manifest", manifiesto)
        prefs.getString(ip, null)?.let { payload.put("client-key", it) }
        enviar(JSONObject().put("type", "register").put("id", "registro").put("payload", payload))
        // Hasta 60 segundos para que el usuario acepte en la tele
        val clave = withTimeout(60_000) { espera.await() }
        prefs.edit().putString(ip, clave).apply()
    }

    /** Pedido genérico "ssap://...": devuelve la respuesta (payload). */
    suspend fun pedir(uri: String, payload: JSONObject? = null): JSONObject {
        val id = "ny_${contador.getAndIncrement()}"
        val espera = CompletableDeferred<JSONObject>()
        pendientes[id] = espera
        val msg = JSONObject().put("type", "request").put("id", id).put("uri", uri)
        if (payload != null) msg.put("payload", payload)
        enviar(msg)
        return try {
            withTimeout(10_000) { espera.await() }
        } finally {
            pendientes.remove(id)
        }
    }

    /** Abre el video en el reproductor de la tele. */
    suspend fun reproducir(url: String, titulo: String, mime: String, imagen: String?) {
        // Primero con el tipo de archivo; si la tele lo rechaza, sin tipo (que lo adivine ella)
        var error: Exception? = null
        for (conTipo in listOf(true, false)) {
            val p = JSONObject()
                .put("target", url)
                .put("title", titulo)
                .put("description", "NyAnime")
                .put("loop", false)
            if (conTipo) p.put("mimeType", mime)
            if (!imagen.isNullOrBlank()) p.put("iconSrc", imagen)
            try {
                val r = pedir("ssap://media.viewer/open", p)
                if (r.has("returnValue") && !r.optBoolean("returnValue", true)) {
                    throw IllegalStateException(tr("la tele respondió: ") + r.optString("errorText", tr("no pudo abrir el video")) +
                        (r.optString("errorCode").takeIf { it.isNotBlank() }?.let { " ($it)" } ?: ""))
                }
                appMedia = r.optString("id").ifBlank { null }
                sesionMedia = r.optString("sessionId").ifBlank { null }
                return
            } catch (e: Exception) {
                Log.w("ClienteWebOS", "media.viewer/open (conTipo=$conTipo) falló: ${e.message}")
                if (error == null) error = e
            }
        }
        throw error ?: IllegalStateException(tr("La tele no pudo abrir el video"))
    }

    /** App que se está viendo en la tele (para saber si se cerró el reproductor), o null. */
    suspend fun appEnPrimerPlano(): String? =
        pedir("ssap://com.webos.applicationManager/getForegroundAppInfo").optString("appId").ifBlank { null }

    suspend fun play() { pedir("ssap://media.controls/play") }
    suspend fun pausa() { pedir("ssap://media.controls/pause") }
    suspend fun subirVolumen() { pedir("ssap://audio/volumeUp") }
    suspend fun bajarVolumen() { pedir("ssap://audio/volumeDown") }

    suspend fun detener() {
        try { pedir("ssap://media.controls/stop") } catch (e: Exception) { }
        val app = appMedia ?: return
        try {
            val p = JSONObject().put("id", app)
            sesionMedia?.let { p.put("sessionId", it) }
            pedir("ssap://system.launcher/close", p)
        } catch (e: Exception) { }
    }

    fun cerrar() {
        socket?.close(1000, "chau")
        socket = null
        pendientes.values.forEach { it.cancel() }
        pendientes.clear()
    }

    private fun enviar(json: JSONObject) {
        val s = socket ?: throw IllegalStateException(tr("No hay conexión con la tele"))
        if (!s.send(json.toString())) throw IllegalStateException(tr("No se pudo enviar a la tele"))
    }

    private inner class Oyente(private val abierto: CompletableDeferred<Boolean>) : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) { abierto.complete(true) }

        override fun onMessage(webSocket: WebSocket, text: String) {
            val json = try { JSONObject(text) } catch (e: Exception) { return }
            val id = json.optString("id")
            val tipo = json.optString("type")
            val payload = json.optJSONObject("payload") ?: JSONObject()
            if (id == "registro") {
                when (tipo) {
                    "registered" -> registro?.complete(payload.optString("client-key"))
                    "response" -> if (payload.optString("pairingType") == "PROMPT") avisoPermiso?.invoke()
                    "error" -> registro?.completeExceptionally(IllegalStateException(json.optString("error", tr("Rechazado"))))
                }
                return
            }
            val espera = pendientes[id] ?: return
            if (tipo == "error") espera.completeExceptionally(IllegalStateException(json.optString("error", tr("Error de la tele"))))
            else espera.complete(payload)
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            Log.w(TAG, "Conexión con la tele: ${t.message}")
            abierto.complete(false)
            registro?.completeExceptionally(t)
            pendientes.values.forEach { it.completeExceptionally(t) }
            if (socket === webSocket) socket = null
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
            if (socket === webSocket) socket = null
        }
    }

    /**
     * Cliente para la conexión con la tele. Los LG usan un certificado propio (no firmado por
     * nadie), así que para esta conexión local se acepta el certificado que presente la tele.
     */
    @SuppressLint("CustomX509TrustManager", "TrustAllX509TrustManager", "BadHostnameVerifier")
    private fun clienteHttp(): OkHttpClient {
        val confiarEnLaTele = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
            override fun getAcceptedIssuers(): Array<X509Certificate> = arrayOf()
        }
        val ssl = SSLContext.getInstance("TLS").apply { init(null, arrayOf(confiarEnLaTele), SecureRandom()) }
        return OkHttpClient.Builder()
            .sslSocketFactory(ssl.socketFactory, confiarEnLaTele)
            .hostnameVerifier { host, _ -> host == ip }
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .pingInterval(20, TimeUnit.SECONDS)
            .build()
    }
}
