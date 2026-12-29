package com.duwongsoftware.nyanime.escritorio.ui

import com.duwongsoftware.nyanime.idioma.tr
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.duwongsoftware.nyanime.escritorio.nucleo.Avisos
import com.duwongsoftware.nyanime.escritorio.nucleo.Biblioteca
import com.duwongsoftware.nyanime.escritorio.nucleo.Estreno
import com.duwongsoftware.nyanime.escritorio.nucleo.Estrenos
import com.duwongsoftware.nyanime.escritorio.nucleo.Fuentes
import com.duwongsoftware.nyanime.escritorio.nucleo.MisListas
import com.duwongsoftware.nyanime.sincro.Dias
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val HORA = DateTimeFormatter.ofPattern("HH:mm")
private fun fechaDe(e: Estreno) = Instant.ofEpochMilli(e.momento).atZone(ZoneId.systemDefault())

/** El calendario de la semana, con lo que se sigue marcado. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PantallaEstrenos() {
    val nav = LocalNav.current
    val alcance = rememberCoroutineScope()
    var recarga by remember { mutableStateOf(0) }
    val carga by rememberCarga(recarga) { Estrenos.semana(forzar = recarga > 0) }
    val lista = (carga as? Carga.Listo)?.valor.orEmpty()
    val avisos by Avisos.lista.collectAsState()
    val cambios by Biblioteca.cambios.collectAsState()
    val enListas by MisListas.cambios.collectAsState()
    val seguidos by produceState<Map<Estreno, Estrenos.Seguido>>(emptyMap(), lista, avisos, cambios, enListas) {
        value = withContext(Dispatchers.Default) { Estrenos.seguidos(lista) }
    }
    var dia by remember { mutableStateOf(LocalDate.now()) }
    var solo by remember { mutableStateOf(false) }
    var buscando by remember { mutableStateOf<Estreno?>(null) }
    var aviso by remember { mutableStateOf<String?>(null) }
    val ahora by produceState(System.currentTimeMillis()) { while (true) { delay(30_000); value = System.currentTimeMillis() } }

    fun abrir(e: Estreno) {
        val s = seguidos[e]
        if (s != null) { nav.ir(Pantalla.Ficha(s.url, s.titulo, s.imagen)); return }
        val f = Fuentes.principal() ?: return
        if (buscando != null) return
        buscando = e
        aviso = null
        alcance.launch {
            val r = try { withContext(Dispatchers.IO) { Estrenos.buscar(f, e) } } catch (x: CancellationException) { throw x } catch (x: Throwable) {
                aviso = tr("No se pudo buscar en {0}", f.nombre)
                buscando = null
                return@launch
            }
            buscando = null
            if (r != null) nav.ir(Pantalla.Ficha(r.urlAnime, r.titulo, r.imagen)) else aviso = tr("{0} todavía no está en {1}", e.titulo, f.nombre)
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 32.dp, vertical = 24.dp)) {
        Text(tr("Calendario de estrenos"), fontSize = 30.sp, fontWeight = FontWeight.Bold)
        Text(tr("Los próximos 7 días, en tu horario. En las webs el episodio suele aparecer un rato después."), color = Colores.textoSuave)
        Spacer(Modifier.height(18.dp))
        when (val c = carga) {
            is Carga.Cargando -> Cargando(texto = tr("Buscando los estrenos…"))
            is Carga.Error -> MensajeError(tr("No se pudo cargar el calendario: {0}", c.mensaje)) { recarga++ }
            is Carga.Listo -> {
                val hoy = LocalDate.now()
                val porDia = remember(lista) { lista.groupBy { fechaDe(it).toLocalDate() } }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    (0 until Estrenos.DIAS).map { hoy.plusDays(it.toLong()) }.forEach { d ->
                        val nombre = when (d) { hoy -> tr("Hoy"); hoy.plusDays(1) -> tr("Mañana"); else -> Dias.SEMANA[d.dayOfWeek.value - 1].replaceFirstChar { it.uppercase() } + " ${d.dayOfMonth}" }
                        val mios = porDia[d].orEmpty().count { it in seguidos }
                        FilterChip(dia == d, { dia = d }, { Text(if (mios > 0) "$nombre · $mios ★" else nombre) })
                    }
                }
                if (seguidos.isNotEmpty()) Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(solo, { solo = it })
                    Spacer(Modifier.width(10.dp))
                    Text(tr("Solo lo que sigo"))
                }
                aviso?.let { Text(it, color = Colores.naranja, fontSize = 14.sp, modifier = Modifier.padding(top = 6.dp)) }
                Spacer(Modifier.height(14.dp))
                val deHoy = porDia[dia].orEmpty().filter { !solo || it in seguidos }
                if (deHoy.isEmpty()) Text(if (solo) tr("Este día no sale nada de lo que seguís.") else tr("No hay estrenos para este día."), color = Colores.textoSuave)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    deHoy.forEach { e -> TarjetaEstreno(e, e in seguidos, ahora, buscando == e) { abrir(e) } }
                }
            }
        }
    }
}

@Composable
private fun TarjetaEstreno(e: Estreno, sigue: Boolean, ahora: Long, buscando: Boolean, alClick: () -> Unit) {
    val falta = (e.momento - ahora) / 60_000
    val cuando = when {
        falta < -30 -> tr("ya salió")
        falta <= 0 -> tr("saliendo ahora")
        falta < 60 -> tr("en {0} min", falta)
        falta < 24 * 60 -> tr("en {0} h", falta / 60) + (if (falta % 60 > 0) " ${falta % 60} min" else "")
        else -> null
    }
    val forma = RoundedCornerShape(10.dp)
    Row(
        Modifier.width(360.dp).alpha(if (falta < -30 && !sigue) 0.6f else 1f).clip(forma).background(Colores.superficie)
            .then(if (sigue) Modifier.border(2.dp, Colores.naranja, forma) else Modifier).clickable(onClick = alClick).padding(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ImagenRemota(e.imagen, Modifier.size(56.dp, 78.dp).clip(RoundedCornerShape(6.dp)))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(e.titulo, maxLines = 2, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
            Text(tr("Episodio {0} · {1}", e.episodio, fechaDe(e).format(HORA)), color = Colores.naranja, fontSize = 13.sp)
            (if (buscando) tr("Buscando…") else cuando)?.let { Text(it, color = Colores.textoSuave, fontSize = 12.sp) }
        }
        if (sigue) Icon(Icons.Filled.Star, tr("Lo seguís"), tint = Colores.naranja, modifier = Modifier.size(18.dp))
    }
}
