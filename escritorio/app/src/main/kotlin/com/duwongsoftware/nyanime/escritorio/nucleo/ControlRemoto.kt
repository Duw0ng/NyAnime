package com.duwongsoftware.nyanime.escritorio.nucleo

import android.util.Log
import com.duwongsoftware.nyanime.remoto.Aparato
import com.duwongsoftware.nyanime.remoto.ServidorRemoto
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlin.concurrent.thread

/** El celular como control remoto (ver Remoto.kt, en salas-nucleo). Viene apagado y solo obedece a los celulares vinculados. */
object ControlRemoto {
    const val CLAVE = "control_remoto"

    /** El reproductor abierto, si hay. */
    @Volatile var aparato: Aparato? = null

    private val _cambios = MutableStateFlow(0)
    val cambios: StateFlow<Int> = _cambios

    val servidor: ServidorRemoto by lazy {
        ServidorRemoto(Datos.archivo("control_remoto.json"), System.getenv("COMPUTERNAME")?.ifBlank { null } ?: "PC") { aparato }.also { it.alCambiar = { _cambios.value++ } }
    }

    /** Lo prende o lo apaga según la opción. */
    fun actualizar() {
        thread(isDaemon = true, name = "control-remoto") {
            synchronized(this) {
                runCatching { if (Ajustes.booleano(CLAVE, false)) servidor.iniciar() else if (_iniciado) servidor.detener() }
                    .onSuccess { _iniciado = Ajustes.booleano(CLAVE, false) }.onFailure { Log.w("ControlRemoto", "No se pudo prender", it) }
            }
        }
    }
    private var _iniciado = false
}
