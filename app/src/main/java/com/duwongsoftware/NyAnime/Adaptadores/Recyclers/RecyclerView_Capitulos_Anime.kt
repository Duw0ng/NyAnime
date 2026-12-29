package com.duwongsoftware.NyAnime.Adaptadores.Recyclers

import com.duwongsoftware.nyanime.idioma.tr
import com.duwongsoftware.NyAnime.Utiles.Fuentes.Fuentes
import com.duwongsoftware.NyAnime.Utiles.Salas.SalaAndroid
import com.duwongsoftware.nyanime.salas.Medio
import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.os.Build
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.RecyclerView
import com.duwongsoftware.NyAnime.Actividades.ExoPlayerActivity
import com.duwongsoftware.NyAnime.Actividades.VideoExtractor
import com.duwongsoftware.NyAnime.Clases.Anime_Episodes
import com.duwongsoftware.NyAnime.Clases.Persistencia.Historial.HistorialEntity
import com.duwongsoftware.NyAnime.Clases.Persistencia.YaVistos.YaVistoEntity
import com.duwongsoftware.NyAnime.R
import com.duwongsoftware.NyAnime.Utiles.DescargaWorker
import com.duwongsoftware.NyAnime.Utiles.EpisodiosVistos
import com.duwongsoftware.NyAnime.Utiles.PerfilUsuario
import com.duwongsoftware.NyAnime.inicio.RoomInicio
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Lista de episodios al estilo Mihon:
 *  - todos los episodios en una sola lista (sin páginas de 12)
 *  - tocar = ver; el botón de la derecha = descargar
 *  - mantener apretado = seleccionar varios (marcar vistos / no vistos / descargar)
 *  - los vistos se ven apagados, cada uno por separado
 *  - se puede buscar por número, ordenar (ascendente / descendente) y ocultar vistos o no descargados
 *
 * Se usa en la ficha del anime y en el selector de episodios del reproductor.
 * Todo lo que toca la base de datos o el almacenamiento va en segundo plano, y las vistas
 * se actualizan siempre desde el hilo principal.
 */
class RecyclerView_Capitulos_Anime(
    var context: Context,
    var list: List<Anime_Episodes>,
    var CapMax: Int,
    /** Avisa cuántos hay seleccionados (0 = se salió de la selección). */
    private val alCambiarSeleccion: ((Int) -> Unit)? = null,
    /** Avisa que cambió algo (vistos, descargas, filtros) para actualizar el botón Continuar, el contador, etc. */
    private val alCambiar: (() -> Unit)? = null
) : RecyclerView.Adapter<RecyclerView_Capitulos_Anime.ViewHolder>() {

    private val urlAnime = list.firstOrNull()?.url.orEmpty()
    private val tituloAnime = list.firstOrNull()?.Titulo_Anime.orEmpty()
    private val enReproductor = context is ExoPlayerActivity

    private var vistos: Set<Int> = if (list.isEmpty()) emptySet()
        else EpisodiosVistos.vistos(context, urlAnime, tituloAnime)
    private var descargados: Set<String> = emptySet()
    private val seleccionados = linkedSetOf<String>()

    // Opciones de vista (las maneja la pestaña Capítulos)
    var descendente = false
        set(v) { field = v; aplicar() }
    var ocultarVistos = false
        set(v) { field = v; aplicar() }
    var soloDescargados = false
        set(v) { field = v; aplicar() }
    var busqueda: String = ""
        set(v) { field = v.trim(); aplicar() }

    /** Lo que se ve ahora (después de buscar / filtrar / ordenar). */
    private var visibles: List<Anime_Episodes> = list

    val enSeleccion get() = seleccionados.isNotEmpty()
    val cantidadVisibles get() = visibles.size

    init {
        aplicar(avisar = false)
        cargarDescargados()
    }

    class ViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        val Titulo: TextView = itemView.findViewById(R.id.CAP_Anime)
        val subtitulo: TextView = itemView.findViewById(R.id.EpSubtitulo)
        val textos: LinearLayout = itemView.findViewById(R.id.EpTextos)
        val descargar: ImageButton = itemView.findViewById(R.id.EpDescargar)
        val fondoNormal: Drawable? = itemView.background
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder =
        ViewHolder(LayoutInflater.from(context).inflate(R.layout.item_episodio, parent, false))

    override fun getItemCount(): Int = visibles.size

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val ep = visibles[position]
        val numero = EpisodiosVistos.numeroDe(ep.Cap)
        val visto = numero != null && numero in vistos
        val descargado = estaDescargado(ep)
        val seleccionado = ep.Link in seleccionados

        holder.Titulo.text = ep.Cap.replace("Capitulo", tr("Episodio"))
        val detalles = buildList {
            if (enReproductor && ExoPlayerActivity.link.trimEnd('/') == ep.Link.trimEnd('/')) add(tr("Reproduciendo"))
            if (visto) add(tr("Visto"))
            if (descargado) add(tr("Descargado"))
        }
        holder.subtitulo.isVisible = detalles.isNotEmpty()
        holder.subtitulo.text = detalles.joinToString(" · ")
        holder.textos.alpha = if (visto) 0.45f else 1f

        if (seleccionado) holder.itemView.setBackgroundColor(com.duwongsoftware.NyAnime.Utiles.Tema.superficie(context))
        else holder.itemView.background = holder.fondoNormal?.constantState?.newDrawable()?.mutate() ?: holder.fondoNormal

        holder.descargar.isVisible = !enReproductor && !enSeleccion
        holder.descargar.setImageResource(if (descargado) R.drawable.ic_ep_descargado else R.drawable.ic_ep_descargar)
        holder.descargar.setOnClickListener { descargarUno(ep) }

        holder.itemView.setOnClickListener {
            if (enSeleccion) alternarSeleccion(ep) else if (SalaAndroid.activa && !enReproductor) elegirEnSala(ep) else ver(ep)
        }
        holder.itemView.setOnLongClickListener {
            if (enReproductor) return@setOnLongClickListener false
            alternarSeleccion(ep)
            true
        }
    }

    /** Con una sala abierta se puede ver el episodio o proponerlo para que la sala vote. */
    private fun elegirEnSala(ep: Anime_Episodes) {
        val numero = EpisodiosVistos.numeroDe(ep.Cap)
        val fuente = Fuentes.porUrl(ep.Link)
        if (numero == null || fuente == null) { ver(ep); return }
        androidx.appcompat.app.AlertDialog.Builder(context, R.style.CustomAlertDialogStyle)
            .setTitle(tr("Episodio {0}", numero))
            .setItems(arrayOf(if (SalaAndroid.puedoControlar) tr("Verlo ahora en la sala") else tr("Verlo por mi cuenta"), tr("Proponer para votar"))) { _, cual ->
                if (cual == 0) ver(ep)
                else {
                    SalaAndroid.proponer(Medio(fuente.id, fuente.nombre, urlAnime, tituloAnime, ep.img, ep.Link, numero, "Episodio $numero"))
                    Toast.makeText(context, tr("Propuesto en la sala"), Toast.LENGTH_SHORT).show()
                }
            }
            .show()
    }

    // ------------------------------------------------------------------ filtros y orden

    private fun aplicar(avisar: Boolean = true) {
        val numeroBuscado = busqueda
        var r = list.asSequence()
        if (numeroBuscado.isNotEmpty()) r = r.filter { (EpisodiosVistos.numeroDe(it.Cap)?.toString() ?: it.Cap).contains(numeroBuscado) }
        if (ocultarVistos) r = r.filter { EpisodiosVistos.numeroDe(it.Cap) !in vistos }
        if (soloDescargados) r = r.filter { estaDescargado(it) }
        val ordenada = r.sortedBy { EpisodiosVistos.numeroDe(it.Cap) ?: 0 }.toList()
        visibles = if (descendente) ordenada.reversed() else ordenada
        notifyDataSetChanged()
        if (avisar) alCambiar?.invoke()
    }

    /** Posición en la lista visible de un episodio (para ir directo al que se está viendo). */
    fun posicionDe(link: String): Int = visibles.indexOfFirst { it.Link.trimEnd('/') == link.trimEnd('/') }

    /** El que toca ver ahora: el siguiente al último visto, o el primero si no se vio ninguno. */
    fun siguienteParaVer(): Anime_Episodes? {
        val ordenada = list.sortedBy { EpisodiosVistos.numeroDe(it.Cap) ?: 0 }
        val ultimo = vistos.maxOrNull() ?: return ordenada.firstOrNull()
        return ordenada.firstOrNull { (EpisodiosVistos.numeroDe(it.Cap) ?: 0) > ultimo }
    }

    val hayVistos get() = vistos.isNotEmpty()

    /** Vuelve a leer los vistos (por ejemplo al volver del reproductor). */
    fun recargarVistos() {
        if (list.isEmpty()) return
        vistos = EpisodiosVistos.vistos(context, urlAnime, tituloAnime)
        aplicar()
    }

    // ------------------------------------------------------------------ descargas

    private fun estaDescargado(ep: Anime_Episodes) =
        DescargaWorker.nombreArchivo(ep.Cap) in descargados || "${ep.Cap}.mp4" in descargados

    /** Lee qué está descargado en segundo plano y repinta. */
    fun cargarDescargados() {
        if (list.isEmpty()) return
        val dueño = context as? LifecycleOwner ?: return
        dueño.lifecycleScope.launch {
            val encontrados = withContext(Dispatchers.IO) { DescargaWorker.descargadosDe(context.applicationContext, tituloAnime) }
            descargados = encontrados
            aplicar()
        }
    }

    private fun descargarUno(ep: Anime_Episodes) {
        if (estaDescargado(ep)) {
            Toast.makeText(context, tr("{0} ya está descargado", ep.Cap), Toast.LENGTH_SHORT).show()
            return
        }
        pedirPermisoNotificaciones()
        DescargaWorker.encolar(context.applicationContext, ep.Link, ep.Titulo_Anime, ep.Cap)
        Toast.makeText(context, tr("Descargando {0}. Mirá el progreso en las notificaciones.", ep.Cap), Toast.LENGTH_SHORT).show()
    }

    private fun descargarVarios(eps: List<Anime_Episodes>) {
        val faltan = eps.filterNot { estaDescargado(it) }.sortedBy { EpisodiosVistos.numeroDe(it.Cap) ?: 0 }
        if (faltan.isEmpty()) {
            Toast.makeText(context, tr("Ya estaban todos descargados"), Toast.LENGTH_SHORT).show()
            return
        }
        pedirPermisoNotificaciones()
        DescargaWorker.encolarVarios(context.applicationContext, tituloAnime, faltan.map { it.Link to it.Cap })
        Toast.makeText(context, tr("Se van a descargar {0} episodios uno tras otro. ", faltan.size) +
                tr("Mirá el progreso en las notificaciones."), Toast.LENGTH_LONG).show()
    }

    private fun pedirPermisoNotificaciones() {
        val actividad = context as? Activity ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(actividad, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(actividad, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 7301)
        }
    }

    // ------------------------------------------------------------------ selección

    private fun alternarSeleccion(ep: Anime_Episodes) {
        if (!seleccionados.add(ep.Link)) seleccionados.remove(ep.Link)
        notifyDataSetChanged()
        alCambiarSeleccion?.invoke(seleccionados.size)
    }

    fun seleccionarTodos() {
        seleccionados.addAll(visibles.map { it.Link })
        notifyDataSetChanged()
        alCambiarSeleccion?.invoke(seleccionados.size)
    }

    fun limpiarSeleccion() {
        seleccionados.clear()
        notifyDataSetChanged()
        alCambiarSeleccion?.invoke(0)
    }

    private fun episodiosSeleccionados() = list.filter { it.Link in seleccionados }

    fun marcarSeleccion(visto: Boolean) {
        val numeros = episodiosSeleccionados().mapNotNull { EpisodiosVistos.numeroDe(it.Cap) }
        vistos = EpisodiosVistos.marcar(context, urlAnime, tituloAnime, numeros, visto)
        limpiarSeleccion()
        aplicar()
    }

    /** Marca como vistos todos los anteriores al primer seleccionado (como "marcar anteriores" de Mihon). */
    fun marcarAnteriores() {
        val desde = episodiosSeleccionados().mapNotNull { EpisodiosVistos.numeroDe(it.Cap) }.minOrNull() ?: return
        val anteriores = list.mapNotNull { EpisodiosVistos.numeroDe(it.Cap) }.filter { it < desde }
        vistos = EpisodiosVistos.marcar(context, urlAnime, tituloAnime, anteriores, true)
        limpiarSeleccion()
        aplicar()
        Toast.makeText(context, tr("Marcados como vistos los {0} anteriores", anteriores.size), Toast.LENGTH_SHORT).show()
    }

    fun descargarSeleccion() {
        val eps = episodiosSeleccionados()
        limpiarSeleccion()
        if (eps.size > 1) {
            AlertDialog.Builder(context, R.style.CustomAlertDialogStyle)
                .setTitle(tr("Descargar {0} episodios", eps.size))
                .setMessage(tr("Se descargan uno tras otro en segundo plano. Los que ya tenés se saltean."))
                .setPositiveButton(tr("Descargar")) { _, _ -> descargarVarios(eps) }
                .setNegativeButton(tr("Cancelar"), null)
                .show()
        } else eps.firstOrNull()?.let { descargarUno(it) }
    }

    // ------------------------------------------------------------------ ver

    fun ver(ep: Anime_Episodes) {
        val numero = EpisodiosVistos.numeroDe(ep.Cap)
        if (numero != null) vistos = EpisodiosVistos.marcar(context, urlAnime, tituloAnime, listOf(numero), true)
        aplicar()

        if (!enReproductor) registrarEnHistorial(ep, numero)
        if (enReproductor) (context as Activity).finishAndRemoveTask()

        VideoExtractor.CapActual = ep.Cap
        VideoExtractor.CapsMax = CapMax.toString()
        VideoExtractor.url = ep.Link
        VideoExtractor.NombreAnime = ep.Titulo_Anime
        VideoExtractor.Descargar = "No"
        context.startActivity(Intent(context, VideoExtractor::class.java))
    }

    /** Historial, recomendaciones y "Animes ya vistos" (si era el último). Todo en segundo plano. */
    private fun registrarEnHistorial(ep: Anime_Episodes, numero: Int?) {
        val app = context.applicationContext
        val esElUltimo = numero != null && numero == CapMax
        RoomInicio.appScope.launch {
            try {
                RoomInicio.database_historial.HistorialDao().addTask(
                    HistorialEntity(name = "${ep.Titulo_Anime} ${ep.Cap}", url = ep.Link, CapAnime = ep.Cap,
                        NombreAnime = ep.Titulo_Anime, CapMax = CapMax.toString())
                )
                PerfilUsuario.registrarEpisodio(app, urlAnime.ifBlank { ep.Link }, ep.Titulo_Anime, ep.img)
                if (esElUltimo) {
                    val dao = RoomInicio.database_viewed.YaVistoDao()
                    if (dao.count(ep.Titulo_Anime) == 0) {
                        dao.addTask(YaVistoEntity(name = ep.Titulo_Anime, img = ep.img, url = ep.url, YaVisto = 1))
                        withContext(Dispatchers.Main) {
                            Toast.makeText(app, tr("Agregado a Animes ya vistos: {0}", ep.Titulo_Anime), Toast.LENGTH_LONG).show()
                        }
                    } else {
                        dao.update(dao.Vistos(ep.Titulo_Anime) + 1, ep.Titulo_Anime)
                    }
                }
            } catch (e: Exception) {
                Log.e("Capitulos", "No se pudo guardar en el historial", e)
            }
        }
    }
}
