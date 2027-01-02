package com.duwongsoftware.nyanime.salas

import com.duwongsoftware.nyanime.idioma.tr
import org.json.JSONArray
import org.json.JSONObject

/** Versión del protocolo de salas (ServidorRaveV2/nyanime-salas/PROTOCOLO.md). */
const val VERSION_PROTOCOLO = 1

/** Servidor de las salas en línea (SyncRoom). También tiene página web, para entrar sin la app. */
const val SERVIDOR_EN_LINEA = "https://rooms.damemitraduccion.com"

/** Servidor de la sincronización entre los equipos de cada uno (Cloudflare). No es el de las salas. */
const val SERVIDOR_SINCRO = "https://nyanime-salas.duwong-oficial.workers.dev"

/** Letras de los códigos de sala (sin 0/O/1/I para que no se confundan). */
const val LETRAS_CODIGO = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"

fun codigoValido(codigo: String) = codigo.length == 6 && codigo.all { it in LETRAS_CODIGO }

fun codigoAleatorio(): String {
    val r = java.security.SecureRandom()
    return (1..6).map { LETRAS_CODIGO[r.nextInt(LETRAS_CODIGO.length)] }.joinToString("")
}

/** Quién soy en las salas: nombre + avatar (un emoji). El id es fijo por instalación. */
data class Perfil(val id: String, val nombre: String, val avatar: String, val cliente: String)

/** Qué episodio se ve en la sala. Cada uno lo abre con su propia extensión ([fuenteId]). */
data class Medio(
    val fuenteId: String,
    val fuenteNombre: String,
    val urlAnime: String,
    val tituloAnime: String,
    val imagen: String,
    val urlEpisodio: String,
    val numero: Int,
    val tituloEpisodio: String = ""
) {
    fun json(): JSONObject = JSONObject()
        .put("fuenteId", fuenteId).put("fuenteNombre", fuenteNombre)
        .put("urlAnime", urlAnime).put("tituloAnime", tituloAnime).put("imagen", imagen)
        .put("urlEpisodio", urlEpisodio).put("numero", numero).put("tituloEpisodio", tituloEpisodio)

    val descripcion get() = tr("{0} - Episodio {1}", tituloAnime, numero)

    companion object {
        fun de(o: JSONObject?): Medio? {
            if (o == null) return null
            val url = o.optString("urlEpisodio")
            if (url.isBlank()) return null
            return Medio(
                o.optString("fuenteId"), o.optString("fuenteNombre"), o.optString("urlAnime"),
                o.optString("tituloAnime"), o.optString("imagen"), url, o.optInt("numero"), o.optString("tituloEpisodio")
            )
        }
    }
}

/** Estado de la reproducción de la sala. [actualizado] es la hora del servidor (ms). */
data class Reproduccion(val pos: Long, val pausado: Boolean, val actualizado: Long, val velocidad: Double = 1.0) {
    /** Minuto que debería tener el video ahora ([ahoraServidor] en hora del servidor). */
    fun posicionEn(ahoraServidor: Long): Long =
        if (pausado) pos else pos + ((ahoraServidor - actualizado) * velocidad).toLong()

    fun json(): JSONObject = JSONObject().put("pos", pos).put("pausado", pausado)
        .put("actualizado", actualizado).put("velocidad", velocidad)

    companion object {
        fun de(o: JSONObject?): Reproduccion = if (o == null) Reproduccion(0, true, 0) else
            Reproduccion(o.optLong("pos"), o.optBoolean("pausado", true), o.optLong("actualizado"), o.optDouble("velocidad", 1.0))
    }
}

data class Miembro(
    val id: String,
    val nombre: String,
    val avatar: String,
    val cliente: String,
    val cargando: Boolean,
    val anfitrion: Boolean,
    val puedeControlar: Boolean,
    /** Ruta de su foto en el servidor, o vacío (ver [CuentaSala.urlDeFoto]). */
    val foto: String = ""
) {
    /** Dónde está: los de la página web entran con cliente "web". */
    val equipo get() = when (cliente) { "android" -> "Android"; "web" -> "Web"; else -> "PC" }

    companion object {
        fun de(o: JSONObject) = Miembro(
            o.optString("id"), o.optString("nombre"), o.optString("avatar"), o.optString("cliente"),
            o.optBoolean("cargando"), o.optBoolean("anfitrion"), o.optBoolean("puedeControlar"), o.optString("foto")
        )
    }
}

data class MensajeChat(val id: String, val de: String, val nombre: String, val avatar: String, val texto: String, val hora: Long, val foto: String = "") {
    fun json(): JSONObject = JSONObject().put("id", id).put("de", de).put("nombre", nombre)
        .put("avatar", avatar).put("texto", texto).put("hora", hora)

    companion object {
        fun de(o: JSONObject) = MensajeChat(
            o.optString("id"), o.optString("de"), o.optString("nombre"), o.optString("avatar"),
            o.optString("texto"), o.optLong("hora"), o.optString("foto")
        )
    }
}

/** Un anime propuesto para ver. [votos]: ids de quienes lo eligieron (cada uno tiene un solo voto). */
data class Opcion(val id: String, val medio: Medio, val de: String, val votos: List<String>) {
    fun json(): JSONObject = JSONObject().put("id", id).put("medio", medio.json()).put("de", de).put("votos", JSONArray(votos))

    companion object {
        fun de(o: JSONObject): Opcion? {
            val medio = Medio.de(o.optJSONObject("medio")) ?: return null
            val v = o.optJSONArray("votos") ?: JSONArray()
            return Opcion(o.optString("id"), medio, o.optString("de"), (0 until v.length()).map { v.optString(it) })
        }
    }
}

/** Foto de la sala tal como la manda el servidor (mensaje "sala"). */
data class EstadoSala(
    val codigo: String,
    val nombre: String,
    val anfitrion: String,
    val controlLibre: Boolean,
    val esperarATodos: Boolean,
    val miembros: List<Miembro>,
    val medio: Medio?,
    val rep: Reproduccion,
    val cola: List<Medio>,
    val esperando: String?,
    /** Votación abierta (vacía = no hay). */
    val opciones: List<Opcion> = emptyList(),
    /** La página web ya tiene la lista de episodios (solo SyncRoom). */
    val catalogo: Boolean = false,
    /** La página web ya tiene un video para mostrar (solo SyncRoom). */
    val enWeb: Boolean = false,
    /** Para entrar hay que escribir una contraseña (solo SyncRoom). */
    val protegida: Boolean = false
) {
    companion object {
        /** SyncRoom abre las salas nuevas con un video de muestra para la web. En la app es una sala vacía: todavía nadie eligió qué ver. */
        private fun esMuestra(m: Medio) = m.fuenteId == "syncroom" && m.urlEpisodio.substringBefore('#').endsWith("/orbitas.webm")

        fun de(o: JSONObject): EstadoSala = EstadoSala(
            o.optString("codigo"), o.optString("nombre"), o.optString("anfitrion"),
            o.optBoolean("controlLibre"), o.optBoolean("esperarATodos", true),
            lista(o.optJSONArray("miembros")) { Miembro.de(it) },
            Medio.de(o.optJSONObject("medio"))?.takeUnless { esMuestra(it) },
            Reproduccion.de(o.optJSONObject("rep")),
            lista(o.optJSONArray("cola")) { Medio.de(it) },
            o.optString("esperando").ifBlank { null }?.takeIf { !o.isNull("esperando") },
            lista(o.optJSONArray("opciones")) { Opcion.de(it) },
            o.optBoolean("catalogo"), o.optBoolean("web"), o.optBoolean("protegida")
        )
    }
}

internal fun <T> lista(arr: JSONArray?, convertir: (JSONObject) -> T?): List<T> {
    if (arr == null) return emptyList()
    val r = ArrayList<T>(arr.length())
    for (i in 0 until arr.length()) arr.optJSONObject(i)?.let(convertir)?.let { r.add(it) }
    return r
}
