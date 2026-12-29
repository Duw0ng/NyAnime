package com.duwongsoftware.nyanime.escritorio.ui

import com.duwongsoftware.nyanime.idioma.tr
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.duwongsoftware.nyanime.escritorio.nucleo.Ajustes
import com.duwongsoftware.nyanime.escritorio.nucleo.ControlRemoto
import com.duwongsoftware.nyanime.remoto.PUERTO_REMOTO
import com.duwongsoftware.nyanime.salas.ipLocal
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Sección de Ajustes: controlar el reproductor desde el celular. */
@Composable
fun AjustesControl() {
    var activo by remember { mutableStateOf(Ajustes.booleano(ControlRemoto.CLAVE, false)) }
    val cambios by ControlRemoto.cambios.collectAsState()
    val alcance = rememberCoroutineScope()
    var codigo by remember { mutableStateOf<Pair<String, String>?>(null) }
    var listo by remember { mutableStateOf(false) }
    var preparando by remember { mutableStateOf(false) }

    OpcionSiNo(ControlRemoto.CLAVE, false, tr("Controlar NyAnime desde el celular"),
        tr("Pausar, adelantar, cambiar de episodio y de volumen, los dos en el mismo wifi. Solo pueden los celulares que vincules. ") +
            tr("La primera vez, si Windows pregunta, permitile el acceso en redes privadas."),
        alCambiar = { activo = it; ControlRemoto.actualizar() })
    if (!activo) return

    val celulares = remember(cambios) { ControlRemoto.servidor.vinculados() }
    celulares.forEach { c ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(c.nombre, Modifier.widthIn(min = 200.dp), fontSize = 15.sp)
            TextButton(onClick = { ControlRemoto.servidor.quitar(c.id) }) { Text(tr("Quitar")) }
        }
    }
    OutlinedButton(enabled = !preparando, onClick = {
        preparando = true
        listo = false
        alcance.launch {
            codigo = withContext(Dispatchers.IO) { ControlRemoto.servidor.ofrecer() to ipLocal().orEmpty() }
            preparando = false
        }
    }) { Text(tr("Vincular un celular")) }

    codigo?.let { (c, ip) ->
        val antes = remember(c) { celulares.map { it.id }.toSet() }
        LaunchedEffect(cambios) { if (ControlRemoto.servidor.vinculados().any { it.id !in antes }) listo = true }
        fun cerrar() { ControlRemoto.servidor.dejarDeOfrecer(); codigo = null }
        AlertDialog(
            onDismissRequest = { cerrar() },
            title = { Text(if (listo) tr("¡Listo!") else tr("Vincular un celular")) },
            text = {
                if (listo) Text(tr("El celular ya puede controlar NyAnime. Abrí un episodio acá y probalo."))
                else Column {
                    Text(tr("En el celular abrí NyAnime → Ajustes → Control remoto de la PC y escribí:"))
                    Spacer(Modifier.height(14.dp))
                    SelectionContainer { Text(c, fontSize = 36.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace, color = Colores.naranja) }
                    Spacer(Modifier.height(14.dp))
                    Text(tr("Dura 5 minutos y sirve una sola vez.") + if (ip.isNotBlank()) tr(" Si el celular no encuentra la PC, la dirección es {0}", ip) +
                        (if (ControlRemoto.servidor.puertoReal != PUERTO_REMOTO) ":${ControlRemoto.servidor.puertoReal}" else "") + "." else "", color = Colores.textoSuave, fontSize = 13.sp)
                }
            },
            confirmButton = { TextButton(onClick = { cerrar() }) { Text(if (listo) tr("Cerrar") else tr("Cancelar")) } }
        )
    }
}
