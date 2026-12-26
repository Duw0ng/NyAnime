package com.duwongsoftware.nyanime.escritorio.nucleo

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
    val fecha: Long = System.currentTimeMillis()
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
        Datos.guardarTexto(FAVORITOS, JSONArray(favoritosLista.map {
            JSONObject().put("url", it.urlAnime).put("titulo", it.titulo).put("imagen", it.imagen)
                .put("fuente", it.fuente).put("fecha", it.fecha)
        }).toString(1))
        avisar()
        return !estaba
    }

    // ------------------------------------------------------------ historial

    private val historialLista: MutableList<EntradaHistorial> by lazy {
        val arr = Datos.leerLista(HISTORIAL)
        MutableList(arr.length()) { i ->
            val o = arr.getJSONObject(i)
            EntradaHistorial(
                o.optString("url"), o.optString("titulo"), o.optString("imagen"), o.optString("episodio"),
                o.optInt("numero"), o.optLong("posicion"), o.optLong("duracion"), o.optLong("fecha")
            )
        }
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

    @Synchronized fun quitarDelHistorial(urlAnime: String) {
        historialLista.removeAll { clave(it.urlAnime) == clave(urlAnime) }
        guardarHistorial()
    }

    @Synchronized fun borrarHistorial() {
        historialLista.clear()
        guardarHistorial()
    }

    private fun guardarHistorial() {
        Datos.guardarTexto(HISTORIAL, JSONArray(historialLista.map {
            JSONObject().put("url", it.urlAnime).put("titulo", it.titulo).put("imagen", it.imagen)
                .put("episodio", it.urlEpisodio).put("numero", it.numero).put("posicion", it.posicionMs)
                .put("duracion", it.duracionMs).put("fecha", it.fecha)
        }).toString(1))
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

    @Synchronized fun marcar(urlAnime: String, numeros: Collection<Int>, visto: Boolean): Set<Int> {
        val set = vistosMapa.getOrPut(clave(urlAnime)) { mutableSetOf() }
        if (visto) set.addAll(numeros) else set.removeAll(numeros.toSet())
        val o = JSONObject()
        vistosMapa.forEach { (k, v) -> if (v.isNotEmpty()) o.put(k, JSONArray(v.sorted())) }
        Datos.guardarTexto(VISTOS, o.toString())
        avisar()
        return set.toSet()
    }
}
