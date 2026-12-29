package com.duwongsoftware.nyanime.escritorio.ui

import com.duwongsoftware.nyanime.idioma.trFrase
import com.duwongsoftware.nyanime.idioma.tr
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.duwongsoftware.nyanime.api.EstadoWeb
import com.duwongsoftware.nyanime.api.Fuente
import com.duwongsoftware.nyanime.escritorio.nucleo.Actualizaciones
import com.duwongsoftware.nyanime.escritorio.nucleo.CopiaInicio
import com.duwongsoftware.nyanime.escritorio.nucleo.EstadoWebs
import com.duwongsoftware.nyanime.escritorio.nucleo.Extensiones
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Explica qué le pasa a una web que falló y, si ya hay una extensión arreglada, la ofrece. No muestra nada si anda. */
@Composable
fun AvisoWeb(f: Fuente, modifier: Modifier = Modifier, reintentar: () -> Unit) {
    val d = EstadoWebs.problema(f.id) ?: return
    val alcance = rememberCoroutineScope()
    var trabajando by remember { mutableStateOf(false) }
    val paquete = Extensiones.instaladas.firstOrNull { e -> e.fuentes.any { it.id == f.id } }?.paquete
    val hayNueva = d.estado == EstadoWeb.CAMBIO && Actualizaciones.extensiones.any { it.paquete == paquete }
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Colores.superficie).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Outlined.ErrorOutline, null, tint = Colores.naranja)
        Spacer(Modifier.width(12.dp))
        Text(
            if (hayNueva) tr("{0} cambió su página, y ya hay una versión de la extensión que lo arregla.", f.nombre) else trFrase(d.explicacion(f.nombre)),
            Modifier.weight(1f), color = Colores.textoSuave, fontSize = 14.sp
        )
        if (hayNueva) Button(enabled = !trabajando, onClick = {
            trabajando = true
            alcance.launch { withContext(Dispatchers.IO) { Actualizaciones.actualizarExtensiones() }; trabajando = false; reintentar() }
        }) { Text(if (trabajando) tr("Actualizando…") else tr("Actualizar")) }
        else TextButton(onClick = reintentar) { Text(tr("Reintentar")) }
    }
}

/** El renglón de cada extensión en Ajustes: cómo anda su web y un botón para probarla. */
@Composable
internal fun ProbarWeb(fuentes: List<Fuente>) {
    val f = fuentes.firstOrNull() ?: return
    val d = EstadoWebs.estados[f.id]
    val probando = f.id in EstadoWebs.probando
    if (d != null && !probando) {
        val texto = when (d.estado) {
            EstadoWeb.ANDA -> tr("Anda bien")
            EstadoWeb.SIN_INTERNET -> tr("Sin conexión")
            EstadoWeb.NO_RESPONDE -> tr("No responde")
            EstadoWeb.BLOQUEA -> tr("No deja entrar")
            EstadoWeb.CAMBIO -> tr("Cambió la página")
        }
        Text("$texto · ${CopiaInicio.hace(System.currentTimeMillis() - d.fecha)}", fontSize = 13.sp, color = if (d.estado == EstadoWeb.ANDA) Colores.verde else Colores.naranja)
    }
    TextButton(enabled = !probando, onClick = { EstadoWebs.sospecha(f, ya = true) }) { Text(if (probando) tr("Probando…") else tr("Probar")) }
}
