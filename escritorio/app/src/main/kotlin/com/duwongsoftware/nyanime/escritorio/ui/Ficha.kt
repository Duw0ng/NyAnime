package com.duwongsoftware.nyanime.escritorio.ui

import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.duwongsoftware.nyanime.api.EpisodioFuente
import com.duwongsoftware.nyanime.api.FichaAnime
import com.duwongsoftware.nyanime.escritorio.nucleo.AnimeGuardado
import com.duwongsoftware.nyanime.escritorio.nucleo.Biblioteca
import com.duwongsoftware.nyanime.escritorio.nucleo.Fuentes

@Composable
fun PantallaFicha(p: Pantalla.Ficha) {
    val nav = LocalNav.current
    val fuente = remember(p.url) { Fuentes.paraFicha(p.url) }
    if (fuente == null) {
        Box(Modifier.fillMaxSize().padding(32.dp)) {
            MensajeError("No hay ninguna extensión activa que abra animes de ${Fuentes.webDe(p.url)}.")
        }
        return
    }
    var recarga by remember { mutableStateOf(0) }
    val ficha by rememberCarga(p.url, recarga) { fuente.ficha(p.url) }
    val episodios by rememberCarga(p.url, recarga) { fuente.episodios(p.url) }
    val cambios by Biblioteca.cambios.collectAsState()
    val vistos = remember(cambios, p.url) { Biblioteca.vistos(p.url) }
    val historial = remember(cambios, p.url) { Biblioteca.historialDe(p.url) }
    val favorito = remember(cambios, p.url) { Biblioteca.esFavorito(p.url) }

    val datos = (ficha as? Carga.Listo)?.valor
    val titulo = datos?.titulo?.ifBlank { null } ?: p.titulo
    val imagen = datos?.imagen?.ifBlank { null } ?: p.imagen
    val lista = (episodios as? Carga.Listo)?.valor.orEmpty()

    fun reproducir(indice: Int) {
        if (indice !in lista.indices) return
        nav.ir(Pantalla.Reproducir(fuente.id, p.url, titulo, imagen, lista, indice))
    }

    val scroll = rememberScrollState()
    Box(Modifier.fillMaxSize()) {
        // Fondo con la portada borrosa
        ImagenRemota(imagen, Modifier.fillMaxWidth().height(420.dp).blur(40.dp))
        Box(Modifier.fillMaxWidth().height(420.dp).background(
            Brush.verticalGradient(listOf(Color(0x990E1015), Colores.fondo))
        ))
        Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(32.dp)) {
            Row {
                ImagenRemota(imagen, Modifier.width(230.dp).aspectRatio(0.7f).clip(RoundedCornerShape(14.dp)))
                Spacer(Modifier.width(28.dp))
                Column(Modifier.weight(1f)) {
                    Text(titulo, fontSize = 32.sp, fontWeight = FontWeight.Bold, lineHeight = 38.sp)
                    Spacer(Modifier.height(6.dp))
                    Text(fuente.nombre, color = Colores.naranja, fontSize = 14.sp)
                    Spacer(Modifier.height(14.dp))
                    when (val f = ficha) {
                        is Carga.Cargando -> Cargando(Modifier.width(80.dp))
                        is Carga.Error -> MensajeError(f.mensaje) { recarga++ }
                        is Carga.Listo -> DatosFicha(f.valor)
                    }
                    Spacer(Modifier.height(18.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val indiceSeguir = historial?.let { h -> lista.indexOfFirst { it.urlEpisodio == h.urlEpisodio } }?.takeIf { it >= 0 }
                        val siguienteSinVer = lista.indexOfFirst { it.numero !in vistos }.takeIf { it >= 0 } ?: 0
                        val indice = indiceSeguir ?: siguienteSinVer
                        Button(
                            onClick = { reproducir(indice) },
                            enabled = lista.isNotEmpty(),
                            modifier = Modifier.height(48.dp)
                        ) {
                            Icon(Icons.Filled.PlayArrow, null)
                            Spacer(Modifier.width(6.dp))
                            Text(
                                when {
                                    lista.isEmpty() -> "Sin episodios"
                                    indiceSeguir != null -> "Continuar episodio ${lista[indice].numero}"
                                    else -> "Ver episodio ${lista[indice].numero}"
                                }, fontSize = 16.sp
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        OutlinedButton(
                            onClick = { Biblioteca.alternarFavorito(AnimeGuardado(p.url, titulo, imagen, fuente.id)) },
                            modifier = Modifier.height(48.dp)
                        ) {
                            Icon(if (favorito) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder, null,
                                tint = if (favorito) Colores.naranja else Colores.texto)
                            Spacer(Modifier.width(6.dp))
                            Text(if (favorito) "En favoritos" else "Agregar a favoritos")
                        }
                    }
                }
            }
            Spacer(Modifier.height(32.dp))

            when (val e = episodios) {
                is Carga.Cargando -> Cargando(texto = "Buscando episodios…")
                is Carga.Error -> MensajeError("No se pudieron cargar los episodios: ${e.mensaje}") { recarga++ }
                is Carga.Listo -> ListaEpisodios(e.valor, vistos, historial?.urlEpisodio, p.url, ::reproducir,
                    alEncolar = if (SalaActiva.activa) { i -> SalaActiva.agregarACola(SalaActiva.medioDe(fuente, p.url, titulo, imagen, e.valor[i])) } else null)
            }

            datos?.relacionados?.takeIf { it.isNotEmpty() }?.let { rel ->
                Spacer(Modifier.height(32.dp))
                TituloSeccion("Relacionados")
                LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    items(rel, key = { it.urlAnime }) { a ->
                        TarjetaAnime(a.titulo, a.imagen, etiqueta = a.tipo.ifBlank { null }) {
                            nav.ir(Pantalla.Ficha(a.urlAnime, a.titulo, a.imagen))
                        }
                    }
                }
            }
        }
        VerticalScrollbar(rememberScrollbarAdapter(scroll), Modifier.align(Alignment.CenterEnd).fillMaxHeight())
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DatosFicha(f: FichaAnime) {
    var expandida by remember { mutableStateOf(false) }
    Column {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (f.estado.isNotBlank()) Etiqueta(f.estado, Colores.naranja)
            f.totalEpisodios?.let { Etiqueta("$it episodios") }
            f.datos.forEach { (k, v) -> if (v.isNotBlank()) Etiqueta("$k: $v") }
        }
        if (f.generos.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                f.generos.forEach { Etiqueta(it, Colores.textoSuave) }
            }
        }
        if (f.sinopsis.isNotBlank()) {
            Spacer(Modifier.height(14.dp))
            Text(
                f.sinopsis, color = Colores.texto.copy(alpha = 0.85f), fontSize = 15.sp, lineHeight = 22.sp,
                maxLines = if (expandida) Int.MAX_VALUE else 5, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 900.dp).clickable { expandida = !expandida }
            )
        }
    }
}

@Composable
private fun Etiqueta(texto: String, color: Color = Colores.texto) {
    Text(
        texto, fontSize = 13.sp, color = color,
        modifier = Modifier.clip(RoundedCornerShape(8.dp)).border(1.dp, color.copy(alpha = 0.4f), RoundedCornerShape(8.dp))
            .padding(horizontal = 10.dp, vertical = 4.dp)
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ListaEpisodios(
    lista: List<EpisodioFuente>,
    vistos: Set<Int>,
    ultimo: String?,
    urlAnime: String,
    reproducir: (Int) -> Unit,
    alEncolar: ((Int) -> Unit)? = null
) {
    var descendente by remember { mutableStateOf(false) }
    var filtro by remember { mutableStateOf("") }
    TituloSeccion("Episodios (${lista.size})") {
        OutlinedTextField(
            filtro, { filtro = it.filter(Char::isDigit) }, placeholder = { Text("Nº") }, singleLine = true,
            modifier = Modifier.width(110.dp).height(52.dp)
        )
        Spacer(Modifier.width(8.dp))
        TextButton(onClick = { Biblioteca.marcar(urlAnime, lista.map { it.numero }, vistos.size < lista.size) }) {
            Text(if (vistos.size < lista.size) "Marcar todos vistos" else "Desmarcar todos")
        }
        IconButton(onClick = { descendente = !descendente }) {
            Icon(if (descendente) Icons.Filled.ArrowDownward else Icons.Filled.ArrowUpward, "Orden")
        }
    }
    val indices = lista.indices.let { if (descendente) it.reversed() else it.toList() }
        .filter { filtro.isBlank() || lista[it].numero.toString().contains(filtro) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        indices.forEach { i ->
            val ep = lista[i]
            val visto = ep.numero in vistos
            val esUltimo = ep.urlEpisodio == ultimo
            Row(
                Modifier.width(if (alEncolar != null) 260.dp else 220.dp).clip(RoundedCornerShape(10.dp))
                    .background(if (esUltimo) Colores.naranja.copy(alpha = 0.18f) else Colores.superficie)
                    .clickable { reproducir(i) }.padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Filled.PlayCircle, null, tint = if (visto) Colores.textoSuave else Colores.naranja)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text("Episodio ${ep.numero}", fontWeight = FontWeight.Medium, color = if (visto) Colores.textoSuave else Colores.texto)
                    val t = ep.titulo.takeIf { it.isNotBlank() && !it.equals("Capitulo ${ep.numero}", true) && !it.equals("Episodio ${ep.numero}", true) }
                    if (t != null) Text(t, fontSize = 12.sp, color = Colores.textoSuave, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (alEncolar != null) IconButton(onClick = { alEncolar(i) }) {
                    Icon(Icons.Filled.PlaylistAdd, "Agregar a la cola de la sala", tint = Colores.naranja, modifier = Modifier.size(20.dp))
                }
                IconButton(onClick = { Biblioteca.marcar(urlAnime, listOf(ep.numero), !visto) }) {
                    Icon(if (visto) Icons.Filled.Visibility else Icons.Filled.VisibilityOff,
                        if (visto) "Visto" else "Sin ver", tint = if (visto) Colores.verde else Colores.textoSuave,
                        modifier = Modifier.size(20.dp))
                }
            }
        }
    }
}
