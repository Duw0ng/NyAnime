package com.duwongsoftware.NyAnime.Adaptadores.Recyclers

import com.duwongsoftware.nyanime.idioma.trDato
import com.duwongsoftware.nyanime.idioma.tr
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.isVisible
import androidx.recyclerview.widget.RecyclerView
import com.duwongsoftware.NyAnime.Actividades.Animes_Info_Activity
import com.duwongsoftware.NyAnime.R
import com.duwongsoftware.NyAnime.Utiles.PerfilUsuario
import com.makeramen.roundedimageview.RoundedImageView
import com.squareup.picasso.Picasso

/** Una tarjeta de las filas del Inicio. */
data class Tarjeta(
    val titulo: String,
    val imagen: String,
    val url: String,            // link de la ficha del anime
    val subtitulo: String = "",
    val etiqueta: String = "",  // chip arriba a la izquierda (ej. "Ep 5")
    val progreso: Int = -1,     // 0..100 para "Continuar viendo"; -1 = sin barra
    val ocultable: Boolean = false,  // mantener apretado -> "No me interesa"
    val alTocar: (() -> Unit)? = null  // "Continuar viendo": retoma el episodio en vez de abrir la ficha
)

class RecyclerView_Tarjetas(
    private val context: Context,
    private var lista: List<Tarjeta>,
    private val alOcultar: (Tarjeta) -> Unit = {}
) : RecyclerView.Adapter<RecyclerView_Tarjetas.ViewHolder>() {

    class ViewHolder(v: View) : RecyclerView.ViewHolder(v) {
        val img: RoundedImageView = v.findViewById(R.id.ImagenTarjeta)
        val titulo: TextView = v.findViewById(R.id.TituloTarjeta)
        val subtitulo: TextView = v.findViewById(R.id.SubtituloTarjeta)
        val etiqueta: TextView = v.findViewById(R.id.EtiquetaTarjeta)
        val progreso: ProgressBar = v.findViewById(R.id.ProgresoTarjeta)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        ViewHolder(LayoutInflater.from(parent.context).inflate(R.layout.item_tarjeta_anime_moderno, parent, false))

    override fun getItemCount() = lista.size

    override fun onBindViewHolder(h: ViewHolder, position: Int) {
        val t = lista[position]
        h.titulo.text = t.titulo
        h.subtitulo.text = trDato(t.subtitulo)
        h.subtitulo.isVisible = t.subtitulo.isNotBlank()
        h.etiqueta.text = trDato(t.etiqueta)
        h.etiqueta.isVisible = t.etiqueta.isNotBlank()
        h.progreso.isVisible = t.progreso >= 0
        if (t.progreso >= 0) h.progreso.progress = t.progreso
        if (t.imagen.isNotBlank()) Picasso.get().load(t.imagen).fit().centerCrop().into(h.img)
        else h.img.setImageDrawable(null)

        h.itemView.setOnClickListener {
            t.alTocar?.let { it(); return@setOnClickListener }
            abrirFicha(t)
        }
        h.itemView.setOnLongClickListener {
            // En "Continuar viendo", mantener apretado abre la ficha del anime
            if (t.alTocar != null && !t.ocultable) { abrirFicha(t); return@setOnLongClickListener true }
            if (!t.ocultable) return@setOnLongClickListener false
            mostrarOcultar(t)
            true
        }
    }

    private fun abrirFicha(t: Tarjeta) {
            if (t.url.isBlank()) {
                // Ej. "Continuar viendo" de un anime cuya ficha nunca se abrió en esta web
                Toast.makeText(context, tr("No se conoce la ficha de este anime. Buscalo en Explorar."), Toast.LENGTH_SHORT).show()
                return
            }
            Animes_Info_Activity.url = t.url
            Animes_Info_Activity.TituloSecundario = t.titulo
            context.startActivity(Intent(context, Animes_Info_Activity::class.java))
    }

    private fun mostrarOcultar(t: Tarjeta) {
            AlertDialog.Builder(context)
                .setTitle(t.titulo)
                .setMessage(tr("¿No te interesa? No lo vamos a recomendar más."))
                .setPositiveButton(tr("No me interesa")) { _, _ ->
                    PerfilUsuario.ocultar(context, t.url, t.titulo)
                    val pos = lista.indexOf(t)
                    if (pos >= 0) {
                        lista = lista.toMutableList().also { it.removeAt(pos) }
                        notifyItemRemoved(pos)
                    }
                    alOcultar(t)
                    Toast.makeText(context, tr("Listo, no lo vamos a recomendar"), Toast.LENGTH_SHORT).show()
                }
                .setNegativeButton(tr("Cancelar"), null)
                .show()
    }
}
