package com.duwongsoftware.NyAnime.Utiles.Seguimiento

import com.duwongsoftware.nyanime.idioma.tr
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.text.InputType
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.duwongsoftware.NyAnime.Actividades.Ajustes.ConfiguracionPrincipal
import com.duwongsoftware.NyAnime.R

/**
 *  - [bienvenida]: una sola vez, al primer inicio: cuenta que se puede conectar AniList o MyAnimeList.
 *  - [pedir]: para usar un Client ID propio en vez del de NyAnime (solo MyAnimeList).
 */
object DialogoClientId {
    private val estilo = R.style.CustomAlertDialogStyle

    fun bienvenida(actividad: AppCompatActivity) {
        if (ClavesSeguimiento.bienvenidaVista(actividad)) return
        ClavesSeguimiento.marcarBienvenidaVista(actividad)
        if (AniList.conectado(actividad) || MyAnimeList.conectado(actividad)) return
        AlertDialog.Builder(actividad, estilo)
            .setTitle(tr("¿Usás AniList o MyAnimeList?"))
            .setMessage(tr("NyAnime puede anotar solo en tu lista los episodios que ves. Es opcional: lo podés hacer cuando quieras en Ajustes → Seguimiento."))
            .setPositiveButton(tr("Conectar")) { _, _ -> actividad.startActivity(Intent(actividad, ConfiguracionPrincipal::class.java)) }
            .setNegativeButton(tr("Ahora no"), null)
            .show()
    }

    /** Cargar, cambiar o borrar el Client ID propio. [alGuardar] se llama si se guardó. */
    fun pedir(actividad: AppCompatActivity, r: Rastreador, alGuardar: () -> Unit = {}) {
        val pagina = r.paginaClientId ?: return
        val margen = (20 * actividad.resources.displayMetrics.density).toInt()
        val pasos = tr("1. Entrá a {0} con tu cuenta\n", pagina) +
            tr("2. Creá una app: nombre NyAnime") + tr(", tipo android") + "\n" +
            "3. Redirect URL: ${r.redireccion}\n" +
            tr("4. Copiá el ") + "Client ID" + tr(" y pegalo acá") +
            (if (ClavesSeguimiento.malDeNyAnime(actividad).isNotBlank()) tr("\n\nDejalo vacío para usar el que viene con NyAnime.") else "") + "\n"
        val entrada = EditText(actividad).apply {
            setText(ClavesSeguimiento.propio(actividad, r.id))
            hint = "Client ID"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            isSingleLine = true
        }
        val caja = LinearLayout(actividad).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(margen, margen / 2, margen, 0)
            addView(TextView(actividad).apply {
                text = pasos
                textSize = 14f
                setTextColor(ContextCompat.getColor(actividad, R.color.color_text_primary))
            })
            addView(entrada)
        }
        AlertDialog.Builder(actividad, estilo)
            .setTitle(tr("Client ID de {0}", r.nombre))
            .setView(caja)
            .setPositiveButton(tr("Guardar")) { _, _ ->
                val limpio = entrada.text.toString().trim()
                if (limpio != ClavesSeguimiento.propio(actividad, r.id)) {
                    ClavesSeguimiento.guardar(actividad, r.id, limpio)
                    // El acceso es del Client ID con el que se pidió: con otro hay que volver a iniciar sesión
                    if (r.conectado(actividad)) r.desconectar(actividad)
                }
                alGuardar()
            }
            .setNeutralButton(tr("Abrir la página")) { _, _ ->
                try { actividad.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(pagina))) } catch (e: Exception) { }
            }
            .setNegativeButton(tr("Cancelar"), null)
            .show()
    }
}
