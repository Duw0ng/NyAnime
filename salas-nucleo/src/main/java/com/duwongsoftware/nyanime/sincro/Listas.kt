package com.duwongsoftware.nyanime.sincro

import com.duwongsoftware.nyanime.idioma.tr
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException

/**
 * Las listas de animes: "Para ver", "Pausados", "Abandonados" y las que se inventen. Lo usan Android y la PC.
 *
 * Un anime está en una sola de las tres primeras (dicen cómo va), y en todas las propias que se quiera.
 * Se guardan por anime, con las listas en las que está, para que dos equipos puedan cambiar animes distintos sin pisarse.
 */
class Listas(private val archivo: File, private val alCambiar: () -> Unit = {}) {
    class Lista(val id: String, val nombre: String) { val fija get() = id in ESTADOS }
    class Anime(val url: String, val titulo: String, val imagen: String, val fecha: Long, val listas: Set<String>)

    private val propias = LinkedHashMap<String, String>() // id -> nombre
    private val animes = LinkedHashMap<String, Anime>()

    init {
        runCatching { JSONObject(archivo.readText()) }.getOrNull()?.let { leer(it) }
    }

    private fun leer(o: JSONObject) {
        for (l in o.optJSONArray("listas")?.objetos().orEmpty()) if (l.optString("id").isNotBlank()) propias[l.optString("id")] = l.optString("nombre")
        for (a in o.optJSONArray("animes")?.objetos().orEmpty()) {
            val k = Fichas.clave(a.optString("url")) ?: continue
            animes[k] = Anime(a.optString("url"), a.optString("titulo"), a.optString("imagen"), a.optLong("fecha"), deTexto(a.optString("listas")))
        }
    }

    @Synchronized fun exportar(): JSONObject = JSONObject()
        .put("listas", JSONArray().also { l -> propias.forEach { (id, n) -> l.put(JSONObject().put("id", id).put("nombre", n)) } })
        .put("animes", JSONArray().also { l -> animes.values.forEach {
            l.put(JSONObject().put("url", it.url).put("titulo", it.titulo).put("imagen", it.imagen).put("fecha", it.fecha).put("listas", texto(it.listas)))
        } })

    private fun guardar() {
        val tmp = File(archivo.path + ".tmp")
        try {
            tmp.writeText(exportar().toString())
            if (!tmp.renameTo(archivo)) { archivo.delete(); tmp.renameTo(archivo) }
        } catch (e: IOException) {
            // Queda en memoria y se vuelve a intentar con el próximo cambio
        }
        alCambiar()
    }

    // ------------------------------------------------------------ mirar

    @Synchronized fun todas(): List<Lista> = NOMBRES.map { Lista(it.key, it.value) } + propias.map { Lista(it.key, it.value) }.sortedBy { it.nombre.lowercase() }

    /** Lo de una lista, de lo último que se agregó a lo primero. */
    @Synchronized fun en(id: String): List<Anime> = animes.values.filter { id in it.listas }.sortedByDescending { it.fecha }

    /** En qué listas está. */
    @Synchronized fun de(url: String): Set<String> = Fichas.clave(url)?.let { animes[it] }?.listas?.filter { it in ESTADOS || it in propias }?.toSet().orEmpty()

    // ------------------------------------------------------------ cambiar

    @Synchronized fun poner(url: String, titulo: String, imagen: String, id: String, esta: Boolean) {
        val k = Fichas.clave(url) ?: return
        val a = animes[k]
        val antes = a?.listas.orEmpty()
        val listas = if (!esta) antes - id else (if (id in ESTADOS) antes - ESTADOS else antes) + id
        if (listas == antes) return
        if (listas.isEmpty()) animes.remove(k)
        else animes[k] = Anime(a?.url ?: url, titulo.ifBlank { a?.titulo.orEmpty() }, imagen.ifBlank { a?.imagen.orEmpty() },
            if (esta || a == null) System.currentTimeMillis() else a.fecha, listas)
        guardar()
    }

    /** Se terminó un episodio: ya no está "para ver", ni pausado, ni abandonado. */
    @Synchronized fun alTerminar(url: String) {
        de(url).firstOrNull { it in ESTADOS }?.let { poner(url, "", "", it, false) }
    }

    /** Devuelve la lista creada, o la que ya tenía ese nombre. null si el nombre está vacío. */
    @Synchronized fun crear(nombre: String): Lista? {
        val n = nombre.trim().take(40)
        if (n.isEmpty()) return null
        todas().firstOrNull { it.nombre.equals(n, true) }?.let { return it }
        val id = Cifrado.azar(5).hex()
        propias[id] = n
        guardar()
        return Lista(id, n)
    }

    /** false si el nombre no sirve o ya lo tiene otra. */
    @Synchronized fun renombrar(id: String, nombre: String): Boolean {
        val n = nombre.trim().take(40)
        if (id !in propias || n.isEmpty() || todas().any { it.id != id && it.nombre.equals(n, true) }) return false
        propias[id] = n
        guardar()
        return true
    }

    /** Borra una lista propia. Los animes siguen en las demás. */
    @Synchronized fun borrar(id: String) {
        if (propias.remove(id) == null) return
        for ((k, a) in animes.toList()) if (id in a.listas) {
            if (a.listas.size == 1) animes.remove(k) else animes[k] = Anime(a.url, a.titulo, a.imagen, a.fecha, a.listas - id)
        }
        guardar()
    }

    /** Suma lo de un respaldo sin borrar nada. Devuelve cuántos animes nuevos hay. */
    @Synchronized fun sumar(o: JSONObject): Int {
        val otra = Listas(File("")).also { it.leer(o) }
        // La misma lista puede tener otro id si se creó en los dos lados
        val ids = otra.propias.mapValues { (id, nombre) ->
            if (id in propias) id else todas().firstOrNull { it.nombre.equals(nombre, true) }?.id ?: id.also { propias[it] = nombre }
        }
        var nuevos = 0
        for ((k, a) in otra.animes) {
            val mio = animes[k]
            val suyas = a.listas.map { ids[it] ?: it }.toSet()
            if (mio == null) { animes[k] = Anime(a.url, a.titulo, a.imagen, a.fecha, suyas); nuevos++ }
            else animes[k] = Anime(mio.url, mio.titulo.ifBlank { a.titulo }, mio.imagen.ifBlank { a.imagen }, mio.fecha, juntar(mio.listas, suyas))
        }
        guardar()
        return nuevos
    }

    // ------------------------------------------------------------ sincronizar

    @Synchronized fun registros(): List<Registro> =
        propias.map { (id, n) -> Registro("l|=$id", JSONObject().put("n", n)) } +
            animes.map { (k, a) -> Registro("l|$k", JSONObject().put("l", texto(a.listas)).put("t", a.titulo).put("i", a.imagen).put("url", a.url).put("m", a.fecha)) }

    @Synchronized fun aplicar(cambios: List<Registro>) {
        val mios = cambios.filter { it.tipo == 'l' }
        if (mios.isEmpty()) return
        for (r in mios) {
            val k = r.clave.drop(2)
            val v = r.valor
            when {
                k.startsWith("=") -> if (v == null) propias.remove(k.drop(1)) else propias[k.drop(1)] = v.optString("n")
                v == null -> animes.remove(k)
                else -> {
                    val a = animes[k]
                    animes[k] = Anime(v.optString("url").ifBlank { a?.url.orEmpty() }, v.optString("t").ifBlank { a?.titulo.orEmpty() },
                        v.optString("i").ifBlank { a?.imagen.orEmpty() }, v.optLong("m"), deTexto(v.optString("l")))
                }
            }
        }
        guardar()
    }

    companion object {
        const val PARA_VER = "ver"
        const val PAUSADOS = "pausa"
        const val ABANDONADOS = "dejado"
        private val NOMBRES = linkedMapOf(PARA_VER to tr("Para ver"), PAUSADOS to tr("Pausados"), ABANDONADOS to tr("Abandonados"))
        val ESTADOS: Set<String> = NOMBRES.keys

        internal fun texto(l: Set<String>) = l.sorted().joinToString(",")
        internal fun deTexto(t: String) = t.split(',').filter { it.isNotBlank() }.toSet()

        /** Todas las de los dos; si no coinciden en cómo va, queda lo de [mias]. */
        internal fun juntar(mias: Set<String>, otras: Set<String>): Set<String> =
            mias + if (mias.any { it in ESTADOS }) otras - ESTADOS else otras
    }
}
