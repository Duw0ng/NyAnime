package com.duwongsoftware.nyanime.escritorio.ui

import com.duwongsoftware.nyanime.idioma.tr
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.duwongsoftware.nyanime.api.Fuente
import com.duwongsoftware.nyanime.api.ResultadoBusqueda
import com.duwongsoftware.nyanime.escritorio.nucleo.Fuentes
import com.duwongsoftware.nyanime.escritorio.nucleo.OtraWeb
import com.duwongsoftware.nyanime.escritorio.nucleo.WebPreferida
import com.duwongsoftware.nyanime.sugerir.LibroWebs
import com.duwongsoftware.nyanime.sugerir.PorTitulo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * "Ver en:" de la ficha. Busca el anime recién al tocar otra web, y desde ahí esa queda como la preferida para él.
 * [cuantos]: episodios que tiene acá (0 = no se sabe).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VerEn(fuente: Fuente, url: String, titulo: String, imagen: String, cuantos: Int) {
    val otras = OtraWeb.otras(fuente)
    if (otras.isEmpty() || titulo.isBlank()) { Text(fuente.nombre, color = Colores.naranja, fontSize = 14.sp); return }
    val nav = LocalNav.current
    val alcance = rememberCoroutineScope()
    var trabajo by remember(url) { mutableStateOf<Job?>(null) }
    var buscando by remember(url) { mutableStateOf<String?>(null) }
    var aviso by remember(url) { mutableStateOf<String?>(null) }
    var dudosos by remember(url) { mutableStateOf<Pair<Fuente, List<ResultadoBusqueda>>?>(null) }

    fun pasar(hasta: LibroWebs.Lugar) {
        WebPreferida.elegir(LibroWebs.Lugar(fuente.id, url, titulo, imagen, hasta.seguro), hasta)
        nav.reemplazar(Pantalla.Ficha(hasta.url, hasta.titulo, hasta.imagen))
    }

    fun tocar(f: Fuente) {
        trabajo?.cancel()
        aviso = null
        dudosos = null
        WebPreferida.conocidas(url)[f.id]?.let { return pasar(it) }
        buscando = f.id
        trabajo = alcance.launch {
            try {
                val e = withContext(Dispatchers.IO) { OtraWeb.buscar(f, url, titulo, cuantos) }
                if (e != null) { buscando = null; pasar(LibroWebs.Lugar(f.id, e.urlAnime, e.titulo, e.imagen, cuantos > 0)); return@launch }
                // No es seguro que sea el mismo: que elija el usuario
                val parecidos = withContext(Dispatchers.IO) { f.buscar(PorTitulo.consulta(titulo)) }.distinctBy { it.urlAnime }.take(8)
                if (parecidos.isEmpty()) aviso = tr("No está en {0}", f.nombre) else dudosos = f to parecidos
                buscando = null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                android.util.Log.w("VerEn", "No se pudo buscar $titulo en ${f.nombre}: ${e.message}")
                aviso = tr("{0} no responde. Probá más tarde", f.nombre)
                buscando = null
            }
        }
    }

    Column {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.Center) {
            Text(tr("Ver en:"), color = Colores.textoSuave, fontSize = 14.sp, modifier = Modifier.align(Alignment.CenterVertically))
            // Siempre en el mismo orden, para que no salten al cambiar
            Fuentes.todas.forEach { f ->
                FilterChip(
                    selected = f.id == fuente.id, onClick = { if (f.id != fuente.id && buscando != f.id) tocar(f) }, label = { Text(f.nombre, fontSize = 13.sp) },
                    leadingIcon = if (buscando == f.id) { { CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp) } } else null
                )
            }
        }
        aviso?.let { Text(it, color = Colores.textoSuave, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp)) }
        dudosos?.let { (f, l) ->
            Text(tr("En {0} no hay uno igual. ¿Es alguno de estos?", f.nombre), fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp, bottom = 6.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                l.forEach { r ->
                    OutlinedButton(onClick = { pasar(LibroWebs.Lugar(f.id, r.urlAnime, r.titulo, r.imagen, false)) }) {
                        Text(r.titulo, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 320.dp))
                    }
                }
                TextButton(onClick = { dudosos = null }) { Text(tr("Ninguno")) }
            }
        }
    }
}

private class Hallazgo(val fuente: Fuente, val resultados: List<ResultadoBusqueda>)

/** En la búsqueda, cuando la web elegida no tiene nada (o no responde): en qué otras hay resultados para [texto]. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EnOtrasWebs(actual: Fuente, texto: String, alElegir: (Fuente) -> Unit) {
    val otras = OtraWeb.otras(actual)
    if (texto.isBlank() || otras.isEmpty()) return
    val carga by rememberCarga(actual.id, texto) {
        coroutineScope {
            otras.map { f -> f to async(Dispatchers.IO) { runCatching { f.buscar(texto) }.getOrDefault(emptyList()) } }
                .map { (f, r) -> Hallazgo(f, r.await()) }.filter { it.resultados.isNotEmpty() }
        }
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp)) {
        when (val c = carga) {
            is Carga.Cargando -> Cargando(texto = tr("Buscando en tus otras webs…"))
            is Carga.Error -> {}
            is Carga.Listo ->
                if (c.valor.isEmpty()) Text(tr("Tampoco se encontró en tus otras webs."), color = Colores.textoSuave)
                else {
                    Text(tr("Pero hay resultados en:"), fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(10.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        c.valor.forEach { h ->
                            Button(onClick = { alElegir(h.fuente) }) {
                                Text(h.fuente.nombre, fontWeight = FontWeight.SemiBold)
                                Text(" · " + h.resultados.first().titulo + if (h.resultados.size > 1) tr(" y {0} más", h.resultados.size - 1) else "",
                                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 300.dp))
                            }
                        }
                    }
                }
        }
    }
}
