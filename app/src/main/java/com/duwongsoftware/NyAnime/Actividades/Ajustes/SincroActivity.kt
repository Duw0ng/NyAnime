package com.duwongsoftware.NyAnime.Actividades.Ajustes

import com.duwongsoftware.nyanime.idioma.tr
import android.os.Bundle
import android.text.InputFilter
import android.text.InputType
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.duwongsoftware.NyAnime.Utiles.Salas.EstiloSala
import com.duwongsoftware.NyAnime.Utiles.Salas.EstiloSala.dp
import com.duwongsoftware.NyAnime.Utiles.SincroAndroid
import com.duwongsoftware.nyanime.sincro.ErrorSincro
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Ajustes → Sincronización: vincular este celular con la PC (o con otro celular). */
class SincroActivity : AppCompatActivity() {
    private lateinit var contenido: LinearLayout
    private var codigo: String? = null
    private var escribiendo = false
    private var confirmando = false
    private var ocupado = false
    private var error: String? = null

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
        // No se vuelve a armar mientras se escribe el código, para no perder lo escrito
        lifecycleScope.launch { SincroAndroid.estado.collect { if (!escribiendo || ocupado) armar() } }
    }

    private fun hacer(tarea: () -> Unit) {
        ocupado = true
        error = null
        armar()
        lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) { tarea() }
                escribiendo = false
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("Sincro", "Falló la vinculación", e)
                error = if (e is ErrorSincro) e.message else tr("Algo salió mal. Probá de nuevo")
            }
            ocupado = false
            SincroAndroid.actualizar(SincroAndroid.estado.value.error)
            armar()
            SincroAndroid.sincronizar()
        }
    }

    private fun tarjeta(armado: LinearLayout.() -> Unit) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = EstiloSala.fondo(EstiloSala.SUPERFICIE, 16, context)
        setPadding(dp(context, 16), dp(context, 16), dp(context, 16), dp(context, 16))
        contenido.addView(this, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(context, 14) })
        armado()
    }

    private fun LinearLayout.espacio(alto: Int = 10) = addView(View(context), LinearLayout.LayoutParams(1, dp(context, alto)))

    private fun armar() {
        contenido.removeAllViews()
        contenido.addView(EstiloSala.texto(this, tr("Sincronización"), 28f, negrita = true))
        contenido.addView(EstiloSala.texto(this, tr("Lo que mirás en un equipo sigue en el otro: historial con el minuto, episodios vistos, favoritos y avisos. ") +
            tr("Viaja cifrado: ni el servidor lo puede leer."), 14f, EstiloSala.SUAVE))
        contenido.espacio(16)
        error?.let { contenido.addView(EstiloSala.texto(this, it, 14f, EstiloSala.ROJO).apply { setPadding(0, 0, 0, dp(context, 12)) }) }

        val e = SincroAndroid.estado.value
        when {
            ocupado -> tarjeta { addView(EstiloSala.texto(context, tr("Un momento…"), 16f)) }
            escribiendo -> tarjeta {
                addView(EstiloSala.texto(context, tr("Escribí el código del otro equipo"), 18f, negrita = true))
                espacio()
                val campo = EstiloSala.campo(context, "ABCD-2345").apply {
                    textSize = 24f
                    gravity = Gravity.CENTER
                    inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                    filters = arrayOf(InputFilter.AllCaps(), InputFilter.LengthFilter(12))
                }
                addView(campo)
                espacio(12)
                addView(EstiloSala.boton(context, tr("Vincular")) { val t = campo.text.toString(); hacer { SincroAndroid.motor.tomar(t) } })
                espacio()
                addView(EstiloSala.boton(context, tr("Cancelar"), lleno = false) { escribiendo = false; error = null; armar() })
            }
            codigo != null -> tarjeta {
                addView(EstiloSala.texto(context, tr("Escribí este código en el otro equipo"), 18f, negrita = true))
                addView(EstiloSala.texto(context, tr("En la PC: Ajustes → Sincronización con el celular → Ya tengo un código."), 14f, EstiloSala.SUAVE))
                espacio(12)
                addView(EstiloSala.texto(context, codigo.orEmpty(), 34f, EstiloSala.NARANJA, true).apply { gravity = Gravity.CENTER; setTextIsSelectable(true) })
                espacio(12)
                addView(EstiloSala.texto(context, tr("Dura 10 minutos y sirve una sola vez. No se lo pases a nadie: quien lo use ve lo que mirás."), 13f, EstiloSala.SUAVE))
                espacio()
                addView(EstiloSala.boton(context, tr("Listo")) { codigo = null; armar() })
            }
            confirmando -> tarjeta {
                addView(EstiloSala.texto(context, tr("¿Desvincular?"), 18f, negrita = true))
                addView(EstiloSala.texto(context, tr("Ningún equipo pierde lo que tiene. Podés sacar solo este celular, o borrar lo guardado en el servidor y desvincular todos los equipos."), 14f, EstiloSala.SUAVE))
                espacio(12)
                addView(EstiloSala.boton(context, tr("Solo este celular")) { confirmando = false; hacer { SincroAndroid.motor.desvincular() } })
                espacio()
                addView(EstiloSala.boton(context, tr("Todos los equipos"), lleno = false) { confirmando = false; hacer { SincroAndroid.motor.borrarTodo() } })
                espacio()
                addView(EstiloSala.boton(context, tr("Cancelar"), lleno = false) { confirmando = false; armar() })
            }
            e.vinculado -> tarjeta {
                addView(EstiloSala.texto(context, if (e.trabajando) tr("Sincronizando…") else tr("Activada"), 18f, negrita = true))
                addView(EstiloSala.texto(context, if (e.ultima > 0) tr("Última vez: ") + SimpleDateFormat("d/M HH:mm", Locale.ROOT).format(Date(e.ultima)) else tr("Todavía no se sincronizó"), 14f, EstiloSala.SUAVE))
                e.error?.let { addView(EstiloSala.texto(context, it, 14f, EstiloSala.ROJO)) }
                espacio(12)
                addView(EstiloSala.boton(context, tr("Sincronizar ahora")) { SincroAndroid.sincronizar() })
                espacio()
                addView(EstiloSala.boton(context, tr("Vincular otro equipo"), lleno = false) { hacer { codigo = SincroAndroid.motor.ofrecer() } })
                espacio()
                addView(EstiloSala.boton(context, tr("Desvincular"), lleno = false) { confirmando = true; armar() })
            }
            else -> tarjeta {
                addView(EstiloSala.texto(context, tr("Vincular con la PC"), 18f, negrita = true))
                addView(EstiloSala.texto(context, tr("Mostrá un código en un equipo y escribilo en el otro. Lo de los dos se junta, no se borra nada."), 14f, EstiloSala.SUAVE))
                espacio(12)
                addView(EstiloSala.boton(context, tr("Ya tengo un código")) { escribiendo = true; armar() })
                espacio()
                addView(EstiloSala.boton(context, tr("Mostrar un código"), lleno = false) { hacer { codigo = SincroAndroid.motor.ofrecer() } })
            }
        }
    }
}
