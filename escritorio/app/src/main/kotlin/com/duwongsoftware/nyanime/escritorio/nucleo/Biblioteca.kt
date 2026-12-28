package com.duwongsoftware.nyanime.escritorio.nucleo

import com.duwongsoftware.nyanime.sincro.Fichas
import com.duwongsoftware.nyanime.sincro.Numeros
import com.duwongsoftware.nyanime.sincro.Registro
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject

data class AnimeGuardado(
    val urlAnime: String,
    val titulo: String,
    val imagen: String,
    val fuente: String,
    val fecha: Long = System.currentTimeMillis()
)

/** Un anime en "Seguir viendo": el último episodio que se abrió y por dónde iba. */
data class EntradaHistorial(
    val urlAnime: String,
    val titulo: String,
    val imagen: String,
    val urlEpisodio: String,
    val numero: Int,
    val posicionMs: Long = 0,
    val duracionMs: Long = 0,
    val fecha: Long = System.currentTimeMillis(),
    /** Cuántos episodios tenía el anime (0 = no se sabe). */
    val total: Int = 0
) {
    val progreso: Float get() = if (duracionMs > 0) (posicionMs.toFloat() / duracionMs).coerceIn(0f, 1f) else 0f
}

/** Favoritos, historial y episodios vistos, guardados en JSON en la carpeta de datos. */
object Biblioteca {
    private const val FAVORITOS = "favoritos.json"
    private const val HISTORIAL = "historial.json"
    private const val VISTOS = "vistos.json"

    private fun clave(url: String) = url.trim().trimEnd('/')

    /** Cambia cada vez que se guarda algo, para que las pantallas se actualicen. */
    private val _cambios = MutableStateFlow(0)
    val cambios: StateFlow<Int> = _cambios
    private fun avisar() { _cambios.value++ }

    // ------------------------------------------------------------ favoritos

    private val favoritosLista: MutableList<AnimeGuardado> by lazy {
        val arr = Datos.leerLista(FAVORITOS)
        MutableList(arr.length()) { i ->
            val o = arr.getJSONObject(i)
            AnimeGuardado(o.optString("url"), o.optString("titulo"), o.optString("imagen"), o.optString("fuente"), o.optLong("fecha"))
        }
    }

    @Synchronized fun favoritos(): List<AnimeGuardado> = favoritosLista.sortedByDescending { it.fecha }

    @Synchronized fun esFavorito(url: String) = favoritosLista.any { clave(it.urlAnime) == clave(url) }

    @Synchronized fun alternarFavorito(anime: AnimeGuardado): Boolean {
        val estaba = favoritosLista.removeAll { clave(it.urlAnime) == clave(anime.urlAnime) }
        if (!estaba) favoritosLista += anime.copy(fecha = System.currentTimeMillis())
        guardarFavoritos()
        avisar()
        return !estaba
    }

    private fun guardarFavoritos() {
        Datos.guardarTexto(FAVORITOS, JSONArray(favoritosLista.map {
            JSONObject().put("url", it.urlAnime).put("titulo", it.titulo).put("imagen", it.imagen)
                .put("fuente", it.fuente).put("fecha", it.fecha)
        }).toString(1))
    }

    // ------------------------------------------------------------ historial

    private val historialLista: MutableList<EntradaHistorial> by lazy {
        val arr = Datos.leerLista(HISTORIAL)
        MutableList(arr.length()) { i -> entradaDe(arr.getJSONObject(i)) }
    }

    @Synchronized fun historial(): List<EntradaHistorial> = historialLista.sortedByDescending { it.fecha }

    @Synchronized fun historialDe(urlAnime: String): EntradaHistorial? =
        historialLista.firstOrNull { clave(it.urlAnime) == clave(urlAnime) }

    @Synchronized fun registrar(entrada: EntradaHistorial) {
        historialLista.removeAll { clave(it.urlAnime) == clave(entrada.urlAnime) }
        historialLista += entrada
        while (historialLista.size > 300) historialLista.remove(historialLista.minBy { it.fecha })
        guardarHistorial()
    }

    /** Completa la portada de un anime del historial que no la tenía. */
    @Synchronized fun ponerPortada(urlAnime: String, imagen: String) {
        val i = historialLista.indexOfFirst { clave(it.urlAnime) == clave(urlAnime) && it.imagen.isBlank() }
        if (i < 0 || imagen.isBlank()) return
        historialLista[i] = historialLista[i].copy(imagen = imagen)
        guardarHistorial()
    }

    @Synchronized fun quitarDelHistorial(urlAnime: String) {
        historialLista.removeAll { clave(it.urlAnime) == clave(urlAnime) }
        guardarHistorial()
    }

    @Synchronized fun borrarHistorial() {
        historialLista.clear()
        guardarHistorial()
    }

    private fun guardarHistorial() {
        Datos.guardarTexto(HISTORIAL, JSONArray(historialLista.map { it.aJson() }).toString(1))
        avisar()
    }

    // ------------------------------------------------------------ episodios vistos

    private val vistosMapa: MutableMap<String, MutableSet<Int>> by lazy {
        val o = Datos.leerObjeto(VISTOS)
        o.keySet().associateWith { k ->
            val arr = o.optJSONArray(k) ?: JSONArray()
            MutableList(arr.length()) { arr.optInt(it) }.toMutableSet()
        }.toMutableMap()
    }

    @Synchronized fun vistos(urlAnime: String): Set<Int> = vistosMapa[clave(urlAnime)]?.toSet().orEmpty()

    /** Con [titulo], además se anota en AniList / MyAnimeList si hay una cuenta conectada. */
    @Synchronized fun marcar(urlAnime: String, numeros: Collection<Int>, visto: Boolean, titulo: String = ""): Set<Int> {
        val set = vistosMapa.getOrPut(clave(urlAnime)) { mutableSetOf() }
        if (visto) set.addAll(numeros) else set.removeAll(numeros.toSet())
        guardarVistos()
        avisar()
        if (visto && titulo.isNotBlank()) Seguimiento.alVer(urlAnime, titulo, set.toSet())
        return set.toSet()
    }

    private fun guardarVistos() {
        val o = JSONObject()
        vistosMapa.forEach { (k, v) -> if (v.isNotEmpty()) o.put(k, JSONArray(v.sorted())) }
        Datos.guardarTexto(VISTOS, o.toString())
    }

    @Synchronized fun todosLosVistos(): Map<String, Set<Int>> = vistosMapa.filterValues { it.isNotEmpty() }.mapValues { it.value.toSet() }

    // ------------------------------------------------------------ sincronización

    /** Deja las cosas como las tiene el otro equipo (ver SincroPC). */
    @Synchronized fun aplicarSincro(cambios: List<Registro>) {
        fun es(url: String, r: Registro) = Fichas.clave(url) == r.clave.drop(2)
        for (r in cambios) {
            val v = r.valor
            val url = v?.optString("url").orEmpty()
            when (r.tipo) {
                'f' -> if (v == null) favoritosLista.removeAll { es(it.urlAnime, r) }
                    else if (favoritosLista.none { es(it.urlAnime, r) }) favoritosLista += AnimeGuardado(url, v.optString("t"), v.optString("i"), Fuentes.porUrl(url)?.id ?: "")
                'v' -> {
                    val claves = vistosMapa.keys.filter { es(it, r) }
                    claves.forEach { vistosMapa.remove(it) }
                    if (v != null) vistosMapa[claves.firstOrNull() ?: clave(url)] = Numeros.leer(v.optString("n")).toMutableSet()
                }
                'h' -> if (v != null) {
                    val actual = historialLista.firstOrNull { es(it.urlAnime, r) }
                    historialLista.removeAll { es(it.urlAnime, r) }
                    historialLista += EntradaHistorial(actual?.urlAnime ?: url, v.optString("t").ifBlank { actual?.titulo.orEmpty() },
                        v.optString("i").ifBlank { actual?.imagen.orEmpty() }, v.optString("e"), v.optInt("c"), v.optLong("p"), v.optLong("d"),
                        if (r.fecha > 0) r.fecha else System.currentTimeMillis(), maxOf(v.optInt("m"), actual?.total ?: 0))
                }
            }
        }
        while (historialLista.size > 300) historialLista.remove(historialLista.minBy { it.fecha })
        guardarFavoritos()
        guardarVistos()
        guardarHistorial() // también avisa a las pantallas
    }

    // ------------------------------------------------------------ importar un respaldo

    class Sumado(val favoritos: Int, val historial: Int, val vistos: Int)

    /**
     * Suma lo de un respaldo sin borrar nada. Si un anime ya estaba en el historial, gana lo más reciente cuando las
     * fechas son reales (respaldo de otra PC) y, si no (respaldo de Android, que no las guarda), lo más avanzado.
     */
    @Synchronized fun sumar(favoritos: List<AnimeGuardado>, historial: List<EntradaHistorial>, fechasReales: Boolean, vistos: Map<String, Set<Int>>): Sumado {
        var f = 0
        for (a in favoritos) if (!esFavorito(a.urlAnime)) { favoritosLista += a; f++ }
        var h = 0
        for (e in historial) {
            val actual = historialDe(e.urlAnime)
            val gana = when {
                actual == null -> true
                fechasReales -> e.fecha > actual.fecha
                else -> e.numero > actual.numero || (e.numero == actual.numero && e.posicionMs > actual.posicionMs)
            }
            if (!gana) continue
            historialLista.removeAll { clave(it.urlAnime) == clave(e.urlAnime) }
            historialLista += if (actual == null) e else e.copy(titulo = e.titulo.ifBlank { actual.titulo },
                imagen = e.imagen.ifBlank { actual.imagen }, fecha = maxOf(e.fecha, actual.fecha), total = maxOf(e.total, actual.total))
            h++
        }
        while (historialLista.size > 300) historialLista.remove(historialLista.minBy { it.fecha })
        var v = 0
        for ((url, numeros) in vistos) if (vistosMapa.getOrPut(clave(url)) { mutableSetOf() }.addAll(numeros)) v++
        guardarFavoritos()
        guardarVistos()
        guardarHistorial() // también avisa a las pantallas
        return Sumado(f, h, v)
    }
}
