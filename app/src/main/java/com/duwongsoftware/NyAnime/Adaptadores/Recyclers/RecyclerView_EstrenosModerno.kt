package com.duwongsoftware.NyAnime.Adaptadores.Recyclers

import com.duwongsoftware.nyanime.idioma.trFrase
import com.duwongsoftware.nyanime.idioma.tr
import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.duwongsoftware.NyAnime.R
import com.duwongsoftware.NyAnime.Utiles.AnimeProgramacion
import com.google.android.material.card.MaterialCardView
import com.makeramen.roundedimageview.RoundedImageView
import com.squareup.picasso.Picasso
import java.text.SimpleDateFormat
import java.util.Locale

/*
 * Adapters del diseño moderno de Estrenos.
 * El diseño original sigue intacto en RecyclerView_Estrenos.kt / item_estrenos.xml.
 */

/** Un día del selector horizontal. */
data class DiaCalendario(
    val inicioMs: Long,      // 00:00 de ese día
    val corto: String,       // "LUN"
    val numero: String,      // "24"
    val largo: String,       // "Lunes 24/11"
    val esHoy: Boolean,
    val cantidad: Int
)

class RecyclerView_DiasEstreno(
    private val context: Context,
    private val dias: List<DiaCalendario>,
    private var seleccionado: Int,
    private val alElegir: (Int) -> Unit
) : RecyclerView.Adapter<RecyclerView_DiasEstreno.ViewHolder>() {

    class ViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        val card: MaterialCardView = itemView.findViewById(R.id.CardDia)
        val corto: TextView = itemView.findViewById(R.id.DiaCorto)
        val numero: TextView = itemView.findViewById(R.id.DiaNumero)
        val cantidad: TextView = itemView.findViewById(R.id.DiaCantidad)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        ViewHolder(LayoutInflater.from(context).inflate(R.layout.item_dia_estreno, parent, false))

    override fun getItemCount() = dias.size

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val dia = dias[position]
        val elegido = position == seleccionado
        val colorPrimario = com.duwongsoftware.NyAnime.Utiles.Tema.acento(context)
        val colorFondo = com.duwongsoftware.NyAnime.Utiles.Tema.superficie(context)
        val colorTexto = ContextCompat.getColor(context, R.color.color_text_primary)
        val blanco = ContextCompat.getColor(context, R.color.white)

        holder.corto.text = if (dia.esHoy) tr("HOY") else dia.corto
        holder.numero.text = dia.numero
        holder.cantidad.text = if (dia.cantidad > 0) "${dia.cantidad}" else "–"

        holder.card.setCardBackgroundColor(if (elegido) colorPrimario else colorFondo)
        holder.card.strokeWidth = if (dia.esHoy && !elegido) dp(2) else 0
        listOf(holder.corto, holder.numero, holder.cantidad).forEach {
            it.setTextColor(if (elegido) blanco else colorTexto)
        }

        holder.itemView.setOnClickListener {
            val anterior = seleccionado
            seleccionado = holder.bindingAdapterPosition
            notifyItemChanged(anterior)
            notifyItemChanged(seleccionado)
            alElegir(seleccionado)
        }
    }

    private fun dp(valor: Int) = (valor * context.resources.displayMetrics.density).toInt()
}

class RecyclerView_EstrenosModerno(
    private val context: Context,
    private val lista: List<AnimeProgramacion>,
    private val seguidos: Set<AnimeProgramacion>,
    private val alTocar: (AnimeProgramacion) -> Unit
) : RecyclerView.Adapter<RecyclerView_EstrenosModerno.ViewHolder>() {

    private val formatoHora = SimpleDateFormat("HH:mm", Locale("es", "AR"))

    class ViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        val card: MaterialCardView = itemView.findViewById(R.id.CardEstreno)
        val portada: RoundedImageView = itemView.findViewById(R.id.PortadaEstreno)
        val titulo: TextView = itemView.findViewById(R.id.TituloEstreno)
        val episodio: TextView = itemView.findViewById(R.id.EpisodioEstreno)
        val hora: TextView = itemView.findViewById(R.id.HoraEstreno)
        val estado: TextView = itemView.findViewById(R.id.EstadoEstreno)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        ViewHolder(LayoutInflater.from(context).inflate(R.layout.item_estreno_moderno, parent, false))

    override fun getItemCount() = lista.size

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val anime = lista[position]
        val sigue = anime in seguidos
        holder.titulo.text = if (sigue) "★ ${anime.Titulo}" else anime.Titulo
        holder.card.strokeColor = com.duwongsoftware.NyAnime.Utiles.Tema.acento(context)
        holder.card.strokeWidth = if (sigue) (2 * context.resources.displayMetrics.density).toInt() else 0
        holder.episodio.text = trFrase(anime.Episodio)
        holder.hora.text = formatoHora.format(anime.timestamp)

        // Estado según cuánto falta: "en 2 h 15 min", "En emisión", "Emitido"
        val faltaMin = (anime.timestamp - System.currentTimeMillis()) / 60_000
        holder.estado.text = when {
            faltaMin < -30 -> tr("Emitido")
            faltaMin <= 0 -> tr("En emisión")
            faltaMin < 60 -> tr("en {0} min", faltaMin)
            faltaMin < 24 * 60 -> {
                val h = faltaMin / 60
                val m = faltaMin % 60
                if (m == 0L) tr("en {0} h", h) else tr("en {0} h {1} min", h, m)
            }
            else -> tr("en {0} d", faltaMin / (24 * 60))
        }
        // Los que ya salieron se ven más tenues
        holder.card.alpha = if (faltaMin < -30) 0.55f else 1f

        holder.portada.setImageDrawable(null)
        if (anime.Imagen.isNotBlank()) {
            Picasso.get().load(anime.Imagen).fit().centerCrop().into(holder.portada)
        }

        holder.itemView.setOnClickListener { alTocar(anime) }
    }
}
