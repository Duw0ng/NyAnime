package com.duwongsoftware.nyanime.salas

/**
 * Mantiene el reproductor de este equipo al mismo minuto que la sala.
 * Es igual en Android (ExoPlayer) y en PC (VLC): cada uno implementa [Reproductor].
 *
 * Se llama a [revisar] dos veces por segundo desde el hilo de la interfaz. Si el video está
 * muy corrido salta al minuto correcto; si está apenas corrido lo alcanza acelerando o frenando un poquito
 * (así no se nota). También avisa a la sala cuando a este equipo se le traba la carga.
 */
class Sincronizador(private val cliente: ClienteSala, private val reproductor: Reproductor) {

    interface Reproductor {
        /** Minuto actual (ms). */
        val posicion: Long
        /** Duración (ms), 0 si todavía no se sabe. */
        val duracion: Long
        val reproduciendo: Boolean
        /** true mientras está bajando/cargando (buffering) o abriendo el video. */
        val cargando: Boolean
        fun play()
        fun pausa()
        fun irA(ms: Long)
        /** Velocidad de reproducción (1.0 normal). Si el reproductor no la soporta, no hace nada. */
        fun velocidad(v: Float) {}
    }

    /** Episodio que tiene abierto este equipo (lo pone la interfaz cuando abre un episodio de la sala). */
    @Volatile var episodioCargado: String? = null
        set(valor) {
            if (field != valor) { field = valor; avisadoListo = false; ultimoSalto = 0 }
        }

    private var avisadoListo = false
    private var cargandoDesde = 0L
    private var avisadoCargando = false
    private var ultimoSalto = 0L
    private var velocidadActual = 1f
    private var finAvisado: String? = null

    /** true si este equipo está viendo el mismo episodio que la sala. */
    val enSincronia: Boolean get() = cliente.sala?.medio?.urlEpisodio?.let { it == episodioCargado } ?: false

    fun revisar() {
        val sala = cliente.sala ?: return
        val medio = sala.medio ?: return
        if (medio.urlEpisodio != episodioCargado) return
        val ahora = System.currentTimeMillis()

        // --- carga: avisar que ya está listo / que se trabó
        val listo = reproductor.duracion > 0 && !reproductor.cargando
        if (listo && !avisadoListo) {
            avisadoListo = true
            avisadoCargando = false
            cliente.avisarCarga(false)
        }
        if (avisadoListo) {
            if (reproductor.cargando) {
                if (cargandoDesde == 0L) cargandoDesde = ahora
                // Solo si se traba un rato (un parpadeo de carga no frena a todos)
                if (!avisadoCargando && ahora - cargandoDesde > 1500) {
                    avisadoCargando = true
                    cliente.avisarCarga(true)
                }
            } else {
                cargandoDesde = 0L
                if (avisadoCargando) {
                    avisadoCargando = false
                    cliente.avisarCarga(false)
                }
            }
        }
        if (!listo) return

        // --- fin del episodio
        val dur = reproductor.duracion
        if (dur > 0 && reproductor.posicion >= dur - 1500 && finAvisado != medio.urlEpisodio) {
            finAvisado = medio.urlEpisodio
            cliente.avisarFin(medio.urlEpisodio)
        }

        // --- minuto y play/pausa
        val objetivo = cliente.posicionEsperada().coerceIn(0, if (dur > 0) dur else Long.MAX_VALUE)
        val diferencia = reproductor.posicion - objetivo
        val recienSalto = ahora - ultimoSalto < 2500
        if (sala.rep.pausado) {
            if (reproductor.reproduciendo) reproductor.pausa()
            if (!recienSalto && kotlin.math.abs(diferencia) > 1000) saltar(objetivo, ahora)
            ponerVelocidad(1f)
            return
        }
        if (!reproductor.reproduciendo) reproductor.play()
        if (recienSalto) return
        when {
            kotlin.math.abs(diferencia) > 2500 -> saltar(objetivo + 250, ahora)
            diferencia > 400 -> ponerVelocidad(0.95f)
            diferencia < -400 -> ponerVelocidad(1.05f)
            kotlin.math.abs(diferencia) < 150 -> ponerVelocidad(1f)
        }
    }

    private fun saltar(ms: Long, ahora: Long) {
        ultimoSalto = ahora
        ponerVelocidad(1f)
        reproductor.irA(ms.coerceAtLeast(0))
    }

    private fun ponerVelocidad(v: Float) {
        if (v == velocidadActual) return
        velocidadActual = v
        reproductor.velocidad(v)
    }

    // ---------------------------------------------------------------- lo que hace el usuario

    /** El usuario tocó play/pausa. Devuelve false si no tiene permiso (la interfaz lo avisa). */
    fun usuarioAlternarPausa(): Boolean {
        if (!cliente.puedoControlar) return false
        val pos = reproductor.posicion
        if (cliente.sala?.rep?.pausado != false) cliente.play(pos) else cliente.pausa(pos)
        return true
    }

    fun usuarioIrA(ms: Long): Boolean {
        if (!cliente.puedoControlar) return false
        ultimoSalto = System.currentTimeMillis()
        reproductor.irA(ms)
        cliente.irA(ms)
        return true
    }
}
