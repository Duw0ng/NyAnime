package com.duwongsoftware.NyAnime.Adaptadores

import com.duwongsoftware.nyanime.idioma.tr
import com.duwongsoftware.NyAnime.Fragmentos.FavoritosFragments.DescargasFragment
import com.duwongsoftware.NyAnime.Fragmentos.FavoritosFragments.ListasFragment
import android.os.Bundle
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentManager
import androidx.lifecycle.Lifecycle
import androidx.viewpager2.adapter.FragmentStateAdapter
import com.duwongsoftware.NyAnime.Fragmentos.FavoritosFragments.Animes_YaVistos
import com.duwongsoftware.NyAnime.Fragmentos.FavoritosFragments.FavoritoFragment
import com.duwongsoftware.NyAnime.Fragmentos.FavoritosFragments.Historial_Animes
import kotlinx.coroutines.DelicateCoroutinesApi

@DelicateCoroutinesApi
class Menu_Favoritos(fm: FragmentManager, lifecycle: Lifecycle, private var numberOfTabs: Int) : FragmentStateAdapter(fm, lifecycle) {


    override fun createFragment(position: Int): Fragment {
        when (position) {
            0 -> {
                // # Music Fragment
                val bundle = Bundle()
                bundle.putString("fragmentName", tr("Favoritos"))
                val musicFragment = FavoritoFragment()
                musicFragment.arguments = bundle
                return musicFragment
            }
            1 -> return ListasFragment()
            2 -> {
                // # Movies Fragment
                val bundle = Bundle()
                bundle.putString("fragmentName", tr("Animes Vistos"))
                val VistoFragment = Animes_YaVistos()
                VistoFragment.arguments = bundle
                return VistoFragment
            }
            3 -> {
                // # Movies Fragment
                val bundle = Bundle()
                bundle.putString("fragmentName", tr("Episodios Vistos"))
                val moviesFragment = Historial_Animes()
                moviesFragment.arguments = bundle
                return moviesFragment
            }

            4 -> {
                // Episodios descargados (se ven sin internet)
                return DescargasFragment()
            }

            else -> return FavoritoFragment()
        }
    }

    override fun getItemCount(): Int {
        return numberOfTabs
    }
}
