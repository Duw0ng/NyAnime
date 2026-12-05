package com.duwongsoftware.NyAnime.Adaptadores.Persistencia

import com.duwongsoftware.NyAnime.Utiles.Diseno
import android.content.Context
import android.content.Intent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import android.widget.ToggleButton
import androidx.recyclerview.widget.RecyclerView
import com.duwongsoftware.NyAnime.Actividades.Animes_Info_Activity
import com.duwongsoftware.NyAnime.Clases.Persistencia.Favoritos.FavoritosEntity
import com.duwongsoftware.NyAnime.Fragmentos.info_anime.Companion.list
import com.duwongsoftware.NyAnime.R
import com.squareup.picasso.Picasso

class RecyclerView_Favoritos(
    var context: Context,
    val tasks: List<FavoritosEntity>,
    val checkTask: (FavoritosEntity) -> Unit,
    val deleteTask: (FavoritosEntity) -> Unit) : RecyclerView.Adapter<RecyclerView_Favoritos.ViewHolder>() {

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val item = tasks[position]
        holder.bind(item, checkTask, deleteTask)
        holder.tvTask.text = tasks[position].name
        if(tasks[position].img!="") Picasso.get().load(tasks[position].img).into(holder.img)
        holder.itemView.setOnClickListener {

            Animes_Info_Activity.url = tasks[position].url
            Animes_Info_Activity.TituloSecundario = tasks[position].name

            context.startActivity(Intent(context, Animes_Info_Activity::class.java))
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val layoutInflater = LayoutInflater.from(parent.context)
        return ViewHolder(layoutInflater.inflate(Diseno.layout(R.layout.item_fav, R.layout.item_fav_moderno), parent, false))
    }

    override fun getItemCount(): Int {
        return tasks.size
    }

    class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val tvTask = view.findViewById<TextView>(R.id.animefav)
        val img = view.findViewById<ImageView>(R.id.img)
        val cbIsDone = view.findViewById<ToggleButton>(R.id.cbIsDone)

        fun bind(
            task: FavoritosEntity,
            checkTask: (FavoritosEntity) -> Unit,
            deleteTask: (FavoritosEntity) -> Unit
        ) {
            tvTask.text = task.name
            cbIsDone.isChecked = task.isDone
            cbIsDone.setOnClickListener { checkTask(task) }
            cbIsDone.setOnClickListener { deleteTask(task) }

        }
    }
}