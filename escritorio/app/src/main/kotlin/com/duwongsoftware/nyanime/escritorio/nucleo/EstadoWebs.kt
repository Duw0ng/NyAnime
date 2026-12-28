package com.duwongsoftware.nyanime.escritorio.nucleo

import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.duwongsoftware.nyanime.api.DiagnosticoWeb
import com.duwongsoftware.nyanime.api.EstadoWeb
import com.duwongsoftware.nyanime.api.Fuente
import com.duwongsoftware.nyanime.api.VigiaWebs

/** Qué se sabe de cada web. Se prueban cuando algo falla, o desde Ajustes. */
object EstadoWebs {
    /** Por id de web. */
    var estados by mutableStateOf<Map<String, DiagnosticoWeb>>(emptyMap())
        private set
    var probando by mutableStateOf<Set<String>>(emptySet())
        private set

    private val vigia = VigiaWebs { f, d ->
        Log.i("Webs", "${f.nombre}: ${d.estado} (${d.detalle})")
        synchronized(this) { probando = probando - f.id; estados = estados + (f.id to d) }
        // Si la web cambió, puede que ya haya una extensión arreglada
        if (d.estado == EstadoWeb.CAMBIO) runCatching { Actualizaciones.buscarPorFalla() }
    }

    fun sospecha(f: Fuente, ya: Boolean = false) {
        if (vigia.sospecha(f, ya)) synchronized(this) { probando = probando + f.id }
    }

    /** Ya no tiene el problema que se sabía (se actualizó su extensión, o anduvo). */
    fun olvidar(id: String) = synchronized(this) { if (problema(id) != null) estados = estados - id }

    /** Lo que hay para avisar de una web, o null si anda o no se sabe. */
    fun problema(id: String): DiagnosticoWeb? = estados[id]?.takeIf { it.estado != EstadoWeb.ANDA }
}
