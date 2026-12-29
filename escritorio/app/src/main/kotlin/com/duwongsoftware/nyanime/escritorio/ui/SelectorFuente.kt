package com.duwongsoftware.nyanime.escritorio.ui

import com.duwongsoftware.nyanime.idioma.tr
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.duwongsoftware.nyanime.api.Fuente
import com.duwongsoftware.nyanime.escritorio.nucleo.Fuentes

/** Botón con menú para elegir de qué web (extensión) se muestran los animes. */
@Composable
fun SelectorFuente(fuente: Fuente?, alElegir: (Fuente) -> Unit) {
    var abierto by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { abierto = true }) {
            Icon(Icons.Outlined.Extension, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(fuente?.nombre ?: tr("Sin fuentes"))
            Icon(Icons.Filled.ArrowDropDown, null)
        }
        DropdownMenu(abierto, onDismissRequest = { abierto = false }) {
            Fuentes.todas.forEach { f ->
                DropdownMenuItem(
                    text = { Text(f.nombre) },
                    onClick = { abierto = false; alElegir(f) },
                    trailingIcon = { if (f.id == fuente?.id) Icon(Icons.Filled.Check, null, tint = Colores.naranja) }
                )
            }
        }
    }
}

/** Cuando no hay ninguna extensión cargada. */
@Composable
fun SinExtensiones() {
    val nav = LocalNav.current
    Column(Modifier.fillMaxSize().padding(48.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center) {
        Icon(Icons.Outlined.Extension, null, Modifier.size(64.dp), tint = Colores.naranja)
        Spacer(Modifier.height(16.dp))
        Text(tr("No hay extensiones cargadas"), style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(8.dp))
        Text(tr("NyAnime saca los animes de extensiones. Agregá o activá una desde Ajustes."), color = Colores.textoSuave)
        Spacer(Modifier.height(20.dp))
        Button(onClick = { nav.raiz(Pantalla.Ajustes) }) { Text(tr("Ir a extensiones")) }
    }
}
