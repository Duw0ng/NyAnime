package com.duwongsoftware.NyAnime.Utiles.Salas

import com.duwongsoftware.nyanime.idioma.tr
import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.ContextWrapper
import android.graphics.drawable.ColorDrawable
import android.text.InputType
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import com.duwongsoftware.NyAnime.Utiles.Fuentes.Fuentes
import com.duwongsoftware.NyAnime.Utiles.Salas.EstiloSala.dp
import com.duwongsoftware.nyanime.api.EpisodioFuente
import com.duwongsoftware.nyanime.api.Fuente
import com.duwongsoftware.nyanime.api.ResultadoBusqueda
import com.duwongsoftware.nyanime.salas.Medio
import com.squareup.picasso.Picasso
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Buscar un anime y proponerlo para que la sala vote, sin salir de donde se está. */
class ProponerAnime private constructor(private val c: Activity) {
    private val dialogo = Dialog(c)
    private val alcance: CoroutineScope = MainScope()
    private var trabajo: Job? = null
    private var fuente: Fuente = Fuentes.principal() ?: Fuentes.todas.first()
    private var texto = ""
    private val webs = LinearLayout(c)
    private val lista = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }

    companion object {
        fun abrir(contexto: Context) {
            val actividad = generateSequence(contexto) { (it as? ContextWrapper)?.baseContext }.filterIsInstance<Activity>().firstOrNull() ?: return
            if (!SalaAndroid.activa) { SalaAndroid.aviso(tr("Entrá a una sala para proponer")); return }
            if (Fuentes.todas.isEmpty()) { SalaAndroid.aviso(tr("Instalá una extensión para buscar animes")); return }
            ProponerAnime(actividad).buscador()
        }

        /** Desde la ficha: el anime ya se sabe, falta el episodio. */
        fun deAnime(actividad: Activity, urlAnime: String, titulo: String, imagen: String) {
            val f = Fuentes.paraFicha(urlAnime) ?: return
            ProponerAnime(actividad).run { fuente = f; mostrar(); episodios(ResultadoBusqueda(titulo, urlAnime, imagen), volver = false) }
        }
    }

    private fun ancho(arriba: Int = 0) = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(c, arriba) }

    private fun mostrar() {
        dialogo.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
        dialogo.setOnDismissListener { alcance.cancel() }
        dialogo.window?.apply {
            setBackgroundDrawable(ColorDrawable(EstiloSala.SUPERFICIE))
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }
        poner(View(c))
        dialogo.show()
        val m = c.resources.displayMetrics
        dialogo.window?.setLayout((m.widthPixels * 0.94f).toInt().coerceAtMost(dp(c, 560)), (m.heightPixels * 0.86f).toInt())
    }

    private fun poner(vararg vistas: View) = dialogo.setContentView(LinearLayout(c).apply {
        orientation = LinearLayout.VERTICAL
        val p = dp(c, 16)
        setPadding(p, p, p, p)
        vistas.forEach { v -> (v.parent as? ViewGroup)?.removeView(v); if (v.layoutParams is LinearLayout.LayoutParams) addView(v) else addView(v, ancho()) }
    })

    private fun buscador() {
        if (!dialogo.isShowing) mostrar()
        val campo = EstiloSala.campo(c, tr("Nombre del anime")).apply {
            setText(texto)
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            inputType = InputType.TYPE_CLASS_TEXT
        }
        fun buscar() {
            texto = campo.text.toString().trim()
            if (texto.length < 2) { campo.error = tr("Escribí al menos dos letras"); return }
            (c.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(campo.windowToken, 0)
            pedir()
        }
        campo.setOnEditorActionListener { _, a, _ -> if (a == EditorInfo.IME_ACTION_SEARCH) { buscar(); true } else false }
        armarWebs()
        poner(
            EstiloSala.texto(c, tr("Proponer un anime"), 20f, negrita = true),
            LinearLayout(c).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(campo, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(EstiloSala.boton(c, tr("Buscar")) { buscar() }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { leftMargin = dp(c, 10) })
                layoutParams = ancho(12)
            },
            HorizontalScrollView(c).apply {
                isHorizontalScrollBarEnabled = false
                (webs.parent as? ViewGroup)?.removeView(webs)
                addView(webs)
                layoutParams = ancho(10)
            },
            conScroll()
        )
        if (lista.childCount == 0) lista.addView(EstiloSala.texto(c, tr("Buscá un anime y elegí el episodio. Después votan todos los de la sala."), 13f, EstiloSala.SUAVE))
    }

    private fun conScroll() = ScrollView(c).apply {
        (lista.parent as? ViewGroup)?.removeView(lista)
        addView(lista)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply { topMargin = dp(c, 12) }
    }

    private fun armarWebs() {
        webs.removeAllViews()
        if (Fuentes.todas.size > 1) Fuentes.todas.forEach { f ->
            webs.addView(EstiloSala.boton(c, f.nombre, lleno = f.id == fuente.id) {
                fuente = f
                armarWebs()
                if (texto.length >= 2) pedir()
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { rightMargin = dp(c, 8) })
        }
    }

    private fun decir(t: String) { lista.removeAllViews(); lista.addView(EstiloSala.texto(c, t, 14f, EstiloSala.SUAVE)) }

    /** Pide algo a la web y muestra el resultado; si se pide otra cosa antes, este se descarta. */
    private fun <T> traer(esperando: String, pedido: () -> T, listo: (T) -> Unit) {
        trabajo?.cancel()
        decir(esperando)
        val f = fuente
        trabajo = alcance.launch {
            try { listo(withContext(Dispatchers.IO) { pedido() }) }
            catch (e: CancellationException) { throw e }
            catch (e: Throwable) {
                Log.w("ProponerAnime", "Falló ${f.nombre}", e)
                decir(tr("{0} no responde. Probá en otra web o en un rato.", f.nombre))
            }
        }
    }

    private fun pedir() {
        val f = fuente
        val t = texto
        traer(tr("Buscando en {0}…", f.nombre), { f.buscar(t) }) { r ->
            if (r.isEmpty()) return@traer decir(tr("No está en {0}.", f.nombre) + if (Fuentes.todas.size > 1) tr(" Probá en otra web.") else "")
            lista.removeAllViews()
            r.take(25).forEach { a -> lista.addView(fila(a), ancho(8)) }
        }
    }

    private fun fila(a: ResultadoBusqueda) = LinearLayout(c).apply {
        gravity = Gravity.CENTER_VERTICAL
        background = EstiloSala.fondo(EstiloSala.SUPERFICIE2, 10, c)
        val p = dp(c, 8)
        setPadding(p, p, p, p)
        addView(ImageView(c).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            if (a.imagen.isNotBlank()) Picasso.get().load(a.imagen).fit().centerCrop().into(this)
        }, LinearLayout.LayoutParams(dp(c, 44), dp(c, 62)))
        addView(LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(c, 12), 0, 0, 0)
            addView(EstiloSala.texto(c, a.titulo, 15f).apply { maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END })
            if (a.tipo.isNotBlank()) addView(EstiloSala.texto(c, a.tipo, 12f, EstiloSala.SUAVE))
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        setOnClickListener { episodios(a, volver = true) }
    }

    private fun episodios(a: ResultadoBusqueda, volver: Boolean) {
        val f = fuente
        val botones = LinearLayout(c).apply {
            layoutParams = ancho(12)
            if (volver) addView(EstiloSala.boton(c, tr("Volver"), lleno = false) { trabajo?.cancel(); lista.removeAllViews(); buscador(); if (texto.length >= 2) pedir() })
            else addView(EstiloSala.boton(c, tr("Cancelar"), lleno = false) { dialogo.dismiss() })
        }
        poner(EstiloSala.texto(c, a.titulo, 18f, negrita = true), EstiloSala.texto(c, tr("¿Qué episodio proponés?"), 14f, EstiloSala.SUAVE), conScroll(), botones)
        traer(tr("Cargando los episodios…"), { f.episodios(a.urlAnime) }) { eps ->
            if (eps.isEmpty()) return@traer decir(tr("Todavía no tiene episodios en {0}.", f.nombre))
            lista.removeAllViews()
            // De a 5 por renglón y en tandas de 100, para que One Piece no trabe la pantalla
            val orden = eps.sortedBy { it.numero }
            fun tanda(desde: Int) {
                orden.drop(desde).take(100).chunked(5).forEach { renglon ->
                    lista.addView(LinearLayout(c).apply {
                        for (i in 0 until 5) {
                            val e = renglon.getOrNull(i)
                            addView(if (e == null) View(c) else EstiloSala.boton(c, "${e.numero}", lleno = false) { proponer(f, a, e) }.apply { setPadding(0, dp(c, 10), 0, dp(c, 10)) },
                                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { if (i > 0) leftMargin = dp(c, 6) })
                        }
                    }, ancho(6))
                }
                if (desde + 100 < orden.size) lista.addView(EstiloSala.boton(c, tr("Ver más")) { lista.removeViewAt(lista.childCount - 1); tanda(desde + 100) }, ancho(10))
            }
            tanda(0)
        }
    }

    private fun proponer(f: Fuente, a: ResultadoBusqueda, e: EpisodioFuente) {
        if (!SalaAndroid.activa) { SalaAndroid.aviso(tr("Ya no estás en la sala")); dialogo.dismiss(); return }
        SalaAndroid.proponer(Medio(f.id, f.nombre, a.urlAnime, a.titulo, a.imagen, e.urlEpisodio, e.numero, "Episodio ${e.numero}"))
        SalaAndroid.aviso(tr("Propuesto en la sala"))
        dialogo.dismiss()
    }
}
