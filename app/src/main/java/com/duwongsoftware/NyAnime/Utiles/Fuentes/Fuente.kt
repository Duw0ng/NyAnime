package com.duwongsoftware.NyAnime.Utiles.Fuentes

import android.content.Context
import com.duwongsoftware.nyanime.api.Fuente

/**
 * Registro de fuentes: las que vienen integradas en la app más las de extensiones instaladas.
 *
 * NyAnime es una base para extensiones: todas las webs (incluida jkanime) son extensiones
 * (ver las carpetas extension-* del proyecto). Sin ninguna instalada y confiable, la app
 * muestra la pantalla de bienvenida en vez del inicio.
 */
object Fuentes {
    private const val PREFS = "fuentes"
    private const val CLAVE_PRINCIPAL = "principal"

    /** Fuentes que vienen dentro de la app (hoy ninguna). */
    val integradas: List<Fuente> = emptyList()

    /** Integradas + extensiones confiables (el orden es el que se muestra). */
    val todas: List<Fuente> get() = integradas + Extensiones.fuentes

    /** ¿Hay al menos una fuente para usar la app? */
    val hayAlguna: Boolean get() = todas.isNotEmpty()

    fun porId(id: String): Fuente? = todas.firstOrNull { it.id == id }

    /** Qué fuente corresponde a un link (de anime o de episodio), o null si ninguna lo reconoce. */
    fun porUrl(url: String): Fuente? = todas.firstOrNull { runCatching { it.esDeEstaFuente(url) }.getOrDefault(false) }

    @Volatile private var app: Context? = null

    /** Lo llama la app al iniciar, para poder usar [principal] sin pasar un Context. */
    fun iniciar(context: Context) { app = context.applicationContext }

    /** La fuente principal (versión sin Context, para código en segundo plano). */
    fun principal(): Fuente? = app?.let { principal(it) } ?: todas.firstOrNull()

    /**
     * La fuente que reconoce [url]; si ninguna la reconoce, la principal.
     * Sirve para links de video (m3u8 de otro servidor) que ninguna extensión declara como suyos.
     * Para fichas y episodios usar [paraFicha]: ahí la principal NO sabe abrir links de otra web.
     */
    fun paraUrl(url: String): Fuente? = porUrl(url) ?: principal()

    /**
     * La fuente que sabe abrir la ficha / los episodios de [url], o null si la web de ese link
     * no tiene una extensión instalada y activa (ej. un favorito viejo de jkanime).
     */
    fun paraFicha(url: String): Fuente? = porUrl(url)

    /** "jkanime.net" para "https://jkanime.net/x/" (para avisarle al usuario qué extensión falta). */
    fun webDe(url: String): String =
        runCatching { java.net.URI(url.trim()).host.orEmpty().removePrefix("www.") }.getOrDefault("")

    /** ¿Alguna extensión activa puede abrir este link? */
    fun sePuedeAbrir(url: String): Boolean = paraFicha(url) != null

    /** La fuente principal elegida por el usuario; si no eligió (o la quitó), la primera disponible. */
    fun principal(context: Context): Fuente? {
        val id = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(CLAVE_PRINCIPAL, null)
        return id?.let { porId(it) } ?: todas.firstOrNull()
    }

    fun elegirPrincipal(context: Context, fuente: Fuente) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(CLAVE_PRINCIPAL, fuente.id).apply()
    }

    fun esPrincipal(context: Context, fuente: Fuente): Boolean = principal(context)?.id == fuente.id
}
