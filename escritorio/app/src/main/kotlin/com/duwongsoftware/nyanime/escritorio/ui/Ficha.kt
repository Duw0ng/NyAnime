package com.duwongsoftware.nyanime.escritorio.ui

import com.duwongsoftware.nyanime.idioma.trDato
import com.duwongsoftware.nyanime.idioma.tr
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
import com.duwongsoftware.nyanime.escritorio.nucleo.CuentasGuardadas
import com.duwongsoftware.nyanime.escritorio.nucleo.Descargas
import com.duwongsoftware.nyanime.escritorio.nucleo.EstadoWebs
import com.duwongsoftware.nyanime.escritorio.nucleo.Extensiones
import com.duwongsoftware.nyanime.escritorio.nucleo.Fuentes
import com.duwongsoftware.nyanime.escritorio.nucleo.OtraWeb
import com.duwongsoftware.nyanime.escritorio.nucleo.Recomendaciones
import com.duwongsoftware.nyanime.escritorio.nucleo.Seguimiento
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PantallaFicha(p: Pantalla.Ficha) {
    val nav = LocalNav.current
    val extensiones by Extensiones.cambios.collectAsState()
    val fuente = remember(p.url, extensiones) { Fuentes.paraFicha(p.url) }
    if (fuente == null) {
        Box(Modifier.fillMaxSize().padding(32.dp)) {
            MensajeError(tr("No hay ninguna extensión activa que abra animes de {0}.", Fuentes.webDe(p.url)))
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
    val fallo = ficha is Carga.Error || episodios is Carga.Error
    LaunchedEffect(fallo) { if (fallo) EstadoWebs.sospecha(fuente) }

    // Los géneros sirven para recomendar
    LaunchedEffect(datos) {
        if (datos != null) withContext(Dispatchers.IO) { Recomendaciones.anotar(p.url, datos.generos, datos.relacionados) }
    }

    fun reproducir(indice: Int) {
        if (indice !in lista.indices) return
        nav.ir(Pantalla.Reproducir(fuente.id, p.url, titulo, imagen, lista, indice))
    }

    val scroll = rememberScrollState()
    Box(Modifier.fillMaxSize()) {
        // Fondo con la portada borrosa
        ImagenRemota(imagen, Modifier.fillMaxWidth().height(420.dp).blur(40.dp))
        Box(Modifier.fillMaxWidth().height(420.dp).background(
            Brush.verticalGradient(listOf(Colores.fondo.copy(alpha = 0.6f), Colores.fondo))
        ))
        Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(32.dp)) {
            Row {
                ImagenRemota(imagen, Modifier.width(230.dp).aspectRatio(0.7f).clip(RoundedCornerShape(14.dp)))
                Spacer(Modifier.width(28.dp))
                Column(Modifier.weight(1f)) {
                    Text(titulo, fontSize = 32.sp, fontWeight = FontWeight.Bold, lineHeight = 38.sp)
                    Spacer(Modifier.height(6.dp))
                    VerEn(fuente, p.url, titulo, imagen, lista.size)
                    Spacer(Modifier.height(14.dp))
                    when (val f = ficha) {
                        is Carga.Cargando -> Cargando(Modifier.width(80.dp))
                        is Carga.Error -> MensajeError(f.mensaje) { recarga++ }
                        is Carga.Listo -> DatosFicha(f.valor)
                    }
                    Spacer(Modifier.height(18.dp))
                    FlowRow(verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
                                    lista.isEmpty() -> tr("Sin episodios")
                                    indiceSeguir != null -> tr("Continuar episodio {0}", lista[indice].numero)
                                    else -> tr("Ver episodio {0}", lista[indice].numero)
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
                            Text(if (favorito) tr("En favoritos") else tr("Agregar a favoritos"))
                        }
                        Spacer(Modifier.width(12.dp))
                        BotonListas(p.url, titulo, imagen)
                        Spacer(Modifier.width(12.dp))
                        BotonAviso(p.url, titulo, imagen, if (episodios is Carga.Listo) lista.maxOfOrNull { it.numero } ?: 0 else null)
                        if (SalaActiva.activa && lista.isNotEmpty()) {
                            Spacer(Modifier.width(12.dp))
                            OutlinedButton(
                                onClick = { SalaActiva.proponer(SalaActiva.medioDe(fuente, p.url, titulo, imagen, lista[indice])) },
                                modifier = Modifier.height(48.dp)
                            ) {
                                Icon(Icons.Filled.HowToVote, null)
                                Spacer(Modifier.width(6.dp))
                                Text(tr("Proponer en la sala"))
                            }
                        }
                        // Solo si hay una cuenta de AniList o MyAnimeList conectada
                        val cambiosCuentas by CuentasGuardadas.cambios.collectAsState()
                        if (titulo.isNotBlank() && remember(cambiosCuentas) { Seguimiento.conectados().isNotEmpty() }) {
                            var seguimiento by remember { mutableStateOf(false) }
                            Spacer(Modifier.width(12.dp))
                            OutlinedButton(onClick = { seguimiento = true }, modifier = Modifier.height(48.dp)) {
                                Icon(Icons.Filled.Sync, null)
                                Spacer(Modifier.width(6.dp))
                                Text(tr("Seguimiento"))
                            }
                            if (seguimiento) DialogoSeguimiento(p.url, titulo) { seguimiento = false }
                        }
                    }
                }
            }
            Spacer(Modifier.height(32.dp))

            when (val e = episodios) {
                is Carga.Cargando -> Cargando(texto = tr("Buscando episodios…"))
                is Carga.Error -> {
                    if (EstadoWebs.problema(fuente.id) != null) AvisoWeb(fuente) { recarga++ }
                    else MensajeError(tr("No se pudieron cargar los episodios: {0}", e.mensaje)) { recarga++ }
                    BuscarEnOtraWeb(fuente, p.url, titulo)
                }
                is Carga.Listo -> ListaEpisodios(e.valor, vistos, historial?.urlEpisodio, p.url, titulo, ::reproducir,
                    alDescargar = { eps -> Descargas.agregar(fuente.id, p.url, titulo, imagen, eps) },
                    alEncolar = if (SalaActiva.activa) { i -> SalaActiva.agregarACola(SalaActiva.medioDe(fuente, p.url, titulo, imagen, e.valor[i])) } else null)
            }

            if (datos != null) OrdenSaga(fuente, p.url, titulo, datos.relacionados)

            datos?.relacionados?.takeIf { it.isNotEmpty() }?.let { rel ->
                Spacer(Modifier.height(32.dp))
                TituloSeccion(tr("Relacionados"))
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
            f.totalEpisodios?.let { Etiqueta(tr("{0} episodios", it)) }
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
        trDato(texto), fontSize = 13.sp, color = color,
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
    titulo: String,
    reproducir: (Int) -> Unit,
    alDescargar: (List<EpisodioFuente>) -> Unit,
    alEncolar: ((Int) -> Unit)? = null
) {
    var descendente by remember { mutableStateOf(false) }
    var filtro by remember { mutableStateOf("") }
    val todas by Descargas.lista.collectAsState()
    val descargas = remember(todas, urlAnime) { todas.filter { it.urlAnime == urlAnime }.associateBy { it.urlEpisodio } }
    TituloSeccion(tr("Episodios ({0})", lista.size)) {
        OutlinedTextField(
            filtro, { filtro = it.filter(Char::isDigit) }, placeholder = { Text("Nº") }, singleLine = true,
            modifier = Modifier.width(110.dp).height(52.dp)
        )
        Spacer(Modifier.width(8.dp))
        MenuDescargar(lista, vistos, descargas, alDescargar)
        TextButton(onClick = { Biblioteca.marcar(urlAnime, lista.map { it.numero }, vistos.size < lista.size, titulo) }) {
            Text(if (vistos.size < lista.size) tr("Marcar todos vistos") else tr("Desmarcar todos"))
        }
        IconButton(onClick = { descendente = !descendente }) {
            Icon(if (descendente) Icons.Filled.ArrowDownward else Icons.Filled.ArrowUpward, tr("Orden"))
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
                Modifier.width(if (alEncolar != null) 300.dp else 260.dp).clip(RoundedCornerShape(10.dp))
                    .background(if (esUltimo) Colores.naranja.copy(alpha = 0.18f) else Colores.superficie)
                    .clickable { reproducir(i) }.padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Filled.PlayCircle, null, tint = if (visto) Colores.textoSuave else Colores.naranja)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(tr("Episodio {0}", ep.numero), fontWeight = FontWeight.Medium, color = if (visto) Colores.textoSuave else Colores.texto)
                    val t = ep.titulo.takeIf { it.isNotBlank() && !it.equals("Capitulo ${ep.numero}", true) && !it.equals("Episodio ${ep.numero}", true) }
                    if (t != null) Text(t, fontSize = 12.sp, color = Colores.textoSuave, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (alEncolar != null) IconButton(onClick = { alEncolar(i) }) {
                    Icon(Icons.Filled.PlaylistAdd, tr("Agregar a la cola de la sala"), tint = Colores.naranja, modifier = Modifier.size(20.dp))
                }
                BotonDescarga(descargas[ep.urlEpisodio]) { alDescargar(listOf(ep)) }
                IconButton(onClick = { Biblioteca.marcar(urlAnime, listOf(ep.numero), !visto, titulo) }) {
                    Icon(if (visto) Icons.Filled.Visibility else Icons.Filled.VisibilityOff,
                        if (visto) tr("Visto") else tr("Sin ver"), tint = if (visto) Colores.verde else Colores.textoSuave,
                        modifier = Modifier.size(20.dp))
                }
            }
        }
    }
}


/** La web no anda: ofrece abrir el mismo anime en otra, con los episodios vistos ya marcados. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BuscarEnOtraWeb(fuente: com.duwongsoftware.nyanime.api.Fuente, url: String, titulo: String) {
    if (titulo.isBlank() || OtraWeb.otras(fuente).isEmpty()) return
    val nav = LocalNav.current
    val resultado by rememberCarga(url, titulo) {
        coroutineScope {
            OtraWeb.otras(fuente).map { f ->
                async(Dispatchers.IO) { runCatching { OtraWeb.buscar(f, url, titulo, 0) }.getOrNull() }
            }.awaitAll().filterNotNull()
        }
    }
    Spacer(Modifier.height(16.dp))
    when (val r = resultado) {
        is Carga.Cargando -> Cargando(texto = tr("Buscando {0} en tus otras webs…", titulo))
        is Carga.Error -> {}
        is Carga.Listo ->
            if (r.valor.isEmpty()) Text(tr("Tampoco se encontró en tus otras webs."), color = Colores.textoSuave)
            else {
                Text(tr("Está en otras webs:"), fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(8.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    r.valor.forEach { e ->
                        Button(onClick = {
                            // Sin título no se anota en AniList / MyAnimeList: esos episodios ya estaban
                            val vistos = Biblioteca.vistos(url)
                            if (vistos.isNotEmpty()) Biblioteca.marcar(e.urlAnime, vistos, true)
                            nav.ir(Pantalla.Ficha(e.urlAnime, e.titulo, e.imagen, directa = true))
                        }) { Text(tr("{0} · {1} episodios", e.fuente.nombre, e.episodios.size)) }
                    }
                }
            }
    }
}
