package com.duwongsoftware.NyAnime.Adaptadores.Recyclers

import com.duwongsoftware.nyanime.idioma.trFrase
import com.duwongsoftware.NyAnime.Utiles.Diseno
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.ActivityCompat.recreate
import androidx.recyclerview.widget.RecyclerView
import com.duwongsoftware.NyAnime.Actividades.Animes_Info_Activity
import com.duwongsoftware.NyAnime.Clases.Animes_Agregados
import com.duwongsoftware.NyAnime.R
import com.makeramen.roundedimageview.RoundedImageView
import com.squareup.picasso.Picasso
import kotlinx.coroutines.withContext


class RecyclerView_Agregados(var context : Context, var list : List<Animes_Agregados>) : RecyclerView.Adapter<RecyclerView_Agregados.ViewHolder>() {

    class ViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView){
        val img = itemView.findViewById<RoundedImageView>(R.id.img)
        val Titulo = itemView.findViewById<TextView>(R.id.Titulo_Anime_Menu)
        val Estado = itemView.findViewById<TextView>(R.id.Estado_Anime_Menu)
        val Tipo = itemView.findViewById<TextView>(R.id.Tipo_Anime_Menu)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val inflater = context.getSystemService(Context.LAYOUT_INFLATER_SERVICE) as LayoutInflater
        return  ViewHolder(inflater.inflate(Diseno.layout(R.layout.item_animes_home, R.layout.item_animes_home_moderno),parent,false))
    }

    override fun getItemCount(): Int {
        return list.size
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val currentActivityName = context.javaClass.simpleName
        Log.i("Current Activity",currentActivityName)


        holder.Titulo.text = list[position].Titulo
        holder.Estado.text = trFrase(list[position].Estado)
        holder.Tipo.text = trFrase(list[position].Tipo)
        if (list[position].Imagen!="") Picasso.get().load(list[position].Imagen).into(holder.img)
        holder.itemView.setOnClickListener {


            Animes_Info_Activity.TituloSecundario = list[position].Titulo
            Animes_Info_Activity.url = list[position].Link
            if (currentActivityName == "Animes_Info_Activity") {
                // Relacionado dentro de una ficha: la ficha es "singleTask", así que este pedido le
                // llega a la misma pantalla (onNewIntent) y ella se recarga con el anime nuevo.
                // Antes se hacía finishAndRemoveTask() + recreate(): al cerrarse primero, el
                // recreate() se ignoraba y se volvía a la pantalla principal.
                Animes_Info_Activity.PaginaCargada = false
            }
            context.startActivity(Intent(context, Animes_Info_Activity::class.java))

        }
    }
}
