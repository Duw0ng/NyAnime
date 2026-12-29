package com.duwongsoftware.NyAnime.Actividades.Ajustes

import com.duwongsoftware.nyanime.idioma.tr
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.duwongsoftware.NyAnime.Utiles.Salas.EstiloSala
import com.duwongsoftware.NyAnime.Utiles.Salas.EstiloSala.dp
import com.duwongsoftware.NyAnime.Utiles.SincroAndroid
import com.duwongsoftware.nyanime.sincro.Dias
import com.duwongsoftware.nyanime.sincro.Estadisticas
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Ajustes → Estadísticas: cuánto se vio este mes, este año y siempre. */
class EstadisticasActivity : AppCompatActivity() {
    private lateinit var contenido: LinearLayout
    private var periodo = 1
    private val datos get() = SincroAndroid.estadisticas

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        supportActionBar?.hide()
        contenido = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(context, 18), dp(context, 24), dp(context, 18), dp(context, 24))
        }
        setContentView(ScrollView(this).apply {
            setBackgroundColor(EstiloSala.FONDO)
            isFillViewport = true
            addView(contenido)
        })
        leer()
        // Llegó algo de otro equipo
        lifecycleScope.launch { SincroAndroid.recibidos.collect { if (it > 0) leer() } }
    }

    private fun leer() {
        val pedido = periodo
        lifecycleScope.launch {
            val hoy = datos.hoy()
            val (r, racha, desde) = withContext(Dispatchers.IO) {
                Triple(when (pedido) {
                    0 -> datos.resumen(hoy / 100 * 100 + 1, hoy / 100 * 100 + 31)
                    1 -> datos.resumen(hoy / 10000 * 10000 + 101, hoy / 10000 * 10000 + 1231)
                    else -> datos.resumen()
                }, datos.rachaActual(), datos.desde())
            }
            if (pedido == periodo) armar(r, hoy, racha, desde)
        }
    }

    private fun LinearLayout.espacio(alto: Int = 10) = addView(View(context), LinearLayout.LayoutParams(1, dp(context, alto)))

    private fun fila(vararg vistas: View) = LinearLayout(this).apply {
        vistas.forEachIndexed { i, v ->
            addView(v, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply { if (i > 0) leftMargin = dp(context, 10) })
        }
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(context, 10) }
    }

    private fun tarjeta() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = EstiloSala.fondo(EstiloSala.SUPERFICIE, 16, context)
        setPadding(dp(context, 16), dp(context, 14), dp(context, 16), dp(context, 14))
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(context, 14) }
    }

    private fun dato(valor: String, que: String) = tarjeta().apply {
        addView(EstiloSala.texto(context, valor, 24f, EstiloSala.NARANJA, true))
        addView(EstiloSala.texto(context, que, 13f, EstiloSala.SUAVE))
    }

    private fun tramo(parte: Float) = LinearLayout(this).apply {
        background = EstiloSala.fondo(EstiloSala.SUPERFICIE2, 4, context)
        val p = parte.coerceIn(0.01f, 1f)
        addView(View(context).apply { background = EstiloSala.fondo(EstiloSala.NARANJA, 4, context) }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, p))
        addView(View(context), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f - p))
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(context, 7)).apply { topMargin = dp(context, 6) }
    }

    private fun barras(titulo: String, valores: List<Pair<String, Long>>) = tarjeta().apply {
        val mayor = valores.maxOf { it.second }.coerceAtLeast(1)
        val juntas = valores.size > 12
        addView(EstiloSala.texto(context, titulo, 17f, negrita = true))
        addView(EstiloSala.texto(context, tr("El más alto: {0}", Estadisticas.tiempo(mayor)), 13f, EstiloSala.SUAVE))
        espacio()
        addView(LinearLayout(context).apply {
            valores.forEach { (_, t) ->
                addView(LinearLayout(context).apply {
                    gravity = Gravity.BOTTOM
                    val alto = if (t > 0) (110 * t / mayor).toInt().coerceAtLeast(4) else 2
                    addView(View(context).apply { background = EstiloSala.fondo(if (t > 0) EstiloSala.NARANJA else EstiloSala.SUPERFICIE2, 3, context) },
                        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(context, alto)))
                }, LinearLayout.LayoutParams(0, dp(context, 110), 1f).apply { val m = dp(context, if (juntas) 1 else 3); leftMargin = m; rightMargin = m })
            }
        })
        // En un mes no entran los 31 números: se marcan algunos tramos
        val nombres = if (juntas) listOf(1, 5, 10, 15, 20, 25, valores.size).map { "$it" } else valores.map { it.first }
        addView(LinearLayout(context).apply {
            nombres.forEachIndexed { i, n ->
                addView(EstiloSala.texto(context, n, 10f, EstiloSala.SUAVE).apply {
                    maxLines = 1
                    gravity = if (!juntas) Gravity.CENTER else if (i == 0) Gravity.START else if (i == nombres.lastIndex) Gravity.END else Gravity.CENTER
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            }
        })
    }

    private fun armar(r: Estadisticas.Resumen, hoy: Int, racha: Int, desde: Int?) {
        val anio = hoy / 10000
        val mes = hoy / 100 % 100
        contenido.removeAllViews()
        contenido.addView(EstiloSala.texto(this, tr("Estadísticas"), 28f, negrita = true))
        contenido.espacio(14)
        contenido.addView(fila(*listOf(tr("Este mes"), "$anio", tr("Siempre")).mapIndexed { i, t ->
            EstiloSala.boton(this, t, lleno = periodo == i) { if (periodo != i) { periodo = i; leer() } } as View
        }.toTypedArray()))
        contenido.espacio(6)

        if (r.vacio) {
            contenido.addView(EstiloSala.texto(this,
                if (desde == null) tr("Todavía no hay nada anotado. Desde ahora, NyAnime cuenta el tiempo que mirás de verdad (sin pausas ni cargas).")
                else tr("No viste nada en este período."), 15f, EstiloSala.SUAVE))
        } else {
            contenido.addView(fila(dato(Estadisticas.tiempo(r.ms), tr("viendo anime")), dato("${r.episodios}", if (r.episodios == 1) tr("episodio terminado") else tr("episodios terminados"))))
            contenido.addView(fila(dato("${r.animes.size}", if (r.animes.size == 1) tr("anime distinto") else tr("animes distintos")),
                dato(if (racha == 1) tr("1 día") else tr("{0} días", racha), tr("de racha ahora\nla mejor: {0}", r.racha))))
            contenido.addView(when (periodo) {
                0 -> barras(tr("Por día"), (1..Dias.delMes(anio, mes)).map { "$it" to (r.porDia[hoy / 100 * 100 + it] ?: 0L) })
                1 -> barras(tr("Por mes"), r.porMes.mapIndexed { i, t -> Dias.MESES[i].take(3) to t })
                else -> {
                    val total = r.porDia.entries.groupBy { it.key / 100 }.mapValues { e -> e.value.sumOf { it.value } }
                    barras(tr("Últimos 12 meses"), (0..11).map { n -> (anio * 12 + mes - 1 - (11 - n)).let { it / 12 * 100 + it % 12 + 1 } }
                        .map { m -> Dias.MESES[m % 100 - 1].take(3) to (total[m] ?: 0L) })
                }
            })
            contenido.addView(tarjeta().apply {
                addView(EstiloSala.texto(context, tr("Lo que más viste"), 17f, negrita = true))
                val mayor = r.animes.first().ms.coerceAtLeast(1)
                r.animes.take(10).forEach { a ->
                    espacio(12)
                    addView(EstiloSala.texto(context, a.titulo, 15f).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
                    addView(EstiloSala.texto(context, "${Estadisticas.tiempo(a.ms)} · ${a.episodios} ep", 13f, EstiloSala.SUAVE))
                    addView(tramo(a.ms.toFloat() / mayor))
                }
            })
            r.mejorDia?.let { (d, t) ->
                contenido.addView(EstiloSala.texto(this, tr("Tu día con más anime fue el {0} {1}: {2}.", Dias.SEMANA[Dias.deSemana(d)], Dias.texto(d), Estadisticas.tiempo(t)), 14f))
                contenido.espacio(14)
            }
            val nombre = when (periodo) { 0 -> tr("Mi {0} en NyAnime", Dias.MESES[mes - 1]); 1 -> tr("Mi {0} en NyAnime", anio); else -> tr("Mi anime en NyAnime") }
            contenido.addView(EstiloSala.boton(this, tr("Compartir")) { compartir(nombre, r) })
            contenido.espacio()
        }
        if (desde != null) {
            contenido.espacio(6)
            contenido.addView(EstiloSala.texto(this, tr("Se cuenta desde el {0} de {1}.", Dias.texto(desde), desde / 10000) +
                if (SincroAndroid.estado.value.vinculado) tr(" Incluye lo de tus equipos vinculados.") else "", 13f, EstiloSala.SUAVE))
            contenido.espacio()
            contenido.addView(EstiloSala.boton(this, tr("Borrar estadísticas"), lleno = false) {
                AlertDialog.Builder(this).setTitle(tr("¿Borrar las estadísticas?"))
                    .setMessage(tr("Se borra el tiempo anotado, también en tus otros equipos vinculados. El historial, los vistos y los favoritos quedan como están."))
                    .setPositiveButton(tr("Borrar")) { _, _ ->
                        lifecycleScope.launch { withContext(Dispatchers.IO) { datos.borrar() }; SincroAndroid.sincronizar(); leer() }
                    }
                    .setNegativeButton(tr("Cancelar"), null).show()
            })
        }
    }

    private fun compartir(titulo: String, r: Estadisticas.Resumen) {
        val texto = buildString {
            append(tr("🍊 {0}\n\n⏱ {1} de anime\n🎬 {2} episodios de {3} animes\n🔥 Mejor racha: {4} días\n\nLo que más vi:\n", titulo, Estadisticas.tiempo(r.ms), r.episodios, r.animes.size, r.racha))
            r.animes.take(5).forEachIndexed { i, a -> append("${i + 1}. ${a.titulo} (${Estadisticas.tiempo(a.ms)})\n") }
        }
        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, texto.trim()), tr("Compartir")))
    }
}
