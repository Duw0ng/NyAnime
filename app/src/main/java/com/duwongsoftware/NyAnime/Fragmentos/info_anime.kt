package com.duwongsoftware.NyAnime.Fragmentos

import com.duwongsoftware.nyanime.idioma.tr
import com.duwongsoftware.NyAnime.Utiles.Diseno
import android.app.AlertDialog
import android.graphics.drawable.GradientDrawable.Orientation
import android.icu.lang.UCharacter.VerticalOrientation
import android.os.Bundle
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.PagerSnapHelper
import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.SnapHelper
import com.duwongsoftware.NyAnime.Adaptadores.Recyclers.RecyclerView_InfoExtraAnime
import com.duwongsoftware.NyAnime.Clases.ExtraInfoAnime
import com.duwongsoftware.NyAnime.R


class info_anime : Fragment() {

    companion object{
        lateinit var  recyclerView: RecyclerView
        lateinit var  Sinopsis: TextView
        lateinit var AnimeAdicional: RecyclerView

        lateinit var list: List<ExtraInfoAnime>
    }
    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        // Inflate the layout for this fragment
        return inflater.inflate(Diseno.layout(R.layout.fragment_info_anime, R.layout.fragment_info_anime_moderno), container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        com.duwongsoftware.NyAnime.Utiles.VerEn.enlazar(this, view.findViewById(R.id.VerEnInfo))
        Sinopsis = view.findViewById(R.id.Sinopsis_Anime)
        Sinopsis.setOnClickListener {
            val builder = AlertDialog.Builder(context,R.style.CustomAlertDialogStyle)

            builder.setMessage("${Sinopsis.text}")

            builder.setNegativeButton(tr("Cerrar")){ _, _ ->
                builder.setCancelable(true)
            }
            val alertDialog: AlertDialog = builder.create()
            alertDialog.show()
        }
        recyclerView = view.findViewById(R.id.Recycler_ExtraInfoAnime)
        recyclerView.layoutManager = GridLayoutManager(requireActivity(),2,
            GridLayoutManager.VERTICAL,false)




        AnimeAdicional = view.findViewById(R.id.Recycler_AnimeAdicional)
        AnimeAdicional.layoutManager = GridLayoutManager(context,2,
            GridLayoutManager.VERTICAL,false)
    }
}