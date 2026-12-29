package com.duwongsoftware.NyAnime.Utiles

import com.duwongsoftware.nyanime.idioma.tr
import android.app.Activity
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.duwongsoftware.NyAnime.Actividades.Ajustes.EstadisticasActivity
import com.duwongsoftware.NyAnime.Actividades.Ajustes.ExtensionesActivity
import com.duwongsoftware.NyAnime.Actividades.Ajustes.LogrosActivity
import com.duwongsoftware.NyAnime.Actividades.Ajustes.SincroActivity
import com.duwongsoftware.NyAnime.Actividades.ControlRemotoActivity
import com.duwongsoftware.NyAnime.Actividades.SalasActivity
import com.duwongsoftware.NyAnime.R
import com.duwongsoftware.NyAnime.Utiles.Salas.EstiloSala.dp

/** Lo que más se usa, en botones grandes arriba de la pestaña Ajustes (antes estaba adentro de Configuración general). */
object Accesos {
    private class Acceso(val icono: String, val nombre: String, val detalle: String, val pantalla: Class<out Activity>)

    private val TODOS = listOf(
        Acceso("👥", tr("Salas"), tr("Ver juntos"), SalasActivity::class.java),
        Acceso("🧩", tr("Extensiones"), tr("Instalar webs"), ExtensionesActivity::class.java),
        Acceso("🔄", tr("Sincronización"), tr("Celular y PC"), SincroActivity::class.java),
        Acceso("🖥", tr("Control remoto"), tr("Manejar la PC"), ControlRemotoActivity::class.java),
        Acceso("📊", tr("Estadísticas"), tr("Lo que viste"), EstadisticasActivity::class.java),
        Acceso("🏆", tr("Logros"), tr("Los conseguidos"), LogrosActivity::class.java)
    )

    fun armar(lugar: LinearLayout) {
        val c = lugar.context
        val texto = ContextCompat.getColor(c, R.color.color_text_primary)
        lugar.removeAllViews()
        TODOS.chunked(2).forEach { par ->
            lugar.addView(LinearLayout(c).apply {
                isBaselineAligned = false
                par.forEachIndexed { i, a ->
                    addView(LinearLayout(c).apply {
                        gravity = Gravity.CENTER_VERTICAL
                        background = GradientDrawable().apply { cornerRadius = dp(c, 16).toFloat(); setColor(Tema.superficie(c)) }
                        setPadding(dp(c, 14), dp(c, 14), dp(c, 10), dp(c, 14))
                        contentDescription = "${a.nombre}. ${a.detalle}"
                        addView(TextView(c).apply { text = a.icono; textSize = 22f; importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO })
                        addView(LinearLayout(c).apply {
                            orientation = LinearLayout.VERTICAL
                            setPadding(dp(c, 10), 0, 0, 0)
                            addView(TextView(c).apply { text = a.nombre; textSize = 14f; setTextColor(texto); typeface = Typeface.DEFAULT_BOLD; maxLines = 1 })
                            addView(TextView(c).apply { text = a.detalle; textSize = 12f; setTextColor(texto); alpha = 0.6f; maxLines = 1 })
                        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                        setOnClickListener { c.startActivity(Intent(c, a.pantalla)) }
                    }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply { if (i > 0) leftMargin = dp(c, 10) })
                }
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(c, 10) })
        }
    }
}
