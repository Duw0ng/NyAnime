package com.duwongsoftware.NyAnime.Utiles.Salas

import com.duwongsoftware.nyanime.idioma.tr
import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.app.Activity
import android.app.Dialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.*
import com.duwongsoftware.NyAnime.Utiles.Tema
import com.duwongsoftware.nyanime.salas.MensajeChat
import com.duwongsoftware.nyanime.salas.Miembro

/** Colores y medidas de las pantallas de salas (iguales a la versión de PC). */
object EstiloSala {
    // Los elegidos en Ajustes > Personalización
    val FONDO get() = Tema.fondo.fondo
    val SUPERFICIE get() = Tema.fondo.superficie
    val SUPERFICIE2 get() = Tema.fondo.superficie2
    val NARANJA get() = Tema.acento.claro
    const val TEXTO = 0xFFF1F1F4.toInt()
    const val SUAVE = 0xFF9EA3AE.toInt()
    const val ROJO = 0xFFE5534B.toInt()

    fun dp(c: Context, v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), c.resources.displayMetrics).toInt()

    fun fondo(color: Int, radio: Int, c: Context, borde: Int? = null) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(c, radio).toFloat()
        if (borde != null) setStroke(dp(c, 2), borde)
    }

    fun texto(c: Context, t: String, tam: Float = 15f, color: Int = TEXTO, negrita: Boolean = false) = TextView(c).apply {
        text = t; textSize = tam; setTextColor(color)
        if (negrita) typeface = Typeface.DEFAULT_BOLD
    }

    fun boton(c: Context, t: String, lleno: Boolean = true, alTocar: () -> Unit) = TextView(c).apply {
        text = t; textSize = 15f; gravity = Gravity.CENTER
        setTextColor(if (lleno) Color.BLACK else NARANJA)
        typeface = Typeface.DEFAULT_BOLD
        background = if (lleno) fondo(NARANJA, 22, c) else GradientDrawable().apply {
            cornerRadius = dp(c, 22).toFloat(); setStroke(dp(c, 1), NARANJA)
        }
        setPadding(dp(c, 18), dp(c, 10), dp(c, 18), dp(c, 10))
        setOnClickListener { alTocar() }
    }

    fun campo(c: Context, pista: String) = EditText(c).apply {
        hint = pista; setTextColor(TEXTO); setHintTextColor(SUAVE); textSize = 15f
        background = fondo(SUPERFICIE2, 10, c)
        setPadding(dp(c, 14), dp(c, 10), dp(c, 14), dp(c, 10))
        isSingleLine = true
    }

    fun avatar(c: Context, emoji: String, tam: Int, borde: Int? = null) = TextView(c).apply {
        text = emoji; gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_DIP, tam * 0.55f)
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL; setColor(SUPERFICIE2)
            if (borde != null) setStroke(dp(c, 2), borde)
        }
        layoutParams = LinearLayout.LayoutParams(dp(c, tam), dp(c, tam))
    }

    /** El avatar de alguien: su foto si tiene ([foto] es la dirección), y si no el emoji, que queda debajo mientras carga. */
    fun avatar(c: Context, emoji: String, foto: String?, tam: Int, borde: Int? = null): View {
        val abajo = avatar(c, emoji, tam, borde)
        if (foto == null) return abajo
        val lado = dp(c, tam)
        return FrameLayout(c).apply {
            layoutParams = LinearLayout.LayoutParams(lado, lado)
            addView(abajo, FrameLayout.LayoutParams(lado, lado))
            addView(ImageView(c).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                outlineProvider = object : android.view.ViewOutlineProvider() {
                    override fun getOutline(v: View, o: android.graphics.Outline) = o.setOval(0, 0, v.width, v.height)
                }
                clipToOutline = true
                com.squareup.picasso.Picasso.get().load(foto).into(this)
            }, FrameLayout.LayoutParams(lado, lado).apply { if (borde != null) dp(c, 2).let { setMargins(it, it, it, it); width = lado - 2 * it; height = lado - 2 * it } })
        }
    }

    fun copiar(c: Context, texto: String) {
        (c.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("NyAnime", texto))
        Toast.makeText(c, tr("Copiado"), Toast.LENGTH_SHORT).show()
    }

    fun compartir(c: Context, link: String) {
        c.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, tr("¡Vení a ver anime conmigo en NyAnime! {0}", link))
        }, tr("Invitar a la sala")))
    }
}

/** Las propuestas con sus votos: se toca una para votarla. Se usa en el panel del reproductor y en la pantalla de salas. */
fun vistaVotacion(c: Context): View = LinearLayout(c).apply {
    orientation = LinearLayout.VERTICAL
    val sala = SalaAndroid.sala ?: return@apply
    val yo = SalaAndroid.cliente?.miId
    fun margen(arriba: Int) = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = EstiloSala.dp(c, arriba) }
    if (sala.opciones.isEmpty()) {
        addView(EstiloSala.texto(c, tr("Todavía no hay propuestas. Cualquiera puede proponer y votar."), 13f, EstiloSala.SUAVE))
        addView(EstiloSala.boton(c, tr("Proponer un anime")) { ProponerAnime.abrir(c) }, margen(10))
        return@apply
    }
    val maximo = sala.opciones.maxOf { it.votos.size }
    sala.opciones.forEach { o ->
        addView(LinearLayout(c).apply {
            gravity = Gravity.CENTER_VERTICAL
            val p = EstiloSala.dp(c, 12)
            setPadding(p, p, p, p)
            background = EstiloSala.fondo(EstiloSala.SUPERFICIE2, 10, c, if (yo in o.votos) EstiloSala.NARANJA else null)
            addView(LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL
                addView(EstiloSala.texto(c, o.medio.tituloAnime, 15f))
                val quien = if (o.de == yo) "vos" else sala.miembros.firstOrNull { it.id == o.de }?.nombre
                addView(EstiloSala.texto(c, tr("Episodio {0}", o.medio.numero) + (quien?.let { tr(" · propuesto por {0}", it) } ?: ""), 12f, EstiloSala.SUAVE))
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(EstiloSala.texto(c, "${o.votos.size}", 20f, if (maximo > 0 && o.votos.size == maximo) EstiloSala.NARANJA else EstiloSala.SUAVE, true).apply { setPadding(p, 0, 0, 0) })
            setOnClickListener { SalaAndroid.cliente?.votar(o.id) }
        }, margen(8))
    }
    addView(EstiloSala.texto(c, tr("Votaron {0} de {1}", sala.opciones.sumOf { it.votos.size }, sala.miembros.size), 12f, EstiloSala.SUAVE), margen(8))
    addView(EstiloSala.boton(c, tr("Proponer un anime"), lleno = !SalaAndroid.puedoControlar) { ProponerAnime.abrir(c) }, margen(10))
    if (SalaAndroid.puedoControlar) {
        addView(EstiloSala.boton(c, tr("Ver la más votada")) { SalaAndroid.cliente?.cerrarVotacion() }, margen(10))
        addView(EstiloSala.boton(c, tr("Cancelar la votación"), lleno = false) { SalaAndroid.cliente?.cancelarVotacion() }, margen(8))
    } else addView(EstiloSala.texto(c, tr("El anfitrión cierra la votación."), 12f, EstiloSala.SUAVE), margen(4))
}

/**
 * Panel de la sala en el reproductor: chat, personas, cola y reacciones.
 * Se abre a la derecha de la pantalla, encima del video.
 */
class PanelSala(private val actividad: Activity, private val mostrarEnWeb: (() -> Unit)? = null, private val siguienteEpisodio: () -> com.duwongsoftware.nyanime.salas.Medio?) : SalaAndroid.Escucha {
    private val c: Context = actividad
    private val dialogo = Dialog(actividad)
    private val contenido = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
    private var pestana = 0
    private lateinit var listaChat: LinearLayout
    private lateinit var scrollChat: ScrollView

    fun mostrar() {
        dialogo.setContentView(ScrollView(c).apply { isFillViewport = true; addView(contenido) })
        dialogo.window?.apply {
            setBackgroundDrawable(ColorDrawable(EstiloSala.SUPERFICIE))
            setGravity(Gravity.END)
            setLayout(EstiloSala.dp(c, 360).coerceAtMost(c.resources.displayMetrics.widthPixels), ViewGroup.LayoutParams.MATCH_PARENT)
            clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }
        dialogo.setOnDismissListener { SalaAndroid.dejarDeEscuchar(this) }
        SalaAndroid.escuchar(this)
        SalaAndroid.mensajesNuevos = 0
        armar()
        dialogo.show()
    }

    override fun alCambiar() {
        if (!SalaAndroid.activa) { dialogo.dismiss(); return }
        if (pestana != 0) armar() else armarCabecera()
    }

    override fun alChat(msg: MensajeChat) {
        SalaAndroid.mensajesNuevos = 0
        if (pestana == 0 && ::listaChat.isInitialized) { listaChat.addView(filaChat(msg)); bajarChat() }
    }

    private var cabecera: LinearLayout? = null

    private fun armar() {
        contenido.removeAllViews()
        val p = EstiloSala.dp(c, 12)
        contenido.setPadding(p, p, p, p)
        cabecera = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        contenido.addView(cabecera)
        armarCabecera()

        // Reacciones
        contenido.addView(LinearLayout(c).apply {
            gravity = Gravity.CENTER
            setPadding(0, p / 2, 0, p / 2)
            SalaAndroid.REACCIONES.forEach { r ->
                addView(TextView(c).apply {
                    text = r; textSize = 24f; setPadding(p / 2, 0, p / 2, 0)
                    setOnClickListener { SalaAndroid.cliente?.reaccionar(r) }
                })
            }
        })

        // Pestañas
        val sala = SalaAndroid.sala
        contenido.addView(LinearLayout(c).apply {
            listOf(tr("Chat"), tr("Gente ({0})", sala?.miembros?.size ?: 0), tr("Votar ({0})", sala?.opciones?.size ?: 0), tr("Cola ({0})", sala?.cola?.size ?: 0)).forEachIndexed { i, t ->
                addView(TextView(c).apply {
                    text = t; textSize = 14f; gravity = Gravity.CENTER
                    setTextColor(if (i == pestana) EstiloSala.NARANJA else EstiloSala.SUAVE)
                    typeface = if (i == pestana) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                    setPadding(0, p / 2, 0, p / 2)
                    setOnClickListener { pestana = i; armar() }
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            }
        })

        when (pestana) {
            0 -> armarChat()
            1 -> armarPersonas()
            2 -> contenido.addView(vistaVotacion(c))
            else -> armarCola()
        }
    }

    private fun armarCabecera() {
        val cab = cabecera ?: return
        cab.removeAllViews()
        val sala = SalaAndroid.sala
        cab.addView(LinearLayout(c).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL
                addView(EstiloSala.texto(c, sala?.nombre ?: tr("Sala"), 16f, negrita = true))
                val estado = when {
                    sala?.esperando != null -> tr("Esperando a {0}…", sala.esperando)
                    else -> tr("Código {0}", sala?.codigo ?: "…")
                }
                addView(EstiloSala.texto(c, estado, 12f, if (sala?.esperando != null) EstiloSala.NARANJA else EstiloSala.SUAVE))
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            SalaAndroid.linkInvitacion()?.let { link ->
                addView(EstiloSala.texto(c, tr("Invitar"), 14f, EstiloSala.NARANJA, true).apply {
                    setPadding(EstiloSala.dp(c, 8), 0, EstiloSala.dp(c, 8), 0)
                    setOnClickListener { EstiloSala.compartir(c, link) }
                })
            }
            addView(EstiloSala.texto(c, "✕", 18f, EstiloSala.SUAVE).apply {
                setPadding(EstiloSala.dp(c, 8), 0, 0, 0)
                setOnClickListener { dialogo.dismiss() }
            })
        })
        if (mostrarEnWeb != null && SalaAndroid.cliente?.permiteVideoWeb == true && SalaAndroid.puedoControlar && sala?.medio != null) {
            cab.addView(EstiloSala.texto(c, tr("Mostrar el video en la web"), 14f, EstiloSala.NARANJA, true).apply {
                setPadding(0, EstiloSala.dp(c, 10), 0, EstiloSala.dp(c, 4))
                setOnClickListener { mostrarEnWeb.invoke() }
            })
        }
    }

    private fun armarChat() {
        scrollChat = ScrollView(c)
        listaChat = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        scrollChat.addView(listaChat)
        if (SalaAndroid.chat.isEmpty()) listaChat.addView(EstiloSala.texto(c, tr("Todavía no hay mensajes. ¡Saludá!"), 13f, EstiloSala.SUAVE))
        SalaAndroid.chat.forEach { listaChat.addView(filaChat(it)) }
        contenido.addView(scrollChat, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, EstiloSala.dp(c, 220)))
        bajarChat()

        val campo = EstiloSala.campo(c, tr("Escribí algo…")).apply {
            imeOptions = EditorInfo.IME_ACTION_SEND
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        }
        fun enviar() {
            val t = campo.text.toString().trim()
            if (t.isNotEmpty()) { SalaAndroid.cliente?.enviarChat(t.take(500)); campo.setText("") }
        }
        campo.setOnEditorActionListener { _, accion, _ -> if (accion == EditorInfo.IME_ACTION_SEND) { enviar(); true } else false }
        contenido.addView(LinearLayout(c).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, EstiloSala.dp(c, 8), 0, 0)
            addView(campo, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(EstiloSala.texto(c, "➤", 22f, EstiloSala.NARANJA).apply {
                setPadding(EstiloSala.dp(c, 10), 0, EstiloSala.dp(c, 4), 0)
                setOnClickListener { enviar() }
            })
        })
    }

    private fun bajarChat() = scrollChat.post { scrollChat.fullScroll(View.FOCUS_DOWN) }

    private fun filaChat(m: MensajeChat): View {
        if (m.de.isBlank()) return EstiloSala.texto(c, m.texto, 12f, EstiloSala.SUAVE).apply { gravity = Gravity.CENTER }
        val yo = SalaAndroid.cliente?.miId
        return LinearLayout(c).apply {
            setPadding(0, EstiloSala.dp(c, 6), 0, 0)
            addView(EstiloSala.avatar(c, m.avatar, SalaAndroid.foto(m.foto), 28))
            addView(LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(EstiloSala.dp(c, 8), 0, 0, 0)
                addView(EstiloSala.texto(c, m.nombre, 12f, if (m.de == yo) EstiloSala.NARANJA else EstiloSala.TEXTO, true))
                addView(EstiloSala.texto(c, m.texto, 14f))
            })
        }
    }

    private fun armarPersonas() {
        val sala = SalaAndroid.sala ?: return
        val yo = SalaAndroid.cliente?.miId
        sala.miembros.forEach { m -> contenido.addView(filaMiembro(m, m.id == yo)) }
        if (SalaAndroid.soyAnfitrion) {
            contenido.addView(interruptor(tr("Todos pueden pausar, adelantar y elegir episodio"), sala.controlLibre) {
                SalaAndroid.cliente?.ajustes(controlLibre = it)
            })
            contenido.addView(interruptor(tr("Esperar a todos (si a alguien se le traba, se pausa)"), sala.esperarATodos) {
                SalaAndroid.cliente?.ajustes(esperarATodos = it)
            })
            if (SalaAndroid.cliente?.permiteClave == true) contenido.addView(EstiloSala.texto(c,
                if (sala.protegida) tr("Cambiar o quitar la contraseña") else tr("Poner contraseña a la sala"), 15f, EstiloSala.NARANJA, true).apply {
                setPadding(0, EstiloSala.dp(c, 10), 0, 0)
                setOnClickListener { CuentaVista.claveDeLaSala(c) }
            })
        }
        contenido.addView(EstiloSala.texto(c, tr("Salir de la sala"), 15f, EstiloSala.ROJO, true).apply {
            setPadding(0, EstiloSala.dp(c, 16), 0, 0)
            setOnClickListener { SalaAndroid.salir(); dialogo.dismiss() }
        })
    }

    private fun interruptor(texto: String, valor: Boolean, alCambiar: (Boolean) -> Unit) = LinearLayout(c).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, EstiloSala.dp(c, 6), 0, EstiloSala.dp(c, 6))
        addView(EstiloSala.texto(c, texto, 14f), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        addView(Switch(c).apply { isChecked = valor; setOnCheckedChangeListener { _, v -> alCambiar(v) } })
    }

    private fun filaMiembro(m: Miembro, soyYo: Boolean) = LinearLayout(c).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, EstiloSala.dp(c, 6), 0, EstiloSala.dp(c, 6))
        addView(EstiloSala.avatar(c, m.avatar, SalaAndroid.foto(m.foto), 34, if (m.anfitrion) EstiloSala.NARANJA else null))
        addView(LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(EstiloSala.dp(c, 10), 0, 0, 0)
            addView(EstiloSala.texto(c, m.nombre + if (soyYo) tr(" (vos)") else "", 15f))
            val detalle = buildString {
                append(m.equipo)
                if (m.anfitrion) append(tr(" · anfitrión")) else if (m.puedeControlar) append(tr(" · puede controlar"))
                if (m.cargando) append(tr(" · cargando…"))
            }
            addView(EstiloSala.texto(c, detalle, 12f, if (m.cargando) EstiloSala.NARANJA else EstiloSala.SUAVE))
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        if (SalaAndroid.soyAnfitrion && !soyYo) addView(EstiloSala.texto(c, "⋮", 22f, EstiloSala.SUAVE).apply {
            setPadding(EstiloSala.dp(c, 12), 0, EstiloSala.dp(c, 4), 0)
            setOnClickListener { v ->
                PopupMenu(c, v).apply {
                    if (SalaAndroid.sala?.controlLibre != true)
                        menu.add(if (m.puedeControlar) tr("Quitar permiso de control") else tr("Dejar que controle")).setOnMenuItemClickListener {
                            SalaAndroid.cliente?.darPermiso(m.id, !m.puedeControlar); true
                        }
                    menu.add(tr("Hacer anfitrión")).setOnMenuItemClickListener { SalaAndroid.cliente?.pasarAnfitrion(m.id); true }
                    menu.add(tr("Sacar de la sala")).setOnMenuItemClickListener { SalaAndroid.cliente?.expulsar(m.id); true }
                }.show()
            }
        })
    }

    private fun armarCola() {
        val sala = SalaAndroid.sala ?: return
        val puede = SalaAndroid.puedoControlar
        if (sala.cola.isEmpty()) contenido.addView(EstiloSala.texto(c,
            tr("La cola está vacía. Cuando termina un episodio sigue el de la cola; si no hay, el anfitrión pasa al próximo."),
            13f, EstiloSala.SUAVE))
        sala.cola.forEachIndexed { i, m ->
            contenido.addView(LinearLayout(c).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, EstiloSala.dp(c, 6), 0, EstiloSala.dp(c, 6))
                addView(EstiloSala.texto(c, "${i + 1}. ${m.descripcion}", 14f), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                if (puede) addView(EstiloSala.texto(c, "✕", 16f, EstiloSala.SUAVE).apply {
                    setPadding(EstiloSala.dp(c, 10), 0, 0, 0)
                    setOnClickListener { SalaAndroid.cliente?.colaQuitar(i) }
                })
            })
        }
        if (puede) {
            val sig = siguienteEpisodio()
            if (sig != null && sala.cola.none { it.urlEpisodio == sig.urlEpisodio })
                contenido.addView(EstiloSala.boton(c, tr("Agregar episodio {0}", sig.numero), lleno = false) { SalaAndroid.agregarACola(sig) }.apply {
                    (layoutParams as? ViewGroup.MarginLayoutParams)?.topMargin = EstiloSala.dp(c, 10)
                })
            if (sala.cola.isNotEmpty()) contenido.addView(EstiloSala.texto(c, tr("Pasar al siguiente de la cola"), 15f, EstiloSala.NARANJA, true).apply {
                setPadding(0, EstiloSala.dp(c, 14), 0, 0)
                setOnClickListener { SalaAndroid.cliente?.colaSiguiente() }
            })
        }
    }
}

/** Reacciones que suben flotando sobre el video. */
object ReaccionesFlotantes {
    fun mostrar(actividad: Activity, nombre: String, emoji: String) {
        val raiz = actividad.findViewById<ViewGroup>(android.R.id.content) ?: return
        val c = actividad
        val vista = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            addView(TextView(c).apply { text = emoji; textSize = 34f })
            addView(TextView(c).apply {
                text = nombre; textSize = 11f; setTextColor(Color.WHITE)
                background = EstiloSala.fondo(0x88000000.toInt(), 6, c)
                setPadding(EstiloSala.dp(c, 6), 0, EstiloSala.dp(c, 6), 0)
            })
        }
        val ancho = raiz.width.takeIf { it > 0 } ?: c.resources.displayMetrics.widthPixels
        val alto = raiz.height.takeIf { it > 0 } ?: c.resources.displayMetrics.heightPixels
        raiz.addView(vista, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        vista.x = ancho * (0.15f + Math.random().toFloat() * 0.7f)
        vista.y = alto * 0.85f
        AnimatorSet().apply {
            playTogether(
                ObjectAnimator.ofFloat(vista, View.TRANSLATION_Y, alto * 0.85f, alto * 0.15f),
                ObjectAnimator.ofFloat(vista, View.ALPHA, 1f, 1f, 0f)
            )
            duration = 3000
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) { raiz.removeView(vista) }
            })
            start()
        }
    }
}
