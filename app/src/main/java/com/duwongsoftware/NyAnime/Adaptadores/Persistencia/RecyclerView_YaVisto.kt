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
import com.duwongsoftware.NyAnime.Clases.Persistencia.YaVistos.YaVistoEntity
import com.duwongsoftware.NyAnime.R
import com.squareup.picasso.Picasso

class RecyclerView_YaVisto(
    var context: Context,
    val tasks: List<YaVistoEntity>,
    val checkTask: (YaVistoEntity) -> Unit,
    val deleteTask: (YaVistoEntity) -> Unit) : RecyclerView.Adapter<RecyclerView_YaVisto.ViewHolder>() {

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val item = tasks[position]
        holder.bind(item, checkTask, deleteTask)
        holder.tvTask.text = tasks[position].name
        holder.YaVisto.text = tasks[position].YaVisto.toString()
        if(tasks[position].img!="") Picasso.get().load(tasks[position].img).into(holder.img)
        holder.itemView.setOnClickListener {

            Animes_Info_Activity.url = tasks[position].url

            context.startActivity(Intent(context, Animes_Info_Activity::class.java))
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val layoutInflater = LayoutInflater.from(parent.context)
        return ViewHolder(layoutInflater.inflate(Diseno.layout(R.layout.item_visto, R.layout.item_visto_moderno), parent, false))
    }

    override fun getItemCount(): Int {
        return tasks.size
    }

    class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val YaVisto = view.findViewById<TextView>(R.id.animeVisto)
        val tvTask = view.findViewById<TextView>(R.id.animefav)
        val img = view.findViewById<ImageView>(R.id.img)
        val cbIsDone = view.findViewById<ToggleButton>(R.id.cbIsDone)

        fun bind(
            task: YaVistoEntity,
            checkTask: (YaVistoEntity) -> Unit,
            deleteTask: (YaVistoEntity) -> Unit
        ) {
            tvTask.text = task.name
            cbIsDone.isChecked = task.isDone
            cbIsDone.setOnClickListener { checkTask(task) }
            cbIsDone.setOnClickListener { deleteTask(task) }

        }
    }
}