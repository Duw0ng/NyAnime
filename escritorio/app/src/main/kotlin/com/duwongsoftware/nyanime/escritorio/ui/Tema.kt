package com.duwongsoftware.nyanime.escritorio.ui

import com.duwongsoftware.nyanime.idioma.Idioma
import com.duwongsoftware.nyanime.idioma.tr
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.duwongsoftware.nyanime.escritorio.nucleo.Ajustes
import com.duwongsoftware.nyanime.escritorio.nucleo.ReglasTema

private const val ACENTO_INICIAL = 0xFF9D00
private const val FONDO_INICIAL = 0x0E1015

/** El color que resalta (botones, barras, lo elegido). Tienen que ser claros: encima va texto negro. */
enum class Acento(val nombre: String, val color: Color, val oscuro: Color) {
    NARANJA(tr("Naranja"), Color(0xFFFF9D00), Color(0xFFC37F13)),
    AMARILLO(tr("Amarillo"), Color(0xFFFFD53D), Color(0xFFC2A02A)),
    VERDE(tr("Verde"), Color(0xFF4ADE80), Color(0xFF37A560)),
    CELESTE(tr("Celeste"), Color(0xFF3DD6E0), Color(0xFF2D9FA7)),
    AZUL(tr("Azul"), Color(0xFF6BB5FF), Color(0xFF4C86C2)),
    VIOLETA(tr("Violeta"), Color(0xFFBE9BFF), Color(0xFF8D70C4)),
    ROSA(tr("Rosa"), Color(0xFFFF8AC4), Color(0xFFC26593)),
    ROJO(tr("Rojo"), Color(0xFFFF7B72), Color(0xFFC25A53))
}

enum class Fondo(val nombre: String, val fondo: Color, val superficie: Color, val superficie2: Color, val borde: Color) {
    OSCURO(tr("Oscuro"), Color(0xFF0E1015), Color(0xFF171A21), Color(0xFF20242D), Color(0xFF2C313C)),
    NEGRO(tr("Negro"), Color(0xFF000000), Color(0xFF0E0E10), Color(0xFF1A1A1E), Color(0xFF2A2A30)),
    NOCHE(tr("Azul noche"), Color(0xFF0A101E), Color(0xFF121A2D), Color(0xFF1B2640), Color(0xFF2A3757)),
    UVA(tr("Uva"), Color(0xFF130D1C), Color(0xFF1D1529), Color(0xFF291F3A), Color(0xFF3A2D50)),
    BOSQUE(tr("Bosque"), Color(0xFF0A1410), Color(0xFF121F1A), Color(0xFF1B2D26), Color(0xFF294038))
}

/**
 * Colores de NyAnime. Cambian al elegir otro tema en Ajustes → Apariencia ("naranja" es el color que resalta,
 * que de fábrica es el de la app).
 */
object Colores {
    private const val PROPIO = "PROPIO"

    /** Los elegidos de la lista; null si son los personalizados. */
    var acento by mutableStateOf(if (Ajustes.texto("tema_acento") == PROPIO) null else Acento.entries.firstOrNull { it.name == Ajustes.texto("tema_acento") } ?: Acento.NARANJA)
        private set
    var tema by mutableStateOf(if (Ajustes.texto("tema_fondo") == PROPIO) null else Fondo.entries.firstOrNull { it.name == Ajustes.texto("tema_fondo") } ?: Fondo.OSCURO)
        private set

    /** Los personalizados (0xRRGGBB). Quedan guardados aunque después se elija uno de la lista; null si todavía no hay. */
    var acentoPropio by mutableStateOf(ReglasTema.leer(Ajustes.texto("tema_acento_propio"))?.let(ReglasTema::acento))
        private set
    var fondoPropio by mutableStateOf(ReglasTema.leer(Ajustes.texto("tema_fondo_propio"))?.let(ReglasTema::fondo))
        private set

    fun elegir(a: Acento) { acento = a; Ajustes.poner("tema_acento", a.name) }
    fun elegir(f: Fondo) { tema = f; Ajustes.poner("tema_fondo", f.name) }
    fun acentoPersonal(rgb: Int) {
        acentoPropio = rgb; acento = null
        Ajustes.poner("tema_acento_propio", ReglasTema.texto(rgb)); Ajustes.poner("tema_acento", PROPIO)
    }
    fun fondoPersonal(rgb: Int) {
        fondoPropio = rgb; tema = null
        Ajustes.poner("tema_fondo_propio", ReglasTema.texto(rgb)); Ajustes.poner("tema_fondo", PROPIO)
    }

    private val propio get() = fondoPropio ?: FONDO_INICIAL

    val naranja: Color get() = acento?.color ?: colorDe(acentoPropio ?: ACENTO_INICIAL)
    val naranjaOscuro: Color get() = acento?.oscuro ?: colorDe(ReglasTema.acentoOscuro(acentoPropio ?: ACENTO_INICIAL))
    val fondo: Color get() = tema?.fondo ?: colorDe(propio)
    val superficie: Color get() = tema?.superficie ?: colorDe(ReglasTema.superficies(propio).first)
    val superficie2: Color get() = tema?.superficie2 ?: colorDe(ReglasTema.superficies(propio).second)
    val borde: Color get() = tema?.borde ?: colorDe(ReglasTema.superficies(propio).third)
    val texto = Color(0xFFECEEF2)
    val textoSuave = Color(0xFF9AA0AC)
    val verde = Color(0xFF3DDC84)
    val rojo = Color(0xFFFF5A5F)
}

private fun esquema() = darkColorScheme(
    primary = Colores.naranja,
    onPrimary = Color.Black,
    primaryContainer = Colores.naranjaOscuro,
    onPrimaryContainer = Color.Black,
    secondary = Colores.naranja,
    onSecondary = Color.Black,
    secondaryContainer = Colores.superficie2,
    onSecondaryContainer = Colores.texto,
    background = Colores.fondo,
    onBackground = Colores.texto,
    surface = Colores.superficie,
    onSurface = Colores.texto,
    surfaceVariant = Colores.superficie2,
    onSurfaceVariant = Colores.textoSuave,
    surfaceContainer = Colores.superficie,
    surfaceContainerHigh = Colores.superficie2,
    surfaceContainerHighest = Colores.superficie2,
    surfaceContainerLow = Colores.superficie,
    outline = Colores.borde,
    outlineVariant = Colores.borde,
    error = Colores.rojo
)

@Composable
fun TemaNyAnime(contenido: @Composable () -> Unit) {
    val colores = remember(Colores.naranja, Colores.fondo, Colores.tema) { esquema() }
    MaterialTheme(colorScheme = colores, content = contenido)
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun AjustesIdioma() {
    val alAbrir = remember { idiomaAlAbrir }
    var elegido by remember { mutableStateOf(com.duwongsoftware.nyanime.escritorio.nucleo.Ajustes.texto("idioma") ?: Idioma.Opcion.AUTOMATICO.name) }
    Text("Idioma / Language", fontSize = 15.sp)
    FlowRow(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(Idioma.Opcion.AUTOMATICO to tr("Automático"), Idioma.Opcion.ESPANOL to "Español", Idioma.Opcion.INGLES to "English").forEach { (cual, nombre) ->
            androidx.compose.material3.FilterChip(elegido == cual.name, {
                elegido = cual.name
                com.duwongsoftware.nyanime.escritorio.nucleo.Ajustes.poner("idioma", cual.name)
            }, { Text(nombre) })
        }
    }
    if (elegido != alAbrir) Text("Cerrá NyAnime y volvé a abrirla para ver el cambio · Close and reopen NyAnime to see the change", fontSize = 13.sp, color = Colores.naranja)
    androidx.compose.foundation.layout.Spacer(Modifier.padding(top = 16.dp))
}

/** El idioma con el que se abrió la app (cambia recién al reabrirla). */
private val idiomaAlAbrir by lazy { com.duwongsoftware.nyanime.escritorio.nucleo.Ajustes.texto("idioma") ?: Idioma.Opcion.AUTOMATICO.name }

/** Ajustes → Apariencia. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AjustesTema() {
    AjustesIdioma()
    var eligiendoColor by remember { mutableStateOf(false) }
    var eligiendoFondo by remember { mutableStateOf(false) }

    Text(tr("Color"), fontSize = 15.sp)
    FlowRow(Modifier.padding(top = 10.dp, bottom = 18.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Acento.entries.forEach { a ->
            CirculoColor(a.nombre, Brush.linearGradient(listOf(a.color, a.color)), a == Colores.acento) { Colores.elegir(a) }
        }
        val propio = Colores.acentoPropio
        // Sin color propio todavía, el círculo muestra todos; al tocarlo se elige
        val pincel = if (propio != null) Brush.linearGradient(listOf(colorDe(propio), colorDe(propio))) else Brush.sweepGradient((0..6).map { Color.hsv(it * 60f, 0.6f, 1f) })
        CirculoColor(tr("El tuyo"), pincel, Colores.acento == null, editar = true) { eligiendoColor = true }
    }
    Text(tr("Fondo"), fontSize = 15.sp)
    FlowRow(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Fondo.entries.forEach { f -> TarjetaFondo(f.nombre, f.fondo, f.superficie2, f.borde, f == Colores.tema) { Colores.elegir(f) } }
        val propio = Colores.fondoPropio ?: FONDO_INICIAL
        val s = ReglasTema.superficies(propio)
        TarjetaFondo(tr("El tuyo"), colorDe(propio), colorDe(s.second), colorDe(s.third), Colores.tema == null, editar = true) { eligiendoFondo = true }
    }

    if (eligiendoColor) SelectorColor(
        tr("Tu color"), Colores.acentoPropio ?: 0xFF9BD0, ReglasTema::acento,
        { MuestraTema(colorDe(it), Colores.fondo, Colores.superficie2, Colores.borde) }, { eligiendoColor = false }, { Colores.acentoPersonal(it) }
    )
    if (eligiendoFondo) SelectorColor(
        tr("Tu fondo"), Colores.fondoPropio ?: 0x1A1024, ReglasTema::fondo,
        { c -> ReglasTema.superficies(c).let { MuestraTema(Colores.naranja, colorDe(c), colorDe(it.second), colorDe(it.third)) } }, { eligiendoFondo = false }, { Colores.fondoPersonal(it) }
    )
}

@Composable
private fun CirculoColor(nombre: String, pincel: Brush, elegido: Boolean, editar: Boolean = false, onClick: () -> Unit) {
    Column(Modifier.width(66.dp).clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick).padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(38.dp).clip(CircleShape).background(pincel), contentAlignment = Alignment.Center) {
            if (elegido) Icon(Icons.Filled.Check, tr("Elegido"), tint = Color.Black)
            else if (editar) Icon(Icons.Filled.Edit, tr("Elegir un color"), Modifier.size(18.dp), tint = Color.Black)
        }
        Spacer(Modifier.height(6.dp))
        Text(nombre, fontSize = 12.sp, color = if (elegido) Colores.texto else Colores.textoSuave, maxLines = 1)
    }
}

@Composable
private fun TarjetaFondo(nombre: String, fondo: Color, tarjeta: Color, borde: Color, elegido: Boolean, editar: Boolean = false, onClick: () -> Unit) {
    Column(
        Modifier.width(118.dp).clip(RoundedCornerShape(12.dp)).background(fondo)
            .border(if (elegido) 2.dp else 1.dp, if (elegido) Colores.naranja else borde, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick).padding(12.dp)
    ) {
        Box(Modifier.fillMaxWidth().height(20.dp).clip(RoundedCornerShape(5.dp)).background(tarjeta))
        Spacer(Modifier.height(6.dp))
        Box(Modifier.fillMaxWidth(0.6f).height(8.dp).clip(RoundedCornerShape(4.dp)).background(Colores.naranja))
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(nombre, fontSize = 13.sp, color = Colores.texto, maxLines = 1)
            if (editar) { Spacer(Modifier.width(6.dp)); Icon(Icons.Filled.Edit, tr("Elegir un fondo"), Modifier.size(14.dp), tint = Colores.textoSuave) }
        }
    }
}
