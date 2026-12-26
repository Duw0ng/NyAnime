package com.duwongsoftware.nyanime.escritorio.nucleo

/**
 * Recuerda, por cada fuente, qué servidor anduvo la última vez para probarlo primero.
 * Si ese servidor falla en el reproductor se olvida.
 */
object ServidorPreferido {
    private const val CLAVE = "servidor_preferido"
    const val EXTENSION = "@extension"

    fun normal(nombre: String) = ResolverEpisodio.nombreLindo(nombre).lowercase().trim()

    fun de(fuenteId: String): String? = Ajustes.objeto(CLAVE).optString(fuenteId, "").ifBlank { null }

    fun recordar(fuenteId: String, nombreServidor: String) {
        val o = Ajustes.objeto(CLAVE)
        o.put(fuenteId, if (nombreServidor == EXTENSION) EXTENSION else normal(nombreServidor))
        Ajustes.poner(CLAVE, o)
    }

    fun olvidar(fuenteId: String) {
        val o = Ajustes.objeto(CLAVE)
        o.remove(fuenteId)
        Ajustes.poner(CLAVE, o)
    }
}
