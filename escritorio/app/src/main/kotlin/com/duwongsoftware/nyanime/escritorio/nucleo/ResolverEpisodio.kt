package com.duwongsoftware.nyanime.escritorio.nucleo

import android.util.Log
import com.duwongsoftware.nyanime.api.Fuente
import com.duwongsoftware.nyanime.api.Servidor
import com.duwongsoftware.nyanime.salas.PruebaWeb
import com.duwongsoftware.nyanime.salas.VideoEnWeb

/**
 * Consigue el video de un episodio probando todo lo que hay, en orden:
 *  0. el archivo, si está descargado (ver [Descargas])
 *  1. el link directo que da la extensión (fuente.video)
 *  2. cada servidor alternativo de la extensión, sacando el video con [Extractores]
 *     (primero los que suelen andar mejor)
 *
 * Lo usan el reproductor, la pantalla de carga y las descargas, así todos se comportan igual.
 * Se llama desde un hilo de fondo.
 */
object ResolverEpisodio {
    private const val TAG = "ResolverEpisodio"

    /** Clave con que se marca el video que dio la extensión directamente. */
    fun claveDeLaExtension(fuente: Fuente) = "extension:${fuente.id}"

    /** El link directo de la extensión, con sus encabezados, o null. */
    fun conLaExtension(fuente: Fuente, urlEpisodio: String): VideoExtraido? = try {
        fuente.video(urlEpisodio)?.trim()?.takeIf { it.startsWith("http") }?.let { link ->
            val enc = runCatching { fuente.encabezadosVideo(urlEpisodio) }.getOrDefault(emptyMap())
            VideoExtraido(link, enc, fuente.nombre, claveDeLaExtension(fuente))
        }
    } catch (e: Throwable) {
        Log.w(TAG, "${fuente.nombre} no dio el video directo de $urlEpisodio: ${e.message}")
        null
    }

    /** Servidores alternativos de la extensión que se pueden sacar sin navegador, del mejor al peor. */
    fun servidoresExtraibles(fuente: Fuente, urlEpisodio: String): List<Servidor> =
        todosLosServidores(fuente, urlEpisodio)
            .filter { Extractores.puedeExtraer(it.url, it.nombre) }
            .sortedBy { Extractores.prioridad(it.url, it.nombre) }

    /** Todos los servidores que da la extensión (sin repetidos). */
    fun todosLosServidores(fuente: Fuente, urlEpisodio: String): List<Servidor> =
        try {
            fuente.servidores(urlEpisodio).distinctBy { it.url }
        } catch (e: Throwable) {
            Log.w(TAG, "No se pudieron pedir los servidores de $urlEpisodio", e)
            emptyList()
        }

    /**
     * Prueba todo hasta encontrar un video.
     * @param saltear claves ([VideoExtraido.clave]) que ya fallaron y no hay que volver a probar.
     * @param alProbar se llama con el nombre de cada servidor antes de probarlo (para mostrarlo en pantalla).
     */
    fun resolver(
        fuente: Fuente,
        urlEpisodio: String,
        saltear: Set<String> = emptySet(),
        alProbar: (String) -> Unit = {}
    ): VideoExtraido? {
        // Si está descargado no hace falta internet
        if (Descargas.CLAVE !in saltear) Descargas.videoDe(urlEpisodio)?.let { return it }
        val preferido = ServidorPreferido.de(fuente.id)
        val servidores = servidoresExtraibles(fuente, urlEpisodio)
        // El que anduvo la última vez va primero (si no fue el link directo de la extensión)
        val (primeros, resto) = if (preferido != null && preferido != ServidorPreferido.EXTENSION)
            servidores.partition { ServidorPreferido.normal(it.nombre) == preferido }
        else emptyList<Servidor>() to servidores

        fun probar(servidor: Servidor): VideoExtraido? {
            if (servidor.url in saltear) return null
            alProbar(nombreLindo(servidor.nombre))
            return Extractores.extraer(servidor.url, nombreLindo(servidor.nombre), urlEpisodio)?.also {
                Log.i(TAG, "Video encontrado en ${servidor.nombre}")
                ServidorPreferido.recordar(fuente.id, servidor.nombre)
            }
        }

        for (servidor in primeros) probar(servidor)?.let { return it }
        if (claveDeLaExtension(fuente) !in saltear) {
            alProbar(fuente.nombre)
            conLaExtension(fuente, urlEpisodio)?.let {
                ServidorPreferido.recordar(fuente.id, ServidorPreferido.EXTENSION)
                return it
            }
        }
        for (servidor in resto) probar(servidor)?.let { return it }
        return null
    }

    /**
     * Los servidores para probar en la página web de la sala: primero el que se está viendo ([actual]), después el de
     * la extensión y los demás. No cambia lo que se está viendo ni el servidor preferido.
     */
    fun servidoresParaWeb(fuente: Fuente, urlEpisodio: String, actual: VideoExtraido?): List<PruebaWeb.Servidor> {
        fun enlace(v: VideoExtraido?) = v?.let { VideoEnWeb.Enlace(it.url, it.esHls) }
        val deLaExtension = claveDeLaExtension(fuente)
        val lista = ArrayList<PruebaWeb.Servidor>()
        if (actual != null && actual.url.startsWith("http")) lista += PruebaWeb.Servidor(nombreLindo(actual.servidor)) { enlace(actual) }
        if (actual?.clave != deLaExtension) lista += PruebaWeb.Servidor(fuente.nombre) { enlace(conLaExtension(fuente, urlEpisodio)) }
        servidoresExtraibles(fuente, urlEpisodio).filter { it.url != actual?.clave }.forEach { s ->
            lista += PruebaWeb.Servidor(nombreLindo(s.nombre)) { enlace(Extractores.extraer(s.url, nombreLindo(s.nombre), urlEpisodio)) }
        }
        return lista
    }

    /** "streamwishopción 6" (Henaojara) -> "Streamwish". */
    fun nombreLindo(nombre: String): String =
        nombre.replace(Regex("""(?i)\s*opci[oó]n\s*\d+\s*$"""), "").trim()
            .replaceFirstChar { it.uppercase() }
            .ifBlank { nombre }
}
