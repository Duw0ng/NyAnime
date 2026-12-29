package com.duwongsoftware.nyanime.escritorio.ui

import com.duwongsoftware.nyanime.idioma.tr
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.duwongsoftware.nyanime.api.FiltroFuente
import com.duwongsoftware.nyanime.api.Fuente
import com.duwongsoftware.nyanime.api.FuenteConFiltros
import com.duwongsoftware.nyanime.api.ResultadoBusqueda
import com.duwongsoftware.nyanime.escritorio.nucleo.Extensiones
import com.duwongsoftware.nyanime.escritorio.nucleo.Fuentes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Una página de resultados y si hay más. */
private data class Pagina(val animes: List<ResultadoBusqueda>, val hayMas: Boolean)

/** Pide la página [pagina] según lo que soporte la fuente: filtros propios, búsqueda, directorio o populares. */
private fun pedirPagina(f: Fuente, texto: String, filtros: Map<String, List<String>>, pagina: Int): Pagina {
    if (f is FuenteConFiltros) {
        val r = f.buscarConFiltros(texto, filtros, pagina)
        return Pagina(r.animes, pagina < r.ultimaPagina)
    }
    if (texto.isNotBlank()) return Pagina(if (pagina == 1) f.buscar(texto) else emptyList(), false)
    val dir = f.directorio(filtros.mapValues { it.value.firstOrNull().orEmpty() }.filterValues { it.isNotEmpty() }, pagina)
    if (dir.ultimaPagina > 0) return Pagina(dir.animes, pagina < dir.ultimaPagina)
    val pop = f.populares(pagina)
    return Pagina(pop, pop.isNotEmpty())
}

@Composable
fun PantallaExplorar() {
    val nav = LocalNav.current
    var fuente by remember { mutableStateOf(Fuentes.principal()) }
    val extensiones by Extensiones.cambios.collectAsState()
    LaunchedEffect(extensiones) { fuente = fuente?.let { Fuentes.porId(it.id) } ?: Fuentes.principal() }
    val f = fuente ?: return SinExtensiones()

    var texto by remember { mutableStateOf("") }
    var buscado by remember { mutableStateOf("") }
    var filtros by remember(f.id) { mutableStateOf<Map<String, List<String>>>(emptyMap()) }
    var mostrarFiltros by remember { mutableStateOf(false) }
    val definiciones by rememberCarga(f.id) {
        if (f is FuenteConFiltros) f.filtros()
        else f.generos().takeIf { it.isNotEmpty() }?.let { g ->
            listOf(FiltroFuente("genero", tr("Género"), g.map { com.duwongsoftware.nyanime.api.OpcionFiltro(it.id, it.nombre) }))
        }.orEmpty()
    }

    // Resultados acumulados (se suman páginas al llegar al final)
    val resultados = remember(f.id, buscado, filtros) { mutableStateListOf<ResultadoBusqueda>() }
    var pagina by remember(f.id, buscado, filtros) { mutableStateOf(0) }
    var hayMas by remember(f.id, buscado, filtros) { mutableStateOf(true) }
    var cargando by remember(f.id, buscado, filtros) { mutableStateOf(false) }
    var error by remember(f.id, buscado, filtros) { mutableStateOf<String?>(null) }
    val alcance = rememberCoroutineScope()

    fun cargarMas() {
        if (cargando || !hayMas) return
        cargando = true
        error = null
        val siguiente = pagina + 1
        alcance.launch {
            try {
                val p = withContext(Dispatchers.IO) {
                    // Sin FuenteConFiltros, el filtro de género usa porGenero
                    val genero = filtros["genero"]?.firstOrNull()
                    if (f !is FuenteConFiltros && genero != null && buscado.isBlank())
                        f.porGenero(genero, siguiente).let { Pagina(it, it.isNotEmpty()) }
                    else pedirPagina(f, buscado, filtros, siguiente)
                }
                val nuevos = p.animes.filter { n -> resultados.none { it.urlAnime == n.urlAnime } }
                resultados.addAll(nuevos)
                pagina = siguiente
                hayMas = p.hayMas && nuevos.isNotEmpty()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                error = e.message ?: e.javaClass.simpleName
            } finally {
                cargando = false
            }
        }
    }
    LaunchedEffect(f.id, buscado, filtros) { cargarMas() }

    val grilla = rememberLazyGridState()
    // Cuando se llega cerca del final, se pide la página siguiente
    val cercaDelFinal by remember {
        derivedStateOf {
            val ultimo = grilla.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            ultimo >= grilla.layoutInfo.totalItemsCount - 6
        }
    }
    LaunchedEffect(cercaDelFinal, resultados.size) { if (cercaDelFinal && pagina > 0) cargarMas() }

    Column(Modifier.fillMaxSize().padding(horizontal = 32.dp, vertical = 24.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(tr("Explorar"), fontSize = 30.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            SelectorFuente(f) { fuente = it }
        }
        Spacer(Modifier.height(16.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = texto,
                onValueChange = { texto = it },
                placeholder = { Text(tr("Buscar en {0}…", f.nombre)) },
                leadingIcon = { Icon(Icons.Filled.Search, null) },
                trailingIcon = {
                    if (texto.isNotEmpty()) IconButton(onClick = { texto = ""; buscado = "" }) { Icon(Icons.Filled.Close, tr("Borrar")) }
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { buscado = texto.trim() }),
                modifier = Modifier.weight(1f).onKeyEvent {
                    if (it.key == Key.Enter) { buscado = texto.trim(); true } else false
                }
            )
            Spacer(Modifier.width(12.dp))
            Button(onClick = { buscado = texto.trim() }, modifier = Modifier.height(52.dp)) { Text(tr("Buscar")) }
            val defs = (definiciones as? Carga.Listo)?.valor.orEmpty()
            if (defs.isNotEmpty()) {
                Spacer(Modifier.width(8.dp))
                val cuantos = filtros.values.sumOf { it.size }
                FilledTonalButton(onClick = { mostrarFiltros = !mostrarFiltros }, modifier = Modifier.height(52.dp)) {
                    Icon(Icons.Filled.FilterList, null)
                    Spacer(Modifier.width(6.dp))
                    Text(if (cuantos > 0) tr("Filtros ({0})", cuantos) else tr("Filtros"))
                }
            }
        }
        val defs = (definiciones as? Carga.Listo)?.valor.orEmpty()
        if (mostrarFiltros && defs.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            PanelFiltros(defs, filtros, alCambiar = { filtros = it }, alLimpiar = { filtros = emptyMap() })
        }
        Spacer(Modifier.height(16.dp))

        Box(Modifier.fillMaxSize()) {
            LazyVerticalGrid(
                GridCells.Adaptive(160.dp),
                state = grilla,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier.fillMaxSize().padding(end = 12.dp)
            ) {
                items(resultados, key = { it.urlAnime }) { a ->
                    TarjetaAnime(a.titulo, a.imagen, ancho = 200.dp, etiqueta = a.tipo.ifBlank { null }, subtitulo = a.estado) {
                        nav.ir(Pantalla.Ficha(a.urlAnime, a.titulo, a.imagen))
                    }
                }
                item(span = { GridItemSpan(maxLineSpan) }) {
                    when {
                        cargando -> Cargando()
                        error != null -> Column {
                            MensajeError(error!!) { cargarMas() }
                            if (resultados.isEmpty()) { Spacer(Modifier.height(20.dp)); EnOtrasWebs(f, buscado) { fuente = it } }
                        }
                        resultados.isEmpty() && pagina > 0 -> Column {
                            val conFiltros = filtros.values.any { it.isNotEmpty() }
                            Text(if (buscado.isBlank()) tr("No se encontró nada.") else tr("\"{0}\" no está en {1}", buscado, f.nombre) + if (conFiltros) tr(" con esos filtros.") else ".",
                                color = Colores.textoSuave, modifier = Modifier.padding(24.dp))
                            if (!conFiltros) EnOtrasWebs(f, buscado) { fuente = it }
                        }
                        else -> Spacer(Modifier.height(24.dp))
                    }
                }
            }
            VerticalScrollbar(rememberScrollbarAdapter(grilla), Modifier.align(Alignment.CenterEnd).fillMaxHeight())
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PanelFiltros(
    definiciones: List<FiltroFuente>,
    elegidos: Map<String, List<String>>,
    alCambiar: (Map<String, List<String>>) -> Unit,
    alLimpiar: () -> Unit
) {
    Surface(color = Colores.superficie, shape = MaterialTheme.shapes.medium) {
        Column(Modifier.fillMaxWidth().heightIn(max = 320.dp).verticalScroll(rememberScrollState()).padding(16.dp)) {
            definiciones.forEach { def ->
                Text(def.titulo, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(bottom = 6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    def.opciones.forEach { op ->
                        val actuales = elegidos[def.clave].orEmpty()
                        val marcado = op.valor in actuales || (actuales.isEmpty() && op.valor == def.porDefecto && def.porDefecto.isNotEmpty())
                        FilterChip(
                            selected = marcado,
                            onClick = {
                                val nuevos = when {
                                    def.multiple -> if (op.valor in actuales) actuales - op.valor else actuales + op.valor
                                    op.valor in actuales || op.valor == def.porDefecto -> emptyList()
                                    else -> listOf(op.valor)
                                }
                                alCambiar(if (nuevos.isEmpty()) elegidos - def.clave else elegidos + (def.clave to nuevos))
                            },
                            label = { Text(op.nombre, fontSize = 13.sp) }
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
            TextButton(onClick = alLimpiar) { Text(tr("Quitar filtros")) }
        }
    }
}

