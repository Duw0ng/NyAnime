package com.duwongsoftware.NyAnime.Adaptadores.Persistencia

import com.duwongsoftware.NyAnime.Utiles.Diseno
import android.content.Context
import android.content.Intent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.ToggleButton
import androidx.recyclerview.widget.RecyclerView
import com.duwongsoftware.NyAnime.Actividades.Animes_Info_Activity
import com.duwongsoftware.NyAnime.Actividades.VideoExtractor
import com.duwongsoftware.NyAnime.Clases.Persistencia.Historial.HistorialEntity
import com.duwongsoftware.NyAnime.R

class RecyclerView_Historial(
    var context: Context,
    val tasks: List<HistorialEntity>,
    val checkTask: (HistorialEntity) -> Unit,
    val deleteTask: (HistorialEntity) -> Unit) : RecyclerView.Adapter<RecyclerView_Historial.ViewHolder>() {

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val item = tasks[position]
        holder.bind(context, item, checkTask, deleteTask)
        holder.tvTask.text = tasks[position].name
        holder.itemView.setOnClickListener {

            VideoExtractor.Descargar = "No"
            VideoExtractor.url = tasks[position].url
            VideoExtractor.CapsMax =tasks[position].CapMax
            Animes_Info_Activity.TituloSecundario = tasks[position].name

            context.startActivity(Intent(context, VideoExtractor::class.java))
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val layoutInflater = LayoutInflater.from(parent.context)
        return ViewHolder(layoutInflater.inflate(Diseno.layout(R.layout.item_task, R.layout.item_task_moderno), parent, false))
    }

    override fun getItemCount(): Int {
        return tasks.size
    }

    class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val tvTask = view.findViewById<TextView>(R.id.tvTask)
        val cbIsDone = view.findViewById<ToggleButton>(R.id.cbIsDone)

        fun bind(
            context: Context,
            task: HistorialEntity,
            checkTask: (HistorialEntity) -> Unit,
            deleteTask: (HistorialEntity) -> Unit
        ) {
            tvTask.text = task.name
            cbIsDone.isChecked = task.isDone
            cbIsDone.setOnClickListener { checkTask(task) }
            cbIsDone.setOnClickListener { deleteTask(task) }

        }
    }
}