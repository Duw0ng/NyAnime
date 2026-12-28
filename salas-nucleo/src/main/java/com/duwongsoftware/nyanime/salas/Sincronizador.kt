package com.duwongsoftware.nyanime.salas

import kotlin.math.abs

/** Lo que el sincronizador necesita de la sala (lo cumple [ClienteSala]). */
interface SalaSincronizable {
    val sala: EstadoSala?
    val puedoControlar: Boolean
    /** Minuto en que debería estar el video ahora mismo. */
    fun posicionEsperada(): Long
    fun play(pos: Long): Boolean
    fun pausa(pos: Long): Boolean
    fun irA(pos: Long): Boolean
    fun avisarCarga(cargando: Boolean): Boolean
    fun avisarFin(urlEpisodio: String): Boolean
}

/**
 * Mantiene el reproductor de este equipo al mismo minuto que la sala.
 * Es igual en Android (ExoPlayer) y en PC (VLC): cada uno implementa [Reproductor].
 *
 * Se llama a [revisar] dos veces por segundo desde el hilo de la interfaz. La regla es molestar lo menos posible, porque
 * corregir también cuesta: un salto (y en VLC hasta un cambio de velocidad) hace que el video vuelva a cargar.
 *  - Se decide con la mediana de los últimos segundos, no con una medición suelta: el minuto que informa VLC va a los saltitos.
 *  - Hasta 0,7 s no se hace nada. De ahí a 5 s se alcanza de a poco con la velocidad, en una sola corrección larga.
 *  - Solo se salta si está muy corrido, apuntando más adelante según lo que tardó en cargar el salto anterior, y con pausas
 *    cada vez más largas entre saltos.
 *  - Lo que tarda en cargar por una corrección propia no se avisa a la sala: antes eso frenaba a todos, y al seguir había
 *    que corregir de nuevo, y así sin parar.
 */
class Sincronizador(private val cliente: SalaSincronizable, private val reproductor: Reproductor) {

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

    companion object {
        /** Para anotar qué corrige y por qué (cada app lo manda a su registro). */
        @Volatile var registro: (String) -> Unit = {}

        private const val MUESTRAS = 8
        private const val TOLERANCIA = 700L
        private const val ALCANZADO = 150L
        private const val SALTAR = 5_000L
        private const val PACIENCIA = 3_000L
        private const val PACIENCIA_PROPIA = 9_000L
    }

    internal var reloj: () -> Long = System::currentTimeMillis

    /** Episodio que tiene abierto este equipo (lo pone la interfaz cuando abre un episodio de la sala). */
    @Volatile var episodioCargado: String? = null
        set(valor) {
            if (field != valor) {
                field = valor
                avisadoListo = false; avisadoCargando = false; cargandoDesde = 0
                proximoSalto = 0; saltosSeguidos = 0; esperabaEn = -1
                empezarDeNuevo(0)
            }
        }

    // --- carga
    private var avisadoListo = false
    private var avisadoCargando = false
    private var cargandoDesde = 0L
    private var paciencia = PACIENCIA
    private var ultimaCorreccion = 0L
    private var finAvisado: String? = null

    // --- corrección
    private val muestras = ArrayDeque<Long>()
    /** Hasta acá no se mide: recién arrancó, saltó o cambió la velocidad. */
    private var medirDesde = 0L
    private var velocidadActual = 1f
    private var ultimoSalto = 0L
    private var proximoSalto = 0L
    private var saltosSeguidos = 0
    /** Lo que tarda este equipo en volver a andar después de un salto: se apunta esa distancia más adelante. */
    private var costeSalto = 300L
    private var aprenderSalto = false

    // --- para reconocer si la sala saltó a otro minuto
    private var esperaba = 0L
    private var esperabaEn = -1L
    private var esperabaPausado = true
    private var pausaAcomodada = -1L
    /** Adonde fue el usuario de este equipo: hasta que la sala lo confirme no hay que volver al minuto anterior. */
    private var destinoPropio = -1L
    private var destinoHasta = 0L

    /** true si este equipo está viendo el mismo episodio que la sala. */
    val enSincronia: Boolean get() = cliente.sala?.medio?.urlEpisodio?.let { it == episodioCargado } ?: false

    fun revisar() {
        val sala = cliente.sala ?: return
        val medio = sala.medio ?: return
        if (medio.urlEpisodio != episodioCargado) return
        val ahora = reloj()
        val pausado = sala.rep.pausado
        val dur = reproductor.duracion
        val listo = dur > 0 && !reproductor.cargando
        revisarCarga(listo, ahora)
        val objetivo = cliente.posicionEsperada().coerceIn(0, if (dur > 0) dur else Long.MAX_VALUE)
        if (destinoPropio >= 0) {
            if (abs(objetivo - destinoPropio) > 3_000 && ahora < destinoHasta) return
            destinoPropio = -1
            esperaba = objetivo; esperabaEn = ahora; esperabaPausado = pausado
        }
        val salaSalto = laSalaSalto(objetivo, pausado, ahora)

        if (!listo) {
            muestras.clear()
            // Si está cargando y la sala espera, no se lo pausa: VLC en pausa deja de cargar y no estaría listo nunca
            if (avisadoListo) {
                if (pausado && sala.esperando == null && reproductor.reproduciendo) reproductor.pausa()
                else if (!pausado && !reproductor.reproduciendo) reproductor.play()
                if (salaSalto) saltar(objetivo, ahora, "la sala fue a otro minuto")
            }
            return
        }

        // --- fin del episodio
        if (reproductor.posicion >= dur - 1500 && finAvisado != medio.urlEpisodio) {
            finAvisado = medio.urlEpisodio
            cliente.avisarFin(medio.urlEpisodio)
        }

        val diferencia = reproductor.posicion - objetivo
        if (pausado) {
            if (reproductor.reproduciendo) reproductor.pausa()
            ponerVelocidad(1f, ahora)
            muestras.clear()
            // Con el video en pausa, acomodarse no se nota: se hace una vez por pausa. Si se está esperando a alguien,
            // solo si está lejísimos, para no sumar otra carga a la espera
            if (salaSalto || pausaAcomodada != sala.rep.actualizado) {
                pausaAcomodada = sala.rep.actualizado
                val limite = if (sala.esperando != null && !salaSalto) 2 * SALTAR else TOLERANCIA
                if (abs(diferencia) > limite) saltar(objetivo, ahora, "en pausa")
            }
            return
        }
        if (!reproductor.reproduciendo) {
            reproductor.play()
            empezarDeNuevo(ahora + 1_000)
            if (!salaSalto) return
        }
        if (salaSalto && abs(diferencia) > TOLERANCIA) {
            saltar(objetivo + costeSalto, ahora, "la sala fue a otro minuto")
            return
        }
        if (ahora < medirDesde) return

        muestras.addLast(diferencia)
        if (muestras.size > MUESTRAS) muestras.removeFirst()
        if (muestras.size < MUESTRAS / 2) return
        corregir(muestras.sorted()[muestras.size / 2], objetivo, ahora)
    }

    /** [d]: cuánto va adelantado (o atrasado, si es negativo). */
    private fun corregir(d: Long, objetivo: Long, ahora: Long) {
        if (aprenderSalto) {
            aprenderSalto = false
            costeSalto = (costeSalto - d / 2).coerceIn(0, 5_000)
        }
        if (abs(d) > SALTAR && ahora >= proximoSalto) {
            saltar(objetivo + costeSalto, ahora, "va ${d / 100 / 10.0} s corrido", propio = true)
            return
        }
        val corrigiendo = velocidadActual != 1f
        val haciaDondeVa = if (velocidadActual > 1f) -1 else 1 // acelerando, d es negativo
        when {
            corrigiendo && d * haciaDondeVa < ALCANZADO -> ponerVelocidad(1f, ahora)
            !corrigiendo && abs(d) > TOLERANCIA -> {
                val cuanto = if (abs(d) > 2_000) 0.10f else 0.05f
                ponerVelocidad(if (d > 0) 1f - cuanto else 1f + cuanto, ahora)
                registro("Va ${d / 100 / 10.0} s corrido: velocidad $velocidadActual")
            }
        }
    }

    /** Avisa a la sala cuando este equipo está listo o se le corta la carga. */
    private fun revisarCarga(listo: Boolean, ahora: Long) {
        if (!avisadoListo) {
            if (!listo) return
            avisadoListo = true
            cliente.avisarCarga(false)
            empezarDeNuevo(ahora + 500)
            return
        }
        if (reproductor.cargando) {
            if (cargandoDesde == 0L) {
                cargandoDesde = ahora
                paciencia = if (ahora - ultimaCorreccion < 3_000) PACIENCIA_PROPIA else PACIENCIA
            }
            if (!avisadoCargando && ahora - cargandoDesde > paciencia) {
                avisadoCargando = true
                registro("Se cortó la carga: se avisa a la sala")
                cliente.avisarCarga(true)
            }
        } else if (cargandoDesde != 0L) {
            cargandoDesde = 0L
            medirDesde = maxOf(medirDesde, ahora + 500)
            if (avisadoCargando) {
                avisadoCargando = false
                cliente.avisarCarga(false)
            }
        }
    }

    /** ¿La sala cambió de minuto (alguien adelantó o volvió), en vez de seguir normalmente? */
    private fun laSalaSalto(objetivo: Long, pausado: Boolean, ahora: Long): Boolean {
        val deberia = esperaba + if (esperabaPausado) 0 else ahora - esperabaEn
        val salto = esperabaEn < 0 || abs(objetivo - deberia) > 1_500
        esperaba = objetivo
        esperabaEn = ahora
        esperabaPausado = pausado
        return salto
    }

    private fun empezarDeNuevo(desde: Long) {
        muestras.clear()
        medirDesde = desde
    }

    private fun saltar(ms: Long, ahora: Long, porQue: String, propio: Boolean = false) {
        // Los saltos que pide la sala no cuentan para la espera entre los que se hacen por ir corrido
        saltosSeguidos = if (propio && ahora - ultimoSalto < 60_000) saltosSeguidos + 1 else 0
        proximoSalto = ahora + if (propio) (8_000L shl saltosSeguidos.coerceAtMost(3)).coerceAtMost(60_000) else 4_000
        ultimoSalto = ahora
        ultimaCorreccion = ahora
        aprenderSalto = cliente.sala?.rep?.pausado == false
        ponerVelocidad(1f, ahora)
        registro("Salto a ${ms / 1000} s ($porQue)")
        reproductor.irA(ms.coerceAtLeast(0))
        empezarDeNuevo(ahora + 1_500)
    }

    private fun ponerVelocidad(v: Float, ahora: Long) {
        if (v == velocidadActual) return
        velocidadActual = v
        ultimaCorreccion = ahora
        reproductor.velocidad(v)
        empezarDeNuevo(ahora + 1_500)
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
        reproductor.irA(ms)
        cliente.irA(ms)
        // Se da por hecho el cambio: cuando la sala lo confirme no hay que saltar otra vez
        val ahora = reloj()
        ultimoSalto = ahora
        ultimaCorreccion = ahora
        destinoPropio = ms
        destinoHasta = ahora + 4_000
        saltosSeguidos = 0
        proximoSalto = ahora + 4_000
        aprenderSalto = false
        empezarDeNuevo(ahora + 1_500)
        return true
    }
}
