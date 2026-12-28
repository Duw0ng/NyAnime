package com.duwongsoftware.nyanime.escritorio.nucleo

import android.util.Log
import com.sun.jna.Memory
import com.sun.jna.NativeLibrary
import com.sun.jna.Pointer
import kotlin.concurrent.thread

/**
 * Teclas multimedia del teclado (y de los auriculares que las mandan como teclas): pausa, siguiente, anterior y detener.
 * Se le piden a Windows con RegisterHotKey, así funcionan aunque NyAnime no sea la ventana activa. Mientras están pedidas
 * no les llegan a otros programas: por eso se piden solo con el reproductor abierto.
 */
object TeclasMultimedia {
    enum class Tecla(internal val codigo: Int) { PAUSA(0xB3), SIGUIENTE(0xB0), ANTERIOR(0xB1), DETENER(0xB2) }

    private const val TAG = "TeclasMultimedia"
    private const val WM_HOTKEY = 0x0312
    private const val WM_QUIT = 0x0012
    private const val SIN_REPETIR = 0x4000

    /** [alTocar] se llama desde otro hilo. Hay que cerrar lo que devuelve cuando ya no hacen falta. */
    fun escuchar(alTocar: (Tecla) -> Unit): AutoCloseable = Escucha(alTocar)

    private class Escucha(private val alTocar: (Tecla) -> Unit) : AutoCloseable {
        @Volatile private var cerrado = false
        @Volatile private var hilo = 0

        init {
            if (System.getProperty("os.name").orEmpty().startsWith("Windows")) thread(isDaemon = true, name = "teclas-multimedia") {
                try { atender() } catch (e: Throwable) { Log.w(TAG, "No se pudieron usar las teclas multimedia", e) }
            }
        }

        private fun atender() {
            val user32 = NativeLibrary.getInstance("user32")
            val registrar = user32.getFunction("RegisterHotKey")
            val soltar = user32.getFunction("UnregisterHotKey")
            val esperar = user32.getFunction("GetMessageW")
            // Los avisos llegan al hilo que pidió las teclas
            val pedidas = ArrayList<Tecla>()
            try {
                var intentos = 0
                // Si se acaba de cambiar de reproductor, el anterior puede tardar un instante en soltarlas
                while (!cerrado && pedidas.size < Tecla.entries.size && intentos++ < 10) {
                    if (intentos > 1) Thread.sleep(200)
                    for (t in Tecla.entries) {
                        if (t !in pedidas && registrar.invokeInt(arrayOf<Any?>(Pointer.NULL, t.ordinal + 1, SIN_REPETIR, t.codigo)) != 0) pedidas += t
                    }
                }
                val faltan = Tecla.entries - pedidas.toSet()
                if (faltan.isNotEmpty() && !cerrado) Log.w(TAG, "Las está usando otro programa: $faltan")
                if (pedidas.isEmpty()) return
                hilo = NativeLibrary.getInstance("kernel32").getFunction("GetCurrentThreadId").invokeInt(emptyArray<Any?>())
                val mensaje = Memory(64) // MSG en 64 bits: ventana (8), mensaje (4 + 4), wParam (8)...
                while (!cerrado && esperar.invokeInt(arrayOf<Any?>(mensaje, Pointer.NULL, 0, 0)) > 0) {
                    if (mensaje.getInt(8) != WM_HOTKEY) continue
                    val tecla = Tecla.entries.getOrNull(mensaje.getLong(16).toInt() - 1) ?: continue
                    runCatching { alTocar(tecla) }
                }
            } finally {
                pedidas.forEach { soltar.invokeInt(arrayOf<Any?>(Pointer.NULL, it.ordinal + 1)) }
            }
        }

        override fun close() {
            cerrado = true
            val h = hilo
            // Despierta al hilo, que está esperando un mensaje
            if (h != 0) runCatching { NativeLibrary.getInstance("user32").getFunction("PostThreadMessageW").invokeInt(arrayOf<Any?>(h, WM_QUIT, Pointer.NULL, Pointer.NULL)) }
        }
    }
}
