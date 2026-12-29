package com.duwongsoftware.NyAnime.Adaptadores.Recyclers

import com.duwongsoftware.nyanime.idioma.trFrase
import com.duwongsoftware.NyAnime.Utiles.Diseno
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.Toast
import androidx.recyclerview.widget.RecyclerView
import com.duwongsoftware.NyAnime.R
import com.duwongsoftware.NyAnime.Actividades.VideoExtractor
import com.duwongsoftware.NyAnime.Clases.Animes_Programados
import com.makeramen.roundedimageview.RoundedImageView
import com.squareup.picasso.Picasso

class RecyclerView_Programacion(var context : Context, var list : List<Animes_Programados>) : RecyclerView.Adapter<RecyclerView_Programacion.ViewHolder>() {

    class ViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView){
        val img = itemView.findViewById<RoundedImageView>(R.id.img)
        val Titulo = itemView.findViewById<TextView>(R.id.Titulo_Anime_Programacion)
        val Episodio = itemView.findViewById<TextView>(R.id.Episodio_Anime_Programacion)
        val Fecha = itemView.findViewById<TextView>(R.id.Fecha_Anime_Programacion)

    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val inflater = context.getSystemService(Context.LAYOUT_INFLATER_SERVICE) as LayoutInflater
        return  ViewHolder(inflater.inflate(Diseno.layout(R.layout.item_programacion, R.layout.item_programacion_moderno),parent,false))
    }

    override fun getItemCount(): Int {
        return list.size
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {

        holder.Titulo.text = list[position].Titulo
        holder.Episodio.text = trFrase(list[position].Episodio)
        // Algunas webs no lo dicen: sin texto quedaba una pastilla vacía
        holder.Episodio.visibility = if (list[position].Episodio.isBlank()) View.GONE else View.VISIBLE
        holder.Fecha.text = list[position].Estreno
        // En el diseño moderno la fecha es una pastilla: si viene vacía, se oculta
        if (Diseno.moderno) holder.Fecha.visibility = if (list[position].Estreno.isBlank()) View.GONE else View.VISIBLE
        if (list[position].Imagen!="") Picasso.get().load(list[position].Imagen).into(holder.img)
        holder.itemView.setOnClickListener {
            Toast.makeText(context,list[position].Titulo,Toast.LENGTH_SHORT).show()

            // Nombre y número del episodio para el historial y "Continuar viendo"
            // (antes quedaban los del último episodio que se había visto)
            val numero = Regex("(\\d+)").find(list[position].Episodio)?.value
            VideoExtractor.Descargar = "No"
            VideoExtractor.NombreAnime = list[position].Titulo
            VideoExtractor.CapActual = numero?.let { "Capitulo $it" } ?: ""
            VideoExtractor.CapsMax = ""
            VideoExtractor.url = list[position].Link
            context.startActivity(Intent(context, VideoExtractor::class.java))
        }
    }
}
