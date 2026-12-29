package com.duwongsoftware.NyAnime.Actividades

import com.duwongsoftware.nyanime.idioma.trFrase
import com.duwongsoftware.nyanime.idioma.tr
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.duwongsoftware.NyAnime.Adaptadores.Recyclers.RecyclerView_Capitulos_Anime
import com.duwongsoftware.NyAnime.Clases.Anime_Episodes
import com.duwongsoftware.NyAnime.Utiles.EpisodiosVistos
import com.duwongsoftware.NyAnime.Utiles.Fuentes.EpisodiosActuales
import com.duwongsoftware.NyAnime.Utiles.Fuentes.Fuentes
import com.duwongsoftware.NyAnime.Utiles.Fuentes.WebPreferida
import com.duwongsoftware.NyAnime.Utiles.IndiceAnimes
import com.duwongsoftware.NyAnime.Utiles.IndiceGeneros
import com.duwongsoftware.NyAnime.Utiles.PerfilUsuario
import com.duwongsoftware.NyAnime.Utiles.Recomendador
import com.duwongsoftware.NyAnime.Utiles.Salas.EstiloSala
import com.duwongsoftware.NyAnime.Utiles.Salas.EstiloSala.dp
import com.duwongsoftware.NyAnime.Utiles.SincroAndroid
import com.duwongsoftware.NyAnime.inicio.RoomInicio
import com.duwongsoftware.nyanime.api.FichaAnime
import com.duwongsoftware.nyanime.sincro.Fichas
import com.duwongsoftware.nyanime.sincro.Listas
import com.duwongsoftware.nyanime.sugerir.Origen
import com.duwongsoftware.nyanime.sugerir.Propuesta
import com.duwongsoftware.nyanime.sugerir.QueMiro
import com.duwongsoftware.nyanime.sugerir.Tiempo
import com.squareup.picasso.Picasso
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** "¿Qué miro?": cuánto tiempo hay, de qué género, y sale una propuesta. */
class QueMiroActivity : AppCompatActivity() {
    private var tiempo: Tiempo? = null
    private var genero: String? = null
    private var todas: List<Propuesta> = emptyList()
    private var salieron: Set<String> = emptySet()
    private var actual: Propuesta? = null
    private var buscando = true
    private var abriendo = false

    private lateinit var tiempos: LinearLayout
    private lateinit var generos: LinearLayout
    private lateinit var resultado: LinearLayout
    private val listas get() = SincroAndroid.listas

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        supportActionBar?.hide()
        val c = this
        tiempos = LinearLayout(c)
        generos = LinearLayout(c)
        resultado = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        fun deslizable(l: LinearLayout) = HorizontalScrollView(c).apply { isHorizontalScrollBarEnabled = false; addView(l) }
        setContentView(ScrollView(c).apply {
            setBackgroundColor(EstiloSala.FONDO)
            isFillViewport = true
            addView(LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(c, 18), dp(c, 24), dp(c, 18), dp(c, 24))
                addView(EstiloSala.texto(c, tr("¿Qué miro?"), 28f, negrita = true))
                addView(EstiloSala.texto(c, tr("Sale de lo que dejaste empezado, tu lista Para ver y tus recomendaciones"), 14f, EstiloSala.SUAVE))
                espacio(16)
                addView(EstiloSala.texto(c, tr("¿Cuánto tiempo tenés?"), 16f, negrita = true))
                espacio(8)
                addView(deslizable(tiempos))
                espacio(14)
                addView(EstiloSala.texto(c, tr("¿De qué tenés ganas?"), 16f, negrita = true))
                espacio(8)
                addView(deslizable(generos))
                espacio(20)
                addView(resultado)
            })
        })
        armarOpciones()
        mostrar()
        lifecycleScope.launch {
            todas = pedir { propias() }
            if (actual == null) otra()
            sumar(pedir { nuevas() })
            // De lo que no está en el catálogo de JKAnime hay que pedir la ficha para saber los géneros
            if (pedir { listOf(completar()) }.firstOrNull() == true) {
                val propias = pedir { propias() }
                todas = (propias + todas.filter { it.origen == Origen.NUEVO }).distinctBy { it.url.trimEnd('/') }
                if (actual == null) otra()
            }
            buscando = false
            mostrar()
        }
    }

    private fun sumar(mas: List<Propuesta>) {
        todas = (todas + mas).distinctBy { it.url.trimEnd('/') }
        if (actual == null) otra()
    }

    private suspend fun <T> pedir(que: () -> List<T>): List<T> = try { withContext(Dispatchers.IO) { que() } } catch (e: CancellationException) { throw e } catch (e: Throwable) {
        Log.w("QueMiro", "No se pudo completar", e)
        emptyList()
    }

    // ------------------------------------------------------------ de dónde salen

    private class Extra(val generos: List<String>, val tipo: String, val total: Int?)
    private val extras = java.util.concurrent.ConcurrentHashMap<String, Extra>()

    private fun generosDe(url: String): List<String> = IndiceAnimes.porUrl(url)?.let { IndiceGeneros.generosDe(it.id).toList() }.orEmpty().ifEmpty { extras[url]?.generos.orEmpty() }
    private fun tipoDe(url: String): String = IndiceAnimes.porUrl(url)?.tipo ?: extras[url]?.tipo.orEmpty()

    private fun propias(): List<Propuesta> {
        val ctx = applicationContext
        val dejados = (listas.en(Listas.ABANDONADOS) + listas.en(Listas.PAUSADOS)).mapNotNull { Fichas.clave(it.url) }.toSet()
        val perfil = PerfilUsuario.interacciones(ctx).associateBy { it.slug }
        val minutos = ctx.getSharedPreferences("Actividades.ExoPlayerActivity", Context.MODE_PRIVATE)
        val empezados = RoomInicio.database_historial.HistorialDao().getAllTasks().sortedByDescending { it.id }
            .distinctBy { IndiceAnimes.slugDe(it.url) }.take(40).mapNotNull { h ->
                val slug = IndiceAnimes.slugDe(h.url)
                val cap = Regex("\\d+").find(h.CapAnime)?.value?.toIntOrNull() ?: return@mapNotNull null
                val ficha = IndiceAnimes.fichaDeSlug(slug) ?: perfil[slug]?.url?.let { Fichas.deEpisodio(it) ?: it } ?: Fichas.deEpisodio(h.url, cap) ?: return@mapNotNull null
                if (!Fuentes.sePuedeAbrir(ficha) || Fichas.clave(ficha) in dejados) return@mapNotNull null
                val visto = minutos.getLong(h.url, 0L)
                val dura = minutos.getLong(h.url + "_dur", 0L)
                val max = h.CapMax.toIntOrNull() ?: 0
                val terminado = dura > 0 && visto == 0L // el reproductor guarda 0 al terminar
                if (terminado && cap >= max) return@mapNotNull null
                Propuesta(ficha, h.NombreAnime.ifBlank { IndiceAnimes.porUrl(h.url)?.titulo ?: h.name },
                    perfil[slug]?.imagen?.ifBlank { null } ?: IndiceAnimes.porUrl(h.url)?.imagen.orEmpty(), Origen.SEGUIR,
                    generosDe(ficha).ifEmpty { perfil[slug]?.generos.orEmpty().toList() }, tipoDe(ficha),
                    episodio = if (terminado) cap + 1 else cap,
                    faltan = if (!terminado && dura > visto && visto > 60_000) ((dura - visto) / 60_000).toInt().coerceAtLeast(1) else null,
                    total = max.takeIf { it > 0 }, duracion = (dura / 60_000).toInt().takeIf { it > 0 })
            }.take(25)
        val yaEstan = empezados.mapNotNull { Fichas.clave(it.url) }.toSet()
        val paraVer = listas.en(Listas.PARA_VER).filter { Fuentes.sePuedeAbrir(it.url) && Fichas.clave(it.url) !in yaEstan }.map {
            Propuesta(it.url, it.titulo, it.imagen, Origen.PARA_VER, generosDe(it.url), tipoDe(it.url), total = extras[it.url]?.total)
        }
        return empezados + paraVer
    }

    private fun esNueva(url: String) = Fuentes.sePuedeAbrir(url) && listas.de(url).none { it in Listas.ESTADOS }

    private fun nuevas(): List<Propuesta> {
        val indice = IndiceAnimes.estado.value
        if (indice.listo && indice.animes.isNotEmpty()) {
            val r = Recomendador.calcular(applicationContext, indice.animes)
            val l = (r.paraVos + r.loMejorDe?.second.orEmpty() + r.porqueViste?.second.orEmpty()).distinctBy { it.anime.id }.filter { esNueva(it.anime.url) }
            if (l.isNotEmpty()) return l.mapIndexed { i, x ->
                Propuesta(x.anime.url, x.anime.titulo, x.anime.imagen, Origen.NUEVO, generosDe(x.anime.url), x.anime.tipo,
                    if (x.motivo.isBlank()) tr("Recomendado para vos") else tr("Recomendado: {0}", x.motivo), peso = 1.0 - 0.6 * i / l.size)
            }
        }
        val vistos = PerfilUsuario.interacciones(applicationContext).filter { it.peso > 0f || it.oculto }.map { it.slug }.toSet()
        val populares = Fuentes.principal()?.populares(1).orEmpty().filter { esNueva(it.urlAnime) && IndiceAnimes.slugDe(it.urlAnime) !in vistos }
        return populares.mapIndexed { i, a -> Propuesta(a.urlAnime, a.titulo, a.imagen, Origen.NUEVO, generosDe(a.urlAnime), a.tipo, tr("Popular"), peso = 1.0 - 0.6 * i / populares.size) }
    }

    /** Los más populares de un género, según el catálogo (si ya se bajó). */
    private fun deGenero(g: String): List<Propuesta> {
        val vistos = PerfilUsuario.interacciones(applicationContext).filter { it.peso > 0f || it.oculto }.map { it.slug }.toSet()
        val puesto = IndiceGeneros.rankingPopularidad()
        val buscado = QueMiro.genero(g)
        val l = IndiceAnimes.estado.value.animes.filter { a ->
            a.id in puesto && a.slug !in vistos && IndiceGeneros.generosDe(a.id).let { s -> "hentai" !in s && s.any { QueMiro.genero(it) == buscado } } && esNueva(a.url)
        }.sortedBy { puesto[it.id] }.take(20)
        return l.mapIndexed { i, a -> Propuesta(a.url, a.titulo, a.imagen, Origen.NUEVO, listOf(g), a.tipo, tr("Popular en {0}", g), peso = 1.0 - 0.6 * i / l.size) }
    }

    private fun completar(): Boolean {
        var algo = false
        for (a in listas.en(Listas.PARA_VER).filter { generosDe(it.url).isEmpty() }.take(12)) {
            val f: FichaAnime = try { Fuentes.paraFicha(a.url)?.ficha(a.url) ?: continue } catch (e: Throwable) {
                Log.w("QueMiro", "Sin ficha de ${a.titulo}: ${e.message}")
                continue
            }
            extras[a.url] = Extra(f.generos, f.datos.entries.firstOrNull { it.key.equals("Tipo", true) }?.value.orEmpty(), f.totalEpisodios)
            algo = true
        }
        return algo
    }

    // ------------------------------------------------------------ pantalla

    private fun LinearLayout.espacio(alto: Int = 10) = addView(View(context), LinearLayout.LayoutParams(1, dp(context, alto)))

    private fun armarOpciones() {
        fun LinearLayout.opcion(nombre: String, elegida: Boolean, alTocar: () -> Unit) = addView(EstiloSala.boton(context, nombre, lleno = elegida, alTocar = alTocar),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { rightMargin = dp(context, 8) })
        tiempos.removeAllViews()
        tiempos.opcion(tr("Me da igual"), tiempo == null) { tiempo = null; cambio() }
        Tiempo.values().forEach { t -> tiempos.opcion(t.nombre, tiempo == t) { tiempo = t; cambio() } }
        generos.removeAllViews()
        generos.opcion(tr("Cualquiera"), genero == null) { genero = null; cambio() }
        QueMiro.GENEROS.forEach { g ->
            generos.opcion(trFrase(g), genero == g) {
                genero = g
                cambio()
                lifecycleScope.launch { sumar(pedir { deGenero(g) }) }
            }
        }
    }

    private fun abrirFicha(p: Propuesta) {
        Animes_Info_Activity.url = p.url
        Animes_Info_Activity.TituloSecundario = p.titulo
        startActivity(Intent(this, Animes_Info_Activity::class.java))
    }

    /** Directo al episodio que toca. Si no se pueden traer los episodios, se abre la ficha. */
    private fun ver(p: Propuesta) {
        if (abriendo) return
        abriendo = true
        mostrar()
        lifecycleScope.launch {
            val ficha = WebPreferida.para(p.url)?.url ?: p.url
            val lista = pedir { Fuentes.paraFicha(ficha)?.episodios(ficha).orEmpty() }.sortedBy { it.numero }
            abriendo = false
            mostrar()
            if (lista.isEmpty()) return@launch abrirFicha(p)
            // Empezado: el que quedó a medias o el siguiente. Si no, el primero sin ver
            val vistos = EpisodiosVistos.vistos(this@QueMiroActivity, ficha, p.titulo)
            val ep = lista.firstOrNull { p.origen == Origen.SEGUIR && it.numero == p.episodio } ?: lista.firstOrNull { it.numero !in vistos } ?: lista.first()
            val todos = lista.map { e ->
                Anime_Episodes().apply { Link = e.urlEpisodio; Cap = "Capitulo ${e.numero}"; img = p.imagen; Titulo_Anime = p.titulo; url = ficha }
            }
            EpisodiosActuales.guardar(ficha, todos)
            RecyclerView_Capitulos_Anime(this@QueMiroActivity, todos, lista.last().numero).ver(todos[lista.indexOf(ep)])
        }
    }

    private fun cambio() {
        armarOpciones()
        salieron = emptySet()
        actual = null
        otra()
    }

    private fun otra() {
        actual?.let { salieron = salieron + it.url }
        var p = QueMiro.elegir(todas, tiempo, genero, salieron)
        if (p == null) { // ya salieron todas: se empieza de nuevo, sin repetir la última
            p = QueMiro.elegir(todas, tiempo, genero, setOfNotNull(actual?.url)) ?: QueMiro.elegir(todas, tiempo, genero)
            salieron = emptySet()
        }
        actual = p
        mostrar()
    }

    private fun mostrar() {
        val c = this
        resultado.removeAllViews()
        val p = actual
        if (p == null) {
            resultado.addView(EstiloSala.texto(c, if (buscando) tr("Buscando algo para vos…")
                else tr("No encontré nada así. Probá con otro género u otro tiempo, o guardá animes en tu lista Para ver."), 15f, EstiloSala.SUAVE))
            return
        }
        resultado.addView(LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = EstiloSala.fondo(EstiloSala.SUPERFICIE, 18, c)
            setPadding(dp(c, 18), dp(c, 18), dp(c, 18), dp(c, 18))
            addView(ImageView(c).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                background = EstiloSala.fondo(EstiloSala.SUPERFICIE2, 12, c)
                clipToOutline = true
                if (p.imagen.isNotBlank()) Picasso.get().load(p.imagen).into(this)
            }, LinearLayout.LayoutParams(dp(c, 170), dp(c, 243)))
            espacio(14)
            addView(EstiloSala.texto(c, QueMiro.porQue(p), 14f, EstiloSala.NARANJA).apply { gravity = Gravity.CENTER })
            addView(EstiloSala.texto(c, p.titulo, 21f, negrita = true).apply { gravity = Gravity.CENTER; maxLines = 3 })
            QueMiro.alcanza(p, tiempo)?.let { addView(EstiloSala.texto(c, it, 14f, EstiloSala.SUAVE).apply { gravity = Gravity.CENTER }) }
            espacio(16)
            fun boton(texto: String, lleno: Boolean, alTocar: () -> Unit) {
                addView(EstiloSala.boton(c, texto, lleno = lleno, alTocar = alTocar), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                espacio(10)
            }
            boton(if (abriendo) tr("Abriendo…") else if (p.origen == Origen.SEGUIR) tr("▶ Seguir viéndolo") else tr("▶ Verlo"), true) { ver(p) }
            if (com.duwongsoftware.NyAnime.Utiles.Salas.SalaAndroid.activa) boton(tr("👥 Proponer en la sala"), false) {
                com.duwongsoftware.NyAnime.Utiles.Salas.ProponerAnime.deAnime(this@QueMiroActivity, WebPreferida.para(p.url)?.url ?: p.url, p.titulo, p.imagen)
            }
            boton(tr("Ver la ficha"), false) { abrirFicha(p) }
            boton(tr("🎲 Otra"), false) { otra() }
            if (p.origen == Origen.NUEVO) {
                val guardado = Listas.PARA_VER in listas.de(p.url)
                boton(if (guardado) tr("✓ En Para ver") else tr("Guardar en Para ver"), false) {
                    listas.poner(p.url, p.titulo, p.imagen, Listas.PARA_VER, !guardado)
                    mostrar()
                }
            }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }
}
