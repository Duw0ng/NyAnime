package android.util

/** android.util.Base64 para escritorio, igual de tolerante que el de Android al decodificar. */
object Base64 {
    const val DEFAULT = 0
    const val NO_PADDING = 1
    const val NO_WRAP = 2
    const val CRLF = 4
    const val URL_SAFE = 8
    const val NO_CLOSE = 16

    @JvmStatic
    fun decode(str: String, flags: Int): ByteArray {
        // Acepta los dos alfabetos, ignora espacios/saltos y completa el relleno que falte
        val limpio = buildString {
            for (c in str) when (c) {
                '-' -> append('+')
                '_' -> append('/')
                ' ', '\n', '\r', '\t' -> {}
                else -> append(c)
            }
        }.trimEnd('=')
        val conRelleno = limpio + "=".repeat((4 - limpio.length % 4) % 4)
        return try {
            java.util.Base64.getDecoder().decode(conRelleno)
        } catch (e: IllegalArgumentException) {
            throw IllegalArgumentException("bad base-64", e)
        }
    }

    @JvmStatic
    fun decode(input: ByteArray, flags: Int): ByteArray = decode(String(input, Charsets.ISO_8859_1), flags)

    @JvmStatic
    fun encodeToString(input: ByteArray, flags: Int): String {
        var enc = if (flags and URL_SAFE != 0) java.util.Base64.getUrlEncoder() else java.util.Base64.getEncoder()
        if (flags and NO_PADDING != 0) enc = enc.withoutPadding()
        val s = enc.encodeToString(input)
        if (flags and NO_WRAP != 0) return s
        // Android corta en líneas de 76 y termina con salto de línea
        val salto = if (flags and CRLF != 0) "\r\n" else "\n"
        return s.chunked(76).joinToString(salto) + salto
    }

    @JvmStatic
    fun encode(input: ByteArray, flags: Int): ByteArray = encodeToString(input, flags).toByteArray(Charsets.ISO_8859_1)
}
