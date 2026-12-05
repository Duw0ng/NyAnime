package com.duwongsoftware.NyAnime.Utiles

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.view.View
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.doOnAttach
import androidx.core.view.updatePadding
import com.duwongsoftware.NyAnime.MainActivity

/**
 * Elige entre el diseño CLÁSICO (los layouts originales, sin tocar) y el MODERNO.
 *
 * Cada pantalla pide su layout así:
 *     Diseno.layout(R.layout.new_home_menu, R.layout.new_home_menu_moderno)
 * Los layouts modernos usan los mismos IDs que los clásicos, así que el código
 * de cada pantalla funciona igual con los dos.
 *
 * Se cambia desde Ajustes -> Personalización (la app se reinicia para aplicarlo).
 */
object Diseno {

    private const val PREFS = "Configuracion General"
    private const val CLAVE = "DisenoModerno"

    /** true = diseño moderno (por defecto), false = diseño clásico */
    var moderno: Boolean = true
        private set

    /** Se llama una vez al iniciar la app (RoomInicio.onCreate). */
    fun init(context: Context) {
        moderno = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(CLAVE, true)
    }

    fun layout(clasico: Int, nuevo: Int): Int = if (moderno) nuevo else clasico

    /** Guarda la elección y reinicia la app para que todas las pantallas la usen. */
    fun cambiar(activity: Activity, usarModerno: Boolean) {
        activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(CLAVE, usarModerno).apply()
        moderno = usarModerno
        val intent = Intent(activity, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        activity.startActivity(intent)
        activity.finish()
    }

    /**
     * Deja arriba el espacio de la barra de estado (hora, batería) para que no tape
     * el contenido. Se calcula con la altura real de la barra en el celular.
     */
    fun espacioBarraEstado(view: View) {
        val paddingOriginal = view.paddingTop
        view.doOnAttach { v ->
            val desdeInsets = ViewCompat.getRootWindowInsets(v)
                ?.getInsets(WindowInsetsCompat.Type.statusBars())?.top ?: 0
            val alto = if (desdeInsets > 0) desdeInsets else {
                val id = v.resources.getIdentifier("status_bar_height", "dimen", "android")
                if (id > 0) v.resources.getDimensionPixelSize(id) else 0
            }
            v.updatePadding(top = paddingOriginal + alto)
        }
    }
}
