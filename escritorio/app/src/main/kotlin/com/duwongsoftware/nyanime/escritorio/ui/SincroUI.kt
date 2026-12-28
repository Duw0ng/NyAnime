package com.duwongsoftware.nyanime.escritorio.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.duwongsoftware.nyanime.escritorio.nucleo.SincroPC
import com.duwongsoftware.nyanime.sincro.ErrorSincro
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Sección de Ajustes: vincular el celular con la PC. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AjustesSincro() {
    val estado by SincroPC.estado.collectAsState()
    val alcance = rememberCoroutineScope()
    var ocupado by remember { mutableStateOf(false) }
    var codigo by remember { mutableStateOf<String?>(null) }
    var escribir by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var borrar by remember { mutableStateOf(false) }

    fun hacer(tarea: () -> Unit) {
        ocupado = true
        error = null
        alcance.launch {
            try {
                withContext(Dispatchers.IO) { tarea() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.w("Sincro", "Falló la vinculación", e)
                error = if (e is ErrorSincro) e.message else "Algo salió mal. Probá de nuevo"
            } finally {
                ocupado = false
                SincroPC.actualizar(SincroPC.estado.value.error)
                SincroPC.pedir()
            }
        }
    }

    Text("Lo que mirás en un equipo sigue en el otro: historial con el minuto, episodios vistos, favoritos y avisos. " +
        "Viaja cifrado: ni el servidor lo puede leer.", color = Colores.textoSuave, fontSize = 13.sp, modifier = Modifier.padding(bottom = 10.dp))
    if (estado.vinculado) {
        val cuando = if (estado.ultima > 0) "Última vez: " + SimpleDateFormat("d/M HH:mm", Locale.ROOT).format(Date(estado.ultima)) else "Todavía no se sincronizó"
        Text(if (estado.trabajando) "Sincronizando…" else "Activada. $cuando", fontSize = 15.sp)
        estado.error?.let { Text(it, color = Colores.rojo, fontSize = 13.sp) }
        Spacer(Modifier.height(8.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(enabled = !estado.trabajando && !ocupado, onClick = { SincroPC.pedir() }) { Text("Sincronizar ahora") }
            OutlinedButton(enabled = !ocupado, onClick = { hacer { codigo = SincroPC.motor.ofrecer() } }) { Text("Vincular otro equipo") }
            TextButton(enabled = !ocupado, onClick = { borrar = true }) { Text("Desvincular…") }
        }
    } else FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Button(enabled = !ocupado, onClick = { hacer { codigo = SincroPC.motor.ofrecer() } }) { Text("Mostrar un código") }
        OutlinedButton(enabled = !ocupado, onClick = { escribir = true }) { Text("Ya tengo un código") }
    }
    if (ocupado) LinearProgressIndicator(Modifier.width(260.dp).padding(top = 10.dp))
    error?.let { Text(it, color = Colores.rojo, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp)) }

    codigo?.let { c ->
        AlertDialog(
            onDismissRequest = { codigo = null },
            title = { Text("Vincular otro equipo") },
            text = {
                Column {
                    Text("En el celular abrí NyAnime → Ajustes → Sincronización, tocá \"Ya tengo un código\" y escribí:")
                    Spacer(Modifier.height(14.dp))
                    SelectionContainer { Text(c, fontSize = 36.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace, color = Colores.naranja) }
                    Spacer(Modifier.height(14.dp))
                    Text("Dura 10 minutos y sirve una sola vez. No se lo pases a nadie: quien lo use ve lo que mirás.", color = Colores.textoSuave, fontSize = 13.sp)
                }
            },
            confirmButton = { TextButton(onClick = { codigo = null }) { Text("Listo") } }
        )
    }
    if (escribir) {
        var texto by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { escribir = false },
            title = { Text("Escribí el código del otro equipo") },
            text = { OutlinedTextField(texto, { texto = it.uppercase().take(12) }, singleLine = true, placeholder = { Text("ABCD-2345") }) },
            confirmButton = { TextButton(enabled = texto.count { it.isLetterOrDigit() } == 8, onClick = { escribir = false; hacer { SincroPC.motor.tomar(texto) } }) { Text("Vincular") } },
            dismissButton = { TextButton(onClick = { escribir = false }) { Text("Cancelar") } }
        )
    }
    if (borrar) AlertDialog(
        onDismissRequest = { borrar = false },
        title = { Text("Desvincular") },
        text = { Text("Ningún equipo pierde lo que tiene. Podés sacar solo esta PC, o borrar lo guardado en el servidor y desvincular todos los equipos.") },
        confirmButton = { TextButton(onClick = { borrar = false; hacer { SincroPC.motor.desvincular() } }) { Text("Solo esta PC") } },
        dismissButton = {
            Row {
                TextButton(onClick = { borrar = false }) { Text("Cancelar") }
                TextButton(onClick = { borrar = false; hacer { SincroPC.motor.borrarTodo() } }) { Text("Todos los equipos", color = Colores.rojo) }
            }
        }
    )
}
