package com.duwongsoftware.NyAnime.Fragmentos.FavoritosFragments

import com.duwongsoftware.nyanime.idioma.tr
import com.duwongsoftware.NyAnime.Utiles.Diseno
import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.fragment.app.Fragment
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.core.app.ActivityCompat.recreate
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.duwongsoftware.NyAnime.Adaptadores.Persistencia.RecyclerView_YaVisto
import com.duwongsoftware.NyAnime.Clases.Persistencia.YaVistos.YaVistoEntity
import com.duwongsoftware.NyAnime.R
import com.duwongsoftware.NyAnime.inicio.RoomInicio
import kotlinx.coroutines.*
import androidx.lifecycle.lifecycleScope

class Animes_YaVistos : Fragment() {

    companion object{
        lateinit var adapter: RecyclerView_YaVisto
        lateinit var recyclerView: RecyclerView
        lateinit var viewed: MutableList<YaVistoEntity>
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
        viewed = ArrayList()
        getTasks()


        val fab: View = view.findViewById(R.id.fab)
        fab.setOnClickListener {
            val builder = AlertDialog.Builder(context,R.style.CustomAlertDialogStyle)

            builder.setTitle(tr("Refrescar"))

            builder.setMessage(tr("¿Quieres Refrescar la lista de Animes ya vistos?"))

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
    fun getTasks() {
        viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) {
            viewed = RoomInicio.database_viewed.YaVistoDao().getAllTasks()
            launch(Dispatchers.Main) {
                setUpRecyclerView(viewed)
            }
        }
    }


    fun updateTask(task: YaVistoEntity) {
        viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) {
            task.isDone = !task.isDone
            RoomInicio.database_viewed.YaVistoDao().updateTask(task)
        }
    }

    fun deleteTask(task: YaVistoEntity){
        viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) {
            val position = viewed.indexOf(task)
            RoomInicio.database_viewed.YaVistoDao().deleteTask(task)
            viewed.remove(task)
            launch(Dispatchers.Main) {
//                toast("delete ${tasks[position].name}")


                Toast.makeText(context, tr("En 3 Segundos se eliminara el episodio seleccionado"), Toast.LENGTH_SHORT).show()

                delay(2500) // se cancela solo si se sale de la pantalla
                    adapter.notifyItemRemoved(position)
                    recreate(requireContext() as Activity)

            }
        }
    }



    fun setUpRecyclerView(viewed: List<YaVistoEntity>) {
        adapter = RecyclerView_YaVisto(requireContext(), viewed, { updateTask(it) }, {deleteTask(it)})
        recyclerView = (view?.findViewById<RecyclerView>(R.id.rvTask) ?: recyclerView.setHasFixedSize(true)) as RecyclerView
        recyclerView.layoutManager = GridLayoutManager(context,2)
        recyclerView.adapter = adapter
    }

    suspend fun ContarFavoritos(name: String): Int = withContext(Dispatchers.IO) {
        val Total: Int
        Total =RoomInicio.database_viewed.YaVistoDao().count(name)
        return@withContext Total
        // do your network request logic here and return the result
    }

    suspend fun ContarVistos(name: String): Int = withContext(Dispatchers.IO) {
        val Total: Int
        Total =RoomInicio.database_viewed.YaVistoDao().Vistos(name)
        return@withContext Total
        // do your network request logic here and return the result
    }

    fun ActualizarDatos(name:String , YaVisto:Int){
        // Se llama desde el adaptador sin que este fragmento tenga vista: usa el scope de la app
        RoomInicio.appScope.launch {
            RoomInicio.database_viewed.YaVistoDao().update(YaVisto,name)
            launch(Dispatchers.Main) {
                // Log.i("YaVisto","1VEZMAS")
            }

            }

    }

}