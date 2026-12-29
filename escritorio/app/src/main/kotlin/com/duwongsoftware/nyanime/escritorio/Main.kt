package com.duwongsoftware.nyanime.escritorio

import com.duwongsoftware.nyanime.idioma.tr
import android.util.Log
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Notification
import androidx.compose.ui.window.Tray
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.isTraySupported
import androidx.compose.ui.window.rememberTrayState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.ui.window.rememberWindowState
import com.duwongsoftware.nyanime.escritorio.nucleo.Avisos
import com.duwongsoftware.nyanime.escritorio.nucleo.Datos
import com.duwongsoftware.nyanime.escritorio.nucleo.Descargas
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
    // Antes que nada: muchos textos quedan fijos la primera vez que se usan
    com.duwongsoftware.nyanime.idioma.Idioma.iniciar(com.duwongsoftware.nyanime.escritorio.nucleo.Ajustes.texto("idioma"))
    // Lo que falle sin que nadie lo atienda queda en el registro (sirve para "Reportar un problema")
    Thread.setDefaultUncaughtExceptionHandler { hilo, e -> Log.e("Falla", "Error sin atender en ${hilo.name}", e) }
    com.duwongsoftware.nyanime.escritorio.nucleo.AceleradorVideo.revisarArranque()
    Extensiones.cargar()
    ProxyVideo.iniciar()
    EnlacesSala.registrarProtocolo()
    // Deja listo el motor de video para que el primer episodio abra rápido
    thread(isDaemon = true, name = "preparar-vlc") { runCatching { com.duwongsoftware.nyanime.escritorio.nucleo.VideoVlc.preparar() } }
    // Episodios que quedaron sin anotar en AniList / MyAnimeList
    com.duwongsoftware.nyanime.escritorio.nucleo.Seguimiento.reintentar()
    // Descargas que quedaron en la cola la última vez
    Descargas.iniciar()
    Avisos.iniciar()
    com.duwongsoftware.nyanime.salas.Sincronizador.registro = { Log.i("Sala", it) }
    com.duwongsoftware.nyanime.escritorio.nucleo.SincroPC.iniciar()
    com.duwongsoftware.nyanime.escritorio.nucleo.ControlRemoto.actualizar()
    // Para las recomendaciones: baja el catálogo de JKAnime de a poco, solo si hace falta
    com.duwongsoftware.nyanime.escritorio.nucleo.CatalogoJk.iniciar()
    // Igual que la pantalla de carga de Android: la fuente principal "calienta" la conexión
    thread(isDaemon = true, name = "preparar-fuente") { runCatching { Fuentes.principal()?.preparar() } }

    application(exitProcessOnExit = false) {
        val estado = rememberWindowState(width = 1360.dp, height = 860.dp, position = WindowPosition(Alignment.Center))
        var cerrando by remember { mutableStateOf(false) }
        var oculta by remember { mutableStateOf(false) }
        val avisos by Avisos.lista.collectAsState()
        val segundoPlano by Avisos.enSegundoPlano.collectAsState()
        val bandeja = rememberTrayState()
        val ambito = rememberCoroutineScope()
        LaunchedEffect(Unit) { Avisos.notificaciones.collect { bandeja.sendNotification(Notification(it.titulo, it.texto)) } }

        // El ícono al lado del reloj: hace falta para mostrar las notificaciones y para volver a abrir la ventana
        if (isTraySupported && (oculta || segundoPlano || avisos.isNotEmpty())) {
            Tray(
                icon = painterResource("icono.png"), state = bandeja, tooltip = "NyAnime",
                onAction = {
                    EnlacesSala.alMostrar?.invoke()
                    Avisos.tomarAvisado()?.let { Desarrollo.ordenes.tryEmit("ficha:$it") }
                },
                menu = {
                    Item(tr("Abrir NyAnime"), onClick = { EnlacesSala.alMostrar?.invoke() })
                    if (avisos.isNotEmpty()) Item(tr("Buscar episodios nuevos"), onClick = { Avisos.revisarAhora() })
                    Separator()
                    Item(tr("Salir"), onClick = ::exitApplication)
                }
            )
        }

        Window(
            onCloseRequest = {
                when {
                    segundoPlano && isTraySupported -> {
                        // Primero se cierra el video: con la ventana oculta, Compose puede dejar de actualizar la pantalla
                        Desarrollo.ordenes.tryEmit("cerrar-video")
                        ambito.launch { delay(400); oculta = true }
                    }
                    Descargas.hayPendientes() -> cerrando = true
                    else -> exitApplication()
                }
            },
            visible = !oculta,
            title = "NyAnime",
            icon = painterResource("icono.png"),
            state = estado,
            onPreviewKeyEvent = { com.duwongsoftware.nyanime.escritorio.ui.AtajosTeclado.atender(it) }
        ) {
            window.minimumSize = Dimension(960, 620)
            LaunchedEffect(Unit) {
                window.addWindowFocusListener(object : java.awt.event.WindowAdapter() {
                    override fun windowGainedFocus(e: java.awt.event.WindowEvent?) = com.duwongsoftware.nyanime.escritorio.nucleo.SincroPC.alVolver()
                })
                Desarrollo.iniciar(window)
                EnlacesSala.alMostrar = {
                    oculta = false
                    if (window.extendedState and java.awt.Frame.ICONIFIED != 0) window.extendedState = java.awt.Frame.NORMAL
                    // Después de que la ventana vuelva a ser visible
                    javax.swing.SwingUtilities.invokeLater { window.isVisible = true; window.toFront() }
                }
                EnlacesSala.pendiente?.let { EnlacesSala.atender(it) }
                EnlacesSala.pendiente = null
            }
            CompositionLocalProvider(LocalVentana provides estado, LocalVentanaAwt provides window) {
                App()
                if (cerrando) com.duwongsoftware.nyanime.escritorio.ui.TemaNyAnime {
                    com.duwongsoftware.nyanime.escritorio.ui.ConfirmarCierre(alCerrar = ::exitApplication, alSeguir = { cerrando = false })
                }
            }
        }
    }
    // Se cerró la ventana: queda mandar por dónde iba el episodio, para seguirlo en el celular
    com.duwongsoftware.nyanime.escritorio.nucleo.SincroPC.alSalir()
    kotlin.system.exitProcess(0)
}
