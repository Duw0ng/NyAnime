package com.duwongsoftware.nyanime.escritorio.ui

import com.duwongsoftware.nyanime.idioma.tr
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.duwongsoftware.nyanime.escritorio.nucleo.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Ayudas del reproductor: "Saltar opening / ending" y "Siguiente episodio en 10…".
 * El reproductor avisa cuándo empieza un episodio ([empezar]), cuándo deja de verse ([parar]) y por dónde va ([revisar]).
 */
class AsistenteReproductor(
    private val alcance: CoroutineScope,
    private val nombreAnime: String,
    private val urlAnime: String,
    private val irA: (Long) -> Unit,
    private val alSiguiente: () -> Unit
) {
    var salto by mutableStateOf<SaltoSugerido?>(null)
        private set
    /** Segundos que faltan para pasar al siguiente (null: no se está contando). */
    var cuenta by mutableStateOf<Int?>(null)
        private set
    /** Texto del botón para marcar el opening a mano (null: no se muestra). */
    var marcar by mutableStateOf<String?>(null)
        private set
    var aviso by mutableStateOf<String?>(null)
        private set
    /** El usuario tocó "Cancelar": este episodio no pasa solo al siguiente. */
    var cancelada = false
        private set

    private var episodio: Int? = null
    private var ronda = 0
    private var pedidos = false
    private var tiempos: TiemposEpisodio.Resultado? = null
    private var opening: Tramo? = null
    private var tipica: Double? = null
    private var openingSaltado = false
    private var marcaInicio: Double? = null
    private var posicion = 0.0
    private var duracion = 0.0
    private var contadoMs = 0L
    private var ultimaVuelta = 0L
    private var quietoHasta = 0L
    private var avisoHasta = 0L

    fun empezar(numero: Int) {
        parar()
        episodio = numero
    }

    fun parar() {
        ronda++
        episodio = null
        pedidos = false; tiempos = null; opening = null; tipica = null
        openingSaltado = false; cancelada = false; marcaInicio = null
        ocultar()
    }

    /** Esconde todo sin olvidar los tiempos (por ejemplo, mientras se ve en la tele). */
    fun ocultar() {
        salto = null; cuenta = null; marcar = null; aviso = null; contadoMs = 0
    }

    /**
     * Se llama varias veces por segundo mientras se ve el episodio.
     * @param enSala en una sala el fin del episodio lo maneja la sala, y no se salta nada solo.
     */
    fun revisar(posicionMs: Long, duracionMs: Long, reproduciendo: Boolean, controles: Boolean, haySiguiente: Boolean, enSala: Boolean) {
        val ep = episodio ?: return
        val ahora = System.currentTimeMillis()
        val paso = (ahora - ultimaVuelta).coerceIn(0, 1000)
        ultimaVuelta = ahora
        if (aviso != null && ahora > avisoHasta) aviso = null
        if (duracionMs <= 0) return
        posicion = posicionMs / 1000.0
        duracion = duracionMs / 1000.0
        if (!pedidos) { pedidos = true; pedirTiempos(ep) }
        if (ahora < quietoHasta) return // recién se saltó: VLC todavía informa el minuto anterior

        val ending = tiempos?.ending
        val cuentaPosible = !enSala && haySiguiente && !cancelada && Ajustes.booleano("auto_siguiente", true)
        val sugerido = ReglasSalto.sugerencia(posicion, duracion, opening, ending, cuentaPosible)
        val dura = tipica
        when {
            sugerido?.esOpening == true && !enSala && !openingSaltado && opening.let { it != null && posicion >= it.inicio } &&
                Ajustes.booleano("auto_saltar_opening", false) -> {
                saltarA(sugerido.hasta)
                avisar(tr("Opening saltado"))
                return
            }
            sugerido != null -> salto = sugerido
            // Sin datos de este episodio, pero ya se marcó el opening en otro: al tocar en cuanto empieza, salta lo que dura
            dura != null && opening == null && tiempos != null && marcaInicio == null && controles && posicion < 600 ->
                salto = SaltoSugerido(tr("Saltar opening ({0} s)", dura.toInt()), -1.0, true)
            else -> salto = null
        }

        marcaInicio?.let { if (posicion < it - 1 || posicion - it > 240) marcaInicio = null }
        marcar = when {
            marcaInicio != null -> tr("Marcar fin del opening")
            tiempos != null && opening == null && controles && posicion < 900 -> tr("Marcar inicio del opening")
            else -> null
        }

        if (cuentaPosible && ReglasSalto.tocaContar(posicion, duracion, ending)) {
            if (reproduciendo) contadoMs += paso // en pausa no cuenta
            val faltan = 10 - (contadoMs / 1000).toInt()
            if (faltan <= 0) pasarAlSiguiente() else cuenta = faltan
        } else {
            cuenta = null
            contadoMs = 0
        }
    }

    private fun pedirTiempos(ep: Int) {
        val r = ronda
        val dur = duracion
        alcance.launch {
            val res = withContext(Dispatchers.IO) { TiemposEpisodio.buscar(nombreAnime, urlAnime, ep, dur) }
            if (r != ronda) return@launch // ya se cambió de episodio
            opening = res.opening
            tipica = TiemposEpisodio.duracionTipica(nombreAnime)
            tiempos = res
        }
    }

    /** Toca el botón de saltar que esté a la vista (también con la tecla S). Devuelve false si no hay ninguno. */
    fun saltar(): Boolean {
        val s = salto ?: return false
        if (s.hasta >= 0) { saltarA(s.hasta); return true }
        val ep = episodio ?: return false
        val dura = tipica ?: return false
        val t = Tramo(posicion, posicion + dura)
        if (t.fin >= duracion) return false
        opening = t
        guardar(ep, t)
        saltarA(t.fin)
        return true
    }

    private fun saltarA(seg: Double) {
        openingSaltado = true
        salto = null
        quietoHasta = System.currentTimeMillis() + 1200
        irA((seg * 1000).toLong())
    }

    fun pasarAlSiguiente() {
        parar()
        alSiguiente()
    }

    fun cancelarCuenta() {
        cancelada = true
        cuenta = null
        contadoMs = 0
    }

    fun tocarMarcar() {
        val ep = episodio ?: return
        val inicio = marcaInicio
        if (inicio == null) {
            marcaInicio = posicion
            avisar(tr("Listo. Tocá de nuevo cuando termine el opening"))
            return
        }
        marcaInicio = null
        val t = Tramo(inicio, posicion)
        if (t.duracion < 20 || t.duracion > 200) {
            avisar(tr("Un opening suele durar entre 20 segundos y 3 minutos. Probá marcarlo de nuevo"))
            return
        }
        opening = t
        guardar(ep, t)
        avisar(tr("Opening guardado para este anime"))
        val mal = tiempos?.malId ?: return
        val dur = duracion
        alcance.launch(Dispatchers.IO) { TiemposEpisodio.enviar(mal, ep, t, dur) }
    }

    private fun guardar(ep: Int, t: Tramo) {
        alcance.launch(Dispatchers.IO) { runCatching { TiemposEpisodio.guardarOpening(nombreAnime, ep, t) } }
    }

    private fun avisar(texto: String) {
        aviso = texto
        avisoHasta = System.currentTimeMillis() + 3500
    }
}

/** Los botones, encima del video. Van fuera de los controles para que no se escondan con ellos. */
@Composable
fun BoxScope.BotonesAsistente(a: AsistenteReproductor, controles: Boolean) {
    val abajo = if (controles) 128.dp else 36.dp
    val oscuro = Color(0xDD20242D)
    Column(Modifier.align(Alignment.BottomEnd).padding(end = 28.dp, bottom = abajo), horizontalAlignment = Alignment.End) {
        val cuenta = a.cuenta
        if (cuenta != null) {
            Column(Modifier.clip(RoundedCornerShape(14.dp)).background(oscuro).padding(18.dp)) {
                Text(tr("Siguiente episodio en {0}…", cuenta), color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(10.dp))
                Row {
                    OutlinedButton(onClick = { a.cancelarCuenta() }) { Text(tr("Cancelar"), color = Color.White) }
                    Spacer(Modifier.width(10.dp))
                    Button(onClick = { a.pasarAlSiguiente() }) { Text(tr("Ver ahora")) }
                }
            }
        }
        a.salto?.let { s ->
            if (cuenta != null) Spacer(Modifier.height(10.dp))
            Button(onClick = { a.saltar() }) {
                Icon(Icons.Filled.FastForward, null)
                Spacer(Modifier.width(8.dp))
                Text(s.texto, fontSize = 15.sp)
            }
        }
    }
    Column(Modifier.align(Alignment.BottomStart).padding(start = 28.dp, bottom = abajo)) {
        a.aviso?.let {
            Text(it, color = Color.White, fontSize = 14.sp,
                modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(oscuro).padding(horizontal = 14.dp, vertical = 8.dp))
            Spacer(Modifier.height(8.dp))
        }
        a.marcar?.let { texto ->
            Button(onClick = { a.tocarMarcar() }, colors = ButtonDefaults.buttonColors(containerColor = oscuro, contentColor = Color.White)) {
                Text(texto, fontSize = 13.sp)
            }
        }
    }
}
