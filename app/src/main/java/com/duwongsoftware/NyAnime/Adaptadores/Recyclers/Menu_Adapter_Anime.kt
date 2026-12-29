package com.duwongsoftware.NyAnime.Adaptadores

import com.duwongsoftware.nyanime.idioma.tr
import android.os.Bundle
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentManager
import androidx.lifecycle.Lifecycle
import androidx.viewpager2.adapter.FragmentStateAdapter
import com.duwongsoftware.NyAnime.Fragmentos.*


class Menu_Adapter_Anime(fm: FragmentManager, lifecycle: Lifecycle, private var numberOfTabs: Int) : FragmentStateAdapter(fm, lifecycle) {

    override fun createFragment(position: Int): Fragment {
        when (position) {
            0 -> {
                // # Music Fragment
                val bundle = Bundle()
                bundle.putString("fragmentName", tr("Inicio"))
                val musicFragment = info_anime()
                musicFragment.arguments = bundle
                return musicFragment
            }
            1 -> {
                // # Music Fragment
                val bundle = Bundle()
                bundle.putString("fragmentName", tr("Explorar"))
                val musicFragment = Capitulos_anime()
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
