package com.duwongsoftware.nyanime.escritorio.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** Colores de NyAnime: naranja de la app sobre fondo oscuro. */
object Colores {
    val naranja = Color(0xFFFF9D00)
    val naranjaOscuro = Color(0xFFC37F13)
    val fondo = Color(0xFF0E1015)
    val superficie = Color(0xFF171A21)
    val superficie2 = Color(0xFF20242D)
    val borde = Color(0xFF2C313C)
    val texto = Color(0xFFECEEF2)
    val textoSuave = Color(0xFF9AA0AC)
    val verde = Color(0xFF3DDC84)
    val rojo = Color(0xFFFF5A5F)
}

private val esquema = darkColorScheme(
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
    MaterialTheme(colorScheme = esquema, content = contenido)
}
