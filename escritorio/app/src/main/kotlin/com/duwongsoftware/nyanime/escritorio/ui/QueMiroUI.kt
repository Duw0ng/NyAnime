package com.duwongsoftware.nyanime.escritorio.ui

import com.duwongsoftware.nyanime.idioma.trFrase
import com.duwongsoftware.nyanime.idioma.tr
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Casino
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.duwongsoftware.nyanime.escritorio.nucleo.Biblioteca
import com.duwongsoftware.nyanime.escritorio.nucleo.Fuentes
import com.duwongsoftware.nyanime.escritorio.nucleo.MisListas
import com.duwongsoftware.nyanime.escritorio.nucleo.Sugerencias
import com.duwongsoftware.nyanime.sincro.Listas
import com.duwongsoftware.nyanime.sugerir.Origen
import com.duwongsoftware.nyanime.sugerir.Propuesta
import com.duwongsoftware.nyanime.sugerir.QueMiro
import com.duwongsoftware.nyanime.sugerir.Tiempo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** "¿Qué miro?": cuánto tiempo hay, de qué género, y sale una propuesta. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PantallaQueMiro() {
    val nav = LocalNav.current
    val alcance = rememberCoroutineScope()
    var tiempo by remember { mutableStateOf<Tiempo?>(null) }
    var genero by remember { mutableStateOf<String?>(null) }
    var propias by remember { mutableStateOf<List<Propuesta>>(emptyList()) }
    var nuevas by remember { mutableStateOf<List<Propuesta>>(emptyList()) }
    var deGenero by remember { mutableStateOf<Map<String, List<Propuesta>>>(emptyMap()) }
    var pendientes by remember { mutableStateOf(1) }
    var salieron by remember { mutableStateOf<Set<String>>(emptySet()) }
    var actual by remember { mutableStateOf<Propuesta?>(null) }
    var abriendo by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    suspend fun <T> pedir(si: T, que: () -> T): T = try { withContext(Dispatchers.IO) { que() } } catch (e: CancellationException) { throw e } catch (e: Throwable) {
        android.util.Log.w("QueMiro", "No se pudo completar", e)
        si
    }
    LaunchedEffect(Unit) {
        propias = pedir(emptyList()) { Sugerencias.rapidas() }
        Fuentes.principal()?.let { f -> nuevas = pedir(emptyList()) { Sugerencias.nuevas(f) } }
        if (pedir(false) { Sugerencias.completar() }) propias = pedir(propias) { Sugerencias.rapidas() }
        pendientes--
    }
    LaunchedEffect(genero) {
        val g = genero ?: return@LaunchedEffect
        val f = Fuentes.principal() ?: return@LaunchedEffect
        if (g in deGenero) return@LaunchedEffect
        pendientes++
        try { deGenero = deGenero + (g to pedir(emptyList()) { Sugerencias.deGenero(f, g) }) } finally { pendientes-- }
    }

    val todas = remember(propias, nuevas, deGenero, genero) { (propias + nuevas + genero?.let { deGenero[it] }.orEmpty()).distinctBy { it.url.trimEnd('/') } }
    fun otra() {
        error = null
        actual?.let { salieron = salieron + it.url }
        // Si ya salieron todas, se empieza de nuevo (sin repetir la última)
        actual = QueMiro.elegir(todas, tiempo, genero, salieron)
            ?: QueMiro.elegir(todas, tiempo, genero, setOfNotNull(actual?.url)).also { salieron = emptySet() } ?: QueMiro.elegir(todas, tiempo, genero)
    }
    // Al cambiar lo elegido, o cuando llega lo primero, sale una sola
    LaunchedEffect(tiempo, genero) { salieron = emptySet(); actual = null; otra() }
    LaunchedEffect(todas) { if (actual == null) otra() }

    fun ver(p: Propuesta) {
        val f = Fuentes.paraFicha(p.url) ?: return
        abriendo = true
        error = null
        alcance.launch {
            val eps = pedir(emptyList<com.duwongsoftware.nyanime.api.EpisodioFuente>()) { f.episodios(p.url) }
            abriendo = false
            val vistos = Biblioteca.vistos(p.url)
            val i = p.episodio?.let { n -> eps.indexOfFirst { it.numero == n } }?.takeIf { it >= 0 } ?: eps.indexOfFirst { it.numero !in vistos }.takeIf { it >= 0 } ?: 0
            if (eps.isEmpty()) error = tr("No se pudieron cargar los episodios. Probá con otra o abrí la ficha.")
            else nav.ir(Pantalla.Reproducir(f.id, p.url, p.titulo, p.imagen, eps, i))
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 32.dp, vertical = 24.dp)) {
        Text(tr("¿Qué miro?"), fontSize = 30.sp, fontWeight = FontWeight.Bold)
        Text(tr("Sale de lo que dejaste empezado, tu lista Para ver y tus recomendaciones"), color = Colores.textoSuave)
        Spacer(Modifier.height(20.dp))
        Text(tr("¿Cuánto tiempo tenés?"), fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(tiempo == null, { tiempo = null }, { Text(tr("Me da igual")) })
            Tiempo.values().forEach { t -> FilterChip(tiempo == t, { tiempo = t }, { Text(t.nombre) }) }
        }
        Spacer(Modifier.height(12.dp))
        Text(tr("¿De qué tenés ganas?"), fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(genero == null, { genero = null }, { Text(tr("Cualquiera")) })
            QueMiro.GENEROS.forEach { g -> FilterChip(genero == g, { genero = g }, { Text(trFrase(g)) }) }
        }
        Spacer(Modifier.height(24.dp))

        val p = actual
        if (p == null) {
            if (pendientes > 0) Cargando(texto = tr("Buscando algo para vos…"))
            else Text(tr("No encontré nada así. Probá con otro género u otro tiempo, o guardá animes en tu lista Para ver."), color = Colores.textoSuave)
        } else Row(Modifier.widthIn(max = 900.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Colores.superficie).padding(20.dp)) {
            ImagenRemota(p.imagen, Modifier.width(190.dp).aspectRatio(0.7f).clip(RoundedCornerShape(12.dp)))
            Spacer(Modifier.width(24.dp))
            Column(Modifier.weight(1f)) {
                Text(QueMiro.porQue(p), color = Colores.naranja, fontSize = 14.sp)
                Spacer(Modifier.height(4.dp))
                Text(p.titulo, fontSize = 26.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold, maxLines = 3, overflow = TextOverflow.Ellipsis)
                QueMiro.alcanza(p, tiempo)?.let { Spacer(Modifier.height(8.dp)); Text(it, color = Colores.textoSuave) }
                Spacer(Modifier.height(20.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { ver(p) }, enabled = !abriendo) {
                        Icon(Icons.Filled.PlayArrow, null)
                        Spacer(Modifier.width(6.dp))
                        Text(if (abriendo) tr("Abriendo…") else if (p.origen == Origen.SEGUIR) tr("Ver episodio {0}", p.episodio) else tr("Ver ahora"))
                    }
                    OutlinedButton(onClick = { otra() }) { Icon(Icons.Filled.Casino, null); Spacer(Modifier.width(6.dp)); Text(tr("Otra")) }
                    TextButton(onClick = { nav.ir(Pantalla.Ficha(p.url, p.titulo, p.imagen)) }) { Text(tr("Abrir la ficha")) }
                    if (p.origen == Origen.NUEVO) {
                        val cambios by MisListas.cambios.collectAsState()
                        val guardado = remember(cambios, p.url) { Listas.PARA_VER in MisListas.listas.de(p.url) }
                        TextButton(onClick = { MisListas.listas.poner(p.url, p.titulo, p.imagen, Listas.PARA_VER, !guardado) }) { Text(if (guardado) tr("✓ En Para ver") else tr("Guardar en Para ver")) }
                    }
                }
                error?.let { Text(it, color = Colores.rojo, fontSize = 14.sp, modifier = Modifier.padding(top = 10.dp)) }
            }
        }
        if (p != null && pendientes > 0) Text(tr("Sigo buscando más opciones…"), color = Colores.textoSuave, fontSize = 13.sp, modifier = Modifier.padding(top = 12.dp))
    }
}
