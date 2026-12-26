package com.duwongsoftware.nyanime.escritorio

import android.util.Log
import androidx.compose.ui.awt.ComposeWindow
import kotlinx.coroutines.flow.MutableSharedFlow
import java.awt.Frame
import java.awt.Robot
import java.awt.event.InputEvent
import java.awt.event.KeyEvent
import java.io.File
import javax.imageio.ImageIO
import javax.swing.SwingUtilities
import kotlin.concurrent.thread

/**
 * Modo desarrollo (solo cuando se abre con abrir.bat / gradlew run): para probar la app sin tocarla.
 *
 * Se escribe un archivo dev.pedir en la carpeta del proyecto con una orden por línea:
 *   nav:inicio | nav:explorar | nav:biblioteca | nav:ajustes | nav:atras
 *   ficha:<url del anime>
 *   click:x,y            (dentro de la ventana)
 *   escribir:texto        (teclea en lo que tenga el foco)
 *   tecla:enter|esc|espacio|izquierda|derecha
 *   esperar:milisegundos
 *   captura[:nombre]     (guarda nombre.png, por defecto captura.png)
 *   salir                (cierra la app)
 *   reiniciar            (cierra, vuelve a compilar y abre)
 * La app lo lee, lo ejecuta, lo borra y anota lo que hizo en dev.log.
 */
object Desarrollo {
    val carpeta: File? = System.getProperty("nyanime.dev")?.let { File(it) }?.takeIf { it.isDirectory }

    /** Órdenes de navegación para la interfaz. */
    val ordenes = MutableSharedFlow<String>(extraBufferCapacity = 16)

    fun iniciar(ventana: ComposeWindow) {
        val dir = carpeta ?: return
        Log.i("Desarrollo", "Modo desarrollo activo en $dir")
        com.duwongsoftware.nyanime.escritorio.nucleo.ProxyVideo.detallado = true
        thread(isDaemon = true, name = "desarrollo") {
            val pedido = File(dir, "dev.pedir")
            val log = File(dir, "dev.log")
            while (true) {
                Thread.sleep(700)
                if (!pedido.exists()) continue
                val lineas = runCatching { pedido.readLines() }.getOrDefault(emptyList())
                pedido.delete()
                for (l in lineas.map { it.trim() }.filter { it.isNotEmpty() }) {
                    val resultado = runCatching { ejecutar(l, ventana, dir) }
                    log.appendText("$l -> ${resultado.exceptionOrNull()?.let { "ERROR $it" } ?: "ok"}\n")
                }
                log.appendText("--- listo\n")
            }
        }
    }

    private fun alFrente(v: ComposeWindow) {
        SwingUtilities.invokeAndWait {
            if (v.extendedState and Frame.ICONIFIED != 0) v.extendedState = v.extendedState and Frame.ICONIFIED.inv()
            // La ventana de pantalla completa ya tapa todo: no hace falta ponerla encima
            if (v !== com.duwongsoftware.nyanime.escritorio.ui.PantallaCompleta.ventana) v.isAlwaysOnTop = true
            v.toFront()
        }
        Thread.sleep(400)
    }

    /**
     * Windows no deja que una app en segundo plano se ponga adelante sola: para que las teclas le lleguen,
     * se hace click en la barra de título (no toca nada de la app). La de pantalla completa ya está activa.
     */
    private fun activar(v: ComposeWindow, robot: Robot) {
        alFrente(v)
        if (v === com.duwongsoftware.nyanime.escritorio.ui.PantallaCompleta.ventana) return
        robot.mouseMove(v.x + v.width / 2, v.y + 12)
        robot.mousePress(InputEvent.BUTTON1_DOWN_MASK)
        robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK)
        Thread.sleep(300)
    }

    private fun ejecutar(orden: String, principal: ComposeWindow, dir: File) {
        // Si el video está en pantalla completa, las órdenes van a esa ventana
        val v = com.duwongsoftware.nyanime.escritorio.ui.PantallaCompleta.ventana ?: principal
        val tipo = orden.substringBefore(':')
        val valor = orden.substringAfter(':', "")
        val robot by lazy { Robot() }
        when (tipo) {
            "nav", "ficha" -> ordenes.tryEmit(orden)
            "esperar" -> Thread.sleep(valor.toLong())
            "click" -> {
                alFrente(v)
                val (x, y) = valor.split(',').map { it.trim().toInt() }
                robot.mouseMove(v.x + x, v.y + y)
                robot.mousePress(InputEvent.BUTTON1_DOWN_MASK)
                robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK)
            }
            "mover" -> {
                alFrente(v)
                val (x, y) = valor.split(',').map { it.trim().toInt() }
                robot.mouseMove(v.x + x, v.y + y)
            }
            "escribir" -> {
                activar(v, robot)
                val portapapeles = java.awt.Toolkit.getDefaultToolkit().systemClipboard
                portapapeles.setContents(java.awt.datatransfer.StringSelection(valor), null)
                robot.keyPress(KeyEvent.VK_CONTROL); robot.keyPress(KeyEvent.VK_V)
                robot.keyRelease(KeyEvent.VK_V); robot.keyRelease(KeyEvent.VK_CONTROL)
            }
            "tecla" -> {
                activar(v, robot)
                val codigo = when (valor) {
                    "enter" -> KeyEvent.VK_ENTER; "esc" -> KeyEvent.VK_ESCAPE; "espacio" -> KeyEvent.VK_SPACE
                    "izquierda" -> KeyEvent.VK_LEFT; "derecha" -> KeyEvent.VK_RIGHT; "f" -> KeyEvent.VK_F
                    else -> error("tecla desconocida")
                }
                robot.keyPress(codigo); robot.keyRelease(codigo)
            }
            "captura" -> {
                alFrente(v)
                // Solo la parte visible (en pantalla completa la barra de título queda afuera)
                val img = robot.createScreenCapture(v.bounds.intersection(v.graphicsConfiguration.bounds))
                ImageIO.write(img, "png", File(dir, (valor.ifBlank { "captura" }) + ".png"))
            }
            "salir" -> kotlin.system.exitProcess(0)
            // Vuelve a compilar y abrir la app (para probar cambios sin tocar la PC)
            "reiniciar" -> {
                ProcessBuilder("cmd", "/c", "start", "\"NyAnime\"", "/min", "abrir.bat").directory(dir).start()
                Thread.sleep(800)
                kotlin.system.exitProcess(0)
            }
            "soltar" -> SwingUtilities.invokeAndWait { principal.isAlwaysOnTop = false }
            else -> error("orden desconocida")
        }
    }
}
