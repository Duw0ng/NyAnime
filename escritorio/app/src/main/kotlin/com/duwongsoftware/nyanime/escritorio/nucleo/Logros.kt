package com.duwongsoftware.nyanime.escritorio.nucleo

import com.duwongsoftware.nyanime.idioma.tr
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.duwongsoftware.nyanime.logros.DatosLogros
import com.duwongsoftware.nyanime.logros.EstadoLogro
import com.duwongsoftware.nyanime.logros.LibroLogros
import com.duwongsoftware.nyanime.sincro.Fichas

object Logros {
    private val libro by lazy { LibroLogros(Datos.archivo("logros.json")) }

    /** Lo que falta avisar. Se muestra cuando no se está viendo un episodio. */
    var avisos by mutableStateOf<List<String>>(emptyList())

    fun contar(que: String) = libro.contar(que)
    fun marcar(que: String) = libro.marcar(que)

    private fun datos(): DatosLogros {
        val r = MisEstadisticas.resumen()
        val vistos = Biblioteca.todosLosVistos()
        val porClave = HashMap<String, Set<Int>>()
        for ((u, n) in vistos) Fichas.clave(u)?.let { porClave[it] = porClave[it].orEmpty() + n }
        return DatosLogros(
            horas = r.ms / 3_600_000,
            episodios = maxOf(vistos.values.sumOf { it.size }, r.episodios).toLong(),
            alDia = Biblioteca.historial().count { h -> h.total > 0 && (Fichas.clave(h.urlAnime)?.let { porClave[it] }?.size ?: 0) >= h.total }.toLong(),
            racha = r.racha.toLong(),
            mejorDia = (r.mejorDia?.second ?: 0) / 3_600_000,
            generos = r.animes.flatMapTo(HashSet()) { Recomendaciones.generosDe(it.url, it.titulo) }.size.toLong(),
            favoritos = Biblioteca.favoritos().size.toLong(),
            listas = MisListas.listas.todas().count { !it.fija }.toLong(),
            cuentas = libro.cuentas()
        )
    }

    /** Todos, con lo que falta de cada uno. No usar en el hilo de la ventana. */
    fun estado(): List<EstadoLogro> { val d = datos(); avisar(libro.revisar(d)); return libro.estado(d) }

    fun revisar() = avisar(libro.revisar(datos()))

    private fun avisar(r: LibroLogros.Revision) {
        if (r.nuevos.isEmpty()) return
        val textos = if (r.primeraVez && r.nuevos.size > 1) listOf(tr("Ya tenés {0} logros por lo que viste. Están en Biblioteca → Logros", r.nuevos.size))
            else r.nuevos.map { tr("Logro conseguido: {0}", it.nombre) }
        synchronized(this) { avisos = avisos + textos }
    }

    fun avisado() = synchronized(this) { avisos = avisos.drop(1) }
}
