package com.duwongsoftware.NyAnime.Actividades

import com.duwongsoftware.nyanime.idioma.tr
import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.duwongsoftware.NyAnime.Utiles.EpisodiosVistos
import com.duwongsoftware.NyAnime.Utiles.Fuentes.Fuentes
import com.duwongsoftware.NyAnime.Utiles.IndiceAnimes
import com.duwongsoftware.NyAnime.Utiles.LoQueSigo
import com.duwongsoftware.NyAnime.Utiles.Salas.EstiloSala
import com.duwongsoftware.NyAnime.Utiles.Salas.EstiloSala.dp
import com.duwongsoftware.NyAnime.inicio.RoomInicio
import com.duwongsoftware.nyanime.api.ResultadoBusqueda
import com.duwongsoftware.nyanime.sincro.Fichas
import com.duwongsoftware.nyanime.sugerir.Obra
import com.duwongsoftware.nyanime.sugerir.PorTitulo
import com.duwongsoftware.nyanime.sugerir.Sagas
import com.squareup.picasso.Picasso
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** El orden para ver una saga: temporadas, películas y OVAs por fecha de estreno, con lo que ya se vio. */
class SagaActivity : AppCompatActivity() {
    companion object {
        fun abrir(a: Activity, url: String, titulo: String, relacionados: List<ResultadoBusqueda>) =
            a.startActivity(Intent(a, SagaActivity::class.java).putExtra("url", url).putExtra("titulo", titulo)
                .putExtra("nombres", relacionados.map { it.titulo }.toTypedArray()).putExtra("links", relacionados.map { it.urlAnime }.toTypedArray()))
    }

    private lateinit var contenido: LinearLayout
    private var obras: List<Obra>? = null
    private var links: Map<Int, String?> = emptyMap()
    private var vistos: Map<Int, Int> = emptyMap()
    private var fallo = false
    private var buscando = false
    private val url by lazy { intent.getStringExtra("url").orEmpty() }
    private val titulo by lazy { intent.getStringExtra("titulo").orEmpty() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        supportActionBar?.hide()
        contenido = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(context, 18), dp(context, 24), dp(context, 18), dp(context, 24))
        }
        setContentView(ScrollView(this).apply {
            setBackgroundColor(EstiloSala.FONDO)
            isFillViewport = true
            addView(contenido)
        })
        cargar()
    }

    private fun cargar() {
        obras = null
        fallo = false
        armar()
        lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val l = Sagas(File(filesDir, "sagas.json")).de(titulo)
                    links = buscarLinks(l)
                    vistos = links.mapValues { (_, u) -> if (u == null) 0 else contarVistos(u) }
                    obras = l
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Log.w("Sagas", "Sin el orden de $titulo", e)
                fallo = true
            }
            armar()
        }
    }

    /** Sin crear nada: solo mira los que ya están anotados. */
    private fun contarVistos(u: String): Int =
        getSharedPreferences("episodios_vistos", MODE_PRIVATE).getStringSet(u.trim().trimEnd('/'), null)?.size
            ?: if (u == url) EpisodiosVistos.vistos(this, u, titulo).size else 0

    private fun buscarLinks(l: List<Obra>): Map<Int, String?> {
        val nombres = intent.getStringArrayExtra("nombres").orEmpty()
        val conocidos = nombres.zip(intent.getStringArrayExtra("links").orEmpty()).toMutableList()
        RoomInicio.database_historial.HistorialDao().getAllTasks().sortedByDescending { it.id }.distinctBy { IndiceAnimes.slugDe(it.url) }.forEach { h ->
            val ficha = IndiceAnimes.fichaDeSlug(IndiceAnimes.slugDe(h.url)) ?: Fichas.deEpisodio(h.url)
            if (ficha != null && h.NombreAnime.isNotBlank()) conocidos += h.NombreAnime to ficha
        }
        RoomInicio.database.FavoritosDao().getAllTasks().forEach { conocidos += it.name to it.url }
        val fuente = Fuentes.porUrl(url)
        val aca = PorTitulo(conocidos.filter { fuente != null && fuente.esDeEstaFuente(it.second) })
        val otras = PorTitulo(conocidos.filter { Fuentes.sePuedeAbrir(it.second) })
        return l.associate { o -> o.id to if (o.actual) url else aca.buscar(o.titulo, o.otroTitulo) ?: otras.buscar(o.titulo, o.otroTitulo) }
    }

    private fun LinearLayout.espacio(alto: Int = 10) = addView(View(context), LinearLayout.LayoutParams(1, dp(context, alto)))

    private fun armar() {
        val c = this
        contenido.removeAllViews()
        contenido.addView(EstiloSala.texto(c, tr("Orden para ver"), 28f, negrita = true))
        val l = obras
        when {
            fallo -> {
                contenido.addView(EstiloSala.texto(c, tr("No se pudo conectar con AniList, que es de donde sale el orden."), 15f, EstiloSala.SUAVE))
                contenido.espacio(14)
                contenido.addView(EstiloSala.boton(c, tr("Reintentar")) { cargar() })
            }
            l == null -> contenido.addView(EstiloSala.texto(c, tr("Buscando las temporadas de {0}…", titulo), 15f, EstiloSala.SUAVE))
            l.isEmpty() -> contenido.addView(EstiloSala.texto(c, tr("No encontré otras temporadas, películas ni OVAs de {0}.", titulo), 15f, EstiloSala.SUAVE))
            else -> {
                contenido.addView(EstiloSala.texto(c, tr("Por fecha de estreno.") + if (l.any { !it.principal }) tr(" Lo que dice \"opcional\" se puede saltear sin perderse la historia.") else "", 14f, EstiloSala.SUAVE))
                contenido.espacio(14)
                val sigue = Sagas.sigue(l) { vistos[it.id] ?: 0 }.takeIf { vistos.values.any { v -> v > 0 } }
                l.forEachIndexed { i, o -> contenido.addView(fila(i + 1, o, o.id == sigue?.id),
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(c, 10) }) }
            }
        }
    }

    private fun fila(numero: Int, o: Obra, toca: Boolean) = LinearLayout(this).apply {
        val avance = Sagas.avance(o, vistos[o.id] ?: 0)
        gravity = Gravity.CENTER_VERTICAL
        background = EstiloSala.fondo(EstiloSala.SUPERFICIE, 14, context, if (o.actual) EstiloSala.NARANJA else null)
        setPadding(dp(context, 12), dp(context, 10), dp(context, 12), dp(context, 10))
        alpha = if (o.sinEstrenar) 0.6f else 1f
        addView(EstiloSala.texto(context, if (avance == tr("Vista")) "✓" else "$numero", 17f, if (avance == tr("Vista")) EstiloSala.NARANJA else EstiloSala.TEXTO, true),
            LinearLayout.LayoutParams(dp(context, 30), ViewGroup.LayoutParams.WRAP_CONTENT))
        addView(ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = EstiloSala.fondo(EstiloSala.SUPERFICIE2, 8, context)
            clipToOutline = true
            if (o.imagen.isNotBlank()) Picasso.get().load(o.imagen).into(this)
        }, LinearLayout.LayoutParams(dp(context, 54), dp(context, 76)))
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(context, 12), 0, 0, 0)
            addView(EstiloSala.texto(context, o.titulo, 15f, negrita = true).apply { maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END })
            addView(EstiloSala.texto(context, o.detalle + if (o.principal) "" else tr(" · opcional"), 13f, EstiloSala.SUAVE))
            val nota = when {
                o.actual -> listOfNotNull(tr("Estás acá"), avance).joinToString(" · ")
                toca -> listOfNotNull(tr("Te toca esta"), avance).joinToString(" · ")
                else -> avance
            }
            if (nota != null) addView(EstiloSala.texto(context, nota, 13f, EstiloSala.NARANJA))
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        if (!o.sinEstrenar) setOnClickListener { if (o.actual) finish() else abrir(o) }
    }

    private fun abrir(o: Obra) {
        val u = links[o.id]
        if (u != null) return abrirFicha(u, o.titulo)
        if (buscando) return
        buscando = true
        Toast.makeText(this, tr("Buscando {0}…", o.titulo), Toast.LENGTH_SHORT).show()
        lifecycleScope.launch {
            val f = Fuentes.porUrl(url) ?: Fuentes.principal()
            val r = try { f?.let { LoQueSigo.buscar(it, o.titulo, o.otroTitulo) } } catch (e: CancellationException) { throw e } catch (e: Throwable) {
                Log.w("Sagas", "No se pudo buscar ${o.titulo}", e)
                null
            } finally { buscando = false }
            if (r != null) abrirFicha(r.urlAnime, r.titulo)
            else Toast.makeText(this@SagaActivity, tr("No está en {0}", f?.nombre ?: tr("tu web")), Toast.LENGTH_SHORT).show()
        }
    }

    private fun abrirFicha(u: String, nombre: String) {
        Animes_Info_Activity.url = u
        Animes_Info_Activity.TituloSecundario = nombre
        startActivity(Intent(this, Animes_Info_Activity::class.java))
        finish()
    }
}
