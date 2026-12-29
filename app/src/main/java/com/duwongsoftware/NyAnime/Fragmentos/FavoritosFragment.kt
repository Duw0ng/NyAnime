package com.duwongsoftware.NyAnime.Fragmentos

import com.duwongsoftware.nyanime.idioma.tr
import com.duwongsoftware.NyAnime.Utiles.Diseno
import android.os.Bundle
import androidx.fragment.app.Fragment
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.viewpager2.widget.ViewPager2
import com.duwongsoftware.NyAnime.Adaptadores.Menu_Favoritos
import com.duwongsoftware.NyAnime.R
import com.google.android.material.tabs.TabLayout
import com.google.android.material.tabs.TabLayoutMediator
import kotlinx.coroutines.DelicateCoroutinesApi

class FavoritosFragment : Fragment() {


    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        // Inflate the layout for this fragment
        return inflater.inflate(Diseno.layout(R.layout.new_fragment_favoritos_main, R.layout.new_fragment_favoritos_main_moderno), container, false)
    }
    @OptIn(DelicateCoroutinesApi::class)
    override fun onViewCreated(view: View, savedInstanceState: Bundle?){
        super.onViewCreated(view, savedInstanceState)
        val tab_layout = view.findViewById<TabLayout>(R.id.tab_layout)
        val tabs_viewpager = view.findViewById<ViewPager2>(R.id.tabs_viewpager)
        tab_layout.setSelectedTabIndicatorColor(com.duwongsoftware.NyAnime.Utiles.Tema.acento(requireContext()))
        tab_layout.tabMode = TabLayout.MODE_SCROLLABLE
        tab_layout.isInlineLabel = true
        tabs_viewpager.isUserInputEnabled = true
        val numberOfTabs = 5
        val adapter = Menu_Favoritos(childFragmentManager, lifecycle, numberOfTabs)
        tabs_viewpager.adapter = adapter


        TabLayoutMediator(tab_layout, tabs_viewpager) { tab, position ->
            when (position) {
                0 -> {
                    tab.text = tr("Favoritos")
                    tab.setIcon(R.drawable.favorite_icon)
                    tab.icon!!.setTint(resources.getColor(R.color.color_text_primary))
                }
                1 -> {
                    tab.text = tr("Listas")
                    tab.setIcon(R.drawable.ic_listas)
                    tab.icon?.setTint(resources.getColor(R.color.color_text_primary))
                }
                2 -> {
                    tab.text = tr("Animes Ya Vistos")
                    tab.setIcon(R.drawable.novisto)
                    tab.icon!!.setTint(resources.getColor(R.color.color_text_primary))
                }
                3 -> {
                    tab.text = tr("Visto Recientemente")
                    tab.setIcon(R.drawable.historia_icon)
                    tab.icon!!.setTint(resources.getColor(R.color.color_text_primary))
                }
                4 -> {
                    tab.text = tr("Descargas")
                    tab.setIcon(R.drawable.ic_descargas)
                    tab.icon?.setTint(resources.getColor(R.color.color_text_primary))
                }

            }
            // Change color of the icons

        }.attach()


    }
}