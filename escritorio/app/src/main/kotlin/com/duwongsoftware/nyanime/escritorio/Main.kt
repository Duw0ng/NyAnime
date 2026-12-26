package com.duwongsoftware.nyanime.escritorio

import android.util.Log
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.duwongsoftware.nyanime.escritorio.nucleo.Datos
import com.duwongsoftware.nyanime.escritorio.nucleo.Extensiones
import com.duwongsoftware.nyanime.escritorio.nucleo.Fuentes
import com.duwongsoftware.nyanime.escritorio.nucleo.ProxyVideo
import com.duwongsoftware.nyanime.escritorio.ui.App
import com.duwongsoftware.nyanime.escritorio.ui.LocalVentana
import com.duwongsoftware.nyanime.escritorio.ui.LocalVentanaAwt
import java.awt.Dimension
import kotlin.concurrent.thread

fun main(args: Array<String>) {
    // Una sola NyAnime abierta (los links de salas van a la que ya está). En modo desarrollo se permiten varias para probar salas.
    if (Desarrollo.carpeta == null && !EnlacesSala.primeraInstancia(args)) return
    if (Desarrollo.carpeta != null) args.firstOrNull { it.startsWith("nyanime:", true) }?.let { EnlacesSala.pendiente = it }
    Datos.activarRegistro(Desarrollo.carpeta?.let { java.io.File(it, "nyanime-dev.log") })
    Log.i("NyAnime", "Iniciando NyAnime para escritorio ${System.getProperty("nyanime.version") ?: "(desarrollo)"}")
    Extensiones.cargar()
    ProxyVideo.iniciar()
    EnlacesSala.registrarProtocolo()
    // Igual que la pantalla de carga de Android: la fuente principal "calienta" la conexión
    thread(isDaemon = true, name = "preparar-fuente") { runCatching { Fuentes.principal()?.preparar() } }

    application {
        val estado = rememberWindowState(width = 1360.dp, height = 860.dp, position = WindowPosition(Alignment.Center))
        Window(
            onCloseRequest = ::exitApplication,
            title = "NyAnime",
            icon = painterResource("icono.png"),
            state = estado,
            onPreviewKeyEvent = { com.duwongsoftware.nyanime.escritorio.ui.AtajosTeclado.atender(it) }
        ) {
            window.minimumSize = Dimension(960, 620)
            androidx.compose.runtime.LaunchedEffect(Unit) {
                Desarrollo.iniciar(window)
                EnlacesSala.alMostrar = {
                    if (window.extendedState and java.awt.Frame.ICONIFIED != 0) window.extendedState = java.awt.Frame.NORMAL
                    window.toFront()
                }
                EnlacesSala.pendiente?.let { com.duwongsoftware.nyanime.escritorio.ui.SalaActiva.abrirLink(it) }
                EnlacesSala.pendiente = null
            }
            CompositionLocalProvider(LocalVentana provides estado, LocalVentanaAwt provides window) { App() }
        }
    }
}
