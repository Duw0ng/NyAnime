package com.duwongsoftware.NyAnime.Adaptadores

import com.duwongsoftware.nyanime.idioma.tr
import com.duwongsoftware.NyAnime.Utiles.Diseno
import android.os.Bundle
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentManager
import androidx.lifecycle.Lifecycle
import androidx.viewpager2.adapter.FragmentStateAdapter
import com.duwongsoftware.NyAnime.Fragmentos.*


class Menu_Adapter(fm: FragmentManager, lifecycle: Lifecycle, private var numberOfTabs: Int) : FragmentStateAdapter(fm, lifecycle) {


    override fun createFragment(position: Int): Fragment {
        when (position) {
            0 -> {
                // # Music Fragment
                val bundle = Bundle()
                bundle.putString("fragmentName", tr("Inicio"))
                val musicFragment = HomeFragment()
                musicFragment.arguments = bundle
                return musicFragment
            }
            1 -> {
                // # Music Fragment
                val bundle = Bundle()
                bundle.putString("fragmentName", tr("Explorar"))
                val musicFragment = ExploreFragment()
                musicFragment.arguments = bundle
                return musicFragment
            }
            2 -> {
                // # Music Fragment
                val bundle = Bundle()
                bundle.putString("fragmentName", tr("Favortiso"))
                val musicFragment = FavoritosFragment()
                musicFragment.arguments = bundle
                return musicFragment
            }
            3 -> {
                // # Music Fragment
                val bundle = Bundle()
                bundle.putString("fragmentName", tr("Estrenos"))
                val musicFragment =
                    // Diseño moderno o clásico según Ajustes -> Personalización
                    if (Diseno.moderno) EstrenosModernoFragment() else NewEstrenosFragment2()
                musicFragment.arguments = bundle
                return musicFragment
            }
            4 -> {
                // # Music Fragment
                val bundle = Bundle()
                bundle.putString("fragmentName", tr("Ajustes"))
                val musicFragment = AjustesFragment()
                musicFragment.arguments = bundle
                return musicFragment
            }

            else -> return HomeFragment()
        }
    }

    override fun getItemCount(): Int {
        return numberOfTabs
    }
}
