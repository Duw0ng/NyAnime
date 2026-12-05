package com.duwongsoftware.NyAnime.Utiles.Extractores

import android.util.Log
import com.duwongsoftware.nyanime.api.Fuente
import com.duwongsoftware.nyanime.api.Servidor

/**
 * Consigue el video de un episodio probando todo lo que hay, en orden:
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
        if (claveDeLaExtension(fuente) !in saltear) {
            alProbar(fuente.nombre)
            conLaExtension(fuente, urlEpisodio)?.let { return it }
        }
        for (servidor in servidoresExtraibles(fuente, urlEpisodio)) {
            if (servidor.url in saltear) continue
            alProbar(nombreLindo(servidor.nombre))
            Extractores.extraer(servidor.url, nombreLindo(servidor.nombre), urlEpisodio)?.let {
                Log.i(TAG, "Video encontrado en ${servidor.nombre}")
                return it
            }
        }
        return null
    }

    /** "streamwishopción 6" (Henaojara) -> "Streamwish". */
    fun nombreLindo(nombre: String): String =
        nombre.replace(Regex("""(?i)\s*opci[oó]n\s*\d+\s*$"""), "").trim()
            .replaceFirstChar { it.uppercase() }
            .ifBlank { nombre }
}
