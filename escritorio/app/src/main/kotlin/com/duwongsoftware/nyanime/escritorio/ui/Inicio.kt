package com.duwongsoftware.nyanime.escritorio.ui

import com.duwongsoftware.nyanime.idioma.tr
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Casino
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
import com.duwongsoftware.nyanime.api.ResultadoBusqueda
import com.duwongsoftware.nyanime.escritorio.nucleo.Biblioteca
import com.duwongsoftware.nyanime.escritorio.nucleo.CopiaInicio
import com.duwongsoftware.nyanime.escritorio.nucleo.EstadoWebs
import com.duwongsoftware.nyanime.escritorio.nucleo.Extensiones
import com.duwongsoftware.nyanime.escritorio.nucleo.Fuentes
import com.duwongsoftware.nyanime.escritorio.nucleo.UltimoInicio
import com.duwongsoftware.nyanime.escritorio.nucleo.WebPreferida

@Composable
fun PantallaInicio() {
    val nav = LocalNav.current
    var fuente by remember { mutableStateOf(Fuentes.principal()) }
    var recarga by remember { mutableStateOf(0) }
    // Se actualizó una extensión con la app abierta: se vuelve a cargar con la nueva
    val extensiones by Extensiones.cambios.collectAsState()
    var conEstas by remember { mutableStateOf(extensiones) }
    LaunchedEffect(extensiones) { if (extensiones != conEstas) { conEstas = extensiones; fuente = Fuentes.principal(); recarga++ } }
    val f = fuente ?: return SinExtensiones()

    val copia = UltimoInicio.copia
    @Composable
    fun animes(seccion: String, pedir: () -> List<ResultadoBusqueda>) =
        rememberSeccion(f.id, recarga, { copia.animes(f.id, seccion) }, { copia.guardarAnimes(f.id, seccion, it) }, pedir)
    val recientes by animes("recientes") { f.recientes() }
    val destacados by animes("destacados") { f.destacados() }
    val populares by animes("populares") { f.populares(1) }
    val horario by rememberSeccion(f.id, recarga, { copia.horario(f.id) }, { copia.guardarHorario(f.id, it) }) { f.horario() }
    // Si algo de lo que se ve es de antes, de cuándo es lo más viejo
    val deAntes = listOf(recientes, destacados, populares, horario).mapNotNull { (it as? Carga.Listo<*>)?.deAntes }.minOrNull()
    val secciones = listOf(recientes, destacados, populares, horario)
    // Si falló algo, o no vino nada de nada, se averigua qué le pasa a la web. Si anduvo, se olvida lo anterior
    val fallo = deAntes != null || secciones.any { it is Carga.Error } || secciones.all { (it as? Carga.Listo<*>)?.let { l -> (l.valor as? List<*>)?.isEmpty() } == true }
    val anduvo = secciones.all { it is Carga.Listo<*> } && !fallo
    LaunchedEffect(f.id, recarga, fallo, anduvo) { if (fallo) EstadoWebs.sospecha(f) else if (anduvo) EstadoWebs.olvidar(f.id) }
    val cambios by Biblioteca.cambios.collectAsState()
    val seguir = remember(cambios) { com.duwongsoftware.nyanime.sugerir.Titulos.sinRepetir(Biblioteca.historial().distinctBy { WebPreferida.clave(it.urlAnime) }) { it.titulo }.take(15) }

    val scroll = rememberScrollState()
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(horizontal = 32.dp, vertical = 24.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(tr("Inicio"), fontSize = 30.sp, fontWeight = FontWeight.Bold)
                    Text(tr("Lo último de {0}", f.nombre), color = Colores.textoSuave)
                }
                OutlinedButton(onClick = { nav.ir(Pantalla.Estrenos) }) {
                    Icon(Icons.Filled.CalendarMonth, null)
                    Spacer(Modifier.width(6.dp))
                    Text(tr("Estrenos"))
                }
                Spacer(Modifier.width(8.dp))
                Button(onClick = { nav.ir(Pantalla.QueMiro) }) {
                    Icon(Icons.Filled.Casino, null)
                    Spacer(Modifier.width(6.dp))
                    Text(tr("¿Qué miro?"))
                }
                Spacer(Modifier.width(8.dp))
                IconButton(onClick = { recarga++ }) { Icon(Icons.Filled.Refresh, tr("Recargar")) }
                Spacer(Modifier.width(8.dp))
                SelectorFuente(f) { fuente = it; Fuentes.elegirPrincipal(it) }
            }
            Spacer(Modifier.height(24.dp))

            if (EstadoWebs.problema(f.id) != null) AvisoWeb(f, Modifier.padding(bottom = 24.dp)) { recarga++ }
            else if (deAntes != null) MensajeError(
                tr("{0} no responde. Algunas secciones son de {1}.", f.nombre, CopiaInicio.hace(System.currentTimeMillis() - deAntes).let { if (it == tr("recién")) tr("hace un momento") else it }),
                Modifier.padding(bottom = 24.dp)
            ) { recarga++ }
            FilaEpisodiosNuevos()
            if (seguir.isNotEmpty()) {
                FilaAnimes(tr("Seguir viendo"), Carga.Listo(seguir), clave = { it.urlAnime }) { h ->
                    TarjetaAnime(h.titulo, h.imagen, etiqueta = "Ep ${h.numero}", progreso = h.progreso) {
                        nav.ir(Pantalla.Ficha(h.urlAnime, h.titulo, h.imagen))
                    }
                }
            }
            FilasRecomendadas(f, recarga)
            FilaAnimes(tr("Recién agregados"), recientes, clave = { it.urlAnime }, reintentar = { recarga++ }) { a ->
                TarjetaAnime(a.titulo, a.imagen, etiqueta = a.tipo.ifBlank { null }, subtitulo = a.estado) {
                    nav.ir(Pantalla.Ficha(a.urlAnime, a.titulo, a.imagen))
                }
            }
            FilaAnimes(tr("Destacados"), destacados, clave = { it.urlAnime }, reintentar = { recarga++ }) { a ->
                TarjetaAnime(a.titulo, a.imagen, etiqueta = a.tipo.ifBlank { null }) {
                    nav.ir(Pantalla.Ficha(a.urlAnime, a.titulo, a.imagen))
                }
            }
            FilaAnimes(tr("Populares"), populares, clave = { it.urlAnime }, reintentar = { recarga++ }) { a ->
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
    val grupos = remember(lista) { lista.groupBy { it.cuando.ifBlank { tr("Próximamente") } } }
    var elegido by remember(lista) { mutableStateOf(grupos.keys.first()) }
    Column(Modifier.fillMaxWidth().padding(bottom = 28.dp)) {
        TituloSeccion(tr("Horario de emisión"))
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
