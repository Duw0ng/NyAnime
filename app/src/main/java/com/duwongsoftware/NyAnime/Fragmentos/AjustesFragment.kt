package com.duwongsoftware.NyAnime.Fragmentos

import com.duwongsoftware.nyanime.idioma.tr
import com.duwongsoftware.NyAnime.Utiles.Diseno
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.fragment.app.Fragment
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.RelativeLayout
import com.duwongsoftware.NyAnime.Actividades.Ajustes.ConfiguracionPrincipal
import com.duwongsoftware.NyAnime.R

class AjustesFragment : Fragment() {

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        // Inflate the layout for this fragment
        return inflater.inflate(Diseno.layout(R.layout.new_fragment_ajustes, R.layout.new_fragment_ajustes_moderno), container, false)
    }
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        view.findViewById<android.widget.LinearLayout>(R.id.AccesosAjustes)?.let { com.duwongsoftware.NyAnime.Utiles.Accesos.armar(it) }
        val ConfiguracionGeneral =view.findViewById<RelativeLayout>(R.id.ConfiguracionGeneral)
        ConfiguracionGeneral.setOnClickListener {
            startActivity(Intent(context, ConfiguracionPrincipal::class.java))
        }
        val Personalizacion =view.findViewById<RelativeLayout>(R.id.Personalizacion)
        Personalizacion.setOnClickListener {
            startActivity(Intent(context, com.duwongsoftware.NyAnime.Actividades.Ajustes.TemaActivity::class.java))
        }
        val ReportarErrores =view.findViewById<RelativeLayout>(R.id.ReportarErrores)
        ReportarErrores.setOnClickListener {
            startActivity(Intent(context, com.duwongsoftware.NyAnime.Actividades.Ajustes.ReporteActivity::class.java))
        }
        val BotonCreditos = view.findViewById<RelativeLayout>(R.id.Creditos)
        BotonCreditos.setOnClickListener {
            val alertDialogBuilder = AlertDialog.Builder(context)
            alertDialogBuilder.setTitle(tr("Creditos"))
            alertDialogBuilder.setMessage(tr("Esta aplicacion tanto su diseño como programacion la llevaron a cabo 2 personas\n") +
                    "\n" +
                    tr("Duw0ng(Unico programador de la aplicacion)\n") +
                    tr("Maddy(Unica diseñadora y consultora del proyecto)\n") +
                    "\n" +
                    tr("De esta ultima nacio la aplicacion en primer lugar, siendo una simple idea loca a una hecha realidad\n\n") +
                    tr("**Todos los animes que se encuentran en la aplicacion no son de nuestra propiedad y no promovemos ningun acto de pirateria ni nada similar\n") +
                    tr("Estos contenidos se encuentran fuera de nuestros servidores en el internet y la app lo unico que hace es recopilarlos, usen la aplicacion bajo su propia responsabilidad**\n") +
                    "\n" +
                    tr("Gracias por descargar y usar la aplicacion!!\n -El Duo de NyAnime"))

            val alertDialog = alertDialogBuilder.create()
            alertDialog.show()

        }

        val BotonTwitter = view.findViewById<RelativeLayout>(R.id.TwitterBoton)
        BotonTwitter.setOnClickListener { openTwitterURL() }
        val BotonInstagram = view.findViewById<RelativeLayout>(R.id.InstagramBoton)
        BotonInstagram.setOnClickListener { openInstagramURL() }
        val BotonFacebook = view.findViewById<RelativeLayout>(R.id.FacebookBoton)
        BotonFacebook.setOnClickListener { openFacebookURL() }
    }
    // Funciones para abrir las URLs
    private fun openTwitterURL() {
        val twitterURL = "https://twitter.com/NyAnime_Oficial" // Reemplaza "tu_usuario" con tu usuario de Twitter
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(twitterURL))

        if (intent.resolveActivity(requireActivity().packageManager) != null) {
            startActivity(intent)
        } else {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(twitterURL)))
        }
    }

    private fun openFacebookURL() {
        val twitterURL = "https://www.facebook.com/people/NyAnime-Oficial/100095568152767/" // Reemplaza "tu_usuario" con tu usuario de Twitter
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(twitterURL))

        if (intent.resolveActivity(requireActivity().packageManager) != null) {
            startActivity(intent)
        } else {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(twitterURL)))
        }
    }

    private fun openInstagramURL() {
        val instagramURL = "https://www.instagram.com/nyanimeoficial/" // Reemplaza "tu_usuario" con tu usuario de Instagram
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(instagramURL))

        if (intent.resolveActivity(requireActivity().packageManager) != null) {
            startActivity(intent)
        } else {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(instagramURL)))
        }
    }
}
