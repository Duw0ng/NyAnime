package com.duwongsoftware.NyAnime.Fragmentos.FavoritosFragments

import com.duwongsoftware.nyanime.idioma.tr
import com.duwongsoftware.NyAnime.Utiles.Diseno
import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.fragment.app.Fragment
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.core.app.ActivityCompat.recreate
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.duwongsoftware.NyAnime.Adaptadores.Persistencia.RecyclerView_Favoritos
import com.duwongsoftware.NyAnime.Clases.Persistencia.Favoritos.FavoritosEntity
import com.duwongsoftware.NyAnime.R
import com.duwongsoftware.NyAnime.inicio.RoomInicio
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch

class FavoritoFragment : Fragment() {

    companion object{
        lateinit var recyclerView: RecyclerView
        lateinit var tasks: MutableList<FavoritosEntity>
    }

    lateinit var adapter: RecyclerView_Favoritos
    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        // Inflate the layout for this fragment
        return inflater.inflate(Diseno.layout(R.layout.fragment_favorito, R.layout.fragment_favorito_moderno), container, false)
    }
    override fun onViewCreated(view: View, savedInstanceState: Bundle?){
        super.onViewCreated(view, savedInstanceState)
        tasks = ArrayList()

        getTasks()

        val fab: View = view.findViewById(R.id.fab)
        fab.setOnClickListener {
            val builder = AlertDialog.Builder(context,R.style.CustomAlertDialogStyle)

            builder.setTitle(tr("Refrescar"))

            builder.setMessage(tr("¿Quieres Refrescar la lista de favoritos?"))

            builder.setPositiveButton("Si"){ _, _ ->
                Toast.makeText(context, tr("En 3 Segundos Se Volveran a Cargar Los Favoritos"), Toast.LENGTH_SHORT).show()
                Handler(Looper.getMainLooper()).postDelayed({
                    requireActivity().finish()
                    requireActivity().overridePendingTransition(0, 0)
                    startActivity(requireActivity().intent)
                    requireActivity().overridePendingTransition(0, 0)
                },3000)
            }
            builder.setNegativeButton("No"){ _, _ ->
                builder.setCancelable(true)
            }
            val alertDialog: AlertDialog = builder.create()
            alertDialog.show()
        }

    }
    @DelicateCoroutinesApi
    fun getTasks() {
        viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) {
            tasks = RoomInicio.database.FavoritosDao().getAllTasks()
            launch(Dispatchers.Main) {
                setUpRecyclerView(tasks)
            }
        }
    }

    @DelicateCoroutinesApi
    fun updateTask(task: FavoritosEntity) {
        viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) {
            task.isDone = !task.isDone
            RoomInicio.database.FavoritosDao().updateTask(task)
        }
    }
    @DelicateCoroutinesApi
    fun deleteTask(task: FavoritosEntity){
        viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) {
            val position = tasks.indexOf(task)
            RoomInicio.database.FavoritosDao().deleteTask(task)
            tasks.remove(task)
            launch(Dispatchers.Main) {
//                toast("delete ${tasks[position].name}")
                Toast.makeText(context, tr("En 3 Segundos se eliminara el anime seleccionado"), Toast.LENGTH_SHORT).show()


                delay(2500) // se cancela solo si se sale de la pantalla
                    recreate(requireContext() as Activity)
                    adapter.notifyItemRemoved(position)


            }
        }
    }

    fun setUpRecyclerView(tasks: List<FavoritosEntity>) {
        adapter = RecyclerView_Favoritos(requireContext(),tasks, { updateTask(it) }, {deleteTask(it)})
        recyclerView = (view?.findViewById<RecyclerView>(R.id.rvTask) ?: recyclerView.setHasFixedSize(true)) as RecyclerView
        recyclerView.layoutManager = GridLayoutManager(context,2)
        recyclerView.adapter = adapter
    }

}