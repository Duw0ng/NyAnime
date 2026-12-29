package com.duwongsoftware.NyAnime.Adaptadores.Recyclers

import com.duwongsoftware.nyanime.idioma.tr
import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.Toast
import androidx.recyclerview.widget.RecyclerView
import com.duwongsoftware.NyAnime.Fragmentos.NewEstrenosFragment2
import com.duwongsoftware.NyAnime.R
import com.makeramen.roundedimageview.RoundedImageView
import com.squareup.picasso.Picasso

class RecyclerView_Estrenos(var context: Context, var list: List<NewEstrenosFragment2.Anime>?) : RecyclerView.Adapter<RecyclerView_Estrenos.ViewHolder>() {
    class ViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView){
        val img = itemView.findViewById<RoundedImageView>(R.id.img)
        val Titulo=itemView.findViewById<TextView>(R.id.Titulo_Anime_Estreno)
        val horario = itemView.findViewById<TextView>(R.id.HoraAnimeEstreno)
        val DiaEstreno= itemView.findViewById<TextView>(R.id.DiaEstrenoAnime)

    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val inflater = context.getSystemService(Context.LAYOUT_INFLATER_SERVICE) as LayoutInflater
        return  ViewHolder(inflater.inflate(R.layout.item_estrenos,parent,false))
    }

    override fun getItemCount(): Int {
        return list!!.size
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {

        holder.Titulo.text = list?.get(position)!!.dato0
        holder.horario.text = list?.get(position)!!.hora
        holder.DiaEstreno.text = list?.get(position)!!.dato3


        if (list!![position].dato6!="") Picasso.get().load(list!![position].dato6).into(holder.img)
        holder.itemView.setOnClickListener {
            Toast.makeText(context,tr("Esto es solo informativo, no interactivo"),Toast.LENGTH_SHORT).show()
        }
    }
}
