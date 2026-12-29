package com.duwongsoftware.NyAnime.Adaptadores

import com.duwongsoftware.nyanime.idioma.tr
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentManager
import androidx.fragment.app.FragmentStatePagerAdapter
import com.duwongsoftware.NyAnime.Fragmentos.Capitulos_anime
import com.duwongsoftware.NyAnime.Fragmentos.info_anime

class info_eps_anime(var fragmentManager: FragmentManager) : FragmentStatePagerAdapter(fragmentManager) {

    override fun getPageTitle(position: Int): String {
        return if (position==0) tr("Informacion") else tr("Episodios")
    }

    override fun getItem(position: Int): Fragment {
        return if (position == 0) info_anime() else Capitulos_anime()
    }

    override fun getCount(): Int {
        return 2
    }

}