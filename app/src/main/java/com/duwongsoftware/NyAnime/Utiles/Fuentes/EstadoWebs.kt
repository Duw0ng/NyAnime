package com.duwongsoftware.NyAnime.Utiles.Fuentes

import android.util.Log
import com.duwongsoftware.nyanime.api.DiagnosticoWeb
import com.duwongsoftware.nyanime.api.EstadoWeb
import com.duwongsoftware.nyanime.api.Fuente
import com.duwongsoftware.nyanime.api.VigiaWebs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/** Qué se sabe de cada web. Se prueban cuando algo falla, o desde Ajustes > Extensiones. */
object EstadoWebs {
    private val _estados = MutableStateFlow<Map<String, DiagnosticoWeb>>(emptyMap())
    /** Por id de fuente. */
    val estados: StateFlow<Map<String, DiagnosticoWeb>> = _estados

    private val vigia = VigiaWebs { f, d ->
        Log.i("Webs", "${f.nombre}: ${d.estado} (${d.detalle})")
        _estados.update { it + (f.id to d) }
    }

    /** Averigua en segundo plano qué le pasa a [f]. false si ya se probó hace poco. */
    fun sospecha(f: Fuente, ya: Boolean = false): Boolean = vigia.sospecha(f, ya)

    fun problema(id: String): DiagnosticoWeb? = _estados.value[id]?.takeIf { it.estado != EstadoWeb.ANDA }

    /** "Anda bien", "No responde"… para mostrar al lado de la extensión. */
    fun corto(d: DiagnosticoWeb): String = when (d.estado) {
        EstadoWeb.ANDA -> "Anda bien"
        EstadoWeb.SIN_INTERNET -> "Sin conexión"
        EstadoWeb.NO_RESPONDE -> "No responde"
        EstadoWeb.BLOQUEA -> "No deja entrar a la app"
        EstadoWeb.CAMBIO -> "Cambió la página: hace falta una versión nueva de la extensión"
    }
}
