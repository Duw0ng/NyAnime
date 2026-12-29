package com.duwongsoftware.nyanime.escritorio.ui

import com.duwongsoftware.nyanime.idioma.tr
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.duwongsoftware.nyanime.escritorio.nucleo.ReporteProblema
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.awt.Desktop
import java.net.URI

/** Ajustes → Acerca de → Reportar un problema. */
@Composable
fun BotonReporte() {
    var abierto by remember { mutableStateOf(false) }
    OutlinedButton(onClick = { abierto = true }) { Text(tr("Reportar un problema")) }
    if (abierto) DialogoReporte { abierto = false }
}

@Composable
private fun DialogoReporte(alCerrar: () -> Unit) {
    val alcance = rememberCoroutineScope()
    var problema by remember { mutableStateOf("") }
    var vista by remember { mutableStateOf<String?>(null) }
    var mensaje by remember { mutableStateOf<String?>(null) }

    fun guardar(enGitHub: Boolean) {
        alcance.launch {
            mensaje = try {
                val f = withContext(Dispatchers.IO) { ReporteProblema.guardar(ReporteProblema.armar(problema)) }
                mostrarEnCarpeta(f)
                if (enGitHub) Desktop.getDesktop().browse(URI(ReporteProblema.link(problema)))
                tr("Guardado en Descargas: {0}", f.name)
            } catch (e: Exception) {
                android.util.Log.w("Reporte", "No se pudo guardar el informe", e)
                tr("No se pudo guardar: {0}", e.message)
            }
        }
    }

    AlertDialog(
        onDismissRequest = alCerrar,
        title = { Text(tr("Reportar un problema")) },
        text = {
            Column(Modifier.width(560.dp)) {
                OutlinedTextField(problema, { problema = it }, label = { Text(tr("¿Qué pasó? ¿Qué estabas haciendo?")) }, minLines = 3, maxLines = 5, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(10.dp))
                Text(
                    tr("Se arma un archivo con la versión, tu equipo, el estado de las webs y lo último del registro. No lleva tu nombre de usuario, cuentas, claves ni links, ") +
                        tr("pero puede nombrar algún anime que hayas abierto. No se envía nada solo: lo ves, lo guardás y lo mandás vos."),
                    color = Colores.textoSuave, fontSize = 13.sp
                )
                vista?.let { t ->
                    Spacer(Modifier.height(10.dp))
                    SelectionContainer(Modifier.fillMaxWidth().height(230.dp).clip(RoundedCornerShape(8.dp)).background(Colores.fondo).verticalScroll(rememberScrollState()).padding(10.dp)) {
                        Text(t, fontFamily = FontFamily.Monospace, fontSize = 11.sp, lineHeight = 15.sp)
                    }
                } ?: TextButton(onClick = {
                    alcance.launch { vista = withContext(Dispatchers.IO) { ReporteProblema.armar(problema) }.let { if (it.length > 20_000) it.take(4_000) + "\n\n[…]\n\n" + it.takeLast(16_000) else it } }
                }) { Text(tr("Ver qué se incluye")) }
                mensaje?.let { Text(it, color = Colores.naranja, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp)) }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { guardar(false) }) { Text(tr("Guardar archivo")) }
                Button(onClick = { guardar(true) }) { Text(tr("Reportar en GitHub")) }
            }
        },
        dismissButton = { TextButton(onClick = alCerrar) { Text(tr("Cerrar")) } }
    )
}
