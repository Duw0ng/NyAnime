package com.duwongsoftware.NyAnime.Utiles.Fuentes

import com.duwongsoftware.nyanime.idioma.tr
import com.duwongsoftware.nyanime.api.*
import android.util.Log

/**
 * Prueba una fuente de punta a punta: buscar -> ficha -> episodios -> video del primer episodio.
 * Devuelve un informe legible (y lo escribe en el Logcat con la etiqueta "ProbadorFuentes").
 */
object ProbadorFuentes {
    private const val TAG = "ProbadorFuentes"

    fun probar(fuente: Fuente, busqueda: String): String {
        val informe = StringBuilder(tr("Fuente: {0} ({1})\nBúsqueda: \"{2}\"\n\n", fuente.nombre, fuente.dominio, busqueda))
        fun paso(nombre: String, bloque: () -> String): Boolean = try {
            val t = System.currentTimeMillis()
            val r = bloque()
            informe.append("✔ $nombre (${System.currentTimeMillis() - t} ms)\n   $r\n")
            true
        } catch (e: Throwable) {
            informe.append("✘ $nombre: ${e.javaClass.simpleName}: ${e.message}\n")
            Log.e(TAG, "Falló $nombre en ${fuente.nombre}", e)
            false
        }

        var resultados: List<ResultadoBusqueda> = emptyList()
        if (!paso("buscar") {
                resultados = fuente.buscar(busqueda)
                check(resultados.isNotEmpty()) { tr("sin resultados") }
                "${resultados.size} resultados. Primero: ${resultados.first().titulo} -> ${resultados.first().urlAnime}"
            }) return terminar(informe)

        fun opcional(nombre: String, lista: () -> List<Any>, primero: (Any) -> String) = paso(tr("{0} (opcional)", nombre)) {
            val r = lista()
            if (r.isEmpty()) tr("no implementado o vacío") else tr("{0}. Primero: {1}", r.size, primero(r.first()))
        }
        opcional("recientes", { fuente.recientes() }) { (it as ResultadoBusqueda).titulo }
        opcional("destacados", { fuente.destacados() }) { (it as ResultadoBusqueda).titulo }
        opcional("populares", { fuente.populares(1) }) { (it as ResultadoBusqueda).titulo }
        opcional("horario", { fuente.horario() }) { (it as EmisionProgramada).let { e -> "${e.titulo} · ${e.cuando}" } }
        var generos: List<Genero> = emptyList()
        opcional(tr("géneros"), { fuente.generos().also { generos = it } }) { (it as Genero).nombre }
        opcional(tr("directorio pág. 1"), { fuente.directorio(emptyMap(), 1).animes }) { (it as ResultadoBusqueda).titulo }
        if (generos.isNotEmpty()) opcional(tr("por género: {0}", generos.first().nombre), { fuente.porGenero(generos.first().id, 1) }) {
            (it as ResultadoBusqueda).titulo
        }

        val urlAnime = resultados.first().urlAnime
        paso("ficha") {
            val f = fuente.ficha(urlAnime)
            "${f.titulo} · ${f.estado} · ${f.totalEpisodios ?: "?"} episodios · imagen: ${if (f.imagen.isNotBlank()) tr("sí") else "no"}"
        }

        var episodios: List<EpisodioFuente> = emptyList()
        if (!paso("episodios") {
                episodios = fuente.episodios(urlAnime)
                check(episodios.isNotEmpty()) { tr("lista vacía") }
                "${episodios.size} episodios. Primero: ${episodios.first().urlEpisodio}"
            }) return terminar(informe)

        paso("video") {
            val v = fuente.video(episodios.first().urlEpisodio) ?: error(tr("no se encontró el video"))
            v.take(120)
        }
        opcional("servidores", { fuente.servidores(episodios.first().urlEpisodio) }) { (it as Servidor).nombre }
        return terminar(informe)
    }

    private fun terminar(informe: StringBuilder): String = informe.toString().also { Log.i(TAG, it) }
}
