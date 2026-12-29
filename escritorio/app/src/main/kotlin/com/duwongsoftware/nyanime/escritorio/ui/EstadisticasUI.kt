package com.duwongsoftware.nyanime.escritorio.ui

import com.duwongsoftware.nyanime.idioma.tr
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.duwongsoftware.nyanime.escritorio.nucleo.Biblioteca
import com.duwongsoftware.nyanime.escritorio.nucleo.ImagenResumen
import com.duwongsoftware.nyanime.escritorio.nucleo.MisEstadisticas
import com.duwongsoftware.nyanime.escritorio.nucleo.Recomendaciones
import com.duwongsoftware.nyanime.escritorio.nucleo.SincroPC
import com.duwongsoftware.nyanime.sincro.Dias
import com.duwongsoftware.nyanime.sincro.Estadisticas
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.awt.FileDialog
import java.awt.Frame
import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.Transferable
import java.awt.datatransfer.UnsupportedFlavorException
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

private class DatosPeriodo(val resumen: Estadisticas.Resumen, val generos: List<Pair<String, Long>>, val rachaActual: Int, val desde: Int?)

private fun leer(periodo: Int): DatosPeriodo {
    val hoy = MisEstadisticas.hoy()
    val r = when (periodo) {
        0 -> MisEstadisticas.resumen(hoy / 100 * 100 + 1, hoy / 100 * 100 + 31)
        1 -> MisEstadisticas.resumen(hoy / 10000 * 10000 + 101, hoy / 10000 * 10000 + 1231)
        else -> MisEstadisticas.resumen()
    }
    val generos = HashMap<String, Long>()
    for (a in r.animes) for (g in Recomendaciones.generosDe(a.url, a.titulo)) generos[g] = (generos[g] ?: 0) + a.ms
    return DatosPeriodo(r, generos.toList().sortedByDescending { it.second }, MisEstadisticas.rachaActual(), MisEstadisticas.desde())
}

/** Biblioteca → Estadísticas. */
@Composable
fun PanelEstadisticas() {
    val nav = LocalNav.current
    var periodo by remember { mutableStateOf(1) }
    var vuelta by remember { mutableStateOf(0) }
    var verImagen by remember { mutableStateOf(false) }
    var confirmar by remember { mutableStateOf(false) }
    val datos by produceState<DatosPeriodo?>(null, periodo, vuelta) {
        while (true) {
            value = withContext(Dispatchers.IO) { leer(periodo) }
            delay(20_000)
        }
    }
    val hoy = remember(vuelta) { MisEstadisticas.hoy() }
    val anio = hoy / 10000
    val mes = hoy / 100 % 100
    val d = datos ?: return Cargando()
    val r = d.resumen

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(tr("Este mes"), "$anio", tr("Siempre")).forEachIndexed { i, t ->
                FilterChip(periodo == i, { periodo = i }, { Text(t) })
            }
            Spacer(Modifier.weight(1f))
            if (!r.vacio) Button(onClick = { verImagen = true }) { Text(if (periodo == 1) tr("Ver mi resumen de {0}", anio) else tr("Ver como imagen")) }
        }
        Spacer(Modifier.height(18.dp))
        if (r.vacio) {
            Text(
                if (d.desde == null) tr("Todavía no hay nada anotado. Desde ahora, NyAnime cuenta el tiempo que mirás de verdad (sin pausas ni cargas).")
                else tr("No viste nada en este período."),
                color = Colores.textoSuave
            )
        } else {
            Row(Modifier.widthIn(max = 1000.dp).height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Dato(Estadisticas.tiempo(r.ms), tr("viendo anime"), Modifier.weight(1f))
                Dato("${r.episodios}", if (r.episodios == 1) tr("episodio terminado") else tr("episodios terminados"), Modifier.weight(1f))
                Dato("${r.animes.size}", if (r.animes.size == 1) tr("anime distinto") else tr("animes distintos"), Modifier.weight(1f))
                Dato(if (d.rachaActual == 1) tr("1 día") else tr("{0} días", d.rachaActual), tr("de racha ahora · la mejor: {0}", r.racha), Modifier.weight(1f))
            }
            Spacer(Modifier.height(26.dp))
            when (periodo) {
                0 -> Barras(tr("Por día"), (1..Dias.delMes(anio, mes)).map { dia -> "$dia" to (r.porDia[hoy / 100 * 100 + dia] ?: 0L) })
                1 -> Barras(tr("Por mes"), r.porMes.mapIndexed { i, t -> Dias.MESES[i].take(3) to t })
                else -> {
                    val meses = (0..11).map { n -> (anio * 12 + mes - 1 - (11 - n)).let { it / 12 * 100 + it % 12 + 1 } }
                    val total = r.porDia.entries.groupBy { it.key / 100 }.mapValues { e -> e.value.sumOf { it.value } }
                    Barras(tr("Últimos 12 meses"), meses.map { m -> Dias.MESES[m % 100 - 1].take(3) to (total[m] ?: 0L) })
                }
            }
            Spacer(Modifier.height(26.dp))
            TituloSeccion(tr("Lo que más viste"))
            val mayor = r.animes.first().ms.coerceAtLeast(1)
            r.animes.take(10).forEach { a ->
                Row(
                    Modifier.widthIn(max = 1000.dp).fillMaxWidth().clip(RoundedCornerShape(10.dp))
                        .clickable(enabled = a.url.startsWith("http")) { nav.ir(Pantalla.Ficha(a.url, a.titulo, a.imagen)) }.padding(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ImagenRemota(a.imagen, Modifier.size(42.dp, 58.dp).clip(RoundedCornerShape(6.dp)))
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Row {
                            Text(a.titulo, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            Spacer(Modifier.width(12.dp))
                            Text("${Estadisticas.tiempo(a.ms)} · ${a.episodios} ep", color = Colores.textoSuave, fontSize = 14.sp)
                        }
                        Spacer(Modifier.height(8.dp))
                        Tramo(a.ms.toFloat() / mayor)
                    }
                }
            }
            if (d.generos.isNotEmpty()) {
                Spacer(Modifier.height(26.dp))
                TituloSeccion(tr("Tus géneros"))
                val mas = d.generos.first().second.coerceAtLeast(1)
                d.generos.take(6).forEach { (g, t) ->
                    Row(Modifier.widthIn(max = 1000.dp).fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(g, Modifier.width(160.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Box(Modifier.weight(1f)) { Tramo(t.toFloat() / mas) }
                        Text(Estadisticas.tiempo(t), Modifier.width(110.dp).padding(start = 14.dp), color = Colores.textoSuave, fontSize = 14.sp)
                    }
                }
            }
            r.mejorDia?.let { (dia, t) ->
                Spacer(Modifier.height(20.dp))
                Text(tr("Tu día con más anime fue el {0} {1}: {2}.", Dias.SEMANA[Dias.deSemana(dia)], Dias.texto(dia), Estadisticas.tiempo(t)), color = Colores.texto)
            }
        }
        Spacer(Modifier.height(24.dp))
        val marcados = remember(vuelta) { Biblioteca.todosLosVistos().values.sumOf { it.size } }
        Text(
            buildString {
                d.desde?.let { append(tr("Se cuenta desde el {0} de {1}. ", Dias.texto(it), it / 10000)) }
                if (marcados > 0) append(tr("En total tenés {0} episodios marcados como vistos, contando los de antes. ", marcados))
                if (SincroPC.estado.value.vinculado) append(tr("Incluye lo de tus equipos vinculados."))
            },
            color = Colores.textoSuave, fontSize = 13.sp
        )
        if (d.desde != null) TextButton(onClick = { confirmar = true }) { Text(tr("Borrar estadísticas")) }
        Spacer(Modifier.height(20.dp))
    }

    if (verImagen) ResumenEnImagen(if (periodo == 1) tr("Mi {0} en NyAnime", anio) else if (periodo == 0) tr("Mi {0} en NyAnime", Dias.MESES[mes - 1]) else tr("Mi anime en NyAnime"),
        d, "NyAnime-${if (periodo == 0) "$anio-${"%02d".format(mes)}" else if (periodo == 1) "$anio" else "siempre"}.png") { verImagen = false }
    if (confirmar) AlertDialog(
        onDismissRequest = { confirmar = false },
        title = { Text(tr("¿Borrar las estadísticas?")) },
        text = { Text(tr("Se borra el tiempo anotado, también en tus otros equipos vinculados. El historial, los vistos y los favoritos quedan como están.")) },
        confirmButton = { TextButton(onClick = { MisEstadisticas.borrar(); SincroPC.pedir(); confirmar = false; vuelta++ }) { Text(tr("Borrar")) } },
        dismissButton = { TextButton(onClick = { confirmar = false }) { Text(tr("Cancelar")) } }
    )
}

@Composable
private fun Dato(valor: String, que: String, modifier: Modifier) {
    Column(modifier.fillMaxHeight().clip(RoundedCornerShape(14.dp)).background(Colores.superficie).padding(16.dp)) {
        Text(valor, fontSize = 26.sp, fontWeight = FontWeight.Bold, color = Colores.naranja, maxLines = 1)
        Text(que, fontSize = 13.sp, color = Colores.textoSuave)
    }
}

@Composable
private fun Tramo(parte: Float) {
    Box(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)).background(Colores.superficie2)) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(parte.coerceIn(0.01f, 1f)).clip(RoundedCornerShape(4.dp)).background(Colores.naranja))
    }
}

@Composable
private fun Barras(titulo: String, datos: List<Pair<String, Long>>) {
    val mayor = datos.maxOf { it.second }.coerceAtLeast(1)
    val juntas = datos.size > 12
    TituloSeccion(titulo)
    Text(tr("El más alto: {0}", Estadisticas.tiempo(mayor)), color = Colores.textoSuave, fontSize = 13.sp)
    Spacer(Modifier.height(8.dp))
    Row(Modifier.widthIn(max = 1000.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(if (juntas) 3.dp else 10.dp)) {
        datos.forEachIndexed { i, (nombre, t) ->
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.fillMaxWidth().height(130.dp), contentAlignment = Alignment.BottomCenter) {
                    Box(Modifier.fillMaxWidth().height(if (t > 0) (130f * t / mayor).coerceAtLeast(4f).dp else 2.dp)
                        .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp)).background(if (t > 0) Colores.naranja else Colores.superficie2))
                }
                Spacer(Modifier.height(4.dp))
                Text(if (!juntas || i == 0 || (i + 1) % 5 == 0) nombre else "", fontSize = 11.sp, color = Colores.textoSuave, maxLines = 1, softWrap = false)
            }
        }
    }
}

@Composable
private fun ResumenEnImagen(titulo: String, d: DatosPeriodo, archivo: String, cerrar: () -> Unit) {
    var imagen by remember { mutableStateOf<BufferedImage?>(null) }
    var aviso by remember { mutableStateOf<String?>(null) }
    val alcance = rememberCoroutineScope()
    LaunchedEffect(Unit) {
        val acento = Colores.naranja
        val portadas = d.resumen.animes.take(5).map { a -> runCatching { Imagenes.cargar(a.imagen)?.toAwtImage() }.getOrNull() }
        imagen = withContext(Dispatchers.IO) { ImagenResumen.dibujar(titulo, d.resumen, d.generos.map { it.first }, portadas, java.awt.Color(acento.toArgb())) }
    }
    Dialog(onDismissRequest = cerrar, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.clip(RoundedCornerShape(18.dp)).background(Colores.superficie).padding(18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            val img = imagen
            Box(Modifier.weight(1f, fill = false).heightIn(max = 640.dp).aspectRatio(1080f / 1350f, matchHeightConstraintsFirst = true), contentAlignment = Alignment.Center) {
                if (img == null) CircularProgressIndicator()
                else Image(remember(img) { img.toComposeImageBitmap() }, titulo, Modifier.fillMaxSize().clip(RoundedCornerShape(12.dp)), contentScale = ContentScale.Fit)
            }
            aviso?.let { Text(it, color = Colores.naranja, fontSize = 14.sp, modifier = Modifier.padding(top = 10.dp)) }
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(enabled = img != null, onClick = {
                    aviso = runCatching {
                        Toolkit.getDefaultToolkit().systemClipboard.setContents(ImagenCopiada(img!!), null)
                        tr("Copiada: pegala en Discord con Ctrl+V")
                    }.getOrElse { tr("No se pudo copiar. Probá guardarla") }
                }) { Text(tr("Copiar")) }
                OutlinedButton(enabled = img != null, onClick = {
                    val dialogo = FileDialog(null as Frame?, tr("Guardar resumen"), FileDialog.SAVE)
                    dialogo.file = archivo
                    dialogo.isVisible = true
                    dialogo.file?.let { n ->
                        val f = File(dialogo.directory, if (n.endsWith(".png", true)) n else "$n.png")
                        alcance.launch {
                            aviso = if (withContext(Dispatchers.IO) { runCatching { ImageIO.write(img!!, "png", f) }.getOrDefault(false) }) tr("Guardada en {0}", f.path) else tr("No se pudo guardar ahí")
                        }
                    }
                }) { Text(tr("Guardar")) }
                TextButton(onClick = cerrar) { Text(tr("Cerrar")) }
            }
        }
    }
}

internal class ImagenCopiada(private val imagen: BufferedImage) : Transferable {
    override fun getTransferDataFlavors() = arrayOf(DataFlavor.imageFlavor)
    override fun isDataFlavorSupported(f: DataFlavor) = f == DataFlavor.imageFlavor
    override fun getTransferData(f: DataFlavor): Any = if (f == DataFlavor.imageFlavor) imagen else throw UnsupportedFlavorException(f)
}
