package com.duwongsoftware.NyAnime.Fragmentos

import com.duwongsoftware.NyAnime.Utiles.Diseno
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Log
import androidx.fragment.app.Fragment
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.RelativeLayout
import android.widget.Toast
import com.duwongsoftware.NyAnime.Actividades.Ajustes.ConfiguracionPrincipal
import com.duwongsoftware.NyAnime.Actividades.ExoPlayerActivity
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
        val ConfiguracionGeneral =view.findViewById<RelativeLayout>(R.id.ConfiguracionGeneral)
        ConfiguracionGeneral.setOnClickListener {
            startActivity(Intent(context, ConfiguracionPrincipal::class.java))
        }
        val Personalizacion =view.findViewById<RelativeLayout>(R.id.Personalizacion)
        Personalizacion.setOnClickListener {
            // Elegir el diseño de la app (los dos diseños siguen disponibles)
            val opciones = arrayOf("Moderno", "Clásico (diseño original)")
            val actual = if (Diseno.moderno) 0 else 1
            AlertDialog.Builder(requireContext())
                .setTitle("Diseño de la app")
                .setSingleChoiceItems(opciones, actual) { dialogo, elegido ->
                    dialogo.dismiss()
                    if (elegido != actual) {
                        Toast.makeText(context, "Aplicando diseño ${opciones[elegido].lowercase()}...", Toast.LENGTH_SHORT).show()
                        Diseno.cambiar(requireActivity(), usarModerno = elegido == 0)
                    }
                }
                .setNegativeButton("Cancelar", null)
                .show()
        }
        val ReportarErrores =view.findViewById<RelativeLayout>(R.id.ReportarErrores)
        ReportarErrores.setOnClickListener {
            val builder = AlertDialog.Builder(context,R.style.CustomAlertDialogStyle)

            builder.setMessage("Al tocar: Reportar error por mail automaticamente se tomaran los errores\nque pudieron haber ocurrido en las ultimas 6hs de uso" +
                    "\nno modifique nada del mail, solo se envia la informacion necesaria\nningun dato comprometedor o privado se comparte, puede leerlo y verificarlo")

            builder.setNegativeButton("Cancelar"){ _, _ ->
                builder.setCancelable(true)
            }
            builder.setPositiveButton("Reportar error por mail"){ _, _ ->
                builder.setCancelable(true)
                sendLogsByEmail(requireContext())
            }
            val alertDialog: AlertDialog = builder.create()
            alertDialog.show()

        }
        val BotonCreditos = view.findViewById<RelativeLayout>(R.id.Creditos)
        BotonCreditos.setOnClickListener {
            val alertDialogBuilder = AlertDialog.Builder(context)
            alertDialogBuilder.setTitle("Creditos")
            alertDialogBuilder.setMessage("Esta aplicacion tanto su diseño como programacion la llevaron a cabo 2 personas\n" +
                    "\n" +
                    "Duw0ng(Unico programador de la aplicacion)\n" +
                    "Maddy(Unica diseñadora y consultora del proyecto)\n" +
                    "\n" +
                    "De esta ultima nacio la aplicacion en primer lugar, siendo una simple idea loca a una hecha realidad\n\n" +
                    "**Todos los animes que se encuentran en la aplicacion no son de nuestra propiedad y no promovemos ningun acto de pirateria ni nada similar\n" +
                    "Estos contenidos se encuentran fuera de nuestros servidores en el internet y la app lo unico que hace es recopilarlos, usen la aplicacion bajo su propia responsabilidad**\n" +
                    "\n" +
                    "Gracias por descargar y usar la aplicacion!!\n -El Duo de NyAnime")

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

    // Función para enviar los logs por correo electrónico
    fun sendLogsByEmail(context: Context) {
        // Obtén el String con los logs
        val logs = getLogsAsString()
        val Device = Build.MODEL
        // Dirección de correo electrónico donde se enviarán los logs
        val recipientEmail = "nyanimeoficial@gmail.com"
        val subject = "General Logs: $Device"
        val body = logs

        val mailtoUri = Uri.parse("mailto:$recipientEmail?subject=$subject&body=$body")
        val emailIntent = Intent(Intent.ACTION_SENDTO).apply {
            data = mailtoUri
        }

        try {
            context.startActivity(Intent.createChooser(emailIntent, "Seleccionar aplicación de correo"))
        } catch (e: Exception) {
            // Si ocurre algún error (por ejemplo, no hay aplicaciones disponibles), muestra un mensaje de error o utiliza una alternativa.
            Toast.makeText(context, "No se pudo abrir el selector de aplicaciones de correo electrónico.", Toast.LENGTH_SHORT).show()
        }
    }

    // Función para obtener los logs como String
    fun getLogsAsString(): String {
        val logcatCommand = "logcat -d -t 360 -v time" // Obtener los últimos 360 logs (6 horas) con marca de tiempo
        val process = Runtime.getRuntime().exec(logcatCommand)

        val logStringBuilder = StringBuilder()

        process.inputStream.bufferedReader().forEachLine { line ->
            logStringBuilder.append("$line\n")
        }

        return logStringBuilder.toString()
    }

}