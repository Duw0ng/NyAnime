package com.duwongsoftware.NyAnime.Fragmentos.FavoritosFragments

import com.duwongsoftware.nyanime.idioma.tr
import com.duwongsoftware.NyAnime.Utiles.Diseno
import android.app.Activity
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.fragment.app.Fragment
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.core.app.ActivityCompat.recreate
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.duwongsoftware.NyAnime.Adaptadores.Persistencia.RecyclerView_Historial
import com.duwongsoftware.NyAnime.Clases.Persistencia.Historial.HistorialEntity
import com.duwongsoftware.NyAnime.R
import com.duwongsoftware.NyAnime.inicio.RoomInicio
import kotlinx.coroutines.Dispatchers
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class Historial_Animes : Fragment() {

    companion object{
        lateinit var adapter: RecyclerView_Historial
        lateinit var recyclerView: RecyclerView
        lateinit var history: MutableList<HistorialEntity>
    }

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        // Inflate the layout for this fragment
        return inflater.inflate(Diseno.layout(R.layout.fragment_favorito, R.layout.fragment_favorito_moderno), container, false)
    }
    override fun onViewCreated(view: View, savedInstanceState: Bundle?){
        super.onViewCreated(view, savedInstanceState)
        history = ArrayList()
        getTasks()

    }
    fun getTasks() {
        viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) {
            history = RoomInicio.database_historial.HistorialDao().getAllTasks()
            launch(Dispatchers.Main) {
                setUpRecyclerView(history)
            }
        }
    }


    fun updateTask(task: HistorialEntity) {
        viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) {
            task.isDone = !task.isDone
            RoomInicio.database_historial.HistorialDao().updateTask(task)
        }
    }

    fun deleteTask(task: HistorialEntity){
        viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) {
            val position = history.indexOf(task)
            RoomInicio.database_historial.HistorialDao().deleteTask(task)
            history.remove(task)
            launch(Dispatchers.Main) {
//                toast("delete ${tasks[position].name}")

                Toast.makeText(context, tr("En 3 Segundos se eliminara el anime seleccionado"), Toast.LENGTH_SHORT).show()

                delay(2500) // se cancela si se sale de la pantalla
                    adapter.notifyItemRemoved(position)
                    recreate(requireContext() as Activity)
            }
        }
    }

    fun setUpRecyclerView(history: List<HistorialEntity>) {
        adapter = RecyclerView_Historial(requireContext(), history, { updateTask(it) }, {deleteTask(it)})
        recyclerView = (view?.findViewById<RecyclerView>(R.id.rvTask) ?: recyclerView.setHasFixedSize(true)) as RecyclerView
        recyclerView.layoutManager = LinearLayoutManager(context)
        recyclerView.adapter = adapter
    }
}