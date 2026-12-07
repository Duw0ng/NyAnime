package com.duwongsoftware.NyAnime.Utiles.Seguimiento

import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.text.InputType
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.duwongsoftware.NyAnime.R

/**
 * Pantallas para cargar el Client ID de AniList / MyAnimeList:
 *  - [bienvenida]: una sola vez, al primer inicio (se puede omitir y cargar después).
 *  - [pedir]: desde Ajustes → Seguimiento, para cargarlo o cambiarlo.
 */
object DialogoClientId {
    private val estilo = R.style.CustomAlertDialogStyle

    private fun pasos(r: Rastreador) =
        "1. Entrá a ${r.paginaClientId} con tu cuenta\n" +
        "2. Creá una app: nombre NyAnime" + (if (r == MyAnimeList) ", tipo android" else "") + "\n" +
        "3. Redirect URL: ${r.redireccion}\n" +
        "4. Copiá el " + (if (r == AniList) "ID (número)" else "Client ID") + " y pegalo acá"

    private fun texto(actividad: AppCompatActivity, contenido: String, tamano: Float = 14f) = TextView(actividad).apply {
        text = contenido
        textSize = tamano
        setTextColor(ContextCompat.getColor(actividad, R.color.color_text_primary))
    }

    private fun campo(actividad: AppCompatActivity, valor: String, pista: String) = EditText(actividad).apply {
        setText(valor)
        hint = pista
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        isSingleLine = true
    }

    private fun contenedor(actividad: AppCompatActivity) = LinearLayout(actividad).apply {
        orientation = LinearLayout.VERTICAL
        val p = (20 * resources.displayMetrics.density).toInt()
        setPadding(p, p / 2, p, 0)
    }

    /** Guarda el Client ID; si cambió y la cuenta estaba conectada, hay que volver a iniciar sesión. */
    private fun guardar(actividad: AppCompatActivity, r: Rastreador, valor: String) {
        val limpio = valor.trim()
        if (limpio == ClavesSeguimiento.propio(actividad, r.id)) return
        ClavesSeguimiento.guardar(actividad, r.id, limpio)
        if (r.conectado(actividad)) r.desconectar(actividad)
    }

    /** Primer inicio: explica el seguimiento y deja cargar los dos ID, u omitirlo. */
    fun bienvenida(actividad: AppCompatActivity) {
        if (ClavesSeguimiento.bienvenidaVista(actividad)) return
        val caja = contenedor(actividad)
        caja.addView(texto(actividad,
            "NyAnime puede anotar solo en tu lista de AniList o MyAnimeList los episodios que ves. " +
            "Para eso cada servicio necesita un Client ID (gratis, se crea una sola vez).\n\n" +
            "Es opcional: podés omitirlo y cargarlo cuando quieras en Ajustes → Seguimiento.\n"))
        caja.addView(texto(actividad, "AniList", 16f))
        caja.addView(texto(actividad, "Ya viene uno cargado: dejalo vacío para usarlo, o poné el tuyo.\n" + pasos(AniList), 12f))
        val campoAniList = campo(actividad, ClavesSeguimiento.propio(actividad, AniList.id), "Por defecto: ${ClavesSeguimiento.ANILIST_POR_DEFECTO}")
        caja.addView(campoAniList)
        caja.addView(texto(actividad, "\nMyAnimeList", 16f))
        caja.addView(texto(actividad, pasos(MyAnimeList), 12f))
        val campoMal = campo(actividad, ClavesSeguimiento.propio(actividad, MyAnimeList.id), "Client ID de MyAnimeList")
        caja.addView(campoMal)

        AlertDialog.Builder(actividad, estilo)
            .setTitle("Seguimiento de episodios")
            .setView(android.widget.ScrollView(actividad).apply { addView(caja) })
            .setCancelable(false)
            .setPositiveButton("Guardar") { _, _ ->
                guardar(actividad, AniList, campoAniList.text.toString())
                guardar(actividad, MyAnimeList, campoMal.text.toString())
                ClavesSeguimiento.marcarBienvenidaVista(actividad)
                Toast.makeText(actividad, "Listo. Conectá tus cuentas en Ajustes → Seguimiento.", Toast.LENGTH_LONG).show()
            }
            .setNegativeButton("Omitir") { _, _ -> ClavesSeguimiento.marcarBienvenidaVista(actividad) }
            .show()
    }

    /** Cargar o cambiar el Client ID de un servicio. [alGuardar] se llama si se guardó. */
    fun pedir(actividad: AppCompatActivity, r: Rastreador, alGuardar: () -> Unit = {}) {
        val caja = contenedor(actividad)
        caja.addView(texto(actividad, pasos(r) +
            (if (r == AniList) "\n\nDejalo vacío para usar el que viene con NyAnime." else "") + "\n"))
        val pista = if (r == AniList) "Por defecto: ${ClavesSeguimiento.ANILIST_POR_DEFECTO}" else "Client ID"
        val entrada = campo(actividad, ClavesSeguimiento.propio(actividad, r.id), pista)
        caja.addView(entrada)
        AlertDialog.Builder(actividad, estilo)
            .setTitle("Client ID de ${r.nombre}")
            .setView(caja)
            .setPositiveButton("Guardar") { _, _ ->
                guardar(actividad, r, entrada.text.toString())
                ClavesSeguimiento.marcarBienvenidaVista(actividad)
                alGuardar()
            }
            .setNeutralButton("Abrir la página") { _, _ ->
                try { actividad.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(r.paginaClientId))) } catch (e: Exception) { }
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }
}
