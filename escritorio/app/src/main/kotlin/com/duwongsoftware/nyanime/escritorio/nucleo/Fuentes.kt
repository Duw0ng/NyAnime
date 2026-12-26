package com.duwongsoftware.nyanime.escritorio.nucleo

import com.duwongsoftware.nyanime.api.Fuente

/** Registro de fuentes: las de las extensiones cargadas (igual que en Android). */
object Fuentes {
    private const val CLAVE_PRINCIPAL = "fuente_principal"

    val todas: List<Fuente> get() = Extensiones.fuentes

    val hayAlguna: Boolean get() = todas.isNotEmpty()

    fun porId(id: String): Fuente? = todas.firstOrNull { it.id == id }

    fun porUrl(url: String): Fuente? = todas.firstOrNull { runCatching { it.esDeEstaFuente(url) }.getOrDefault(false) }

    /** La que sabe abrir la ficha / episodios de [url], o null si esa web no tiene extensión. */
    fun paraFicha(url: String): Fuente? = porUrl(url)

    fun webDe(url: String): String =
        runCatching { java.net.URI(url.trim()).host.orEmpty().removePrefix("www.") }.getOrDefault("")

    fun principal(): Fuente? = Ajustes.texto(CLAVE_PRINCIPAL)?.let { porId(it) } ?: todas.firstOrNull()

    fun elegirPrincipal(fuente: Fuente) = Ajustes.poner(CLAVE_PRINCIPAL, fuente.id)
}
