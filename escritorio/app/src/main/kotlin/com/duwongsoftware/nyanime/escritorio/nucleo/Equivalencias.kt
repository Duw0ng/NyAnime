package com.duwongsoftware.nyanime.escritorio.nucleo

import android.util.Log
import com.duwongsoftware.nyanime.api.Fuente
import com.duwongsoftware.nyanime.api.ResultadoBusqueda
import com.duwongsoftware.nyanime.sugerir.Titulos
import org.json.JSONObject

/**
 * Qué anime de otra web es cada uno del catálogo de JKAnime (beta). Se busca por título en la web y se guarda,
 * también los que no están, así cada uno se busca una sola vez.
 */
object Equivalencias {
    private const val TAG = "Equivalencias"
    private const val ARCHIVO = "equivalencias.json"
    private const val UN_DIA = 24L * 3_600_000
    /** Búsquedas por vez, para no abusar de la web. */
    private const val MAXIMO = 100
    internal var pausaMs = 500L

    private val datos: JSONObject by lazy { Datos.leerObjeto(ARCHIVO) }

    @Synchronized private fun de(fuente: String) = datos.optJSONObject(fuente) ?: JSONObject().also { datos.put(fuente, it) }
    /** Cuántas se encontraron ya en esa web. */
    @Synchronized fun cuantas(fuente: String): Int = de(fuente).let { o -> o.keySet().count { o.optJSONObject(it)?.has("u") == true } }

    class Buscador(private val f: Fuente) {
        private var pedidos = 0
        private var fallos = 0
        /** Quedaron títulos sin buscar (por el máximo o porque la web no contesta). */
        var incompleto = false
            private set

        fun buscar(a: AnimeJk): ResultadoBusqueda? {
            if (f.id == CatalogoJk.ID) return ResultadoBusqueda(a.titulo, a.url, a.imagen, a.tipo, a.estado)
            synchronized(Equivalencias) { de(f.id).optJSONObject(a.id.toString()) }?.let { o ->
                val dias = (System.currentTimeMillis() - o.optLong("f")) / UN_DIA
                if (o.has("u")) { if (dias < 60) return ResultadoBusqueda(o.optString("t"), o.optString("u"), o.optString("i"), o.optString("k")) }
                else if (dias < 10) return null // no estaba; se vuelve a probar más adelante
            }
            if (fallos >= 3 || pedidos >= MAXIMO) { incompleto = true; return null }
            val r = try { enLaWeb(a).also { fallos = 0 } } catch (e: Throwable) {
                fallos++
                incompleto = true
                Log.w(TAG, "No se pudo buscar ${a.titulo} en ${f.nombre}: ${e.message}")
                return null
            }
            synchronized(Equivalencias) {
                de(f.id).put(a.id.toString(), JSONObject().put("f", System.currentTimeMillis()).also { o ->
                    if (r != null) o.put("t", r.titulo).put("u", r.urlAnime).put("i", r.imagen).put("k", r.tipo)
                })
            }
            if (pedidos % 10 == 0) guardar()
            return r
        }

        private fun enLaWeb(a: AnimeJk): ResultadoBusqueda? {
            // Las primeras palabras alcanzan, y así no molestan los signos ni cómo escribe cada web la temporada
            val textos = listOf(a.titulo, a.corto).filter { it.isNotBlank() }
                .map { Titulos.clave(it).base.split(" ").take(4).joinToString(" ") }.filter { it.isNotBlank() }.distinct()
            for (t in textos) {
                pedidos++
                val resultados = f.buscar(t)
                Thread.sleep(pausaMs)
                elegir(a, resultados)?.let { return it }
            }
            return null
        }

        fun guardar() = synchronized(Equivalencias) { Datos.guardarTexto(ARCHIVO, datos.toString()) }
    }

    /** El que es el mismo anime. Si hay versión doblada y subtitulada, la subtitulada. */
    internal fun elegir(a: AnimeJk, resultados: List<ResultadoBusqueda>): ResultadoBusqueda? {
        val peli = Regex("pel[ií]cula|movie", RegexOption.IGNORE_CASE)
        val serie = Regex("serie|anime|tv", RegexOption.IGNORE_CASE)
        return resultados.filter { r ->
            val otroTipo = (peli.containsMatchIn(a.tipo) && serie.matches(r.tipo.trim())) || (serie.matches(a.tipo.trim()) && peli.containsMatchIn(r.tipo))
            !otroTipo && listOf(r.titulo, r.tituloCorto).filter { it.isNotBlank() }.map(Titulos::clave).any { c -> a.claves.any { Titulos.mismo(it, c) } }
        }.minByOrNull { r ->
            val exacto = a.claves.any { it.junto == Titulos.clave(r.titulo).junto }
            (if (exacto) 0 else 1) + (if (Titulos.palabras(r.titulo).any { it == "latino" || it == "castellano" }) 2 else 0)
        }
    }
}
