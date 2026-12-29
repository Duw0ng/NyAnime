package com.duwongsoftware.nyanime.escritorio.nucleo

import com.duwongsoftware.nyanime.idioma.tr
import android.util.Log

/**
 * Decodificar con la placa de video (GPU). VLC solo pasa al procesador si la placa no sirve para ese video, pero con algunos
 * drivers puede fallar peor y cerrar la app entera, y eso no se puede atajar. Por eso, mientras arranca un video (o al
 * saltar) se deja una marca en un archivo: si al abrir NyAnime la marca sigue ahí, es que se cerró de golpe, y se apaga.
 *
 * Los AV1 van siempre por procesador (dav1d): con la placa cerraban la app.
 */
object AceleradorVideo {
    const val CLAVE = "gpu_video"
    private const val TAG = "AceleradorVideo"
    private const val MARCA = "gpu-probando.txt"
    private const val MOTIVO = "gpu_motivo"
    private const val FALLOS = "gpu_fallos"
    private const val NOMBRE = "gpu_nombre"
    private const val PELIGRO_MS = 8_000L

    @Volatile private var marcadoHasta = 0L

    val activo: Boolean get() = Ajustes.booleano(CLAVE, true)
    /** Por qué se apagó sola, o null. */
    val motivo: String? get() = Ajustes.texto(MOTIVO)
    /** Con qué decodificó la última vez ("D3D11VA (NVIDIA…)"), o null si nunca la usó. */
    val nombre: String? get() = Ajustes.texto(NOMBRE)

    /** Al abrir la app: ¿la vez pasada se cerró de golpe usando la placa? */
    fun revisarArranque() {
        if (!Datos.archivo(MARCA).exists()) return
        Datos.archivo(MARCA).delete()
        if (activo) apagar(tr("NyAnime se cerró de golpe mientras la usaba"))
    }

    private fun apagar(porQue: String) {
        Log.w(TAG, "Se deja de usar la placa de video: $porQue")
        Ajustes.poner(CLAVE, false)
        Ajustes.poner(MOTIVO, porQue)
    }

    /** El usuario la prendió o la apagó en Ajustes: se empieza de cero. */
    fun reiniciar() {
        Ajustes.poner(MOTIVO, null)
        Ajustes.poner(FALLOS, null)
    }

    /** Empieza algo que podría cerrar la app (abrir un video, saltar). */
    fun marcar(ahora: Long = System.currentTimeMillis()) {
        if (marcadoHasta == 0L) runCatching { Datos.archivo(MARCA).writeText("1") }
        marcadoHasta = ahora + PELIGRO_MS
    }

    /** Se llama seguido mientras se ve el video: pasado el momento de riesgo, borra la marca. */
    fun revisar(ahora: Long = System.currentTimeMillis()) { if (marcadoHasta != 0L && ahora > marcadoHasta) borrarMarca() }

    fun borrarMarca() {
        marcadoHasta = 0L
        Datos.archivo(MARCA).delete()
    }

    /** Un video que con la placa falló anduvo con el procesador. Puede ser casualidad (la web), así que se apaga recién a la tercera. */
    fun falloLaPlaca() {
        val n = Ajustes.numero(FALLOS) + 1
        Ajustes.poner(FALLOS, n)
        if (n >= 3 && activo) apagar(tr("varios videos fallaron con ella y anduvieron con el procesador"))
    }

    /** VLC avisa con qué está decodificando. */
    fun atenderRegistro(mensaje: String) {
        val n = Regex("Using (.+) for hardware decoding").find(mensaje)?.groupValues?.get(1)?.trim() ?: return
        Log.i(TAG, "Decodificando con la placa de video: $n")
        if (n != nombre) Ajustes.poner(NOMBRE, n)
    }
}
