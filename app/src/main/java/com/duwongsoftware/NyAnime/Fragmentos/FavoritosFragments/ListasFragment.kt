package com.duwongsoftware.NyAnime.Fragmentos.FavoritosFragments

import com.duwongsoftware.nyanime.idioma.tr
import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.duwongsoftware.NyAnime.Actividades.Animes_Info_Activity
import com.duwongsoftware.NyAnime.R
import com.duwongsoftware.NyAnime.Utiles.DialogoListas
import com.duwongsoftware.NyAnime.Utiles.Diseno
import com.duwongsoftware.NyAnime.Utiles.Salas.EstiloSala
import com.duwongsoftware.NyAnime.Utiles.Salas.EstiloSala.dp
import com.duwongsoftware.NyAnime.Utiles.SincroAndroid
import com.duwongsoftware.nyanime.sincro.Listas
import com.squareup.picasso.Picasso
import kotlinx.coroutines.launch

/** Mi lista → Listas: "Para ver", "Pausados", "Abandonados" y las propias. */
class ListasFragment : Fragment() {
    private var elegida = Listas.PARA_VER
    private lateinit var fichas: LinearLayout
    private lateinit var acciones: LinearLayout
    private lateinit var vacio: TextView
    private val adaptador = Adaptador()
    private val listas get() = SincroAndroid.listas

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val c = requireContext()
        fichas = LinearLayout(c).apply { setPadding(dp(c, 14), dp(c, 12), dp(c, 14), dp(c, 6)) }
        acciones = LinearLayout(c).apply { setPadding(dp(c, 20), 0, dp(c, 20), dp(c, 6)) }
        vacio = EstiloSala.texto(c, "", 15f, EstiloSala.SUAVE).apply { setPadding(dp(c, 20), dp(c, 16), dp(c, 20), 0) }
        return LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            addView(HorizontalScrollView(c).apply { isHorizontalScrollBarEnabled = false; addView(fichas) })
            addView(acciones)
            addView(vacio)
            addView(RecyclerView(c).apply {
                layoutManager = GridLayoutManager(c, 2)
                adapter = adaptador
                clipToPadding = false
                setPadding(dp(c, 14), dp(c, 4), dp(c, 14), dp(c, 88))
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        viewLifecycleOwner.lifecycleScope.launch { SincroAndroid.cambiosListas.collect { armar() } }
    }

    private fun armar() {
        val c = context ?: return
        val todas = listas.todas()
        val lista = todas.firstOrNull { it.id == elegida } ?: todas.first()
        elegida = lista.id

        fichas.removeAllViews()
        fun agregar(v: View) = fichas.addView(v, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { rightMargin = dp(c, 8) })
        todas.forEach { l ->
            val n = listas.en(l.id).size
            agregar(EstiloSala.boton(c, if (n > 0) "${l.nombre} ($n)" else l.nombre, lleno = l.id == lista.id) { elegida = l.id; armar() })
        }
        agregar(EstiloSala.boton(c, tr("+ Nueva"), lleno = false) {
            DialogoListas.pedirNombre(requireActivity(), tr("Nueva lista"), "") { n -> listas.crear(n)?.let { elegida = it.id; armar() } }
        })

        acciones.removeAllViews()
        fun accion(texto: String, alTocar: () -> Unit) = acciones.addView(EstiloSala.texto(c, texto, 14f, EstiloSala.NARANJA).apply {
            setPadding(0, dp(c, 8), dp(c, 24), dp(c, 8))
            setOnClickListener { alTocar() }
        })
        if (lista.id == Listas.PARA_VER) accion(tr("🎲 ¿Qué miro?")) { startActivity(Intent(c, com.duwongsoftware.NyAnime.Actividades.QueMiroActivity::class.java)) }
        if (!lista.fija) {
            accion(tr("Cambiar nombre")) {
                DialogoListas.pedirNombre(requireActivity(), tr("Cambiar nombre"), lista.nombre) { n ->
                    if (!listas.renombrar(lista.id, n)) Toast.makeText(c, tr("Ya hay una lista con ese nombre"), Toast.LENGTH_SHORT).show()
                }
            }
            accion(tr("Borrar lista")) {
                AlertDialog.Builder(c, R.style.CustomAlertDialogStyle).setTitle(tr("¿Borrar \"{0}\"?", lista.nombre))
                    .setMessage(tr("Se borra la lista, también en tus equipos vinculados. No cambia nada en favoritos, vistos ni descargas."))
                    .setPositiveButton(tr("Borrar")) { _, _ -> listas.borrar(lista.id) }
                    .setNegativeButton(tr("Cancelar"), null).show()
            }
        }

        val animes = listas.en(lista.id)
        vacio.text = if (animes.isNotEmpty()) tr("Mantené apretado un anime para cambiarlo de lista") else when (lista.id) {
            Listas.PARA_VER -> tr("Guardá acá lo que querés ver después, con el botón de listas en la ficha de un anime. Cuando termines su primer episodio, sale solo.")
            Listas.PAUSADOS -> tr("Lo que dejaste para más adelante. Cuando vuelvas a ver un episodio, sale solo de acá.")
            Listas.ABANDONADOS -> tr("Lo que no vas a seguir viendo.")
            else -> tr("Esta lista está vacía. Agregá animes con el botón de listas en su ficha.")
        }
        vacio.textSize = if (animes.isNotEmpty()) 12f else 15f
        adaptador.animes = animes
        adaptador.notifyDataSetChanged()
    }

    private inner class Adaptador : RecyclerView.Adapter<Tarjeta>() {
        var animes: List<Listas.Anime> = emptyList()
        override fun getItemCount() = animes.size
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
            Tarjeta(LayoutInflater.from(parent.context).inflate(Diseno.layout(R.layout.item_fav, R.layout.item_fav_moderno), parent, false))

        override fun onBindViewHolder(t: Tarjeta, position: Int) {
            val a = animes[position]
            t.titulo.text = a.titulo
            t.imagen.setImageDrawable(null)
            if (a.imagen.isNotBlank()) Picasso.get().load(a.imagen).into(t.imagen)
            t.itemView.setOnClickListener {
                Animes_Info_Activity.url = a.url
                Animes_Info_Activity.TituloSecundario = a.titulo
                startActivity(Intent(requireContext(), Animes_Info_Activity::class.java))
            }
            t.itemView.setOnLongClickListener { DialogoListas.mostrar(requireActivity(), a.url, a.titulo, a.imagen); true }
        }
    }

    private class Tarjeta(v: View) : RecyclerView.ViewHolder(v) {
        val titulo: TextView = v.findViewById(R.id.animefav)
        val imagen: ImageView = v.findViewById(R.id.img)

        init {
            // El corazón es de Favoritos: acá no va
            val corazon = v.findViewById<View>(R.id.cbIsDone)
            corazon.visibility = View.GONE
            if (Diseno.moderno) (corazon.parent as? View)?.visibility = View.GONE
        }
    }
}
