package com.duwongsoftware.NyAnime.Utiles

import android.content.Context
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Lo que el usuario hace en la app, para el recomendador.
 *
 * Cada anime con el que interactuó tiene un "peso" que suma según lo que hizo:
 *   abrir la ficha = 1 · ver un episodio = 3 · agregar a favoritos = 6
 *   "No me interesa" = lo saca de las recomendaciones para siempre.
 * Todo se guarda solo en el celular (perfil_usuario.json).
 */
object PerfilUsuario {

    const val PESO_FICHA = 1f
    const val PESO_EPISODIO = 3f
    const val PESO_FAVORITO = 6f
    private const val PESO_MAXIMO = 40f
    private const val ARCHIVO = "perfil_usuario.json"
    private const val TAG = "PerfilUsuario"

    data class Interaccion(
        val slug: String,
        val url: String,
        val titulo: String,
        val imagen: String,
        val peso: Float,
        val ultimaVez: Long,
        val generos: Set<String>,
        val tipo: String,
        val favorito: Boolean,
        val oculto: Boolean
    )

    private var datos: MutableMap<String, Interaccion>? = null
    private var importado = false

    @Synchronized
    fun interacciones(context: Context): List<Interaccion> = cargar(context).values.toList()

    @Synchronized
    fun vacio(context: Context): Boolean = cargar(context).values.none { !it.oculto }

    /** Al abrir la ficha de un anime (con sus géneros, que se leen de la página). */
    fun registrarFicha(context: Context, url: String, titulo: String, imagen: String, generos: Set<String>, tipo: String) =
        registrar(context, url, titulo, imagen, PESO_FICHA, generos, tipo)

    /** Al ver un episodio. */
    fun registrarEpisodio(context: Context, url: String, titulo: String, imagen: String = "") =
        registrar(context, url, titulo, imagen, PESO_EPISODIO)

    /** Al agregar o quitar de favoritos. */
    @Synchronized
    fun favorito(context: Context, url: String, titulo: String, imagen: String, agregado: Boolean) {
        val mapa = cargar(context)
        val slug = IndiceAnimes.slugDe(url)
        if (slug.isEmpty()) return
        val actual = mapa[slug]
        val base = actual ?: nueva(slug, url, titulo, imagen)
        mapa[slug] = base.copy(
            favorito = agregado,
            peso = (base.peso + if (agregado) PESO_FAVORITO else -PESO_FAVORITO).coerceIn(0f, PESO_MAXIMO),
            ultimaVez = System.currentTimeMillis()
        )
        guardar(context)
    }

    /** "No me interesa": no se vuelve a recomendar ni cuenta para los gustos. */
    @Synchronized
    fun ocultar(context: Context, url: String, titulo: String) {
        val mapa = cargar(context)
        val slug = IndiceAnimes.slugDe(url)
        if (slug.isEmpty()) return
        mapa[slug] = (mapa[slug] ?: nueva(slug, url, titulo, "")).copy(oculto = true)
        guardar(context)
    }

    @Synchronized
    fun registrar(context: Context, url: String, titulo: String, imagen: String, peso: Float,
                  generos: Set<String> = emptySet(), tipo: String = "", cuando: Long = System.currentTimeMillis()) {
        val slug = IndiceAnimes.slugDe(url)
        if (slug.isEmpty()) return
        val mapa = cargar(context)
        // En jkanime la ficha se arma con el slug; en otras webs se guarda el link tal cual
        // (al ver un episodio, la app pasa el link de la ficha del anime)
        val actual = mapa[slug] ?: nueva(slug, IndiceAnimes.fichaDeSlug(slug) ?: url, titulo, imagen)
        mapa[slug] = actual.copy(
            titulo = titulo.ifBlank { actual.titulo },
            imagen = imagen.ifBlank { actual.imagen },
            peso = (actual.peso + peso).coerceAtMost(PESO_MAXIMO),
            ultimaVez = maxOf(actual.ultimaVez, cuando),
            generos = if (generos.isNotEmpty()) generos else actual.generos,
            tipo = tipo.ifBlank { actual.tipo }
        )
        guardar(context)
    }

    /**
     * La primera vez, se arma el perfil con lo que ya había en la app (favoritos e historial),
     * así las recomendaciones sirven desde el primer día.
     */
    @Synchronized
    fun importarSiHaceFalta(context: Context, favoritos: List<Triple<String, String, String>>,
                            historial: List<Pair<String, String>>) {
        val prefs = context.getSharedPreferences("Recomendaciones", Context.MODE_PRIVATE)
        if (importado || prefs.getBoolean("Importado", false)) { importado = true; return }
        val mapa = cargar(context)
        val ahora = System.currentTimeMillis()
        // favoritos: (nombre, url, imagen)
        favoritos.forEach { (nombre, url, img) ->
            val slug = IndiceAnimes.slugDe(url)
            if (slug.isNotEmpty() && slug !in mapa) {
                mapa[slug] = nueva(slug, url, nombre, img).copy(peso = PESO_FAVORITO, favorito = true, ultimaVez = ahora)
            }
        }
        // historial: (nombre del anime, link del episodio) -> los más recientes pesan más
        historial.withIndex().forEach { (i, par) ->
            val slug = IndiceAnimes.slugDe(par.second)
            if (slug.isEmpty()) return@forEach
            // Del historial solo hay link de episodio: la ficha se puede armar únicamente en jkanime
            val ficha = IndiceAnimes.fichaDeSlug(slug) ?: return@forEach
            val actual = mapa[slug] ?: nueva(slug, ficha, par.first, "")
            mapa[slug] = actual.copy(
                peso = (actual.peso + PESO_EPISODIO).coerceAtMost(PESO_MAXIMO),
                // Sin fecha guardada: se reparte hacia atrás (1 hora por registro) para mantener el orden
                ultimaVez = maxOf(actual.ultimaVez, ahora - (historial.size - i) * 3_600_000L)
            )
        }
        guardar(context)
        prefs.edit().putBoolean("Importado", true).apply()
        importado = true
        Log.i(TAG, "Perfil importado: ${mapa.size} animes")
    }

    private fun nueva(slug: String, url: String, titulo: String, imagen: String) = Interaccion(
        slug = slug, url = url, titulo = titulo, imagen = imagen, peso = 0f, ultimaVez = 0L,
        generos = emptySet(), tipo = "", favorito = false, oculto = false
    )

    // ----------------------------------------------------------------------
    private fun cargar(context: Context): MutableMap<String, Interaccion> {
        datos?.let { return it }
        val mapa = LinkedHashMap<String, Interaccion>()
        try {
            val archivo = File(context.applicationContext.filesDir, ARCHIVO)
            if (archivo.exists()) {
                val arr = JSONArray(archivo.readText())
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val gen = o.optJSONArray("generos")
                    val inter = Interaccion(
                        slug = o.getString("slug"), url = o.optString("url"), titulo = o.optString("titulo"),
                        imagen = o.optString("imagen"), peso = o.optDouble("peso", 0.0).toFloat(),
                        ultimaVez = o.optLong("ultimaVez"),
                        generos = if (gen == null) emptySet() else (0 until gen.length()).map { gen.getString(it) }.toSet(),
                        tipo = o.optString("tipo"), favorito = o.optBoolean("favorito"), oculto = o.optBoolean("oculto")
                    )
                    mapa[inter.slug] = inter
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Perfil dañado, se empieza de nuevo", e)
        }
        datos = mapa
        return mapa
    }

    private fun guardar(context: Context) {
        val mapa = datos ?: return
        try {
            val arr = JSONArray()
            mapa.values.forEach { a ->
                arr.put(JSONObject().put("slug", a.slug).put("url", a.url).put("titulo", a.titulo)
                    .put("imagen", a.imagen).put("peso", a.peso.toDouble()).put("ultimaVez", a.ultimaVez)
                    .put("generos", JSONArray(a.generos.toList())).put("tipo", a.tipo)
                    .put("favorito", a.favorito).put("oculto", a.oculto))
            }
            File(context.applicationContext.filesDir, ARCHIVO).writeText(arr.toString())
        } catch (e: Exception) {
            Log.e(TAG, "No se pudo guardar el perfil", e)
        }
    }
}
