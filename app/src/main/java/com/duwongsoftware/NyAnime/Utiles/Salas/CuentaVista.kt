package com.duwongsoftware.NyAnime.Utiles.Salas

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.net.Uri
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import com.duwongsoftware.nyanime.idioma.tr
import com.duwongsoftware.nyanime.salas.CuentaSala
import com.duwongsoftware.nyanime.salas.ErrorCuenta
import com.duwongsoftware.nyanime.salas.orientacionJpeg
import java.io.ByteArrayOutputStream

/** Ventanas de las salas que piden datos: ingresar, crear cuenta y contraseña de la sala. */
object CuentaVista {
    private fun campoClave(c: Context, pista: String) = EstiloSala.campo(c, pista).apply {
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
    }

    private fun margen(c: Context, arriba: Int) =
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = EstiloSala.dp(c, arriba) }

    /** [alAceptar] recibe cómo terminar: con null se cierra la ventana; con un texto, se muestra el error y se puede corregir. */
    private fun ventana(c: Context, titulo: String, ayuda: String, campos: List<EditText>, aceptar: String, extra: Pair<String, () -> Unit>? = null,
                        alAceptar: (terminar: (String?) -> Unit) -> Unit) {
        val dialogo = Dialog(c)
        val error = EstiloSala.texto(c, "", 13f, EstiloSala.ROJO).apply { visibility = View.GONE }
        var ocupado = false
        val p = EstiloSala.dp(c, 18)
        val contenido = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(p, p, p, p)
            addView(EstiloSala.texto(c, titulo, 18f, negrita = true))
            addView(EstiloSala.texto(c, ayuda, 13f, EstiloSala.SUAVE), margen(c, 4))
            campos.forEach { addView(it, margen(c, 10)) }
            addView(error, margen(c, 8))
            addView(EstiloSala.boton(c, aceptar) {
                if (ocupado) return@boton
                ocupado = true
                error.visibility = View.GONE
                alAceptar { falla ->
                    ocupado = false
                    if (falla == null) { if (dialogo.isShowing) dialogo.dismiss() }
                    else { error.text = falla; error.visibility = View.VISIBLE }
                }
            }, margen(c, 12))
            if (extra != null) addView(EstiloSala.boton(c, extra.first, lleno = false) { dialogo.dismiss(); extra.second() }, margen(c, 8))
            addView(EstiloSala.boton(c, tr("Cancelar"), lleno = false) { dialogo.dismiss() }, margen(c, 8))
        }
        dialogo.setContentView(ScrollView(c).apply { addView(contenido) })
        dialogo.window?.apply {
            setBackgroundDrawable(EstiloSala.fondo(EstiloSala.SUPERFICIE, 16, c))
            setLayout(EstiloSala.dp(c, 400).coerceAtMost((c.resources.displayMetrics.widthPixels * 0.94f).toInt()), ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        dialogo.show()
    }

    fun ingresar(actividad: Activity, crear: Boolean) {
        val usuario = EstiloSala.campo(actividad, tr("Usuario"))
        val nombre = EstiloSala.campo(actividad, tr("Nombre visible")).apply { if (SalaAndroid.perfilListo) setText(SalaAndroid.perfil().nombre) }
        val clave = campoClave(actividad, tr("Contraseña"))
        ventana(
            actividad, if (crear) tr("Crear cuenta") else tr("Ingresar"),
            if (crear) tr("Es la misma cuenta que en la web de las salas. La contraseña lleva 12 caracteres o más y todavía no se puede recuperar: guardala bien.")
            else tr("Con la cuenta que usás en la web de las salas."),
            if (crear) listOf(usuario, nombre, clave) else listOf(usuario, clave), if (crear) tr("Crear cuenta") else tr("Ingresar")
        ) { terminar ->
            SalaAndroid.conCuenta({
                if (crear) CuentaSala.crear(SalaAndroid.servidorEnLinea, usuario.text.toString(), nombre.text.toString(), clave.text.toString())
                else CuentaSala.ingresar(SalaAndroid.servidorEnLinea, usuario.text.toString(), clave.text.toString())
            }, terminar)
        }
    }

    /** El anfitrión pone, cambia o quita la contraseña de la sala. */
    fun claveDeLaSala(c: Context) {
        val cliente = SalaAndroid.cliente ?: return
        val tiene = SalaAndroid.sala?.protegida == true
        val clave = campoClave(c, tr("Contraseña nueva"))
        ventana(
            c, tr("Contraseña de la sala"),
            tr("12 caracteres o más. Se pide a quien entre desde ahora; quienes ya están, siguen. No va en la invitación: pasala aparte."),
            listOf(clave), if (tiene) tr("Cambiar contraseña") else tr("Poner contraseña"),
            if (tiene) tr("Quitar contraseña") to { cliente.ponerClave(""); Unit } else null
        ) { terminar ->
            val t = clave.text.toString()
            if (t.length < CuentaSala.CLAVE_MINIMA) terminar(tr("Poné 12 caracteres o más"))
            else { cliente.ponerClave(t); terminar(null) }
        }
    }

    /** Recorta el centro de la imagen, la endereza y la achica. Se llama fuera del hilo principal. */
    fun prepararFoto(c: Context, uri: Uri): ByteArray {
        val falla = { ErrorCuenta(tr("No se pudo abrir esa imagen")) }
        try {
            val datos = c.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: throw falla()
            val medida = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(datos, 0, datos.size, medida)
            val menor = minOf(medida.outWidth, medida.outHeight)
            if (menor <= 0) throw falla()
            var paso = 1
            while (menor / (paso * 2) >= CuentaSala.LADO_FOTO) paso *= 2
            val entera = BitmapFactory.decodeByteArray(datos, 0, datos.size, BitmapFactory.Options().apply { inSampleSize = paso }) ?: throw falla()
            val lado = minOf(entera.width, entera.height)
            val giro = Matrix().apply {
                when (orientacionJpeg(datos)) {
                    2 -> setScale(-1f, 1f)
                    3 -> setRotate(180f)
                    4 -> setScale(1f, -1f)
                    5 -> { setRotate(90f); postScale(-1f, 1f) }
                    6 -> setRotate(90f)
                    7 -> { setRotate(-90f); postScale(-1f, 1f) }
                    8 -> setRotate(-90f)
                }
            }
            val cuadrada = Bitmap.createBitmap(entera, (entera.width - lado) / 2, (entera.height - lado) / 2, lado, lado, giro, true)
            val chica = Bitmap.createBitmap(CuentaSala.LADO_FOTO, CuentaSala.LADO_FOTO, Bitmap.Config.ARGB_8888)
            Canvas(chica).apply {
                drawColor(0xFF1B2332.toInt()) // debajo de las imágenes transparentes: el JPEG no guarda transparencia
                drawBitmap(cuadrada, null, Rect(0, 0, CuentaSala.LADO_FOTO, CuentaSala.LADO_FOTO), Paint(Paint.FILTER_BITMAP_FLAG))
            }
            return ByteArrayOutputStream().also { chica.compress(Bitmap.CompressFormat.JPEG, 86, it) }.toByteArray()
        } catch (e: ErrorCuenta) {
            throw e
        } catch (e: Throwable) { // sin permiso, sin memoria, archivo roto…
            throw falla()
        }
    }
}
