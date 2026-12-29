package com.duwongsoftware.nyanime.escritorio.ui

import com.duwongsoftware.nyanime.idioma.tr
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeDown
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.duwongsoftware.nyanime.escritorio.nucleo.Ajustes
import com.duwongsoftware.nyanime.escritorio.transmision.BuscadorTelevisores
import com.duwongsoftware.nyanime.escritorio.transmision.SesionTransmision
import com.duwongsoftware.nyanime.escritorio.transmision.Televisor
import com.duwongsoftware.nyanime.escritorio.transmision.TipoTV
import com.duwongsoftware.nyanime.escritorio.transmision.VideoParaTV
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import javax.swing.SwingUtilities

/** Estado de la transmisión para la interfaz: se actualiza solo cuando la sesión cambia. */
object EstadoTransmision {
    var version by mutableStateOf(0)
        private set

    /** Las acciones con la tele siguen aunque se cierre la ventana de transmitir (ej. el emparejado del LG). */
    val alcance = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main)

    init {
        SesionTransmision.escuchar { SwingUtilities.invokeLater { version++ } }
    }

    fun refrescar() { version++ }
}

/**
 * "Transmitir a la TV": busca teles en la red (DLNA, LG webOS y Chromecast / Google TV), manda el video y después
 * hace de control remoto. Si ya hay una transmisión y no se pasa [video], abre directo el control.
 *
 * @param alEmpezar se llama cuando la tele ya está reproduciendo (para pausar el video en la PC).
 */
@Composable
fun DialogoTransmitir(video: VideoParaTV?, alCerrar: () -> Unit, alEmpezar: () -> Unit = {}) {
    @Suppress("UNUSED_VARIABLE") val v = EstadoTransmision.version
    var buscarOtra by remember { mutableStateOf(false) }
    val mostrarControl = SesionTransmision.activa && !buscarOtra

    Dialog(onDismissRequest = alCerrar, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            shape = RoundedCornerShape(16.dp), color = Colores.superficie,
            modifier = Modifier.width(520.dp).heightIn(max = 640.dp)
        ) {
            Column(Modifier.padding(24.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Cast, null, tint = Colores.naranja)
                    Spacer(Modifier.width(10.dp))
                    Text(tr("Transmitir a la TV"), fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    IconButton(onClick = alCerrar) { Icon(Icons.Filled.Close, tr("Cerrar")) }
                }
                val titulo = if (mostrarControl) SesionTransmision.video?.titulo else video?.titulo
                if (!titulo.isNullOrBlank()) {
                    Text(titulo, color = Colores.textoSuave, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.height(16.dp))
                if (mostrarControl) {
                    ControlRemoto(puedeOtra = video != null, alOtraTele = { buscarOtra = true }, alCerrar = alCerrar)
                } else {
                    BuscarTeles(video, alListo = { buscarOtra = false; alEmpezar() })
                }
            }
        }
    }
}

@Composable
private fun BuscarTeles(video: VideoParaTV?, alListo: () -> Unit) {
    val teles = remember { mutableStateListOf<Televisor>() }
    var buscando by remember { mutableStateOf(false) }
    var ronda by remember { mutableStateOf(0) }
    var mensaje by remember { mutableStateOf(SesionTransmision.ultimoError) }
    var conectando by remember { mutableStateOf<Televisor?>(null) }
    var convertir by remember { mutableStateOf(Ajustes.booleano("convertir_tv", false)) }
    var ip by remember { mutableStateOf(Ajustes.texto("ultima_ip_webos").orEmpty()) }
    val alcance = rememberCoroutineScope()

    LaunchedEffect(ronda) {
        buscando = true
        // Abrir ya el servidor local hace que Windows pregunte una sola vez si NyAnime puede usar la red;
        // sin ese permiso el Firewall también bloquea las respuestas de las teles a la búsqueda
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching { com.duwongsoftware.nyanime.escritorio.transmision.ServidorTransmision.iniciar() }
        }
        BuscadorTelevisores.buscar(6000) { tv ->
            SwingUtilities.invokeLater { if (teles.none { it.clave == tv.clave }) teles.add(tv) }
        }
        buscando = false
    }

    fun transmitir(tv: Televisor) {
        val v = video ?: run { mensaje = tr("Abrí un episodio para mandarlo a la tele"); return }
        conectando = tv
        mensaje = if (convertir) tr("Preparando el video convertido para {0}…", tv.nombre) else tr("Conectando con {0}…", tv.nombre)
        EstadoTransmision.alcance.launch {
            try {
                SesionTransmision.empezar(tv, v) {
                    SwingUtilities.invokeLater { mensaje = tr("Mirá la tele: aceptá el aviso de NyAnime que apareció en pantalla.") }
                }
                if (tv.tipo == TipoTV.WEBOS) Ajustes.poner("ultima_ip_webos", tv.ip)
                SesionTransmision.registrarVisto(v)
                mensaje = null
                EstadoTransmision.refrescar()
                alListo()
            } catch (e: Exception) {
                runCatching { SesionTransmision.detener() }
                mensaje = tr("No se pudo: {0}", e.message ?: tr("error desconocido"))
            } finally {
                conectando = null
            }
        }
    }

    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (buscando) tr("Buscando televisores y Chromecast en tu red…") else if (teles.isEmpty()) tr("No se encontró ninguna tele.") else tr("Elegí un televisor:"),
                modifier = Modifier.weight(1f), color = Colores.texto
            )
            if (buscando) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            else TextButton(onClick = { teles.clear(); ronda++ }) { Text(tr("Buscar de nuevo")) }
        }
        Spacer(Modifier.height(8.dp))
        Column(Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState())) {
            teles.forEach { tv ->
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(RoundedCornerShape(10.dp))
                        .background(Colores.superficie2)
                        .clickable(enabled = conectando == null) { transmitir(tv) }
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(if (tv.tipo == TipoTV.CHROMECAST) Icons.Filled.Cast else Icons.Filled.Tv, null, tint = Colores.naranja)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(tv.nombre, fontWeight = FontWeight.Medium)
                        Text(listOf(tv.tipo.etiqueta, tv.modelo, tv.ip).filter { it.isNotBlank() }.joinToString(" · "),
                            color = Colores.textoSuave, fontSize = 12.sp)
                    }
                    if (conectando == tv) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                }
            }
        }
        mensaje?.let {
            Spacer(Modifier.height(10.dp))
            Text(it, color = Colores.naranja, fontSize = 14.sp)
        }
        Spacer(Modifier.height(16.dp))
        HorizontalDivider(color = Colores.borde)
        Spacer(Modifier.height(12.dp))
        Text(tr("¿Tenés un LG que no aparece? Poné su IP (la ves en la tele en Configuración → Red)."),
            color = Colores.textoSuave, fontSize = 13.sp)
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(ip, { ip = it.trim() }, placeholder = { Text("192.168.0.25") }, singleLine = true,
                modifier = Modifier.weight(1f))
            Spacer(Modifier.width(10.dp))
            Button(
                onClick = {
                    if (Regex("""\d{1,3}(\.\d{1,3}){3}""").matches(ip)) transmitir(Televisor("LG webOS ($ip)", ip, TipoTV.WEBOS))
                    else mensaje = tr("Esa IP no parece válida")
                },
                enabled = conectando == null
            ) { Text(tr("Conectar")) }
        }
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Switch(convertir, { convertir = it; Ajustes.poner("convertir_tv", it) })
            Spacer(Modifier.width(10.dp))
            Column {
                Text(tr("Convertir siempre el video para la tele"), fontSize = 14.sp)
                Text(tr("Si la tele dice \"códec no compatible\". Usa VLC y la PC trabaja más. Los videos AV1/HEVC se convierten solos."),
                    color = Colores.textoSuave, fontSize = 12.sp)
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(tr("Si Windows pregunta si NyAnime puede usar la red, aceptá en \"Redes privadas\": la tele le pide el video a la PC."),
            color = Colores.textoSuave, fontSize = 12.sp)
    }
}

@Composable
private fun ControlRemoto(puedeOtra: Boolean, alOtraTele: () -> Unit, alCerrar: () -> Unit) {
    val alcance = rememberCoroutineScope()
    var posicion by remember { mutableStateOf<Pair<Long, Long>?>(null) }
    var arrastrando by remember { mutableStateOf<Float?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val tv = SesionTransmision.tv

    LaunchedEffect(Unit) {
        while (isActive) {
            if (arrastrando == null && SesionTransmision.permiteBuscar) posicion = SesionTransmision.posicion()
            delay(1000)
        }
    }

    fun accion(trabajo: suspend () -> Unit) {
        alcance.launch {
            try { trabajo(); error = null } catch (e: Exception) { error = tr("La tele no respondió: {0}", e.message) }
            EstadoTransmision.refrescar()
        }
    }

    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("En ${tv?.nombre ?: tr("la tele")}", fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
        Text(SesionTransmision.aviso ?: if (SesionTransmision.enPausa) tr("En pausa") else tr("Reproduciendo"),
            color = Colores.textoSuave, fontSize = 13.sp)
        Spacer(Modifier.height(14.dp))

        val (pos, dur) = posicion ?: (0L to 0L)
        if (SesionTransmision.permiteBuscar && dur > 0) {
            Slider(
                value = arrastrando ?: (pos.toFloat() / dur).coerceIn(0f, 1f),
                onValueChange = { arrastrando = it },
                onValueChangeFinished = {
                    val destino = ((arrastrando ?: 0f) * dur).toLong()
                    arrastrando = null
                    accion { SesionTransmision.irA(destino) }
                },
                colors = SliderDefaults.colors(thumbColor = Colores.naranja, activeTrackColor = Colores.naranja)
            )
            Row(Modifier.fillMaxWidth()) {
                Text(tiempoTexto(((arrastrando?.times(dur))?.toLong()) ?: pos), fontSize = 12.sp, color = Colores.textoSuave)
                Spacer(Modifier.weight(1f))
                Text(tiempoTexto(dur), fontSize = 12.sp, color = Colores.textoSuave)
            }
        } else if (tv?.tipo == TipoTV.WEBOS) {
            Text(tr("En los LG webOS se adelanta con el control de la tele."), color = Colores.textoSuave, fontSize = 12.sp)
        }
        Spacer(Modifier.height(8.dp))

        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { accion { SesionTransmision.volumen(false) } }) { Icon(Icons.AutoMirrored.Filled.VolumeDown, tr("Bajar volumen")) }
            if (SesionTransmision.permiteBuscar) IconButton(onClick = { accion { SesionTransmision.mover(-10_000) } }) { Icon(Icons.Filled.Replay10, "-10 s") }
            FilledIconButton(onClick = { accion { SesionTransmision.alternarPausa() } }, modifier = Modifier.size(56.dp)) {
                Icon(if (SesionTransmision.enPausa) Icons.Filled.PlayArrow else Icons.Filled.Pause, tr("Pausa"), Modifier.size(32.dp))
            }
            if (SesionTransmision.permiteBuscar) IconButton(onClick = { accion { SesionTransmision.mover(30_000) } }) { Icon(Icons.Filled.Forward30, "+30 s") }
            IconButton(onClick = { accion { SesionTransmision.volumen(true) } }) { Icon(Icons.AutoMirrored.Filled.VolumeUp, tr("Subir volumen")) }
        }
        Spacer(Modifier.height(12.dp))
        val sig = SesionTransmision.siguienteEpisodio
        if (sig != null) {
            OutlinedButton(onClick = { accion { SesionTransmision.siguiente() } }) {
                Icon(Icons.Filled.SkipNext, null); Spacer(Modifier.width(6.dp)); Text(tr("Episodio {0}", sig.numero))
            }
            Spacer(Modifier.height(8.dp))
        }
        var auto by remember { mutableStateOf(Ajustes.booleano("auto_siguiente", true)) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Switch(auto, { auto = it; Ajustes.poner("auto_siguiente", it) })
            Spacer(Modifier.width(8.dp))
            Text(tr("Pasar solo al siguiente episodio"), fontSize = 14.sp)
        }
        error?.let { Spacer(Modifier.height(8.dp)); Text(it, color = Colores.rojo, fontSize = 13.sp) }
        Spacer(Modifier.height(16.dp))
        Row {
            if (puedeOtra) { TextButton(onClick = alOtraTele) { Text(tr("Otra tele")) }; Spacer(Modifier.width(8.dp)) }
            Button(
                onClick = { accion { SesionTransmision.detener() }; alCerrar() },
                colors = ButtonDefaults.buttonColors(containerColor = Colores.rojo)
            ) { Icon(Icons.Filled.Stop, null); Spacer(Modifier.width(6.dp)); Text(tr("Dejar de transmitir")) }
        }
    }
}

private fun tiempoTexto(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, (s % 3600) / 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}
