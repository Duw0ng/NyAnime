package com.duwongsoftware.NyAnime.Adaptadores.Recyclers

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
import com.duwongsoftware.NyAnime.Actividades.Animes_Info_Activity
import com.duwongsoftware.NyAnime.R
import com.duwongsoftware.NyAnime.Clases.Animes_Programados
import com.makeramen.roundedimageview.RoundedImageView
import com.squareup.picasso.Picasso

class RecyclerView_Destacados(var context : Context, var list : List<Animes_Programados>) : RecyclerView.Adapter<RecyclerView_Destacados.ViewHolder>() {

    class ViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView){
        val img = itemView.findViewById<RoundedImageView>(R.id.img)
        val Titulo = itemView.findViewById<TextView>(R.id.Titulo_Anime_Destacados)

    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val inflater = context.getSystemService(Context.LAYOUT_INFLATER_SERVICE) as LayoutInflater
        return  ViewHolder(inflater.inflate(Diseno.layout(R.layout.item_destacados, R.layout.item_destacados_moderno),parent,false))
    }

    override fun getItemCount(): Int {
        return list.size
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {

        holder.Titulo.text = list[position].Titulo
        if (list[position].Imagen!="") Picasso.get().load(list[position].Imagen).into(holder.img)
        holder.itemView.setOnClickListener {

            Animes_Info_Activity.url = list[position].Link
            Animes_Info_Activity.TituloSecundario = list[position].Titulo
            context.startActivity(Intent(context, Animes_Info_Activity::class.java))
        }
    }
}
