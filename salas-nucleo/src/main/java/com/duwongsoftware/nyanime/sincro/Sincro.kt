package com.duwongsoftware.nyanime.sincro

import com.duwongsoftware.nyanime.idioma.tr
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/*
 * Sincronización entre los equipos de una persona. Lo usan Android y la PC (es Kotlin sin nada de Android).
 *
 * Cada cosa guardada es un registro con una clave "tipo|anime":
 *   h  historial: último episodio y minuto      f  favorito
 *   v  episodios vistos                         a  aviso de episodio nuevo
 *   s  estadísticas de un equipo cada diez días (ver Estadisticas.kt)
 *   l  en qué listas está, y las listas propias (ver Listas.kt)
 * Los cambios de este equipo se descubren comparando con cómo estaba todo la última vez (no hay que avisar en cada lugar de
 * la app que guarda algo). Los datos salen cifrados: el servidor no los puede leer (ver nyanime-salas/src/sincro.ts).
 */

/** Un registro. [valor] null = borrado. [fecha]: cuándo se vio (solo historial; 0 = no se sabe). */
class Registro(val clave: String, val valor: JSONObject?, val fecha: Long = 0) {
    val tipo: Char get() = clave.first()
}

/** Lo que cada versión de la app sabe leer y escribir. Si no se puede leer, [leer] tiene que fallar (no devolver vacío). */
interface Almacen {
    fun leer(): List<Registro>
    fun aplicar(cambios: List<Registro>)
}

class ErrorSincro(mensaje: String) : Exception(mensaje)

class Resultado(val recibidos: Int, val enviados: Int)

class Motor(private val archivo: File, private val servidor: () -> String, private val almacen: Almacen) {
    private var datos: JSONObject = runCatching { JSONObject(archivo.readText()) }.getOrDefault(JSONObject())

    val vinculado: Boolean @Synchronized get() = datos.has("secreto")
    val ultimaVez: Long @Synchronized get() = datos.optLong("ultima")

    private fun guardar() {
        val tmp = File(archivo.path + ".tmp")
        tmp.writeText(datos.toString())
        if (!tmp.renameTo(archivo)) { archivo.delete(); tmp.renameTo(archivo) }
    }

    // ------------------------------------------------------------ vincular

    /** Empieza de cero en este equipo (el primero). */
    @Synchronized fun activar() { if (!vinculado) empezarCon(Cifrado.azar(32)) }

    private fun empezarCon(secreto: ByteArray) {
        datos = JSONObject().put("secreto", secreto.hex()).put("n", 0).put("base", JSONObject())
        guardar()
    }

    /** Un código para escribir en el otro equipo. Dura 10 minutos y sirve una vez. */
    @Synchronized fun ofrecer(): String {
        activar()
        val codigo = Cifrado.codigo()
        val (id, llave) = Cifrado.deCodigo(codigo)
        val v = Cifrado.cifrar(llave, datos.getString("secreto").deHex(), id)
        pedir("ofrecer", JSONObject().put("id", id).put("v", v))
        return codigo.chunked(4).joinToString("-")
    }

    /** Se vincula con el equipo que mostró [escrito]. Lo de los dos se junta en la próxima sincronización. */
    @Synchronized fun tomar(escrito: String) {
        val codigo = Cifrado.limpiarCodigo(escrito) ?: throw ErrorSincro(tr("El código tiene 8 letras y números"))
        val (id, llave) = Cifrado.deCodigo(codigo)
        val r = pedir("tomar", JSONObject().put("id", id))
        val secreto = Cifrado.descifrar(llave, r.getString("v"), id) ?: throw ErrorSincro(tr("El código no es válido"))
        if (vinculado && datos.getString("secreto") == secreto.hex()) return
        empezarCon(secreto)
    }

    /** Este equipo deja de sincronizar. No borra nada de lo que tiene. */
    @Synchronized fun desvincular() {
        datos = JSONObject()
        archivo.delete()
    }

    /** Borra lo guardado en el servidor: los demás equipos se desvinculan solos (también conservan lo suyo). */
    @Synchronized fun borrarTodo() {
        pedir("borrar", JSONObject().put("id", llaves().id))
        desvincular()
    }

    private fun llaves() = Cifrado.Llaves(datos.getString("secreto").deHex())

    // ------------------------------------------------------------ sincronizar

    /** Trae lo de los otros equipos, lo junta con lo de este y manda lo que cambió acá. */
    @Synchronized fun sincronizar(): Resultado {
        if (!vinculado) throw ErrorSincro(tr("Este equipo no está vinculado"))
        val ll = llaves()
        val base = datos.getJSONObject("base")
        // Una versión anterior pudo pasar de largo lo que no conocía (las estadísticas): se vuelve a leer todo una vez
        if (datos.optInt("v") < VERSION) datos.put("n", 0).put("v", VERSION)
        val local = almacen.leer().associateBy { it.clave }

        // 1. Qué cambió acá desde la última vez
        val sucios = LinkedHashMap<String, Registro>()
        for (r in local.values) if (base.optJSONObject(r.clave)?.optString("h") != huella(r.valor)) sucios[r.clave] = r
        // Las estadísticas no se borran así (quedan vacías): si faltan, se perdió el archivo y se vuelven a traer
        base.claves().filter { it.first() == 's' && it !in local }.let { if (it.isNotEmpty()) { it.forEach { k -> base.remove(k) }; datos.put("n", 0) } }
        val borrados = base.claves().filter { k -> k !in local && base.getJSONObject(k).optString("h").let { it != BORRADO && it != AUSENTE } }
            .filter { it.first() !in "hs" } // vaciar el historial de un equipo no toca el de los otros
        // Si falta casi todo, no es que alguien borró: algo anduvo mal al leer. Se vuelve a traer en vez de borrarlo en todos lados
        val vivos = base.claves().count { it.first() !in "hs" && base.getJSONObject(it).optString("h") != BORRADO }
        if (borrados.size > 10 && borrados.size > vivos / 2) {
            borrados.forEach { base.remove(it) }
            datos.put("n", 0)
        } else borrados.forEach { sucios[it] = Registro(it, null) }

        // 2. Lo que cambió en los otros equipos
        var n = datos.optLong("n")
        val remotos = LinkedHashMap<String, Pair<Registro, Long>>()
        var desfase = 0L
        do {
            val r = pedir("cambios", JSONObject().put("id", ll.id).put("desde", n))
            if (r.getLong("n") < n) { // el cuaderno se borró desde otro equipo
                desvincular()
                throw ErrorSincro(tr("Se desvinculó desde otro equipo"))
            }
            desfase = r.optLong("ahora", System.currentTimeMillis()) - System.currentTimeMillis()
            for (c in r.getJSONArray("cambios").objetos()) {
                val claro = Cifrado.descifrar(ll.cifra, c.getString("v"), c.getString("k")) ?: continue
                val o = runCatching { JSONObject(String(claro, Charsets.UTF_8)) }.getOrNull() ?: continue
                val clave = o.optString("k")
                if (clave.length < 3 || clave.first() !in "hfvasl" || clave[1] != '|') continue
                val v = o.optJSONObject("v")
                remotos.remove(clave)
                remotos[clave] = Registro(clave, v, v?.optLong("fecha") ?: 0) to c.getLong("ts")
            }
            n = r.getLong("n")
        } while (r.optBoolean("mas"))

        // 3. Juntar
        val aplicar = ArrayList<Registro>()
        for ((k, par) in remotos) {
            val (remoto, ts) = par
            val b = base.optJSONObject(k)
            val mio = sucios[k]
            if (mio == null) {
                if (b?.optString("h") != huella(remoto.valor)) aplicar += remoto else b.put("ts", ts)
                continue
            }
            // El otro equipo no lo cambió: queda lo de este
            if (b != null && b.optString("h") == huella(remoto.valor)) continue
            val junto = Combinar.juntar(mio, remoto, primeraVez = b == null)
            val igualAlRemoto = huella(junto.valor) == huella(remoto.valor)
            if (huella(junto.valor) != huella(mio.valor)) aplicar += junto
            if (igualAlRemoto) { sucios.remove(k); base.put(k, marca(huella(mio.valor), ts)) } else sucios[k] = junto
        }
        val tsRemoto = remotos.mapValues { it.value.second }
        if (aplicar.isNotEmpty()) {
            almacen.aplicar(aplicar)
            val despues = almacen.leer().associateBy { it.clave }
            for (r in aplicar) {
                if (r.clave in sucios) continue // falta mandarlo: se anota cuando llegue
                // Se anota cómo quedó acá (un equipo puede no guardar todos los datos), para no tomarlo después como un cambio propio
                val h = if (r.valor == null) BORRADO else despues[r.clave]?.let { huella(it.valor) } ?: AUSENTE
                base.put(r.clave, marca(h, tsRemoto[r.clave] ?: 0))
            }
        }
        datos.put("n", n)
        guardar()

        // 4. Mandar lo propio
        val ahora = System.currentTimeMillis() + desfase
        var tanda = JSONArray()
        var peso = 0
        val enTanda = ArrayList<Pair<Registro, Long>>()
        fun mandar() {
            if (enTanda.isEmpty()) return
            pedir("cambios", JSONObject().put("id", ll.id).put("desde", Long.MAX_VALUE / 4096).put("cambios", tanda))
            for ((r, ts) in enTanda) base.put(r.clave, marca(if (r.valor == null) BORRADO else huella(r.valor), ts))
            guardar()
            tanda = JSONArray(); peso = 0; enTanda.clear()
        }
        for (r in sucios.values) {
            val ts = maxOf(ahora, (base.optJSONObject(r.clave)?.optLong("ts") ?: 0) + 1, (tsRemoto[r.clave] ?: 0) + 1)
            val nombre = ll.nombre(r.clave)
            val valor = r.valor?.let { v -> if (r.fecha > 0) copia(v).put("fecha", r.fecha) else v }
            val texto = JSONObject().put("k", r.clave).put("v", valor ?: JSONObject.NULL).toString()
            val v = Cifrado.cifrar(ll.cifra, texto.toByteArray(Charsets.UTF_8), nombre)
            if (v.length > 24_000) continue
            tanda.put(JSONObject().put("k", nombre).put("v", v).put("ts", ts))
            enTanda += r to ts
            peso += v.length
            if (enTanda.size >= 250 || peso > 600_000) mandar()
        }
        val enviados = sucios.size
        mandar()
        datos.put("ultima", System.currentTimeMillis())
        guardar()
        return Resultado(aplicar.size, enviados)
    }

    private fun marca(h: String, ts: Long) = JSONObject().put("h", h).put("ts", ts)

    private fun pedir(ruta: String, cuerpo: JSONObject): JSONObject {
        val c = URL(servidor().trimEnd('/') + "/sincro/" + ruta).openConnection() as HttpURLConnection
        try {
            c.requestMethod = "POST"
            c.connectTimeout = 10_000
            c.readTimeout = 20_000
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            c.outputStream.use { it.write(cuerpo.toString().toByteArray(Charsets.UTF_8)) }
            val estado = c.responseCode
            val texto = (if (estado < 400) c.inputStream else c.errorStream)?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty()
            val r = runCatching { JSONObject(texto) }.getOrNull()
            if (estado == 200 && r != null) return r
            throw ErrorSincro(r?.optString("error")?.ifBlank { null } ?: tr("El servidor contestó {0}", estado))
        } catch (e: IOException) {
            throw ErrorSincro(tr("No se pudo conectar con el servidor"))
        } finally {
            c.disconnect()
        }
    }

    private companion object {
        const val VERSION = 3
        const val BORRADO = "x"
        /** Llegó de otro equipo pero este no lo guarda: que falte no quiere decir que se borró. */
        const val AUSENTE = "-"
        /** Cambian solos o no están en todos los equipos: no cuentan como un cambio. */
        val NO_CUENTAN = setOf("fecha", "i", "t", "u", "m", "url")

        fun huella(v: JSONObject?): String {
            if (v == null) return BORRADO
            val texto = v.claves().filter { it !in NO_CUENTAN }.sorted().joinToString(";") { "$it=${v.get(it)}" }
            return Cifrado.sha256(texto.toByteArray(Charsets.UTF_8)).hex().take(16)
        }

        fun copia(v: JSONObject) = JSONObject(v.toString())
    }
}

/** Qué queda cuando los dos equipos cambiaron lo mismo. */
object Combinar {
    fun juntar(mio: Registro, otro: Registro, primeraVez: Boolean): Registro {
        val a = mio.valor
        val b = otro.valor
        // Uno lo borró y el otro no: se conserva, salvo que lo haya borrado este equipo recién
        if (a == null || b == null) return if (primeraVez) (if (a == null) otro else mio) else mio
        return when (mio.tipo) {
            'v' -> Registro(mio.clave, JSONObject(b.toString()).put("n", Numeros.texto(Numeros.leer(a.optString("n")) + Numeros.leer(b.optString("n"))))
                .put("t", b.optString("t").ifBlank { a.optString("t") }))
            'h' -> {
                val otroGana = if (mio.fecha > 0 && otro.fecha > 0) otro.fecha > mio.fecha
                    else compareValuesBy(b, a, { it.optInt("c") }, { it.optLong("p") }) > 0
                if (otroGana) otro else mio
            }
            // La primera vez se juntan las listas de los dos. Después gana lo último que se cambió acá
            'l' -> if (!primeraVez || !a.has("l")) mio
                else Registro(mio.clave, JSONObject(b.toString()).put("l", Listas.texto(Listas.juntar(Listas.deTexto(a.optString("l")), Listas.deTexto(b.optString("l"))))))
            's' -> {
                val x = a.optString("x"); val y = b.optString("x")
                // Vacío = se borraron las estadísticas
                if (!primeraVez && (x.isEmpty() || y.isEmpty())) (if (x.isEmpty()) mio else otro)
                else if (Estadisticas.segundosDe(y) > Estadisticas.segundosDe(x)) otro else mio
            }
            else -> mio
        }
    }
}

/** Listas de episodios compactas: {1,2,3,5} <-> "1-3,5". */
object Numeros {
    fun texto(n: Collection<Int>): String {
        val s = n.toSortedSet().toList()
        val partes = ArrayList<String>()
        var i = 0
        while (i < s.size) {
            var j = i
            while (j + 1 < s.size && s[j + 1] == s[j] + 1) j++
            partes += if (i == j) "${s[i]}" else "${s[i]}-${s[j]}"
            i = j + 1
        }
        return partes.joinToString(",")
    }

    fun leer(t: String): Set<Int> {
        val salida = HashSet<Int>()
        for (p in t.split(',')) {
            val a = p.substringBefore('-').trim().toIntOrNull() ?: continue
            val b = p.substringAfter('-', p).trim().toIntOrNull() ?: continue
            if (b >= a && b - a < 20_000) salida.addAll(a..b)
        }
        return salida
    }
}

/** Links de episodio -> ficha, en las webs que tienen extensión (para que el celular y la PC hablen del mismo anime). */
object Fichas {
    /** null si [url] no es de un episodio. */
    fun deEpisodio(url: String, numero: Int? = null): String? {
        val limpio = url.trim().substringBefore('?').substringBefore('#').trimEnd('/')
        val base = Regex("^https?://[^/]+").find(limpio)?.value ?: return null
        val ruta = limpio.removePrefix(base)
        if ("jkanime.net" in base) return Regex("^/([^/]+)/[^/]+$").find(ruta)?.let { "$base/${it.groupValues[1]}/" }
        Regex("^/media/([^/]+)/\\d+$").find(ruta)?.let { return "$base/media/${it.groupValues[1]}" }
        Regex("^/ver/([^/]+)-episodio-[\\d.]+$").find(ruta)?.let { return "$base/anime/${it.groupValues[1]}" }
        Regex("^/\\d{4}/\\d{2}/\\d{2}/([^/]+)-episodio-[\\d.]+$").find(ruta)?.let { return "$base/anime/${it.groupValues[1]}/" }
        Regex("^/ver/([^/]+)-${numero ?: "\\d+"}(?:-[A-Za-z0-9]+)?$").find(ruta)?.let { return "$base/anime/${it.groupValues[1]}" }
        return null
    }

    /** El nombre de un anime para las claves: "jkanime.net:naruto". Igual para la ficha con o sin barra, www o http. */
    fun clave(urlFicha: String): String? {
        val m = Regex("^https?://(?:www\\.)?([^/?#]+)/([^?#]*)").find(urlFicha.trim()) ?: return null
        val ultimo = m.groupValues[2].split('/').lastOrNull { it.isNotBlank() } ?: return null
        return m.groupValues[1].lowercase() + ":" + ultimo.lowercase()
    }
}

// ------------------------------------------------------------ ayudas

internal fun JSONObject.claves(): List<String> = keys().asSequence().map { it.toString() }.toList()
internal fun JSONArray.objetos(): List<JSONObject> = (0 until length()).mapNotNull { optJSONObject(it) }
internal fun ByteArray.hex(): String = joinToString("") { "%02x".format(it) }
internal fun String.deHex(): ByteArray = ByteArray(length / 2) { substring(it * 2, it * 2 + 2).toInt(16).toByte() }

internal object Cifrado {
    private const val LETRAS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
    private val azar = SecureRandom()

    fun azar(n: Int) = ByteArray(n).also { azar.nextBytes(it) }
    fun sha256(b: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(b)
    private fun hmac(llave: ByteArray, texto: String): ByteArray =
        Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(llave, "HmacSHA256")) }.doFinal(texto.toByteArray(Charsets.UTF_8))

    class Llaves(secreto: ByteArray) {
        val id = hmac(secreto, "id").hex()
        val cifra = hmac(secreto, "cifra")
        private val nombres = hmac(secreto, "nombres")
        fun nombre(clave: String) = hmac(nombres, clave).hex().take(32)
    }

    fun codigo() = String(CharArray(8) { LETRAS[azar.nextInt(LETRAS.length)] })

    fun limpiarCodigo(t: String): String? = t.uppercase().filter { it.isLetterOrDigit() }.takeIf { c -> c.length == 8 && c.all { it in LETRAS } }

    /** Del código corto salen el nombre con el que se guarda y la llave. Es lento a propósito, para que no se pueda adivinar. */
    fun deCodigo(codigo: String): Pair<String, ByteArray> {
        val b = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1")
            .generateSecret(PBEKeySpec(codigo.toCharArray(), "NyAnime vincular v1".toByteArray(), 120_000, 512)).encoded
        return b.copyOfRange(0, 32).hex() to b.copyOfRange(32, 64)
    }

    fun cifrar(llave: ByteArray, claro: ByteArray, contexto: String): String {
        val iv = azar(12)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(llave, "AES"), GCMParameterSpec(128, iv))
        c.updateAAD(contexto.toByteArray())
        return base64(iv + c.doFinal(claro))
    }

    /** null si no se cifró con esa llave o está dañado. */
    fun descifrar(llave: ByteArray, texto: String, contexto: String): ByteArray? = runCatching {
        val b = deBase64(texto)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, SecretKeySpec(llave, "AES"), GCMParameterSpec(128, b, 0, 12))
        c.updateAAD(contexto.toByteArray())
        c.doFinal(b, 12, b.size - 12)
    }.getOrNull()

    // java.util.Base64 recién está desde Android 8 y la app funciona desde el 7
    private const val B64 = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"

    fun base64(b: ByteArray): String {
        val s = StringBuilder((b.size + 2) / 3 * 4)
        for (i in b.indices step 3) {
            val x = (b[i].toInt() and 255 shl 16) or ((b.getOrNull(i + 1)?.toInt() ?: 0) and 255 shl 8) or ((b.getOrNull(i + 2)?.toInt() ?: 0) and 255)
            s.append(B64[x shr 18 and 63]).append(B64[x shr 12 and 63])
                .append(if (i + 1 < b.size) B64[x shr 6 and 63] else '=').append(if (i + 2 < b.size) B64[x and 63] else '=')
        }
        return s.toString()
    }

    fun deBase64(t: String): ByteArray {
        val limpio = t.trimEnd('=')
        val salida = ByteArray(limpio.length * 6 / 8)
        var bits = 0; var cuantos = 0; var j = 0
        for (c in limpio) {
            val v = B64.indexOf(c)
            require(v >= 0)
            bits = bits shl 6 or v
            cuantos += 6
            if (cuantos >= 8) { cuantos -= 8; salida[j++] = (bits shr cuantos).toByte() }
        }
        return salida
    }
}
