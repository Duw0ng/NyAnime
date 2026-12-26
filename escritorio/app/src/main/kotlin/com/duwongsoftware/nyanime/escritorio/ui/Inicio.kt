package com.duwongsoftware.nyanime.escritorio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.duwongsoftware.nyanime.api.EmisionProgramada
import com.duwongsoftware.nyanime.escritorio.nucleo.Biblioteca
import com.duwongsoftware.nyanime.escritorio.nucleo.Fuentes

@Composable
fun PantallaInicio() {
    val nav = LocalNav.current
    var fuente by remember { mutableStateOf(Fuentes.principal()) }
    var recarga by remember { mutableStateOf(0) }
    val f = fuente ?: return SinExtensiones()

    val recientes by rememberCarga(f.id, recarga) { f.recientes() }
    val destacados by rememberCarga(f.id, recarga) { f.destacados() }
    val populares by rememberCarga(f.id, recarga) { f.populares(1) }
    val horario by rememberCarga(f.id, recarga) { f.horario() }
    val cambios by Biblioteca.cambios.collectAsState()
    val seguir = remember(cambios) { Biblioteca.historial().take(15) }

    val scroll = rememberScrollState()
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(horizontal = 32.dp, vertical = 24.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Inicio", fontSize = 30.sp, fontWeight = FontWeight.Bold)
                    Text("Lo último de ${f.nombre}", color = Colores.textoSuave)
                }
                IconButton(onClick = { recarga++ }) { Icon(Icons.Filled.Refresh, "Recargar") }
                Spacer(Modifier.width(8.dp))
                SelectorFuente(f) { fuente = it; Fuentes.elegirPrincipal(it) }
            }
            Spacer(Modifier.height(24.dp))

            if (seguir.isNotEmpty()) {
                FilaAnimes("Seguir viendo", Carga.Listo(seguir), clave = { it.urlAnime }) { h ->
                    TarjetaAnime(h.titulo, h.imagen, etiqueta = "Ep ${h.numero}", progreso = h.progreso) {
                        nav.ir(Pantalla.Ficha(h.urlAnime, h.titulo, h.imagen))
                    }
                }
            }
            FilaAnimes("Recién agregados", recientes, clave = { it.urlAnime }, reintentar = { recarga++ }) { a ->
                TarjetaAnime(a.titulo, a.imagen, etiqueta = a.tipo.ifBlank { null }, subtitulo = a.estado) {
                    nav.ir(Pantalla.Ficha(a.urlAnime, a.titulo, a.imagen))
                }
            }
            FilaAnimes("Destacados", destacados, clave = { it.urlAnime }, reintentar = { recarga++ }) { a ->
                TarjetaAnime(a.titulo, a.imagen, etiqueta = a.tipo.ifBlank { null }) {
                    nav.ir(Pantalla.Ficha(a.urlAnime, a.titulo, a.imagen))
                }
            }
            FilaAnimes("Populares", populares, clave = { it.urlAnime }, reintentar = { recarga++ }) { a ->
                TarjetaAnime(a.titulo, a.imagen, etiqueta = a.tipo.ifBlank { null }) {
                    nav.ir(Pantalla.Ficha(a.urlAnime, a.titulo, a.imagen))
                }
            }
            (horario as? Carga.Listo)?.valor?.takeIf { it.isNotEmpty() }?.let { Horario(it) }
        }
        VerticalScrollbar(rememberScrollbarAdapter(scroll), Modifier.align(Alignment.CenterEnd).fillMaxHeight())
    }
}

/** Horario de emisión agrupado por día (o por lo que diga "cuando"). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Horario(lista: List<EmisionProgramada>) {
    val nav = LocalNav.current
    val grupos = remember(lista) { lista.groupBy { it.cuando.ifBlank { "Próximamente" } } }
    var elegido by remember(lista) { mutableStateOf(grupos.keys.first()) }
    Column(Modifier.fillMaxWidth().padding(bottom = 28.dp)) {
        TituloSeccion("Horario de emisión")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            grupos.keys.forEach { dia ->
                FilterChip(selected = dia == elegido, onClick = { elegido = dia }, label = { Text(dia) })
            }
        }
        Spacer(Modifier.height(12.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            grupos[elegido].orEmpty().forEach { e ->
                Row(
                    Modifier.width(340.dp).clip(RoundedCornerShape(10.dp)).background(Colores.superficie)
                        .clickable { nav.ir(Pantalla.Ficha(e.url, e.titulo, e.imagen)) }.padding(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ImagenRemota(e.imagen, Modifier.size(56.dp, 78.dp).clip(RoundedCornerShape(6.dp)))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(e.titulo, maxLines = 2, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                        if (e.episodio.isNotBlank()) Text(e.episodio, color = Colores.naranja, fontSize = 13.sp)
                    }
                }
            }
        }
    }
}
