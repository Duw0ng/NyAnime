package com.duwongsoftware.nyanime.api

import org.jsoup.HttpStatusException
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/** Cómo anda una web, según lo que contestó al probarla con su extensión. */
enum class EstadoWeb {
    ANDA,
    /** El problema es la conexión de este equipo. */
    SIN_INTERNET,
    /** La web está caída o tarda demasiado. Suele arreglarse solo. */
    NO_RESPONDE,
    /** La web contesta, pero no deja entrar a la app. */
    BLOQUEA,
    /** La web anda y la extensión ya no la entiende: hace falta una versión nueva de la extensión. */
    CAMBIO
}

class DiagnosticoWeb(val estado: EstadoWeb, val detalle: String, val fecha: Long = System.currentTimeMillis()) {
    /** Para mostrarle al usuario. */
    fun explicacion(nombre: String): String = when (estado) {
        EstadoWeb.ANDA -> "$nombre anda bien."
        EstadoWeb.SIN_INTERNET -> "Parece que no hay conexión a internet."
        EstadoWeb.NO_RESPONDE -> "$nombre no responde. Suele arreglarse solo en un rato; mientras tanto podés usar otra web."
        EstadoWeb.BLOQUEA -> "$nombre no está dejando entrar a NyAnime en este momento. Probá más tarde o usá otra web."
        EstadoWeb.CAMBIO -> "$nombre cambió su página y la extensión ya no la entiende. Hace falta una versión nueva de la extensión; mientras tanto podés usar otra web."
    }
}

/**
 * Averigua por qué falla una web: prueba lo mismo que hace el usuario (buscar, abrir un anime y encontrar un video) y
 * distingue si es la conexión, la web o la extensión. Usa la red: no llamar en el hilo de la pantalla.
 */
object Diagnostico {
    /** Animes que tienen todas las webs. */
    private val BUSQUEDAS = listOf("one piece", "naruto")

    fun probar(f: Fuente, codigoDe: (String) -> Int = ::pedir): DiagnosticoWeb {
        val codigo = try { codigoDe("https://${f.dominio}/") } catch (e: IOException) { return sinRespuesta(e, codigoDe) }
        if (codigo >= 500 && codigo != 503) return DiagnosticoWeb(EstadoWeb.NO_RESPONDE, "La página contestó $codigo")

        var bloqueada = false
        var porque = "la búsqueda no trajo nada"
        fun <T> paso(que: String, bloque: () -> List<T>): List<T> = try {
            bloque().also { if (it.isEmpty()) porque = "$que: vacío" }
        } catch (e: Throwable) {
            if (esDeRed(e)) throw e
            if ((e as? HttpStatusException)?.statusCode in setOf(403, 429, 503)) bloqueada = true
            porque = "$que: ${e.javaClass.simpleName}: ${e.message?.lineSequence()?.firstOrNull()?.take(160)}"
            emptyList()
        }

        try {
            for (texto in BUSQUEDAS) {
                val animes = paso("buscar") { f.buscar(texto) }
                for (a in animes.take(2)) {
                    // La ficha puede cambiar sola, con la búsqueda y los videos andando
                    if (paso("ficha") { listOf(f.ficha(a.urlAnime)) }.isEmpty()) continue
                    val caps = paso("episodios") { f.episodios(a.urlAnime) }
                    // El primero y el último: a veces falta el video de uno solo
                    for (c in listOfNotNull(caps.firstOrNull(), caps.lastOrNull()).distinct()) {
                        val hay = paso("video") { f.servidores(c.urlEpisodio).ifEmpty { listOfNotNull(f.video(c.urlEpisodio)) } }
                        if (hay.isNotEmpty()) return DiagnosticoWeb(EstadoWeb.ANDA, "Buscó, abrió un anime y encontró el video")
                    }
                }
            }
        } catch (e: Throwable) {
            return sinRespuesta(e, codigoDe)
        }
        return if (bloqueada || codigo in setOf(403, 429, 503)) DiagnosticoWeb(EstadoWeb.BLOQUEA, "La página contestó $codigo; $porque")
        else DiagnosticoWeb(EstadoWeb.CAMBIO, porque)
    }

    /** Falla de conexión y no de la extensión. Un código HTTP o un dato que falta no lo son. */
    private fun esDeRed(e: Throwable): Boolean = generateSequence(e) { it.cause }.take(5).any {
        it is java.net.SocketTimeoutException || it is java.net.UnknownHostException || it is java.net.SocketException || it is javax.net.ssl.SSLException
    }

    private fun sinRespuesta(e: Throwable, codigoDe: (String) -> Int): DiagnosticoWeb {
        val detalle = "${e.javaClass.simpleName}: ${e.message?.take(160)}"
        val hayInternet = listOf("https://www.google.com/generate_204", "https://github.com/").any { u -> runCatching { codigoDe(u) in 200..399 }.getOrDefault(false) }
        return DiagnosticoWeb(if (hayInternet) EstadoWeb.NO_RESPONDE else EstadoWeb.SIN_INTERNET, detalle)
    }

    private fun pedir(url: String): Int {
        val c = URL(url).openConnection() as HttpURLConnection
        return try {
            c.connectTimeout = 12_000
            c.readTimeout = 15_000
            c.setRequestProperty("User-Agent", RedFuente.USER_AGENT)
            c.responseCode
        } finally {
            c.disconnect()
        }
    }
}

/**
 * Cuando algo falla, se le avisa con [sospecha] y averigua en segundo plano qué pasa con esa web. No la prueba más de
 * una vez cada media hora, para no molestarla.
 */
class VigiaWebs(
    private val reloj: () -> Long = { System.currentTimeMillis() },
    private val probar: (Fuente) -> DiagnosticoWeb = { Diagnostico.probar(it) },
    private val alSaber: (Fuente, DiagnosticoWeb) -> Unit
) {
    private val ultima = ConcurrentHashMap<String, Long>()
    private val hilo = Executors.newSingleThreadExecutor { r -> Thread(r, "vigia-webs").apply { isDaemon = true } }

    /** [ya]: probar aunque se haya probado hace poco (lo pidió el usuario). */
    fun sospecha(f: Fuente, ya: Boolean = false): Boolean {
        val ahora = reloj()
        synchronized(this) {
            if (!ya && ahora - (ultima[f.id] ?: -CADA_MS) < CADA_MS) return false
            ultima[f.id] = ahora
        }
        hilo.execute {
            val d = try { probar(f) } catch (e: Throwable) { DiagnosticoWeb(EstadoWeb.CAMBIO, "${e.javaClass.simpleName}: ${e.message}") }
            alSaber(f, d)
            // Sin internet no se aprendió nada de la web: se puede volver a probar enseguida
            if (d.estado == EstadoWeb.SIN_INTERNET) ultima.remove(f.id)
        }
        return true
    }

    companion object { const val CADA_MS = 30 * 60_000L }
}
