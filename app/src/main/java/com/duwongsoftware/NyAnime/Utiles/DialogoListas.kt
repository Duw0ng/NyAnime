package com.duwongsoftware.NyAnime.Utiles

import com.duwongsoftware.nyanime.idioma.tr
import android.app.Activity
import android.app.AlertDialog
import android.text.InputFilter
import android.text.InputType
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.Toast
import com.duwongsoftware.NyAnime.R
import com.duwongsoftware.NyAnime.Utiles.Salas.EstiloSala

/** En qué listas está un anime, para marcar y desmarcar. */
object DialogoListas {
    private val listas get() = SincroAndroid.listas

    fun mostrar(a: Activity, url: String, titulo: String, imagen: String, alCerrar: () -> Unit = {}) {
        val todas = listas.todas()
        val esta = listas.de(url)
        lateinit var dialogo: AlertDialog
        dialogo = AlertDialog.Builder(a, R.style.CustomAlertDialogStyle)
            .setTitle(tr("Listas"))
            .setMultiChoiceItems(todas.map { it.nombre }.toTypedArray<CharSequence>(), todas.map { it.id in esta }.toBooleanArray()) { _, i, marcada ->
                listas.poner(url, titulo, imagen, todas[i].id, marcada)
                // Para ver, Pausados y Abandonados: una sola a la vez
                if (marcada && todas[i].fija) todas.forEachIndexed { j, l -> if (j != i && l.fija) dialogo.listView.setItemChecked(j, false) }
            }
            .setPositiveButton(tr("Listo"), null)
            .setNeutralButton(tr("Nueva lista")) { _, _ ->
                pedirNombre(a, tr("Nueva lista"), "") { n ->
                    listas.crear(n)?.let { listas.poner(url, titulo, imagen, it.id, true) }
                    if (!a.isFinishing) mostrar(a, url, titulo, imagen, alCerrar)
                }
            }
            .create()
        dialogo.setOnDismissListener { alCerrar() }
        dialogo.show()
    }

    fun pedirNombre(a: Activity, titulo: String, inicial: String, alAceptar: (String) -> Unit) {
        val campo = EditText(a).apply {
            setText(inicial)
            setSelection(text.length)
            hint = tr("Para ver con amigos")
            setTextColor(EstiloSala.TEXTO)
            setHintTextColor(EstiloSala.SUAVE)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            filters = arrayOf(InputFilter.LengthFilter(40))
        }
        val m = EstiloSala.dp(a, 20)
        AlertDialog.Builder(a, R.style.CustomAlertDialogStyle).setTitle(titulo)
            .setView(FrameLayout(a).apply { setPadding(m, m / 2, m, 0); addView(campo) })
            .setPositiveButton(tr("Guardar")) { _, _ ->
                val n = campo.text.toString()
                if (n.isBlank()) Toast.makeText(a, tr("Escribí un nombre"), Toast.LENGTH_SHORT).show() else alAceptar(n)
            }
            .setNegativeButton(tr("Cancelar"), null).show()
    }
}
