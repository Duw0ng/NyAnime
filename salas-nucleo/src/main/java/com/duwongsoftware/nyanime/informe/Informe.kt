package com.duwongsoftware.nyanime.informe

/** Arma el informe de "Reportar un problema", sin datos personales. Lo usan Android y la PC. */
object Informe {
    private val CORREO = Regex("""[\w.+-]+@[\w-]+\.[\w.-]+""")
    private val IP = Regex("""(?<![\d.])(\d{1,3})\.(\d{1,3})\.(\d{1,3})\.(\d{1,3})(?![\d.])""")
    /** "Java 17.0.12.1" no es una dirección. */
    private val VERSION = Regex("""(?i)(java|versi[oó]n|chrome/|vlc)\s*$""")
    private val LINK = Regex("""\b(https?|wss?)://([^\s/"'<>?#]+)([^\s"'<>]*)""", RegexOption.IGNORE_CASE)
    private val LINK_PROPIO = Regex("""\bnyanime://\S+""", RegexOption.IGNORE_CASE)
    private val CLAVE = Regex("""(?i)\b(access_token|refresh_token|token|secreto?|clave|password|contrase[nñ]a|c[oó]digo|code|authorization|bearer|cookie|client_?id)\b(["']?\s*[:=]\s*["']?|\s+(?=[^\s"',;)]*\d))([^\s"',;)]{4,})""")
    private val PORTADOR = Regex("""(?i)\b(bearer|basic)\s+[A-Za-z0-9._~+/=-]{6,}""")
    private val LARGO = Regex("""[A-Za-z0-9+/_-]{28,}""")
    private val CARPETA_USUARIO = Regex("""(?i)([A-Z]:\\Users\\|/home/|/Users/)([^\\/\r\n:*?"<>|]+)""")

    /** Saca nombres de usuario, claves, direcciones y links completos. [privados]: palabras de este equipo que no tienen que salir. */
    fun limpiar(texto: String, privados: List<String> = emptyList()): String {
        var t = CARPETA_USUARIO.replace(texto) { it.groupValues[1] + "usuario" }
        t = LINK_PROPIO.replace(t, "nyanime://[oculto]")
        // De un link sirve saber de qué web es; el resto puede llevar permisos o decir qué se estaba viendo
        t = LINK.replace(t) { m ->
            val servidor = m.groupValues[2].substringAfterLast('@')
            m.groupValues[1] + "://" + servidor + if (m.groupValues[3].length > 1) "/…" else ""
        }
        t = CORREO.replace(t, "[correo]")
        t = PORTADOR.replace(t) { it.groupValues[1] + " [oculto]" }
        t = CLAVE.replace(t) { m -> m.groupValues[1] + m.groupValues[2] + "[oculto]" }
        t = IP.replace(t) { m -> if (m.groupValues[1] == "127" || VERSION.containsMatchIn(t.substring(maxOf(0, m.range.first - 12), m.range.first)) || m.groupValues.drop(1).any { it.toInt() > 255 }) m.value else "[ip]" }
        t = LARGO.replace(t) { m -> if (m.value.count { it.isDigit() } >= 4 && m.value.any { it.isLetter() }) "[…]" else m.value }
        for (p in privados.map { it.trim() }.filter { it.length >= 3 }.distinct().sortedByDescending { it.length })
            t = Regex("""(?i)(?<![\p{L}\p{N}])""" + Regex.escape(p) + """(?![\p{L}\p{N}])""").replace(t, "[privado]")
        return t
    }

    /** Lo último del registro, desde el comienzo de un renglón. */
    fun final(registro: String, maximo: Int): String =
        if (registro.length <= maximo) registro else registro.takeLast(maximo).substringAfter('\n')

    /** Agrupa los renglones repetidos seguidos ("… (x12)"), que en los registros abundan. */
    fun agrupar(texto: String): String {
        val fecha = Regex("""^([\d-]{5,10}[T ])?\d{1,2}:[\d:.]+\s*""")
        val salida = ArrayList<String>()
        var anterior: String? = null
        var veces = 1
        fun cerrar() { if (veces > 1) salida[salida.lastIndex] = salida.last() + "  (x$veces)"; veces = 1 }
        for (l in texto.lineSequence()) {
            val sin = fecha.replace(l, "")
            if (sin.isNotBlank() && sin == anterior) { veces++; continue }
            cerrar()
            salida += l
            anterior = sin
        }
        cerrar()
        return salida.joinToString("\n")
    }

    /** [partes]: título y contenido. */
    fun armar(version: String, problema: String, partes: List<Pair<String, String>>, privados: List<String>): String = buildString {
        append("INFORME DE NYANIME\n").append(version).append("\n\n")
        append("QUÉ PASÓ\n").append(limpiar(problema.trim(), privados).ifBlank { "(sin descripción)" }).append("\n")
        for ((titulo, contenido) in partes) append("\n").append(titulo.uppercase()).append("\n").append(limpiar(contenido.trim(), privados).ifBlank { "(vacío)" }).append("\n")
    }
}
