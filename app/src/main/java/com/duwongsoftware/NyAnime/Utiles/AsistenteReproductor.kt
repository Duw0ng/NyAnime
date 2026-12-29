package com.duwongsoftware.NyAnime.Utiles

import com.duwongsoftware.nyanime.idioma.tr
import android.content.Context
import android.graphics.Color
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.AppCompatButton
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.duwongsoftware.NyAnime.R
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.common.Player
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.Normalizer

/**
 * Ayudas del reproductor:
 *  - "Saltar opening" / "Saltar ending" en el segundo exacto de ESE episodio.
 *    Los tiempos salen de AniSkip (base colaborativa por episodio), así que respeta
 *    animes con escena antes del opening, openings de distinta duración, etc.
 *  - "Siguiente episodio en 10…" al empezar el ending (o al final si no hay datos),
 *    con botones "Ver ahora" y "Cancelar".
 *
 * Uso (en ExoPlayerActivity, una vez):
 *   AsistenteReproductor(this, { mPlayer }, nombreAnime, linkEpisodio, numeroEpisodio) { irAlSiguiente() }.iniciar()
 * donde irAlSiguiente() devuelve false si no hay siguiente episodio.
 */
class AsistenteReproductor(
    private val actividad: AppCompatActivity,
    private val reproductor: () -> ExoPlayer?,
    private val nombreAnime: String,
    private val linkEpisodio: String,
    private val episodio: Int?,
    private val controlesVisibles: () -> Boolean = { true },
    private val irAlSiguiente: () -> Boolean
) {
    private data class Tramo(val inicio: Double, val fin: Double)

    private var opening: Tramo? = null
    private var ending: Tramo? = null
    private var tiemposPedidos = false
    private var tiemposCargados = false
    private var cuentaCancelada = false
    private var cuentaActiva = false
    private var openingSaltado = false
    private var malId: Int? = null
    private var duracionEpisodio = 0.0
    /** Segundo donde el usuario marcó el inicio del opening (esperando que marque el fin). */
    private var marcaInicio: Double? = null

    private val prefsConfig = actividad.getSharedPreferences("Configuracion General", Context.MODE_PRIVATE)
    private val autoSiguiente get() = prefsConfig.getBoolean("AutoSiguiente", true)
    private val autoSaltar get() = prefsConfig.getBoolean("AutoSaltarOpening", false)

    /** Identifica al anime para guardar lo que marca el usuario (slug de jkanime o nombre). */
    private val claveAnime: String by lazy {
        (if (linkEpisodio.contains("jkanime.net")) IndiceAnimes.slugDe(linkEpisodio) else "")
            .ifEmpty { normalizar(nombreAnime).replace(' ', '-') }
    }

    private lateinit var botonSaltar: AppCompatButton
    private lateinit var botonMarcar: AppCompatButton
    private lateinit var tarjetaSiguiente: LinearLayout
    private lateinit var textoSiguiente: TextView

    fun iniciar() {
        crearVistas()
        actividad.lifecycleScope.launch {
            while (isActive) {
                revisar()
                delay(400)
            }
        }
    }

    // ------------------------------------------------------------------ cada 0,4 s

    private fun revisar() {
        val p = reproductor() ?: return
        val duracionMs = p.duration
        // Pedimos los tiempos cuando ya sabemos cuánto dura el episodio (AniSkip lo usa para elegir la versión correcta)
        if (!tiemposPedidos && duracionMs > 0 && episodio != null) {
            tiemposPedidos = true
            actividad.lifecycleScope.launch { cargarTiempos(duracionMs / 1000.0) }
        }
        // En la ventanita flotante (PiP) no se muestran botones
        if (actividad.isInPictureInPictureMode) {
            botonSaltar.isVisible = false
            botonMarcar.isVisible = false
            return
        }
        val seg = p.currentPosition / 1000.0

        // Botón de saltar
        val op = opening
        val ed = ending
        val tipica = if (op == null && tiemposCargados) duracionTipica() else null
        when {
            op != null && seg >= op.inicio - 1 && seg < op.fin - 2 -> {
                if (autoSaltar && !openingSaltado && seg >= op.inicio) {
                    openingSaltado = true
                    p.seekTo((op.fin * 1000).toLong())
                    botonSaltar.isVisible = false
                    Toast.makeText(actividad, tr("Opening saltado"), Toast.LENGTH_SHORT).show()
                } else mostrarSaltar(tr("Saltar opening"), op.fin)
            }
            ed != null && !hayCuentaPosible() && seg >= ed.inicio - 1 && seg < ed.fin - 2 -> mostrarSaltar(tr("Saltar ending"), ed.fin)
            // Sin datos para este episodio pero ya se marcó el opening en otro del mismo anime:
            // al tocar en cuanto empieza, salta exactamente lo que dura
            tipica != null && seg < 600 && controlesVisibles() && marcaInicio == null -> mostrarSaltarDuracion(tipica)
            else -> botonSaltar.isVisible = false
        }
        actualizarBotonMarcar(seg)

        // Siguiente episodio: al empezar el ending, o en los últimos 10 s si no hay datos
        if (!cuentaCancelada && !cuentaActiva && autoSiguiente && duracionMs > 0) {
            val empezoEnding = ed != null && seg >= ed.inicio && seg < ed.fin
            val casiTermina = ed == null && duracionMs - p.currentPosition in 1..10_000
            val termino = p.playbackState == Player.STATE_ENDED
            if ((empezoEnding || casiTermina || termino) && hayCuentaPosible()) empezarCuenta()
        }
    }

    private fun hayCuentaPosible() = autoSiguiente && !cuentaCancelada && irAlSiguientePosible()

    /** Sin ejecutarlo: el botón ⏭ del reproductor visible = hay siguiente. */
    private fun irAlSiguientePosible(): Boolean =
        actividad.findViewById<View>(R.id.next_button)?.let { it.isVisible && it.hasOnClickListeners() } == true

    private fun mostrarSaltar(texto: String, hasta: Double) {
        botonSaltar.text = texto
        botonSaltar.setOnClickListener {
            reproductor()?.seekTo((hasta * 1000).toLong())
            botonSaltar.isVisible = false
        }
        botonSaltar.isVisible = true
    }

    private fun mostrarSaltarDuracion(duracion: Double) {
        botonSaltar.text = tr("Saltar opening ({0} s)", duracion.toInt())
        botonSaltar.setOnClickListener {
            val p = reproductor() ?: return@setOnClickListener
            val inicio = p.currentPosition / 1000.0
            val fin = inicio + duracion
            p.seekTo((fin * 1000).toLong())
            opening = Tramo(inicio, fin)
            episodio?.let { guardarLocal(it, inicio, fin) }
            botonSaltar.isVisible = false
        }
        botonSaltar.isVisible = true
    }

    // ------------------------------------------------------------------ marcar el opening a mano

    private fun actualizarBotonMarcar(seg: Double) {
        // Si se marcó el inicio y pasó mucho (o volvió para atrás), se cancela
        marcaInicio?.let { if (seg < it || seg - it > 240) marcaInicio = null }
        val mostrar = tiemposCargados && episodio != null && seg < 900 &&
            ((opening == null && controlesVisibles()) || marcaInicio != null)
        botonMarcar.text = if (marcaInicio == null) tr("Marcar inicio del opening") else tr("Marcar fin del opening")
        botonMarcar.isVisible = mostrar
    }

    private fun alTocarMarcar() {
        val ep = episodio ?: return
        val ahora = (reproductor()?.currentPosition ?: return) / 1000.0
        val inicio = marcaInicio
        if (inicio == null) {
            marcaInicio = ahora
            Toast.makeText(actividad, tr("Listo. Tocá de nuevo cuando termine el opening"), Toast.LENGTH_LONG).show()
            return
        }
        marcaInicio = null
        val duracion = ahora - inicio
        if (duracion < 20 || duracion > 200) {
            Toast.makeText(actividad, tr("Un opening suele durar entre 20 s y 3 min. Probá marcarlo de nuevo."), Toast.LENGTH_LONG).show()
            return
        }
        opening = Tramo(inicio, ahora)
        guardarLocal(ep, inicio, ahora)
        enviarAAniSkip(ep, inicio, ahora)
        Toast.makeText(actividad, tr("Opening guardado para este anime. ¡Gracias!"), Toast.LENGTH_LONG).show()
    }

    /** Guarda el opening de este episodio y su duración como "típica" del anime. */
    private fun guardarLocal(ep: Int, inicio: Double, fin: Double) {
        cache.edit()
            .putString("local_${claveAnime}_$ep", JSONObject().put("i", inicio).put("f", fin).toString())
            .putFloat("dur_$claveAnime", (fin - inicio).toFloat())
            .apply()
    }

    private fun openingLocal(ep: Int): Tramo? = cache.getString("local_${claveAnime}_$ep", null)?.let {
        val o = JSONObject(it); Tramo(o.getDouble("i"), o.getDouble("f"))
    }

    private fun duracionTipica(): Double? = cache.getFloat("dur_$claveAnime", 0f).takeIf { it > 0 }?.toDouble()

    /** Comparte lo marcado con AniSkip para que le sirva a cualquier persona que vea ese episodio. */
    private fun enviarAAniSkip(ep: Int, inicio: Double, fin: Double) {
        val mal = malId ?: return
        if (duracionEpisodio <= 0) return
        var usuario = cache.getString("aniskip_usuario", null)
        if (usuario == null) {
            usuario = java.util.UUID.randomUUID().toString()
            cache.edit().putString("aniskip_usuario", usuario).apply()
        }
        val cuerpo = JSONObject()
            .put("skipType", "op")
            .put("providerName", "NyAnime")
            .put("startTime", Math.round(inicio * 1000) / 1000.0)
            .put("endTime", Math.round(fin * 1000) / 1000.0)
            .put("episodeLength", Math.round(duracionEpisodio * 1000) / 1000.0)
            .put("submitterId", usuario)
            .toString()
        actividad.lifecycleScope.launch(Dispatchers.IO) {
            try {
                val r = post("https://api.aniskip.com/v2/skip-times/$mal/$ep", cuerpo)
                Log.i(TAG, "Enviado a AniSkip: $r")
                cache.edit().remove("aniskip_${mal}_$ep").apply() // la próxima vez se consulta de nuevo
            } catch (e: Exception) {
                Log.w(TAG, "No se pudo enviar a AniSkip (queda guardado en el celular)", e)
            }
        }
    }

    private fun empezarCuenta() {
        cuentaActiva = true
        tarjetaSiguiente.isVisible = true
        actividad.lifecycleScope.launch {
            for (s in 10 downTo 1) {
                if (cuentaCancelada) { tarjetaSiguiente.isVisible = false; cuentaActiva = false; return@launch }
                textoSiguiente.text = tr("Siguiente episodio en {0}…", s)
                delay(1000)
            }
            if (!cuentaCancelada) {
                tarjetaSiguiente.isVisible = false
                irAlSiguiente()
            }
        }
    }

    // ------------------------------------------------------------------ vistas (encima del reproductor)

    private fun dp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(),
        actividad.resources.displayMetrics).toInt()

    private fun crearVistas() {
        val raiz = actividad.findViewById<FrameLayout>(android.R.id.content)

        botonSaltar = AppCompatButton(actividad).apply {
            setBackgroundResource(R.drawable.bg_pill_primary)
            setTextColor(Color.WHITE)
            isAllCaps = false
            textSize = 15f
            setPadding(dp(20), dp(8), dp(20), dp(8))
            isVisible = false
            elevation = dp(6).toFloat()
        }
        raiz.addView(botonSaltar, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.END).apply { setMargins(0, 0, dp(28), dp(96)) })

        // Aparece solo si este episodio no tiene datos del opening (y con los controles visibles)
        botonMarcar = AppCompatButton(actividad).apply {
            setBackgroundResource(R.drawable.bg_pill_oscuro)
            setTextColor(Color.WHITE)
            isAllCaps = false
            textSize = 13f
            alpha = 0.9f
            setPadding(dp(16), dp(6), dp(16), dp(6))
            isVisible = false
            elevation = dp(6).toFloat()
            setOnClickListener { alTocarMarcar() }
        }
        raiz.addView(botonMarcar, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.START).apply { setMargins(dp(28), 0, 0, dp(96)) })

        textoSiguiente = TextView(actividad).apply {
            setTextColor(Color.WHITE)
            textSize = 16f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }
        val verAhora = AppCompatButton(actividad).apply {
            text = tr("Ver ahora")
            isAllCaps = false
            setTextColor(Color.WHITE)
            setBackgroundResource(R.drawable.bg_pill_primary)
            setOnClickListener { cuentaCancelada = true; tarjetaSiguiente.isVisible = false; irAlSiguiente() }
        }
        val cancelar = AppCompatButton(actividad).apply {
            text = tr("Cancelar")
            isAllCaps = false
            setTextColor(Color.WHITE)
            setBackgroundResource(R.drawable.bg_pill_oscuro)
            setOnClickListener { cuentaCancelada = true; tarjetaSiguiente.isVisible = false }
        }
        val botones = LinearLayout(actividad).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(cancelar, LinearLayout.LayoutParams(dp(110), dp(40)).apply { marginEnd = dp(10) })
            addView(verAhora, LinearLayout.LayoutParams(dp(110), dp(40)))
        }
        tarjetaSiguiente = LinearLayout(actividad).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_pill_oscuro)
            setPadding(dp(18), dp(14), dp(18), dp(14))
            isVisible = false
            elevation = dp(8).toFloat()
            addView(textoSiguiente)
            addView(botones, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10) })
        }
        raiz.addView(tarjetaSiguiente, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.END).apply { setMargins(0, 0, dp(28), dp(96)) })
    }

    // ------------------------------------------------------------------ tiempos (AniSkip)

    private suspend fun cargarTiempos(duracionSeg: Double) {
        val ep = episodio ?: return
        duracionEpisodio = duracionSeg
        val tramos = withContext(Dispatchers.IO) {
            try {
                val mal = idMal()
                malId = mal
                if (mal == null) null else pedirSaltos(mal, ep, duracionSeg)
            } catch (e: Exception) {
                Log.w(TAG, "No se pudieron obtener los tiempos de opening/ending", e); null
            }
        }
        // Si AniSkip no tiene el opening, se usa el que marcó el usuario para este episodio (si hay)
        opening = tramos?.first ?: openingLocal(ep)
        ending = tramos?.second
        tiemposCargados = true
        Log.i(TAG, "Tiempos para $nombreAnime ep $ep -> opening=$opening ending=$ending")
    }

    private val cache = actividad.getSharedPreferences("saltos_opening", Context.MODE_PRIVATE)

    /** Un posible anime encontrado en alguna de las fuentes. */
    private class Candidato(val id: Int, val titulos: List<String>, val esTV: Boolean)

    /**
     * ID de MyAnimeList del anime (AniSkip lo usa). Se busca una vez y queda guardado.
     * Se prueban varias fuentes en orden: si una está caída o bloqueada en la red, sigue con la otra.
     */
    private fun idMal(): Int? {
        val slug = claveAnime
        val clave = "mal_$slug"
        val guardado = cache.getInt(clave, 0)
        if (guardado > 0) return guardado
        if (guardado < 0 && System.currentTimeMillis() - cache.getLong("${clave}_t", 0) < UN_DIA) return null

        val consultas = listOf(nombreAnime, slug.replace('-', ' ')).map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        val fuentes: List<Pair<String, (String) -> List<Candidato>>> = listOf(
            "MyAnimeList" to ::buscarEnMal,
            "AniList" to ::buscarEnAniList,
            "Jikan" to ::buscarEnJikan
        )
        var mejor: Pair<Int, Int>? = null  // (id, puntaje)
        var algunaRespondio = false
        fuentes@ for ((nombre, buscar) in fuentes) {
            for (q in consultas) {
                val candidatos = try { buscar(q).also { algunaRespondio = true } } catch (e: Exception) {
                    Log.w(TAG, "$nombre no respondió (${e.javaClass.simpleName}), pruebo otra fuente")
                    continue@fuentes
                }
                for (c in candidatos) {
                    val p = puntaje(c, consultas)
                    if (p > (mejor?.second ?: 0)) mejor = c.id to p
                }
                if ((mejor?.second ?: 0) >= 100) break@fuentes
            }
            if ((mejor?.second ?: 0) >= 85) break
        }
        val id = mejor?.takeIf { it.second >= 60 }?.first
        Log.i(TAG, "ID de MyAnimeList para \"$nombreAnime\": ${id ?: "no encontrado"}")
        // Si ninguna fuente respondió (sin internet), no se guarda nada: se reintenta en el próximo episodio
        if (id != null || algunaRespondio) {
            cache.edit().putInt(clave, id ?: -1).putLong("${clave}_t", System.currentTimeMillis()).apply()
        }
        return id
    }

    /** Buscador de la propia web de MyAnimeList. */
    private fun buscarEnMal(q: String): List<Candidato> {
        val json = JSONObject(get("https://myanimelist.net/search/prefix.json?type=anime&keyword=" + URLEncoder.encode(q, "UTF-8")))
        val items = json.optJSONArray("categories")?.optJSONObject(0)?.optJSONArray("items") ?: return emptyList()
        return (0 until items.length()).mapNotNull { i ->
            val o = items.optJSONObject(i) ?: return@mapNotNull null
            Candidato(o.optInt("id"), listOf(o.optString("name")),
                o.optJSONObject("payload")?.optString("media_type") == "TV")
        }.filter { it.id > 0 }
    }

    /** AniList (GraphQL): trae el id de MAL y todos los títulos (romaji, inglés, japonés, sinónimos). */
    private fun buscarEnAniList(q: String): List<Candidato> {
        val consulta = "query (\$q: String) { Page(perPage: 10) { media(search: \$q, type: ANIME) " +
            "{ idMal format title { romaji english native } synonyms } } }"
        val cuerpo = JSONObject().put("query", consulta).put("variables", JSONObject().put("q", q)).toString()
        val json = JSONObject(post("https://graphql.anilist.co", cuerpo))
        val lista = json.optJSONObject("data")?.optJSONObject("Page")?.optJSONArray("media") ?: return emptyList()
        return (0 until lista.length()).mapNotNull { i ->
            val m = lista.optJSONObject(i) ?: return@mapNotNull null
            val idMal = m.optInt("idMal", 0)
            if (idMal <= 0) return@mapNotNull null
            val titulos = mutableListOf<String>()
            m.optJSONObject("title")?.let { t -> listOf("romaji", "english", "native").forEach { k -> titulos += t.optString(k) } }
            m.optJSONArray("synonyms")?.let { s -> for (k in 0 until s.length()) titulos += s.optString(k) }
            Candidato(idMal, titulos, m.optString("format") == "TV")
        }
    }

    /** Jikan (API no oficial de MyAnimeList). */
    private fun buscarEnJikan(q: String): List<Candidato> {
        val json = JSONObject(get("https://api.jikan.moe/v4/anime?limit=10&q=" + URLEncoder.encode(q, "UTF-8")))
        val datos = json.optJSONArray("data") ?: return emptyList()
        return (0 until datos.length()).map { i ->
            val a = datos.getJSONObject(i)
            val titulos = mutableListOf(a.optString("title"), a.optString("title_english"))
            a.optJSONArray("title_synonyms")?.let { s -> for (k in 0 until s.length()) titulos += s.optString(k) }
            Candidato(a.optInt("mal_id"), titulos, a.optString("type") == "TV")
        }
    }

    /** 100 = título idéntico; 70-85 = uno contiene al otro. */
    private fun puntaje(c: Candidato, consultas: List<String>): Int {
        val buscados = consultas.map { normalizar(it) }
        var mejor = 0
        for (t in c.titulos.map { normalizar(it) }.filter { it.isNotEmpty() }) for (b in buscados) {
            val p = when {
                t == b -> 100
                t.startsWith(b) || b.startsWith(t) -> 85
                t.contains(b) || b.contains(t) -> 70
                else -> 0
            }
            if (p > mejor) mejor = p
        }
        // Las series (TV) son lo más probable en jkanime
        if (mejor > 0 && c.esTV) mejor += 2
        return mejor
    }

    /** Devuelve (opening, ending). Guarda en caché lo encontrado; si no hay datos, reintenta al día siguiente. */
    private fun pedirSaltos(mal: Int, ep: Int, duracion: Double): Pair<Tramo?, Tramo?>? {
        val clave = "aniskip_${mal}_$ep"
        cache.getString(clave, null)?.let { guardado ->
            val o = JSONObject(guardado)
            if (o.optBoolean("vacio") && System.currentTimeMillis() - o.optLong("t") < UN_DIA) return null
            if (!o.optBoolean("vacio")) return leerTramos(o.getJSONArray("r"))
        }
        // Primero con la duración real (elige la versión que coincide); si no, cualquier versión
        var resultados: JSONArray? = null
        for (largo in listOf(duracion.toInt(), 0)) {
            val r = JSONObject(get("https://api.aniskip.com/v2/skip-times/$mal/$ep?types[]=op&types[]=ed&episodeLength=$largo"))
            if (r.optBoolean("found")) { resultados = r.optJSONArray("results"); break }
        }
        if (resultados == null || resultados.length() == 0) {
            cache.edit().putString(clave, JSONObject().put("vacio", true).put("t", System.currentTimeMillis()).toString()).apply()
            return null
        }
        cache.edit().putString(clave, JSONObject().put("r", resultados).toString()).apply()
        return leerTramos(resultados)
    }

    private fun leerTramos(r: JSONArray): Pair<Tramo?, Tramo?> {
        var op: Tramo? = null
        var ed: Tramo? = null
        for (i in 0 until r.length()) {
            val o = r.getJSONObject(i)
            val intervalo = o.optJSONObject("interval") ?: continue
            val t = Tramo(intervalo.optDouble("startTime"), intervalo.optDouble("endTime"))
            if (t.inicio.isNaN() || t.fin.isNaN() || t.fin <= t.inicio) continue
            when (o.optString("skipType")) {
                "op" -> if (op == null) op = t
                "ed" -> if (ed == null) ed = t
            }
        }
        return op to ed
    }

    private fun post(url: String, cuerpo: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 6000
        c.readTimeout = 8000
        c.requestMethod = "POST"
        c.doOutput = true
        c.setRequestProperty("Content-Type", "application/json")
        c.setRequestProperty("Accept", "application/json")
        c.setRequestProperty("User-Agent", "NyAnime/1.0 (Android)")
        try {
            c.outputStream.use { it.write(cuerpo.toByteArray(Charsets.UTF_8)) }
            val flujo = if (c.responseCode in 200..299) c.inputStream else c.errorStream
            return flujo?.use { it.readBytes().toString(Charsets.UTF_8) } ?: "{}"
        } finally { c.disconnect() }
    }

    private fun get(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 6000
        c.readTimeout = 8000
        c.setRequestProperty("User-Agent", "NyAnime/1.0 (Android)")
        c.setRequestProperty("Accept", "application/json")
        try {
            // AniSkip responde 404 cuando no hay datos: igual trae JSON con found=false
            val flujo = if (c.responseCode in 200..299) c.inputStream else c.errorStream
            return flujo?.use { it.readBytes().toString(Charsets.UTF_8) } ?: "{}"
        } finally { c.disconnect() }
    }

    private fun normalizar(s: String): String =
        Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD)
            .replace(Regex("\\p{M}"), "")
            .replace(Regex("[^a-z0-9]+"), " ")
            .trim()

    companion object {
        private const val TAG = "AsistenteReproductor"
        private const val UN_DIA = 24L * 60 * 60 * 1000
    }
}
