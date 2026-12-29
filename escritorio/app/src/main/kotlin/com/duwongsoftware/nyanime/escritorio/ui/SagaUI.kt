package com.duwongsoftware.nyanime.escritorio.ui

import com.duwongsoftware.nyanime.idioma.tr
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.duwongsoftware.nyanime.api.Fuente
import com.duwongsoftware.nyanime.api.ResultadoBusqueda
import com.duwongsoftware.nyanime.escritorio.nucleo.Biblioteca
import com.duwongsoftware.nyanime.escritorio.nucleo.Datos
import com.duwongsoftware.nyanime.escritorio.nucleo.Estrenos
import com.duwongsoftware.nyanime.sugerir.Obra
import com.duwongsoftware.nyanime.sugerir.PorTitulo
import com.duwongsoftware.nyanime.sugerir.Sagas
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val sagas by lazy { Sagas(Datos.archivo("sagas.json")) }

/** En la ficha: las temporadas, películas y OVAs en el orden en que salieron, con lo que ya se vio. No se muestra si es una sola. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OrdenSaga(fuente: Fuente, url: String, titulo: String, relacionados: List<ResultadoBusqueda>) {
    val nav = LocalNav.current
    val alcance = rememberCoroutineScope()
    val obras by produceState<List<Obra>>(emptyList(), titulo) {
        if (titulo.isBlank()) return@produceState
        value = withContext(Dispatchers.IO) { sagas.guardada(titulo) } ?: run {
            delay(1_200) // si solo se pasa por la ficha, no hace falta
            try { withContext(Dispatchers.IO) { sagas.de(titulo) } } catch (e: CancellationException) { throw e } catch (e: Throwable) {
                android.util.Log.w("Sagas", "Sin el orden de $titulo: ${e.message}")
                emptyList()
            }
        }
    }
    if (obras.size < 2) return
    val cambios by Biblioteca.cambios.collectAsState()
    // El link de cada una, si ya se conoce: primero los de esta web
    val links = remember(obras, relacionados, cambios) {
        val conocidos = relacionados.map { it.titulo to it.urlAnime } + Biblioteca.historial().map { it.titulo to it.urlAnime } + Biblioteca.favoritos().map { it.titulo to it.urlAnime }
        val aca = PorTitulo(conocidos.filter { fuente.esDeEstaFuente(it.second) })
        val otras = PorTitulo(conocidos)
        obras.associate { o -> o.id to if (o.actual) url else aca.buscar(o.titulo, o.otroTitulo) ?: otras.buscar(o.titulo, o.otroTitulo) }
    }
    val vistos = remember(links, cambios) { links.mapValues { (_, u) -> u?.let { Biblioteca.vistos(it).size } ?: 0 } }
    val sigue = remember(obras, vistos) { Sagas.sigue(obras) { vistos[it.id] ?: 0 }.takeIf { vistos.values.any { v -> v > 0 } } }
    val hayExtras = obras.any { !it.principal }
    var todas by remember(obras) { mutableStateOf(obras.size <= 12) }
    var buscando by remember { mutableStateOf<Int?>(null) }
    var aviso by remember(url) { mutableStateOf<String?>(null) }

    fun abrir(o: Obra) {
        if (o.actual || buscando != null) return
        val u = links[o.id]
        if (u != null) { nav.ir(Pantalla.Ficha(u, o.titulo, "")); return }
        buscando = o.id
        aviso = null
        alcance.launch {
            try {
                val r = withContext(Dispatchers.IO) { Estrenos.buscar(fuente, o.titulo, o.otroTitulo) }
                if (r != null) nav.ir(Pantalla.Ficha(r.urlAnime, r.titulo, r.imagen)) else aviso = tr("{0} no está en {1}", o.titulo, fuente.nombre)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                aviso = tr("No se pudo buscar en {0}", fuente.nombre)
            } finally {
                buscando = null
            }
        }
    }

    Column(Modifier.fillMaxWidth().padding(top = 32.dp)) {
        TituloSeccion(tr("Orden para ver"))
        Text(tr("Por fecha de estreno.") + (if (hayExtras) tr(" Lo que dice \"opcional\" se puede saltear sin perderse la historia.") else ""), color = Colores.textoSuave, fontSize = 13.sp)
        aviso?.let { Text(it, color = Colores.naranja, fontSize = 14.sp, modifier = Modifier.padding(top = 4.dp)) }
        Spacer(Modifier.height(12.dp))
        val lista = if (todas) obras else obras.filter { it.principal || it.actual }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            lista.forEachIndexed { i, o ->
                val avance = Sagas.avance(o, vistos[o.id] ?: 0)
                val forma = RoundedCornerShape(10.dp)
                Row(
                    Modifier.width(340.dp).alpha(if (o.sinEstrenar) 0.6f else 1f).clip(forma).background(Colores.superficie)
                        .then(if (o.actual) Modifier.border(2.dp, Colores.naranja, forma) else Modifier)
                        .clickable(enabled = !o.actual && !o.sinEstrenar) { abrir(o) }.padding(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.size(28.dp).clip(CircleShape).background(if (avance == tr("Vista")) Colores.verde else Colores.superficie2), contentAlignment = Alignment.Center) {
                        if (avance == tr("Vista")) Icon(Icons.Filled.Check, tr("Vista"), tint = Color.Black, modifier = Modifier.size(18.dp))
                        else Text("${i + 1}", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.width(10.dp))
                    ImagenRemota(o.imagen, Modifier.size(48.dp, 68.dp).clip(RoundedCornerShape(6.dp)))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(o.titulo, maxLines = 2, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium, fontSize = 14.sp)
                        Text(o.detalle + if (o.principal) "" else tr(" · opcional"), color = Colores.textoSuave, fontSize = 12.sp)
                        val nota = when {
                            buscando == o.id -> tr("Buscando…")
                            o.actual -> listOfNotNull(tr("Estás acá"), avance).joinToString(" · ")
                            o.id == sigue?.id -> listOfNotNull(tr("Te toca esta"), avance).joinToString(" · ")
                            else -> avance
                        }
                        if (nota != null) Text(nota, color = Colores.naranja, fontSize = 12.sp)
                    }
                }
            }
        }
        if (hayExtras && obras.size > 12) TextButton(onClick = { todas = !todas }) {
            Text(if (todas) tr("Mostrar solo la historia principal") else tr("Mostrar también {0} opcionales", obras.count { !it.principal && !it.actual }))
        }
    }
}
