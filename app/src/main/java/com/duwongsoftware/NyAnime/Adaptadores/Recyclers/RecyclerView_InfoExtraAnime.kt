package com.duwongsoftware.NyAnime.Adaptadores.Recyclers

import com.duwongsoftware.nyanime.idioma.trDato
import com.duwongsoftware.NyAnime.Utiles.Diseno
import android.app.AlertDialog
import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.duwongsoftware.NyAnime.Actividades.VideoExtractor
import com.duwongsoftware.NyAnime.R
import com.duwongsoftware.NyAnime.Clases.*

class RecyclerView_InfoExtraAnime(var context : Context, var list : List<ExtraInfoAnime>,val Size:Int) : RecyclerView.Adapter<RecyclerView_InfoExtraAnime.ViewHolder>() {
    class ViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView){
        val Titulo = itemView.findViewById<TextView>(R.id.Extra_Info_Anime)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val inflater = context.getSystemService(Context.LAYOUT_INFLATER_SERVICE) as LayoutInflater
        return  ViewHolder(inflater.inflate(Diseno.layout(R.layout.item_generos_animes, R.layout.item_generos_animes_moderno),parent,false))
    }

    override fun getItemCount(): Int {
        // Nunca mostrar más elementos de los que hay en la lista (evita crash si viene vacía)
        return minOf(Size, list.size)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        holder.Titulo.text = trDato(list[position].Info)

    }
}
