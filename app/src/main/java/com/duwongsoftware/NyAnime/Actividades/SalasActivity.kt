package com.duwongsoftware.NyAnime.Actividades

import com.duwongsoftware.nyanime.idioma.tr
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.activity.result.contract.ActivityResultContracts
import com.duwongsoftware.NyAnime.Utiles.Fuentes.Extensiones
import com.duwongsoftware.NyAnime.Utiles.Salas.CuentaVista
import com.duwongsoftware.NyAnime.Utiles.Salas.EstiloSala
import com.duwongsoftware.NyAnime.Utiles.Salas.EstiloSala.dp
import com.duwongsoftware.NyAnime.Utiles.Salas.SalaAndroid
import com.duwongsoftware.nyanime.salas.DescubridorSalas
import com.duwongsoftware.nyanime.salas.SalaEnRed

/**
 * Salas ("ver juntos"): perfil, crear o unirse a una sala (en línea o en el wifi) y la sala actual.
 * También abre los links de invitación nyanime://sala/CODIGO?servidor=...
 */
class SalasActivity : AppCompatActivity(), SalaAndroid.Escucha {
    private lateinit var contenido: LinearLayout
    private var editarPerfil = false
    private var descubridor: DescubridorSalas? = null
    private var enRed: List<SalaEnRed> = emptyList()
    private var listaRed: LinearLayout? = null
    private val elegirFoto = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        val cuenta = SalaAndroid.cuenta
        if (uri != null && cuenta != null) {
            SalaAndroid.aviso(tr("Subiendo la foto…"))
            SalaAndroid.conCuenta({ cuenta.conFoto(CuentaVista.prepararFoto(applicationContext, uri)) })
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        supportActionBar?.hide()
        SalaAndroid.iniciar(this)
        // Si se abrió directo desde un link, las extensiones pueden no estar cargadas todavía
        if (com.duwongsoftware.NyAnime.Utiles.Fuentes.Fuentes.todas.isEmpty())
            kotlin.concurrent.thread(isDaemon = true) { runCatching { Extensiones.cargar(applicationContext) } }
        contenido = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(context, 18), dp(context, 24), dp(context, 18), dp(context, 24))
        }
        setContentView(ScrollView(this).apply {
            setBackgroundColor(EstiloSala.FONDO)
            isFillViewport = true
            addView(contenido)
        })
        editarPerfil = !SalaAndroid.perfilListo
        leerLink(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        leerLink(intent)
        armar()
    }

    private fun leerLink(intent: Intent?) {
        val datos = intent?.data?.toString() ?: return
        val inv = SalaAndroid.interpretar(datos) ?: return
        if (SalaAndroid.cliente?.codigo != inv.second) SalaAndroid.invitacion = inv
    }

    override fun onResume() {
        super.onResume()
        SalaAndroid.escuchar(this)
        SalaAndroid.cargarCuenta()
        armar()
    }

    override fun onPause() {
        super.onPause()
        SalaAndroid.dejarDeEscuchar(this)
        dejarDeBuscar()
    }

    override fun alCambiar() = armar()

    // ------------------------------------------------------------------ armado

    private fun tarjeta(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = EstiloSala.fondo(EstiloSala.SUPERFICIE, 16, context)
        setPadding(dp(context, 16), dp(context, 16), dp(context, 16), dp(context, 16))
        contenido.addView(this, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(context, 14)
        })
    }

    private fun espacio(alto: Int = 10) = View(this).apply { layoutParams = LinearLayout.LayoutParams(1, dp(context, alto)) }

    private fun armar() {
        contenido.removeAllViews()
        contenido.addView(EstiloSala.texto(this, tr("Salas"), 28f, negrita = true))
        contenido.addView(EstiloSala.texto(this, tr("Mirá anime con otras personas al mismo tiempo, con chat y reacciones. Funciona entre celular y PC."), 14f, EstiloSala.SUAVE))
        contenido.addView(espacio(16))

        if (editarPerfil || !SalaAndroid.perfilListo) { armarPerfil(); dejarDeBuscar(); return }

        val perfil = SalaAndroid.perfil()
        tarjeta().apply {
            addView(LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(EstiloSala.avatar(context, perfil.avatar, SalaAndroid.cuenta?.urlFoto, 44))
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(context, 12), 0, 0, 0)
                    addView(EstiloSala.texto(context, perfil.nombre, 17f, negrita = true))
                    addView(EstiloSala.texto(context, tr("Así te ven los demás"), 13f, EstiloSala.SUAVE))
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(EstiloSala.texto(context, tr("Cambiar"), 15f, EstiloSala.NARANJA, true).apply {
                    setOnClickListener { editarPerfil = true; armar() }
                })
            })
            armarCuenta(this)
        }

        SalaAndroid.invitacion?.let { inv ->
            tarjeta().apply {
                addView(EstiloSala.texto(context, tr("Te invitaron a una sala"), 18f, negrita = true))
                addView(EstiloSala.texto(context, tr("Código {0} · {1}", inv.second, inv.first.removePrefix("https://").removePrefix("http://")), 14f, EstiloSala.SUAVE))
                addView(espacio())
                addView(LinearLayout(context).apply {
                    addView(EstiloSala.boton(context, tr("Unirme")) { SalaAndroid.invitacion = null; SalaAndroid.unirse(inv.first, inv.second) })
                    addView(View(context), LinearLayout.LayoutParams(dp(context, 10), 1))
                    addView(EstiloSala.boton(context, tr("Ahora no"), lleno = false) { SalaAndroid.invitacion = null; armar() })
                })
            }
        }

        SalaAndroid.pedidoClave?.let { p ->
            tarjeta().apply {
                addView(EstiloSala.texto(context, tr("La sala {0} tiene contraseña", p.codigo), 18f, negrita = true))
                addView(EstiloSala.texto(context, if (p.equivocada) tr("Esa no es la contraseña. Probá de nuevo.") else tr("Pedísela a quien te invitó."), 14f,
                    if (p.equivocada) EstiloSala.ROJO else EstiloSala.SUAVE))
                addView(espacio())
                val clave = EstiloSala.campo(context, tr("Contraseña de la sala")).apply {
                    inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
                }
                addView(clave)
                addView(espacio(12))
                addView(LinearLayout(context).apply {
                    addView(EstiloSala.boton(context, tr("Entrar")) {
                        if (clave.text.isNotEmpty()) SalaAndroid.unirse(p.servidor, p.codigo, p.local, clave.text.toString())
                    })
                    addView(View(context), LinearLayout.LayoutParams(dp(context, 10), 1))
                    addView(EstiloSala.boton(context, tr("Cancelar"), lleno = false) { SalaAndroid.pedidoClave = null; armar() })
                })
            }
        }

        SalaAndroid.ultimoError?.let { contenido.addView(EstiloSala.texto(this, it, 14f, EstiloSala.ROJO).apply { setPadding(0, 0, 0, dp(context, 12)) }) }

        when {
            SalaAndroid.conectando -> tarjeta().apply {
                addView(EstiloSala.texto(context, tr("Conectando con la sala…"), 16f))
                addView(espacio())
                addView(EstiloSala.boton(context, tr("Cancelar"), lleno = false) { SalaAndroid.salir() })
            }
            SalaAndroid.activa && SalaAndroid.sala != null -> { armarSalaActual(); dejarDeBuscar() }
            else -> { armarCrearOUnirse(); buscar() }
        }
    }

    /** La cuenta de las salas, debajo del perfil: es opcional y sirve para tener una foto. */
    private fun armarCuenta(donde: LinearLayout) = donde.run {
        val cuenta = SalaAndroid.cuenta
        fun accion(texto: String, alTocar: () -> Unit) = EstiloSala.texto(context, texto, 14f, EstiloSala.NARANJA, true).apply {
            setPadding(0, dp(context, 10), dp(context, 18), 0)
            setOnClickListener { alTocar() }
        }
        addView(espacio())
        if (cuenta == null) {
            addView(EstiloSala.texto(context, tr("Con una cuenta podés tener una foto en vez del dibujo, y entrar a tus salas permanentes. Es opcional."), 13f, EstiloSala.SUAVE))
            addView(LinearLayout(context).apply {
                addView(accion(tr("Ingresar")) { CuentaVista.ingresar(this@SalasActivity, crear = false) })
                addView(accion(tr("Crear cuenta")) { CuentaVista.ingresar(this@SalasActivity, crear = true) })
            })
        } else {
            addView(EstiloSala.texto(context, tr("Cuenta: @{0}", cuenta.usuario), 13f, EstiloSala.SUAVE))
            if (SalaAndroid.activa && SalaAndroid.cliente?.conCuenta == false && !SalaAndroid.esLocal)
                addView(EstiloSala.texto(context, tr("Salí de la sala y volvé a entrar para usar tu cuenta."), 13f, EstiloSala.SUAVE))
            addView(LinearLayout(context).apply {
                addView(accion(if (cuenta.foto.isBlank()) tr("Poner una foto") else tr("Cambiar foto")) {
                    runCatching { elegirFoto.launch("image/*") }.onFailure { SalaAndroid.aviso(tr("No hay una app para elegir fotos")) }
                })
                if (cuenta.foto.isNotBlank()) addView(accion(tr("Quitar foto")) { SalaAndroid.conCuenta({ cuenta.sinFoto() }) })
                addView(accion(tr("Cerrar sesión")) { SalaAndroid.cerrarCuenta() })
            })
        }
    }

    private fun armarPerfil() {
        var avatar = if (SalaAndroid.perfilListo) SalaAndroid.perfil().avatar else SalaAndroid.AVATARES.first()
        tarjeta().apply {
            addView(EstiloSala.texto(context, tr("Tu perfil para las salas"), 18f, negrita = true))
            addView(EstiloSala.texto(context, tr("Solo un nombre y un avatar: no hace falta cuenta."), 14f, EstiloSala.SUAVE))
            addView(espacio(12))
            val nombre = EstiloSala.campo(context, tr("Nombre")).apply {
                if (SalaAndroid.perfilListo) setText(SalaAndroid.perfil().nombre)
            }
            addView(nombre)
            addView(espacio(12))
            val vistas = mutableListOf<TextView>()
            val filas = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            SalaAndroid.AVATARES.chunked(6).forEach { fila ->
                filas.addView(LinearLayout(context).apply {
                    fila.forEach { a ->
                        val v = EstiloSala.avatar(context, a, 44, if (a == avatar) EstiloSala.NARANJA else null).apply {
                            (layoutParams as LinearLayout.LayoutParams).setMargins(0, 0, dp(context, 8), dp(context, 8))
                            setOnClickListener {
                                avatar = a
                                vistas.forEach { o ->
                                    o.background = (EstiloSala.avatar(context, o.text.toString(), 44, if (o.text.toString() == a) EstiloSala.NARANJA else null)).background
                                }
                            }
                        }
                        vistas.add(v)
                        addView(v)
                    }
                })
            }
            addView(filas)
            addView(espacio(12))
            addView(EstiloSala.boton(context, tr("Guardar")) {
                if (nombre.text.isBlank()) { nombre.error = tr("Poné un nombre"); return@boton }
                SalaAndroid.guardarPerfil(nombre.text.toString(), avatar)
                editarPerfil = false
                armar()
            })
        }
    }

    private fun armarCrearOUnirse() {
        tarjeta().apply {
            addView(EstiloSala.texto(context, tr("Crear una sala"), 18f, negrita = true))
            addView(espacio())
            val nombre = EstiloSala.campo(context, tr("Nombre de la sala (opcional)"))
            addView(nombre)
            addView(espacio(12))
            addView(LinearLayout(context).apply {
                addView(EstiloSala.boton(context, tr("En línea")) { SalaAndroid.crearEnLinea(nombre.text.toString()) })
                addView(View(context), LinearLayout.LayoutParams(dp(context, 10), 1))
                addView(EstiloSala.boton(context, tr("En mi wifi"), lleno = false) { SalaAndroid.crearLocal(nombre.text.toString()) })
            })
            addView(espacio(8))
            addView(EstiloSala.texto(context, tr("En línea: se entra desde cualquier lugar con el código o el link. En mi wifi: solo equipos conectados al mismo wifi."), 12f, EstiloSala.SUAVE))
        }
        tarjeta().apply {
            addView(EstiloSala.texto(context, tr("Unirse a una sala"), 18f, negrita = true))
            addView(espacio())
            val codigo = EstiloSala.campo(context, tr("Código o link"))
            addView(codigo)
            addView(espacio(12))
            addView(EstiloSala.boton(context, tr("Unirme")) {
                val inv = SalaAndroid.interpretar(codigo.text.toString())
                if (inv == null) codigo.error = tr("Código no válido") else SalaAndroid.unirse(inv.first, inv.second)
            })
        }
        tarjeta().apply {
            addView(EstiloSala.texto(context, tr("Servidor de salas en línea"), 18f, negrita = true))
            addView(espacio())
            val campo = EstiloSala.campo(context, "https://").apply {
                setText(SalaAndroid.servidorEnLinea)
                inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI
            }
            addView(campo)
            addView(espacio(12))
            addView(LinearLayout(context).apply {
                addView(EstiloSala.boton(context, tr("Guardar")) {
                    val u = runCatching { java.net.URI(campo.text.toString().trim().trimEnd('/')) }.getOrNull()
                    if (u == null || u.scheme != "https" || u.host.isNullOrBlank() || u.userInfo != null || !u.path.isNullOrEmpty() || u.query != null)
                        campo.error = tr("Poné solo la dirección, así: https://salas.ejemplo.com")
                    else {
                        SalaAndroid.servidorEnLinea = u.toString()
                        SalaAndroid.aviso(tr("Servidor guardado"))
                    }
                })
                addView(View(context), LinearLayout.LayoutParams(dp(context, 10), 1))
                addView(EstiloSala.boton(context, tr("Usar el de NyAnime"), lleno = false) {
                    SalaAndroid.servidorEnLinea = ""
                    campo.setText(SalaAndroid.servidorEnLinea)
                    campo.error = null
                })
            })
        }
        tarjeta().apply {
            addView(EstiloSala.texto(context, tr("Salas en tu wifi"), 18f, negrita = true))
            listaRed = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            addView(listaRed)
            mostrarRed()
        }
    }

    private fun mostrarRed() {
        val lista = listaRed ?: return
        lista.removeAllViews()
        if (enRed.isEmpty()) lista.addView(EstiloSala.texto(this, tr("Buscando salas en el wifi… (aparecen solas cuando alguien crea una)"), 13f, EstiloSala.SUAVE))
        enRed.forEach { s ->
            lista.addView(LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL
                background = EstiloSala.fondo(EstiloSala.SUPERFICIE2, 10, context)
                setPadding(dp(context, 12), dp(context, 10), dp(context, 12), dp(context, 10))
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(EstiloSala.texto(context, s.nombre, 15f, negrita = true))
                    addView(EstiloSala.texto(context, tr("de {0} · {1} ", s.anfitrion, s.miembros) + (if (s.miembros == 1) tr("persona") else tr("personas")) +
                        (s.viendo.takeIf { it.isNotBlank() }?.let { tr(" · viendo {0}", it) } ?: ""), 12f, EstiloSala.SUAVE))
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(EstiloSala.boton(context, tr("Unirme")) { SalaAndroid.unirse(s.servidor, s.codigo, local = true) })
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(this@SalasActivity, 8)
            })
        }
    }

    private fun armarSalaActual() {
        val sala = SalaAndroid.sala ?: return
        val link = SalaAndroid.linkInvitacion()
        tarjeta().apply {
            addView(EstiloSala.texto(context, sala.nombre, 22f, negrita = true))
            addView(EstiloSala.texto(context, if (SalaAndroid.esLocal) tr("Sala en tu wifi") else tr("Sala en línea"), 14f, EstiloSala.SUAVE))
            addView(espacio(12))
            addView(EstiloSala.texto(context, tr("Código"), 13f, EstiloSala.SUAVE))
            addView(EstiloSala.texto(context, sala.codigo, 34f, EstiloSala.NARANJA, true).apply { letterSpacing = 0.15f })
            addView(espacio())
            if (link != null) {
                addView(EstiloSala.texto(context, link, 12f))
                addView(espacio())
                addView(LinearLayout(context).apply {
                    addView(EstiloSala.boton(context, tr("Invitar")) { EstiloSala.compartir(context, link) })
                    addView(View(context), LinearLayout.LayoutParams(dp(context, 10), 1))
                    addView(EstiloSala.boton(context, tr("Copiar código"), lleno = false) { EstiloSala.copiar(context, sala.codigo) })
                })
            }
            addView(espacio(14))
            val medio = sala.medio
            addView(EstiloSala.texto(context,
                if (medio != null) tr("Viendo: {0}", medio.descripcion)
                else if (SalaAndroid.puedoControlar) tr("Elegí cualquier episodio y se abre para todos.")
                else tr("Esperando a que el anfitrión elija un episodio…"), 15f))
            addView(espacio())
            addView(LinearLayout(context).apply {
                if (medio != null) {
                    addView(EstiloSala.boton(context, tr("Ir al episodio")) { SalaAndroid.irAlMedio(this@SalasActivity) })
                    addView(View(context), LinearLayout.LayoutParams(dp(context, 10), 1))
                }
                addView(EstiloSala.boton(context, tr("Salir"), lleno = false) { SalaAndroid.salir() })
            })
        }
        tarjeta().apply {
            addView(EstiloSala.texto(context, tr("Votar qué ver"), 18f, negrita = true))
            addView(espacio())
            addView(com.duwongsoftware.NyAnime.Utiles.Salas.vistaVotacion(context))
        }
        tarjeta().apply {
            addView(EstiloSala.texto(context, tr("Personas ({0})", sala.miembros.size), 18f, negrita = true))
            val yo = SalaAndroid.cliente?.miId
            sala.miembros.forEach { m ->
                addView(LinearLayout(context).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, dp(context, 8), 0, 0)
                    addView(EstiloSala.avatar(context, m.avatar, SalaAndroid.foto(m.foto), 34, if (m.anfitrion) EstiloSala.NARANJA else null))
                    addView(EstiloSala.texto(context, "  " + m.nombre + (if (m.id == yo) tr(" (vos)") else "") +
                        " · " + m.equipo + (if (m.anfitrion) tr(" · anfitrión") else ""), 14f))
                })
            }
            if (SalaAndroid.soyAnfitrion) {
                addView(espacio(12))
                addView(LinearLayout(context).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    addView(EstiloSala.texto(context, tr("Todos pueden controlar el video"), 14f), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                    addView(android.widget.Switch(context).apply {
                        isChecked = sala.controlLibre
                        setOnCheckedChangeListener { _, v -> SalaAndroid.cliente?.ajustes(controlLibre = v) }
                    })
                })
                addView(LinearLayout(context).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    addView(EstiloSala.texto(context, tr("Esperar a todos"), 14f), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                    addView(android.widget.Switch(context).apply {
                        isChecked = sala.esperarATodos
                        setOnCheckedChangeListener { _, v -> SalaAndroid.cliente?.ajustes(esperarATodos = v) }
                    })
                })
                if (SalaAndroid.cliente?.permiteClave == true) {
                    addView(espacio())
                    addView(EstiloSala.boton(context, if (sala.protegida) tr("Cambiar o quitar la contraseña") else tr("Poner contraseña a la sala"), lleno = false) {
                        CuentaVista.claveDeLaSala(this@SalasActivity)
                    })
                }
            }
        }
    }

    // ------------------------------------------------------------------ salas del wifi

    private fun buscar() {
        if (descubridor != null) return
        SalaAndroid.tomarMulticast()
        descubridor = DescubridorSalas { lista -> runOnUiThread { enRed = lista; mostrarRed() } }.also { it.iniciar() }
    }

    private fun dejarDeBuscar() {
        val d = descubridor ?: return
        d.detener()
        descubridor = null
        SalaAndroid.soltarMulticast()
    }
}
