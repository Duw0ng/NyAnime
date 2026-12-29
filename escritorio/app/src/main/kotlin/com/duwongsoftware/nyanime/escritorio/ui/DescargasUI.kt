package com.duwongsoftware.nyanime.escritorio.ui

import com.duwongsoftware.nyanime.idioma.tr
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.duwongsoftware.nyanime.api.EpisodioFuente
import com.duwongsoftware.nyanime.escritorio.nucleo.Biblioteca
import com.duwongsoftware.nyanime.escritorio.nucleo.Descarga
import com.duwongsoftware.nyanime.escritorio.nucleo.Descargas
import com.duwongsoftware.nyanime.escritorio.nucleo.EstadoDescarga
import com.duwongsoftware.nyanime.escritorio.nucleo.Fuentes
import java.awt.Desktop
import java.io.File
import javax.swing.JFileChooser

private fun tamano(bytes: Long) = if (bytes >= 1_000_000_000) "%.1f GB".format(bytes / 1e9) else "${bytes / 1_000_000} MB"

/** Pestaña Descargas: lo que se está bajando y lo guardado, por anime. Funciona sin internet. */
@Composable
fun PantallaDescargas() {
    val nav = LocalNav.current
    val lista by Descargas.lista.collectAsState()
    val cambios by Biblioteca.cambios.collectAsState()
    var borrar by remember { mutableStateOf<List<Descarga>?>(null) }
    var aviso by remember { mutableStateOf<String?>(null) }

    fun ver(d: Descarga) {
        if (Fuentes.porId(d.fuenteId) == null) { aviso = tr("Para verlo hace falta la extensión de esa web (Ajustes → Extensiones)."); return }
        if (!File(d.archivo).exists()) { aviso = tr("El archivo ya no está en la carpeta. Volvé a descargarlo desde la ficha."); return }
        val episodios = lista.filter { it.urlAnime == d.urlAnime && it.estado == EstadoDescarga.LISTA }.sortedBy { it.numero }
            .map { EpisodioFuente(it.numero, it.urlEpisodio, it.tituloEpisodio) }
        nav.ir(Pantalla.Reproducir(d.fuenteId, d.urlAnime, d.tituloAnime, d.imagen, episodios, episodios.indexOfFirst { it.urlEpisodio == d.urlEpisodio }))
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 32.dp, vertical = 24.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(tr("Descargas"), fontSize = 30.sp, fontWeight = FontWeight.Bold)
                val listas = lista.filter { it.estado == EstadoDescarga.LISTA }
                if (listas.isNotEmpty()) Text("${listas.size} ${if (listas.size == 1) tr("episodio") else tr("episodios")} · ${tamano(listas.sumOf { it.bytes })}", color = Colores.textoSuave, fontSize = 13.sp)
            }
            TextButton(onClick = { Descargas.carpeta.mkdirs(); runCatching { Desktop.getDesktop().open(Descargas.carpeta) } }) {
                Icon(Icons.Filled.FolderOpen, null); Spacer(Modifier.width(4.dp)); Text(tr("Abrir carpeta"))
            }
        }
        aviso?.let { Text(it, color = Colores.naranja, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp)) }
        Spacer(Modifier.height(16.dp))
        if (lista.isEmpty()) {
            Text(tr("Acá aparecen los episodios que guardes para ver sin internet. Se descargan desde la ficha de cada anime."), color = Colores.textoSuave)
            return@Column
        }
        val grupos = remember(lista) {
            lista.groupBy { it.urlAnime }.values.sortedWith(
                compareByDescending<List<Descarga>> { g -> g.any { it.estado != EstadoDescarga.LISTA } }.thenByDescending { g -> g.maxOf { it.fecha } })
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.fillMaxSize()) {
            items(grupos, key = { it.first().urlAnime }) { grupo ->
                val a = grupo.first()
                val vistos = remember(cambios, a.urlAnime) { Biblioteca.vistos(a.urlAnime) }
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Colores.superficie).padding(16.dp)) {
                    ImagenRemota(a.imagen, Modifier.width(90.dp).aspectRatio(0.7f).clip(RoundedCornerShape(8.dp))
                        .clickable { nav.ir(Pantalla.Ficha(a.urlAnime, a.tituloAnime, a.imagen)) })
                    Spacer(Modifier.width(16.dp))
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(a.tituloAnime, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val yaVistos = grupo.filter { it.estado == EstadoDescarga.LISTA && it.numero in vistos }
                            if (yaVistos.isNotEmpty()) TextButton(onClick = { borrar = yaVistos }) { Text(tr("Borrar vistos ({0})", yaVistos.size)) }
                            TextButton(onClick = { borrar = grupo }) { Text(tr("Borrar todo")) }
                        }
                        grupo.sortedBy { it.numero }.forEach { d ->
                            FilaDescarga(d, d.numero in vistos, alVer = { ver(d) }, alQuitar = {
                                if (d.estado == EstadoDescarga.LISTA) borrar = listOf(d) else Descargas.quitar(d)
                            })
                        }
                    }
                }
            }
        }
    }

    borrar?.let { lote ->
        AlertDialog(
            onDismissRequest = { borrar = null },
            title = { Text(if (lote.size == 1) tr("¿Borrar el episodio {0}?", lote[0].numero) else tr("¿Borrar {0} episodios?", lote.size)) },
            text = { Text(tr("{0}. Se borran los archivos de la PC ({1}).", lote[0].tituloAnime, tamano(lote.sumOf { it.bytes }))) },
            confirmButton = {
                Button(onClick = {
                    borrar = null
                    val fallaron = lote.count { !Descargas.quitar(it) }
                    aviso = if (fallaron > 0) tr("No se pudieron borrar {0} archivos: puede que estén abiertos en otro programa.", fallaron) else null
                }) { Text(tr("Borrar")) }
            },
            dismissButton = { TextButton(onClick = { borrar = null }) { Text(tr("Cancelar")) } }
        )
    }
}

@Composable
private fun FilaDescarga(d: Descarga, visto: Boolean, alVer: () -> Unit, alQuitar: () -> Unit) {
    val lista = d.estado == EstadoDescarga.LISTA
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(enabled = lista, onClick = alVer).padding(start = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(when (d.estado) {
            EstadoDescarga.LISTA -> Icons.Filled.PlayCircle
            EstadoDescarga.ERROR -> Icons.Filled.ErrorOutline
            else -> Icons.Filled.Download
        }, null, tint = when {
            d.estado == EstadoDescarga.ERROR -> Colores.rojo
            lista && !visto -> Colores.naranja
            else -> Colores.textoSuave
        })
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(tr("Episodio {0}", d.numero), color = if (visto) Colores.textoSuave else Colores.texto)
            val detalle = when (d.estado) {
                EstadoDescarga.LISTA -> tamano(d.bytes) + if (visto) tr(" · visto") else ""
                EstadoDescarga.EN_COLA -> tr("En cola")
                EstadoDescarga.BAJANDO -> (if (d.progreso >= 0) "${(d.progreso * 100).toInt()} % · " else "") + tamano(d.bytes)
                else -> d.detalle
            }
            Text(detalle, fontSize = 12.sp, color = if (d.estado == EstadoDescarga.ERROR) Colores.rojo else Colores.textoSuave)
            if (d.activa) {
                if (d.progreso >= 0) LinearProgressIndicator(progress = { d.progreso }, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp))
                else LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 4.dp))
            }
        }
        if (d.estado == EstadoDescarga.ERROR) TextButton(onClick = { Descargas.reintentar(d) }) { Text(tr("Reintentar")) }
        IconButton(onClick = alQuitar) {
            Icon(if (lista) Icons.Filled.Delete else Icons.Filled.Close, if (lista) tr("Borrar") else tr("Cancelar"), tint = Colores.textoSuave, modifier = Modifier.size(20.dp))
        }
    }
}

/** Botón de cada episodio en la ficha: descargar, progreso o ya descargado. */
@Composable
fun BotonDescarga(d: Descarga?, alDescargar: () -> Unit) {
    val nav = LocalNav.current
    when {
        d == null -> IconButton(onClick = alDescargar) {
            Icon(Icons.Filled.Download, tr("Descargar"), tint = Colores.textoSuave, modifier = Modifier.size(20.dp))
        }
        d.estado == EstadoDescarga.LISTA -> IconButton(onClick = { nav.raiz(Pantalla.Descargas) }) {
            Icon(Icons.Filled.DownloadDone, tr("Descargado"), tint = Colores.verde, modifier = Modifier.size(20.dp))
        }
        d.estado == EstadoDescarga.ERROR -> IconButton(onClick = alDescargar) {
            Icon(Icons.Filled.ErrorOutline, tr("Falló: reintentar"), tint = Colores.rojo, modifier = Modifier.size(20.dp))
        }
        else -> IconButton(onClick = { nav.raiz(Pantalla.Descargas) }) {
            if (d.estado == EstadoDescarga.BAJANDO && d.progreso >= 0) CircularProgressIndicator(progress = { d.progreso }, modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
            else if (d.activa) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            else Icon(Icons.Filled.Schedule, tr("En cola"), tint = Colores.naranja, modifier = Modifier.size(20.dp))
        }
    }
}

/** "Descargar…" de la lista de episodios: varios de una vez. */
@Composable
fun MenuDescargar(lista: List<EpisodioFuente>, vistos: Set<Int>, descargas: Map<String, Descarga>, alDescargar: (List<EpisodioFuente>) -> Unit) {
    var abierto by remember { mutableStateOf(false) }
    val faltan = lista.filter { descargas[it.urlEpisodio].let { d -> d == null || d.estado == EstadoDescarga.ERROR } }.sortedBy { it.numero }
    val sinVer = faltan.filter { it.numero !in vistos }
    Box {
        TextButton(enabled = faltan.isNotEmpty(), onClick = { abierto = true }) {
            Icon(Icons.Filled.Download, null); Spacer(Modifier.width(4.dp)); Text(tr("Descargar"))
        }
        DropdownMenu(abierto, { abierto = false }) {
            @Composable fun opcion(texto: String, episodios: List<EpisodioFuente>) {
                if (episodios.isNotEmpty()) DropdownMenuItem(text = { Text(texto) }, onClick = { abierto = false; alDescargar(episodios) })
            }
            if (sinVer.size > 5) opcion(tr("Los próximos 5 sin ver"), sinVer.take(5))
            opcion(tr("Todos los sin ver ({0})", sinVer.size), sinVer)
            if (faltan.size > sinVer.size) opcion(tr("Todos ({0})", faltan.size), faltan)
        }
    }
}

/** Sección de Ajustes: dónde se guardan. */
@Composable
fun AjustesDescargas() {
    var carpeta by remember { mutableStateOf(Descargas.carpeta) }
    Text(tr("Se guardan en: {0}", carpeta.absolutePath), fontSize = 14.sp)
    Text(tr("Si la cambiás, vale para las próximas descargas: las que ya tenés quedan donde están."), color = Colores.textoSuave, fontSize = 13.sp)
    TextButton(onClick = {
        val dialogo = JFileChooser(carpeta.takeIf { it.exists() } ?: File(System.getProperty("user.home")))
        dialogo.fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
        dialogo.dialogTitle = tr("Carpeta para las descargas")
        if (dialogo.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) {
            Descargas.cambiarCarpeta(dialogo.selectedFile)
            carpeta = Descargas.carpeta
        }
    }) { Text(tr("Cambiar carpeta")) }
}

/** Al cerrar con descargas en curso. */
@Composable
fun ConfirmarCierre(alCerrar: () -> Unit, alSeguir: () -> Unit) {
    AlertDialog(
        onDismissRequest = alSeguir,
        title = { Text(tr("Hay descargas en curso")) },
        text = { Text(tr("Si cerrás NyAnime se frenan. La próxima vez que la abras siguen solas (el episodio que se estaba bajando empieza de nuevo).")) },
        confirmButton = { Button(onClick = alSeguir) { Text(tr("Dejarla abierta")) } },
        dismissButton = { TextButton(onClick = alCerrar) { Text(tr("Cerrar igual")) } }
    )
}
