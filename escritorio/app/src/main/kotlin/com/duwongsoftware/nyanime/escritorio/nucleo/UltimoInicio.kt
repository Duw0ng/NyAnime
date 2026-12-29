package com.duwongsoftware.nyanime.escritorio.nucleo

import com.duwongsoftware.nyanime.idioma.tr
import com.duwongsoftware.nyanime.api.EmisionProgramada
import com.duwongsoftware.nyanime.api.ResultadoBusqueda
import org.json.JSONArray
import org.json.JSONObject

/** Lo último que mostró el inicio de cada web, para cuando la web no responde. */
class CopiaInicio(private val datos: JSONObject, private val reloj: () -> Long = { System.currentTimeMillis() }, private val escribir: (String) -> Unit) {
    /** Una sección guardada y de cuándo es. */
    class Copia<T>(val fecha: Long, val lista: List<T>)

    private fun guardar(web: String, seccion: String, l: List<JSONObject>) {
        val w = datos.optJSONObject(web) ?: JSONObject().also { datos.put(web, it) }
        w.put(seccion, JSONObject().put("f", reloj()).put("l", JSONArray().also { a -> l.forEach { a.put(it) } }))
        escribir(datos.toString())
    }

    private fun <T> leer(web: String, seccion: String, uno: (JSONObject) -> T): Copia<T>? = runCatching {
        val o = datos.optJSONObject(web)?.optJSONObject(seccion) ?: return null
        val a = o.getJSONArray("l")
        Copia(o.getLong("f"), (0 until a.length()).map { uno(a.getJSONObject(it)) }).takeIf { it.lista.isNotEmpty() }
    }.getOrNull()

    @Synchronized fun guardarAnimes(web: String, seccion: String, l: List<ResultadoBusqueda>) {
        if (l.isNotEmpty()) guardar(web, seccion, l.take(MAXIMO).map { JSONObject().put("t", it.titulo).put("u", it.urlAnime).put("i", it.imagen).put("k", it.tipo).put("e", it.estado) })
    }
    @Synchronized fun animes(web: String, seccion: String) = leer(web, seccion) { ResultadoBusqueda(it.optString("t"), it.getString("u"), it.optString("i"), it.optString("k"), it.optString("e")) }

    @Synchronized fun guardarHorario(web: String, l: List<EmisionProgramada>) {
        if (l.isNotEmpty()) guardar(web, "horario", l.map { JSONObject().put("t", it.titulo).put("u", it.url).put("i", it.imagen).put("e", it.episodio).put("c", it.cuando) })
    }
    @Synchronized fun horario(web: String) = leer(web, "horario") { EmisionProgramada(it.optString("t"), it.getString("u"), it.optString("i"), it.optString("e"), it.optString("c")) }

    companion object {
        private const val MAXIMO = 60

        /** "recién", "hace 25 minutos", "hace 2 horas", "hace 3 días". */
        fun hace(ms: Long): String {
            val m = ms / 60_000
            fun n(c: Long, uno: String, varios: String) = tr("hace {0} {1}", c, if (c == 1L) uno else varios)
            return when {
                m < 2 -> tr("recién")
                m < 60 -> n(m, tr("minuto"), tr("minutos"))
                m < 48 * 60 -> n(m / 60, tr("hora"), tr("horas"))
                else -> n(m / 1440, tr("día"), tr("días"))
            }
        }
    }
}

object UltimoInicio {
    private const val ARCHIVO = "inicio.json"
    val copia by lazy { CopiaInicio(Datos.leerObjeto(ARCHIVO)) { Datos.guardarTexto(ARCHIVO, it) } }
}
