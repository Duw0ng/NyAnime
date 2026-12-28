package com.duwongsoftware.nyanime.escritorio.nucleo

import org.json.JSONArray
import org.json.JSONObject

/**
 * En qué web prefiere ver el usuario cada anime. Se guardan juntas las fichas del mismo anime en distintas webs, y cuál
 * eligió: al abrir cualquiera se va a la elegida.
 */
class LibroWebs(leer: () -> JSONArray, private val escribir: (JSONArray) -> Unit) {
    /** Un anime en una web. [seguro]: se comprobó que tiene los mismos episodios (no lo eligió el usuario a ojo). */
    data class Lugar(val web: String, val url: String, val titulo: String, val imagen: String, val seguro: Boolean)
    private class Grupo(var elegida: String, val lugares: LinkedHashMap<String, Lugar>)

    private val grupos = ArrayList<Grupo>()

    init {
        runCatching {
            val a = leer()
            for (i in 0 until a.length()) {
                val o = a.optJSONObject(i) ?: continue
                val l = o.optJSONArray("webs") ?: continue
                val m = LinkedHashMap<String, Lugar>()
                for (j in 0 until l.length()) l.optJSONObject(j)?.let { m[it.getString("w")] = Lugar(it.getString("w"), it.getString("u"), it.optString("t"), it.optString("i"), it.optBoolean("s")) }
                if (m.size > 1 && o.optString("elegida") in m) grupos += Grupo(o.optString("elegida"), m)
            }
        }
    }

    private fun igual(a: String, b: String) = a.trim().trimEnd('/').equals(b.trim().trimEnd('/'), ignoreCase = true)
    private fun de(url: String) = grupos.firstOrNull { g -> g.lugares.values.any { igual(it.url, url) } }

    /** El lugar elegido para el anime de [url], o null si nunca se eligió o ya es ese. */
    @Synchronized fun elegida(url: String): Lugar? = de(url)?.let { it.lugares[it.elegida] }?.takeIf { !igual(it.url, url) }

    /** Las otras webs donde ya se sabe que está, por id de web. */
    @Synchronized fun conocidas(url: String): Map<String, Lugar> = de(url)?.lugares?.filterValues { !igual(it.url, url) }.orEmpty()

    /** Igual para todas las fichas del mismo anime. */
    @Synchronized fun clave(url: String): String = de(url)?.lugares?.values?.first()?.url ?: url

    /** El usuario pasó de [desde] a [hasta]. */
    @Synchronized fun elegir(desde: Lugar, hasta: Lugar) {
        val g = de(desde.url) ?: de(hasta.url) ?: Grupo(hasta.web, LinkedHashMap()).also { grupos += it }
        de(hasta.url)?.takeIf { it !== g }?.let { otro -> otro.lugares.forEach { (w, l) -> g.lugares.putIfAbsent(w, l) }; grupos.remove(otro) }
        if (g.lugares[desde.web]?.let { igual(it.url, desde.url) } != true) g.lugares[desde.web] = desde
        g.lugares[hasta.web] = hasta
        g.elegida = hasta.web
        guardar()
    }

    private fun guardar() = escribir(JSONArray().also { a ->
        grupos.forEach { g ->
            a.put(JSONObject().put("elegida", g.elegida).put("webs", JSONArray().also { l ->
                g.lugares.values.forEach { l.put(JSONObject().put("w", it.web).put("u", it.url).put("t", it.titulo).put("i", it.imagen).put("s", it.seguro)) }
            }))
        }
    })
}

object WebPreferida {
    private val libro by lazy { LibroWebs({ Datos.leerLista("webs_preferidas.json") }) { Datos.guardarTexto("webs_preferidas.json", it.toString()) } }

    /** La ficha que hay que abrir en lugar de [url], si se eligió otra web y su extensión sigue puesta. */
    fun para(url: String): LibroWebs.Lugar? = libro.elegida(url)?.takeIf { Fuentes.porUrl(it.url) != null }
    fun conocidas(url: String) = libro.conocidas(url)
    fun clave(url: String) = libro.clave(url)

    fun elegir(desde: LibroWebs.Lugar, hasta: LibroWebs.Lugar) {
        // Lo ya visto se pasa solo si se sabe que los episodios coinciden. Sin título no se anota en AniList / MyAnimeList
        if (hasta.seguro) Biblioteca.vistos(desde.url).let { v -> if (v.isNotEmpty()) Biblioteca.marcar(hasta.url, v, true) }
        libro.elegir(desde, hasta)
    }
}
