package com.duwongsoftware.NyAnime.Utiles.Salas

import android.app.Activity
import android.content.res.ColorStateList
import android.view.Gravity
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.appcompat.app.AlertDialog
import com.duwongsoftware.nyanime.idioma.tr
import com.duwongsoftware.nyanime.salas.PruebaWeb

/** Prueba los servidores del episodio y muestra en la página web de la sala el primero que sirve. */
class DialogoVideoWeb(
    private val actividad: Activity,
    private val urlEpisodio: String,
    private val servidores: () -> List<PruebaWeb.Servidor>
) {
    private val lista = LinearLayout(actividad).apply {
        orientation = LinearLayout.VERTICAL
        val p = EstiloSala.dp(actividad, 20)
        setPadding(p, p / 2, p, p / 2)
    }

    fun mostrar() {
        val cliente = SalaAndroid.cliente ?: return
        AlertDialog.Builder(actividad)
            .setView(ScrollView(actividad).apply { addView(lista) })
            .setPositiveButton(tr("Cerrar"), null)
            .setOnDismissListener { SalaAndroid.alCambiarVideoWeb = null }
            .show().window?.setBackgroundDrawable(EstiloSala.fondo(EstiloSala.SUPERFICIE, 16, actividad))
        SalaAndroid.alCambiarVideoWeb = { if (!actividad.isFinishing && !actividad.isDestroyed) dibujar() }
        // Si ya se buscó para este episodio (por ejemplo, solo), se muestra eso
        if (SalaAndroid.videoWeb.prueba?.urlEpisodio != urlEpisodio) SalaAndroid.videoWeb.buscar(cliente, urlEpisodio, servidores)
        dibujar()
    }

    private fun usar(prueba: PruebaWeb, fila: PruebaWeb.Fila) {
        val cliente = SalaAndroid.cliente ?: return
        if (!SalaAndroid.videoWeb.usar(cliente, prueba, fila)) SalaAndroid.aviso(tr("La sala ya no está en este episodio"))
    }

    private fun dibujar() {
        val prueba = SalaAndroid.videoWeb.prueba ?: return
        val c = actividad
        lista.removeAllViews()
        fun texto(t: String, tam: Float = 13f, color: Int = EstiloSala.SUAVE, negrita: Boolean = false) =
            EstiloSala.texto(c, t, tam, color, negrita).apply { setPadding(0, EstiloSala.dp(c, 6), 0, EstiloSala.dp(c, 6)) }
        lista.addView(EstiloSala.texto(c, tr("Ver en la web"), 18f, negrita = true))
        lista.addView(texto(tr("Se prueba cada servidor como lo pediría un navegador. Acá seguís viendo lo mismo.")))
        prueba.filas.forEach { f ->
            lista.addView(LinearLayout(c).apply {
                gravity = Gravity.CENTER_VERTICAL
                val (signo, detalle) = when (f.estado) {
                    PruebaWeb.Estado.ESPERA -> "·" to ""
                    PruebaWeb.Estado.PROBANDO -> "…" to tr("probando")
                    PruebaWeb.Estado.SIRVE -> "✓" to if (f === prueba.elegida) tr("se ve en la web") else ""
                    PruebaWeb.Estado.NO -> "✕" to f.motivo
                }
                val color = if (f === prueba.elegida) EstiloSala.NARANJA else if (f.estado == PruebaWeb.Estado.SIRVE) EstiloSala.TEXTO else EstiloSala.SUAVE
                addView(texto("$signo  ${f.nombre}" + if (detalle.isBlank()) "" else "  ($detalle)", 15f, color, f === prueba.elegida),
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                if (f.estado == PruebaWeb.Estado.SIRVE && f !== prueba.elegida)
                    addView(EstiloSala.boton(c, tr("Usar"), lleno = false) { usar(prueba, f) })
            })
        }
        when {
            prueba.trabajando -> if (prueba.filas.isEmpty()) lista.addView(texto(tr("Buscando los servidores…")))
            prueba.filas.isNotEmpty() && prueba.terminada && prueba.filas.none { it.estado == PruebaWeb.Estado.SIRVE } ->
                lista.addView(texto(tr("Ninguno de estos servidores se puede ver en una página web. En NyAnime se sigue viendo normal.")))
            !prueba.terminada -> lista.addView(EstiloSala.boton(c, tr("Probar los demás"), lleno = false) { prueba.probar(todos = true) })
            prueba.filas.isEmpty() -> lista.addView(texto(tr("No se encontraron servidores")))
        }
        if (!prueba.trabajando) lista.addView(texto(tr("Probar de nuevo"), 14f, EstiloSala.NARANJA, true).apply {
            setOnClickListener { SalaAndroid.cliente?.let { SalaAndroid.videoWeb.buscar(it, urlEpisodio, servidores) } }
        })
        lista.addView(CheckBox(c).apply {
            text = tr("Hacerlo solo en cada episodio")
            setTextColor(EstiloSala.TEXTO)
            buttonTintList = ColorStateList.valueOf(EstiloSala.NARANJA)
            isChecked = SalaAndroid.webAutomatica
            setOnCheckedChangeListener { _, si -> SalaAndroid.webAutomatica = si }
        })
    }
}
