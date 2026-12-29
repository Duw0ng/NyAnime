package com.duwongsoftware.nyanime.escritorio.nucleo

import com.duwongsoftware.nyanime.idioma.tr
import android.util.Log
import com.duwongsoftware.nyanime.api.Fuente
import com.duwongsoftware.nyanime.sincro.Listas
import com.duwongsoftware.nyanime.sugerir.Origen
import com.duwongsoftware.nyanime.sugerir.Propuesta

/** Junta lo que "¿Qué miro?" puede proponer: lo empezado, la lista "Para ver" y las recomendaciones. */
object Sugerencias {
    private class Extra(val generos: List<String>, val tipo: String, val total: Int?)
    private val extras = HashMap<String, Extra?>()

    private fun clave(url: String) = url.trim().trimEnd('/')

    /** Lo que se puede saber sin esperar a la web. */
    fun rapidas(): List<Propuesta> {
        val dejados = MisListas.listas.en(Listas.ABANDONADOS).map { clave(it.url) } + MisListas.listas.en(Listas.PAUSADOS).map { clave(it.url) }
        val empezados = Biblioteca.historial().filter { clave(it.urlAnime) !in dejados && Fuentes.paraFicha(it.urlAnime) != null }.take(25).mapNotNull { h ->
            val terminado = h.duracionMs > 0 && h.posicionMs >= h.duracionMs - 120_000
            if (terminado && h.numero >= h.total) return@mapNotNull null // no hay siguiente, o no se sabe
            val dura = (h.duracionMs / 60_000).toInt().takeIf { it > 0 }
            Propuesta(h.urlAnime, h.titulo, h.imagen, Origen.SEGUIR, generos(h.urlAnime, h.titulo), extra(h.urlAnime)?.tipo ?: tipo(h.urlAnime, h.titulo),
                episodio = if (terminado) h.numero + 1 else h.numero,
                faltan = if (!terminado && dura != null && h.posicionMs > 60_000) ((h.duracionMs - h.posicionMs) / 60_000).toInt().coerceAtLeast(1) else null,
                total = h.total.takeIf { it > 0 }, duracion = dura)
        }
        val yaEstan = empezados.map { clave(it.url) }.toSet()
        val paraVer = MisListas.listas.en(Listas.PARA_VER).filter { clave(it.url) !in yaEstan && Fuentes.paraFicha(it.url) != null }.map { a ->
            val e = extra(a.url)
            Propuesta(a.url, a.titulo, a.imagen, Origen.PARA_VER, e?.generos?.ifEmpty { null } ?: generos(a.url, a.titulo), e?.tipo ?: tipo(a.url, a.titulo), total = e?.total)
        }
        return empezados + paraVer
    }

    /** Usa la red: llamar en segundo plano. */
    fun nuevas(f: Fuente): List<Propuesta> {
        val r = Recomendaciones.calcular(f)
        val todas = (r.paraVos + r.loMejorDe?.second.orEmpty() + r.porqueViste?.second.orEmpty()).distinctBy { clave(it.anime.urlAnime) }
        return propuestas(todas) { x -> if (x.motivo.isBlank() || x.motivo == "Relacionado") tr("Recomendado para vos") else tr("Recomendado: {0}", x.motivo) }
    }

    /** Los populares de un género en la web elegida. Usa la red. */
    fun deGenero(f: Fuente, genero: String): List<Propuesta> =
        propuestas(Recomendaciones.popularesDe(f, genero), listOf(genero)) { tr("Popular en {0}", genero) }

    private fun propuestas(l: List<Recomendado>, mas: List<String> = emptyList(), motivo: (Recomendado) -> String): List<Propuesta> {
        // Lo que ya está en Para ver, Pausados o Abandonados no es nuevo
        val listos = l.filter { x -> MisListas.listas.de(x.anime.urlAnime).none { it in Listas.ESTADOS } }
        return listos.mapIndexed { i, x ->
            val a = x.anime
            // Las recomendaciones básicas dicen los géneros en el motivo
            Propuesta(a.urlAnime, a.titulo, a.imagen, Origen.NUEVO, generos(a.urlAnime, a.titulo) + mas + x.motivo.split(" y ", ", "),
                a.tipo.ifBlank { tipo(a.urlAnime, a.titulo) }, motivo(x), peso = 1.0 - 0.6 * i / listos.size)
        }
    }

    /** Pide las fichas de los de "Para ver" de los que no se saben los géneros (pocas). true si consiguió algo. */
    fun completar(): Boolean {
        var algo = false
        for (a in MisListas.listas.en(Listas.PARA_VER).filter { synchronized(extras) { clave(it.url) !in extras } && generos(it.url, it.titulo).isEmpty() }.take(12)) {
            val ficha = try { Fuentes.paraFicha(a.url)?.ficha(a.url) } catch (e: Throwable) {
                Log.w("Sugerencias", "Sin ficha de ${a.titulo}: ${e.message}")
                null
            }
            synchronized(extras) {
                extras[clave(a.url)] = ficha?.let { f -> Extra(f.generos, f.datos.entries.firstOrNull { it.key.equals("Tipo", true) }?.value.orEmpty(), f.totalEpisodios) }
            }
            if (ficha != null) {
                Recomendaciones.anotar(a.url, ficha.generos, ficha.relacionados)
                algo = true
            }
        }
        return algo
    }

    private fun extra(url: String) = synchronized(extras) { extras[clave(url)] }
    private fun generos(url: String, titulo: String) = Recomendaciones.generosDe(url, titulo)
    private fun tipo(url: String, titulo: String) = CatalogoJk.catalogo?.buscar(url, titulo)?.tipo.orEmpty()
}
