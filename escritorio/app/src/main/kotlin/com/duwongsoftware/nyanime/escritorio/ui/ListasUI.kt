package com.duwongsoftware.nyanime.escritorio.ui

import com.duwongsoftware.nyanime.idioma.tr
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.duwongsoftware.nyanime.escritorio.nucleo.MisListas
import com.duwongsoftware.nyanime.sincro.Listas

/** El botón de la ficha para poner el anime en listas. */
@Composable
fun BotonListas(url: String, titulo: String, imagen: String) {
    val cambios by MisListas.cambios.collectAsState()
    val todas = remember(cambios) { MisListas.listas.todas() }
    val esta = remember(cambios, url) { MisListas.listas.de(url) }
    var abierto by remember { mutableStateOf(false) }
    var creando by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { abierto = true }, modifier = Modifier.height(48.dp)) {
            Icon(if (esta.isEmpty()) Icons.Outlined.BookmarkBorder else Icons.Filled.Bookmark, null, tint = if (esta.isEmpty()) Colores.texto else Colores.naranja)
            Spacer(Modifier.width(6.dp))
            Text(when (esta.size) { 0 -> tr("Agregar a una lista"); 1 -> todas.firstOrNull { it.id in esta }?.nombre ?: tr("En una lista"); else -> tr("En {0} listas", esta.size) })
        }
        DropdownMenu(abierto, { abierto = false }) {
            todas.forEachIndexed { i, l ->
                if (i > 0 && !l.fija && todas[i - 1].fija) HorizontalDivider()
                DropdownMenuItem(
                    text = { Text(l.nombre) },
                    leadingIcon = { if (l.id in esta) Icon(Icons.Filled.Check, tr("Está"), tint = Colores.naranja) else Spacer(Modifier.size(24.dp)) },
                    onClick = { MisListas.listas.poner(url, titulo, imagen, l.id, l.id !in esta) }
                )
            }
            HorizontalDivider()
            DropdownMenuItem(text = { Text(tr("Nueva lista…")) }, leadingIcon = { Icon(Icons.Filled.Add, null) }, onClick = { abierto = false; creando = true })
        }
    }
    if (creando) DialogoNombre(tr("Nueva lista"), "", tr("Crear"), { creando = false }) { n ->
        MisListas.listas.crear(n)?.also { MisListas.listas.poner(url, titulo, imagen, it.id, true) } != null
    }
}

/** Biblioteca → Listas. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PanelListas() {
    val nav = LocalNav.current
    val cambios by MisListas.cambios.collectAsState()
    val todas = remember(cambios) { MisListas.listas.todas() }
    var elegida by remember { mutableStateOf(Listas.PARA_VER) }
    val lista = todas.firstOrNull { it.id == elegida } ?: todas.first()
    val animes = remember(cambios, lista.id) { MisListas.listas.en(lista.id) }
    var creando by remember { mutableStateOf(false) }
    var renombrando by remember { mutableStateOf(false) }
    var borrando by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            todas.forEach { l ->
                val cuantos = remember(cambios, l.id) { MisListas.listas.en(l.id).size }
                FilterChip(l.id == lista.id, { elegida = l.id }, { Text(if (cuantos > 0) "${l.nombre} ($cuantos)" else l.nombre) })
            }
            TextButton(onClick = { creando = true }) { Icon(Icons.Filled.Add, null, Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text(tr("Nueva lista")) }
        }
        if (!lista.fija) Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { renombrando = true }) { Text(tr("Cambiar nombre")) }
            TextButton(onClick = { borrando = true }) { Text(tr("Borrar lista")) }
        }
        Spacer(Modifier.height(14.dp))
        if (animes.isEmpty()) Text(
            when (lista.id) {
                Listas.PARA_VER -> tr("Guardá acá lo que querés ver después. Abrí un anime y tocá \"Agregar a una lista\". Cuando termines su primer episodio, sale solo.")
                Listas.PAUSADOS -> tr("Lo que dejaste para más adelante. Cuando vuelvas a ver un episodio, sale solo de acá.")
                Listas.ABANDONADOS -> tr("Lo que no vas a seguir viendo.")
                else -> tr("Esta lista está vacía. Abrí un anime y tocá \"Agregar a una lista\".")
            }, color = Colores.textoSuave
        ) else LazyVerticalGrid(
            GridCells.Adaptive(160.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            items(animes, key = { it.url }) { a ->
                Column {
                    TarjetaAnime(a.titulo, a.imagen, ancho = 200.dp) { nav.ir(Pantalla.Ficha(a.url, a.titulo, a.imagen)) }
                    TextButton(onClick = { MisListas.listas.poner(a.url, "", "", lista.id, false) }) { Text(tr("Quitar"), fontSize = 13.sp, color = Colores.textoSuave) }
                }
            }
        }
    }

    if (creando) DialogoNombre(tr("Nueva lista"), "", tr("Crear"), { creando = false }) { n -> MisListas.listas.crear(n)?.also { elegida = it.id } != null }
    if (renombrando) DialogoNombre(tr("Cambiar nombre"), lista.nombre, tr("Guardar"), { renombrando = false }) { MisListas.listas.renombrar(lista.id, it) }
    if (borrando) AlertDialog(
        onDismissRequest = { borrando = false },
        title = { Text(tr("¿Borrar \"{0}\"?", lista.nombre)) },
        text = { Text(tr("Se borra la lista, también en tus equipos vinculados. No cambia nada en favoritos, vistos ni descargas.")) },
        confirmButton = { TextButton(onClick = { MisListas.listas.borrar(lista.id); borrando = false }) { Text(tr("Borrar")) } },
        dismissButton = { TextButton(onClick = { borrando = false }) { Text(tr("Cancelar")) } }
    )
}

/** [alAceptar] devuelve false si ese nombre no se puede usar. */
@Composable
private fun DialogoNombre(titulo: String, inicial: String, boton: String, cerrar: () -> Unit, alAceptar: (String) -> Boolean) {
    var nombre by remember { mutableStateOf(inicial) }
    var error by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = cerrar,
        title = { Text(titulo) },
        text = {
            OutlinedTextField(nombre, { nombre = it.take(40); error = false }, singleLine = true, isError = error, placeholder = { Text(tr("Para ver con amigos")) },
                supportingText = if (error) { { Text(tr("Ya hay una lista con ese nombre")) } } else null)
        },
        confirmButton = { TextButton(enabled = nombre.isNotBlank(), onClick = { if (alAceptar(nombre)) cerrar() else error = true }) { Text(boton) } },
        dismissButton = { TextButton(onClick = cerrar) { Text(tr("Cancelar")) } }
    )
}
