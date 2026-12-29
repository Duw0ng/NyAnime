package com.duwongsoftware.nyanime.escritorio.ui

import com.duwongsoftware.nyanime.idioma.tr
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.duwongsoftware.nyanime.escritorio.nucleo.Logros
import com.duwongsoftware.nyanime.logros.EstadoLogro
import com.duwongsoftware.nyanime.sincro.Dias
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private fun icono(grupo: String): ImageVector = when (grupo) {
    "episodios" -> Icons.Filled.PlayCircle
    "horas" -> Icons.Filled.Schedule
    "aldia" -> Icons.Filled.CheckCircle
    "racha" -> Icons.Filled.LocalFireDepartment
    "maraton" -> Icons.Filled.Bolt
    "generos" -> Icons.Filled.Category
    "favoritos" -> Icons.Filled.Favorite
    "listas" -> Icons.Filled.Bookmarks
    "capturas" -> Icons.Filled.PhotoCamera
    "clips" -> Icons.Filled.ContentCut
    "sala" -> Icons.Filled.Groups
    "buho" -> Icons.Filled.Bedtime
    else -> Icons.Filled.EmojiEvents
}

/** Biblioteca → Logros. */
@Composable
fun PanelLogros() {
    val todos by produceState<List<EstadoLogro>?>(null) { value = withContext(Dispatchers.IO) { Logros.estado() } }
    val l = todos ?: return Cargando()
    // Primero los conseguidos, del más nuevo al más viejo; después los que están más cerca
    val orden = remember(l) { l.filter { it.conseguido }.sortedByDescending { it.fecha } + l.filter { !it.conseguido }.sortedByDescending { it.parte } }
    val listos = l.count { it.conseguido }
    Column(Modifier.fillMaxSize()) {
        Text(tr("{0} de {1} conseguidos", listos, l.size), fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(10.dp))
        Box(Modifier.widthIn(max = 420.dp).fillMaxWidth()) { Avance(listos.toFloat() / l.size) }
        Spacer(Modifier.height(20.dp))
        LazyVerticalGrid(
            GridCells.Adaptive(290.dp), Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(bottom = 24.dp)
        ) { items(orden, key = { it.logro.id }) { TarjetaLogro(it) } }
    }
}

@Composable
private fun TarjetaLogro(e: EstadoLogro) {
    Row(Modifier.fillMaxWidth().height(96.dp).clip(RoundedCornerShape(14.dp)).background(Colores.superficie).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(48.dp).clip(CircleShape).background(if (e.conseguido) Colores.naranja else Colores.superficie2), contentAlignment = Alignment.Center) {
            Icon(icono(e.logro.grupo), null, tint = if (e.conseguido) Color.Black else Colores.textoSuave)
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(e.logro.nombre, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = if (e.conseguido) Colores.texto else Colores.textoSuave)
            Text(e.logro.detalle, fontSize = 13.sp, color = Colores.textoSuave, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 17.sp)
            val fecha = e.fecha
            if (fecha != null) Dias.de(fecha).let { Text(Dias.conAnio(it), fontSize = 12.sp, color = Colores.naranja, maxLines = 1) }
            else if (e.logro.meta > 1) Row(Modifier.padding(top = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { Avance(e.parte) }
                Text("${minOf(e.valor, e.logro.meta)} / ${e.logro.meta}", fontSize = 12.sp, color = Colores.textoSuave, modifier = Modifier.padding(start = 10.dp))
            }
        }
    }
}

@Composable
private fun Avance(parte: Float) {
    Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(Colores.superficie2)) {
        if (parte > 0) Box(Modifier.fillMaxHeight().fillMaxWidth(parte.coerceIn(0.02f, 1f)).clip(RoundedCornerShape(3.dp)).background(Colores.naranja))
    }
}

/** Revisa los logros cada tanto y avisa los nuevos, menos mientras se mira un episodio ([visible] = false). */
@Composable
fun AvisoLogro(visible: Boolean, modifier: Modifier) {
    LaunchedEffect(Unit) {
        delay(15_000) // que no compita con la carga del inicio
        while (true) {
            withContext(Dispatchers.IO) { runCatching { Logros.revisar() }.onFailure { android.util.Log.w("Logros", "No se pudieron revisar", it) } }
            delay(60_000)
        }
    }
    val texto = Logros.avisos.firstOrNull()?.takeIf { visible } ?: return
    LaunchedEffect(Logros.avisos) { delay(7_000); Logros.avisado() }
    Row(
        modifier.clip(RoundedCornerShape(14.dp)).background(Colores.superficie2).clickable { Logros.avisado() }.padding(horizontal = 18.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Filled.EmojiEvents, null, tint = Colores.naranja)
        Spacer(Modifier.width(12.dp))
        Text(texto, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
    }
}
