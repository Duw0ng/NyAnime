package com.duwongsoftware.nyanime.escritorio.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.duwongsoftware.nyanime.escritorio.nucleo.Biblioteca

@Composable
fun PantallaBiblioteca() {
    val nav = LocalNav.current
    var pestana by remember { mutableStateOf(0) }
    val cambios by Biblioteca.cambios.collectAsState()
    val favoritos = remember(cambios) { Biblioteca.favoritos() }
    val historial = remember(cambios) { Biblioteca.historial() }

    Column(Modifier.fillMaxSize().padding(horizontal = 32.dp, vertical = 24.dp)) {
        Text("Biblioteca", fontSize = 30.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(12.dp))
        TabRow(pestana, containerColor = Colores.fondo, modifier = Modifier.widthIn(max = 420.dp)) {
            Tab(pestana == 0, { pestana = 0 }, text = { Text("Favoritos (${favoritos.size})") })
            Tab(pestana == 1, { pestana = 1 }, text = { Text("Historial (${historial.size})") })
        }
        Spacer(Modifier.height(20.dp))
        val vacio = if (pestana == 0) favoritos.isEmpty() else historial.isEmpty()
        if (vacio) {
            Text(
                if (pestana == 0) "Todavía no agregaste favoritos. Abrí un anime y tocá \"Agregar a favoritos\"."
                else "Acá aparecen los animes que vas mirando.",
                color = Colores.textoSuave
            )
            return@Column
        }
        if (pestana == 1) {
            Row { TextButton(onClick = { Biblioteca.borrarHistorial() }) { Text("Borrar historial") } }
            Spacer(Modifier.height(8.dp))
        }
        LazyVerticalGrid(
            GridCells.Adaptive(160.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            if (pestana == 0) {
                items(favoritos, key = { it.urlAnime }) { a ->
                    TarjetaAnime(a.titulo, a.imagen, ancho = 200.dp) { nav.ir(Pantalla.Ficha(a.urlAnime, a.titulo, a.imagen)) }
                }
            } else {
                items(historial, key = { it.urlAnime }) { h ->
                    TarjetaAnime(h.titulo, h.imagen, ancho = 200.dp, etiqueta = "Ep ${h.numero}", progreso = h.progreso) {
                        nav.ir(Pantalla.Ficha(h.urlAnime, h.titulo, h.imagen))
                    }
                }
            }
        }
    }
}
