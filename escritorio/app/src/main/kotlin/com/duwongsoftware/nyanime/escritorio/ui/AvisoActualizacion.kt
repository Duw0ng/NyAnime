package com.duwongsoftware.nyanime.escritorio.ui

import com.duwongsoftware.nyanime.idioma.tr
import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.duwongsoftware.nyanime.escritorio.nucleo.Actualizaciones
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.awt.Desktop
import java.net.URI

/** La versión nueva encontrada, si hay (la muestran el cartel y Ajustes). */
object EstadoActualizacion {
    var nueva by mutableStateOf<Actualizaciones.Nueva?>(null)
    var cartelCerrado by mutableStateOf(false)
}

private fun abrirEnNavegador(url: String) {
    runCatching { Desktop.getDesktop().browse(URI(url)) }.onFailure { Log.w("Actualizaciones", "No se pudo abrir el navegador", it) }
}

/** Al abrir la app busca una vez por día, en silencio, y si hay algo nuevo muestra este cartel. */
@Composable
fun AvisoActualizacion(visible: Boolean, modifier: Modifier) {
    LaunchedEffect(Unit) {
        delay(5_000) // primero que cargue el inicio
        try {
            if (!withContext(Dispatchers.IO) { Actualizaciones.tocaBuscar() }) return@LaunchedEffect
            val n = withContext(Dispatchers.IO) { Actualizaciones.buscar() }
            Log.i("Actualizaciones", if (n == null) "Está al día" else "Hay una versión nueva: ${n.version}")
            EstadoActualizacion.nueva = n
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.i("Actualizaciones", "No se pudo buscar: ${e.message ?: e}")
        }
    }
    val n = EstadoActualizacion.nueva ?: return AvisoExtensiones(visible, modifier)
    if (!visible || EstadoActualizacion.cartelCerrado || remember(n) { Actualizaciones.omitida(n.version) }) return
    Column(
        modifier.padding(24.dp).width(420.dp).clip(RoundedCornerShape(14.dp)).background(Colores.superficie2).padding(18.dp)
    ) {
        Text(tr("Hay una versión nueva de NyAnime"), fontWeight = FontWeight.Bold, fontSize = 16.sp)
        Text("${n.actual} → ${n.version}" + if (n.megas > 0) " · ${n.megas} MB" else "", color = Colores.textoSuave, fontSize = 13.sp)
        if (n.notas.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(n.notas, fontSize = 14.sp, maxLines = 6, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Button(onClick = { abrirEnNavegador(n.url); EstadoActualizacion.cartelCerrado = true }) {
                Icon(Icons.Filled.Download, null)
                Spacer(Modifier.width(6.dp))
                Text(tr("Descargar"))
            }
            Spacer(Modifier.width(6.dp))
            TextButton(onClick = { EstadoActualizacion.cartelCerrado = true }) { Text(tr("Después")) }
            TextButton(onClick = { Actualizaciones.omitir(n.version); EstadoActualizacion.cartelCerrado = true }) { Text(tr("Omitir esta versión")) }
        }
    }
}

/** Cartel de extensiones nuevas: se actualizan acá mismo, sin bajar el instalador. */
@Composable
private fun AvisoExtensiones(visible: Boolean, modifier: Modifier) {
    val lista = Actualizaciones.extensiones
    var cerrado by remember(lista) { mutableStateOf(false) }
    var trabajando by remember { mutableStateOf(false) }
    var resultado by remember { mutableStateOf<String?>(null) }
    val alcance = rememberCoroutineScope()
    LaunchedEffect(resultado) { if (resultado != null) { delay(6_000); resultado = null } }
    if (!visible || (resultado == null && (lista.isEmpty() || cerrado))) return
    Column(modifier.padding(24.dp).width(420.dp).clip(RoundedCornerShape(14.dp)).background(Colores.superficie2).padding(18.dp)) {
        resultado?.let { Text(it, fontWeight = FontWeight.SemiBold); return@Column }
        Text(if (lista.size == 1) tr("Hay una versión nueva de {0}", lista[0].nombre) else tr("Hay {0} extensiones para actualizar", lista.size), fontWeight = FontWeight.Bold, fontSize = 16.sp)
        Text(lista.joinToString(" · ") { "${it.nombre} ${it.actual} → ${it.version}" }, color = Colores.textoSuave, fontSize = 13.sp)
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Button(enabled = !trabajando, onClick = {
                trabajando = true
                alcance.launch {
                    resultado = withContext(Dispatchers.IO) { Actualizaciones.actualizarExtensiones() }
                    trabajando = false
                }
            }) { Text(if (trabajando) tr("Actualizando…") else tr("Actualizar")) }
            Spacer(Modifier.width(6.dp))
            TextButton(onClick = { cerrado = true }) { Text(tr("Después")) }
        }
    }
}

/** En Ajustes: buscar ahora y ver el resultado siempre. */
@Composable
fun BuscarActualizaciones() {
    var buscando by remember { mutableStateOf(false) }
    var mensaje by remember { mutableStateOf<String?>(null) }
    val alcance = rememberCoroutineScope()
    val n = EstadoActualizacion.nueva
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedButton(enabled = !buscando, onClick = {
            buscando = true
            mensaje = null
            alcance.launch {
                try {
                    val r = withContext(Dispatchers.IO) { Actualizaciones.buscar() }
                    EstadoActualizacion.nueva = r
                    if (r == null) mensaje = if (Actualizaciones.extensiones.isEmpty()) tr("Tenés la última versión") else tr("La app está al día. Hay extensiones para actualizar")
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    mensaje = tr("No se pudo buscar: {0}", e.message ?: tr("sin conexión"))
                } finally {
                    buscando = false
                }
            }
        }) { Text(if (buscando) tr("Buscando…") else tr("Buscar actualizaciones")) }
        Spacer(Modifier.width(12.dp))
        if (n != null) {
            Button(onClick = { abrirEnNavegador(n.url) }) { Text(tr("Descargar {0}", n.version)) }
            TextButton(onClick = { abrirEnNavegador(Actualizaciones.PAGINA) }) { Text(tr("Ver en GitHub")) }
        } else mensaje?.let { Text(it, color = Colores.textoSuave, fontSize = 14.sp) }
        if (Actualizaciones.extensiones.isNotEmpty()) {
            Spacer(Modifier.width(12.dp))
            Button(enabled = !buscando, onClick = {
                buscando = true
                alcance.launch { mensaje = withContext(Dispatchers.IO) { Actualizaciones.actualizarExtensiones() }; buscando = false }
            }) { Text(tr("Actualizar {0}", Actualizaciones.extensiones.joinToString { it.nombre })) }
        }
    }
}
