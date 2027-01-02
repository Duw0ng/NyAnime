package com.duwongsoftware.nyanime.salas

import com.duwongsoftware.nyanime.idioma.tr
import com.duwongsoftware.nyanime.idioma.trFrase
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Algo que se le puede mostrar a la persona tal cual. [vencida]: hay que volver a iniciar sesión. */
class ErrorCuenta(mensaje: String, val vencida: Boolean = false) : Exception(mensaje)

/**
 * La cuenta de SyncRoom con la que se entra a las salas (opcional). Da una foto de perfil y deja entrar a las salas
 * permanentes propias. [sesion] vale como una contraseña: solo se le manda al servidor que la dio.
 */
data class CuentaSala(val servidor: String, val sesion: String, val usuario: String, val nombre: String, val foto: String = "") {
    /** La dirección de la foto, o null. */
    val urlFoto: String? get() = urlDeFoto(servidor, foto)

    fun json(): JSONObject = JSONObject().put("servidor", servidor).put("sesion", sesion).put("usuario", usuario).put("nombre", nombre).put("foto", foto)

    companion object {
        const val CLAVE_MINIMA = 12
        /** El lado, en puntos, de las fotos que se suben. */
        const val LADO_FOTO = 256
        private const val MAXIMO_FOTO = 120 * 1024

        private val RUTA_FOTO = Regex("/foto/[A-Za-z0-9_-]{22}\\.jpg")
        private val SESION = Regex("[A-Za-z0-9_-]{43}")

        /** El servidor manda solo la ruta: así una sala no puede hacer que la app pida imágenes de cualquier lado. */
        fun urlDeFoto(servidor: String, foto: String): String? = if (RUTA_FOTO.matches(foto)) servidor.trimEnd('/') + foto else null

        fun leer(archivo: File): CuentaSala? = runCatching {
            val o = JSONObject(archivo.readText(Charsets.UTF_8))
            CuentaSala(o.optString("servidor"), o.optString("sesion"), o.optString("usuario"), o.optString("nombre"), o.optString("foto"))
                .takeIf { it.servidor.startsWith("https://") && SESION.matches(it.sesion) }
        }.getOrNull()

        /** Guarda la cuenta en este equipo; null la borra. */
        fun guardar(archivo: File, cuenta: CuentaSala?) {
            if (cuenta == null) { archivo.delete(); return }
            val nuevo = File(archivo.path + ".nuevo")
            nuevo.writeText(cuenta.json().toString(), Charsets.UTF_8)
            if (!nuevo.renameTo(archivo)) { archivo.delete(); nuevo.renameTo(archivo) }
        }

        fun ingresar(servidor: String, usuario: String, clave: String): CuentaSala =
            abrir(servidor, "login", JSONObject().put("username", usuario.trim()).put("password", clave))

        fun crear(servidor: String, usuario: String, nombre: String, clave: String): CuentaSala =
            abrir(servidor, "register", JSONObject().put("username", usuario.trim()).put("displayName", nombre.trim()).put("password", clave))

        private fun abrir(servidor: String, ruta: String, datos: JSONObject): CuentaSala {
            val base = servidor.trimEnd('/')
            val r = pedir(base, ruta, null, "application/json", datos.toString().toByteArray(Charsets.UTF_8))
            val sesion = r.optString("token")
            // Un servidor anterior a 0.3.0-alpha.5 no le da sesión a las apps
            if (!SESION.matches(sesion)) throw ErrorCuenta(tr("Este servidor de salas todavía no tiene cuentas para la app"))
            return de(base, sesion, r)
        }

        private fun de(servidor: String, sesion: String, r: JSONObject): CuentaSala {
            val c = r.optJSONObject("account") ?: throw ErrorCuenta(tr("Tu sesión venció: ingresá de nuevo"), vencida = true)
            val foto = if (c.isNull("photo")) "" else c.optString("photo")
            return CuentaSala(servidor, sesion, c.optString("username"), c.optString("displayName"), if (foto.isBlank()) "" else "/foto/$foto.jpg")
        }

        /** [cuerpo] null = solo consultar. */
        private fun pedir(servidor: String, ruta: String, sesion: String?, tipo: String, cuerpo: ByteArray?): JSONObject {
            if (!servidor.startsWith("https://") && !servidor.startsWith("http://127.0.0.1:"))
                throw ErrorCuenta(tr("Las cuentas necesitan un servidor con https"))
            val c = try { URL("$servidor/api/account/$ruta").openConnection() as HttpURLConnection }
            catch (e: IOException) { throw ErrorCuenta(tr("No se pudo conectar con el servidor")) }
            try {
                c.connectTimeout = 12_000
                c.readTimeout = 25_000
                c.instanceFollowRedirects = false // la sesión no viaja a otra dirección
                c.setRequestProperty("X-SyncRoom-App", "1")
                if (sesion != null) c.setRequestProperty("Authorization", "Bearer $sesion")
                if (cuerpo != null) {
                    c.requestMethod = "POST"
                    c.doOutput = true
                    c.setRequestProperty("Content-Type", tipo)
                    c.outputStream.use { it.write(cuerpo) }
                }
                val estado = c.responseCode
                val texto = (if (estado < 400) c.inputStream else c.errorStream)?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty()
                val r = runCatching { JSONObject(texto) }.getOrNull()
                if (estado == 200 && r != null) return r
                if (estado == 401 && sesion != null) throw ErrorCuenta(tr("Tu sesión venció: ingresá de nuevo"), vencida = true)
                throw ErrorCuenta(r?.optString("error")?.ifBlank { null }?.let { trFrase(it) } ?: tr("El servidor contestó {0}", estado))
            } catch (e: IOException) {
                throw ErrorCuenta(tr("No se pudo conectar con el servidor"))
            } finally {
                c.disconnect()
            }
        }
    }

    /** La cuenta como está ahora en el servidor (el nombre y la foto se pueden cambiar desde la web). */
    fun actualizada(): CuentaSala = de(servidor, sesion, pedir(servidor, "me", sesion, "", null))

    /** [jpeg]: cuadrada, de [LADO_FOTO] puntos. */
    fun conFoto(jpeg: ByteArray): CuentaSala {
        if (jpeg.size > MAXIMO_FOTO) throw ErrorCuenta(tr("La imagen es demasiado pesada"))
        return de(servidor, sesion, pedir(servidor, "photo", sesion, "image/jpeg", jpeg))
    }

    fun sinFoto(): CuentaSala = de(servidor, sesion, pedir(servidor, "photo-delete", sesion, "application/json", "{}".toByteArray()))

    /** Avisa al servidor que esta sesión ya no se usa. */
    fun cerrar() { runCatching { pedir(servidor, "logout", sesion, "application/json", "{}".toByteArray()) } }
}

/**
 * Hacia dónde está girada una foto JPEG según la cámara (1 = derecha, 3 = al revés, 6 y 8 = de costado, los pares son en
 * espejo). Los teléfonos guardan la foto como salió del sensor y anotan aparte cómo estaba.
 */
fun orientacionJpeg(b: ByteArray): Int = runCatching {
    fun u(i: Int) = b[i].toInt() and 0xFF
    fun dos(i: Int) = u(i) shl 8 or u(i + 1)
    if (dos(0) != 0xFFD8) return 1
    var i = 2
    while (i + 4 < b.size && u(i) == 0xFF && u(i + 1) != 0xDA) {
        val largo = dos(i + 2)
        if (u(i + 1) == 0xE1 && String(b, i + 4, 4, Charsets.ISO_8859_1) == "Exif") {
            val t = i + 10 // donde empieza el bloque TIFF
            val chico = u(t) == 'I'.code
            fun n2(p: Int) = if (chico) u(p) or (u(p + 1) shl 8) else dos(p)
            fun n4(p: Int) = if (chico) n2(p) or (n2(p + 2) shl 16) else (n2(p) shl 16) or n2(p + 2)
            val lista = t + n4(t + 4)
            for (k in 0 until n2(lista)) {
                val dato = lista + 2 + k * 12
                if (n2(dato) == 0x0112) return n2(dato + 8).takeIf { it in 1..8 } ?: 1
            }
            return 1
        }
        i += 2 + largo
    }
    1
}.getOrDefault(1)
