package com.duwongsoftware.nyanime.escritorio.ui

import com.duwongsoftware.nyanime.idioma.tr
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.duwongsoftware.nyanime.escritorio.nucleo.ReglasTema

internal fun colorDe(rgb: Int) = Color(0xFF000000L or (rgb.toLong() and 0xFFFFFFL))

/**
 * Para elegir un color cualquiera, con el mouse o escribiendo su código. [ajustar] lo aclara u oscurece para que se
 * pueda leer; [muestra] enseña cómo queda.
 */
@Composable
fun SelectorColor(titulo: String, inicial: Int, ajustar: (Int) -> Int, muestra: @Composable (Int) -> Unit, alCerrar: () -> Unit, alElegir: (Int) -> Unit) {
    val hsv = remember { java.awt.Color.RGBtoHSB((inicial shr 16) and 255, (inicial shr 8) and 255, inicial and 255, null) }
    var tono by remember { mutableStateOf(hsv[0]) }
    var fuerza by remember { mutableStateOf(hsv[1]) }
    var brillo by remember { mutableStateOf(hsv[2]) }
    var codigo by remember { mutableStateOf(ReglasTema.texto(inicial)) }
    val elegido = java.awt.Color.HSBtoRGB(tono, fuerza, brillo) and 0xFFFFFF
    val final = ajustar(elegido)
    fun movido() { codigo = ReglasTema.texto(java.awt.Color.HSBtoRGB(tono, fuerza, brillo)) }

    AlertDialog(
        onDismissRequest = alCerrar,
        title = { Text(titulo) },
        text = {
            Column(Modifier.width(340.dp)) {
                Canvas(Modifier.fillMaxWidth().height(180.dp).clip(RoundedCornerShape(10.dp)).arrastrar { x, y -> fuerza = x; brillo = 1 - y; movido() }) {
                    drawRect(Brush.horizontalGradient(listOf(Color.White, Color.hsv((tono * 360f).coerceIn(0f, 360f), 1f, 1f))))
                    drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
                    val p = Offset(fuerza * size.width, (1 - brillo) * size.height)
                    drawCircle(Color.Black, 9.dp.toPx(), p, style = Stroke(1.dp.toPx()))
                    drawCircle(Color.White, 8.dp.toPx(), p, style = Stroke(2.dp.toPx()))
                }
                Spacer(Modifier.height(14.dp))
                Canvas(Modifier.fillMaxWidth().height(22.dp).clip(RoundedCornerShape(11.dp)).arrastrar { x, _ -> tono = x; movido() }) {
                    drawRect(Brush.horizontalGradient((0..6).map { Color.hsv(it * 60f, 1f, 1f) }))
                    val x = (tono * size.width).coerceIn(9.dp.toPx(), size.width - 9.dp.toPx())
                    drawCircle(Color.Black, 9.dp.toPx(), Offset(x, size.height / 2), style = Stroke(1.dp.toPx()))
                    drawCircle(Color.White, 8.dp.toPx(), Offset(x, size.height / 2), style = Stroke(3.dp.toPx()))
                }
                Spacer(Modifier.height(16.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        codigo,
                        { t ->
                            codigo = t.take(7)
                            ReglasTema.leer(codigo)?.let { c ->
                                val n = java.awt.Color.RGBtoHSB((c shr 16) and 255, (c shr 8) and 255, c and 255, null)
                                if (n[1] > 0f && n[2] > 0f) tono = n[0] // los grises no tienen tono: queda el que estaba
                                fuerza = n[1]; brillo = n[2]
                            }
                        },
                        label = { Text(tr("Código")) }, singleLine = true, isError = ReglasTema.leer(codigo) == null, modifier = Modifier.width(130.dp)
                    )
                    Spacer(Modifier.width(16.dp))
                    Box(Modifier.weight(1f)) { muestra(final) }
                }
                Text(
                    if (final != elegido) tr("Lo ajusté un poco para que se pueda leer.") else "",
                    color = Colores.textoSuave, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp).heightIn(min = 18.dp)
                )
            }
        },
        confirmButton = { Button(onClick = { alElegir(final); alCerrar() }) { Text(tr("Usar")) } },
        dismissButton = { TextButton(onClick = alCerrar) { Text(tr("Cancelar")) } }
    )
}

/** Avisa por dónde va el mouse mientras está apretado, de 0 a 1 en cada sentido. */
@Composable
private fun Modifier.arrastrar(mover: (Float, Float) -> Unit): Modifier {
    val ultimo by rememberUpdatedState(mover)
    return pointerInput(Unit) {
        awaitEachGesture {
            fun ir(p: Offset) = ultimo((p.x / size.width).coerceIn(0f, 1f), (p.y / size.height).coerceIn(0f, 1f))
            val primero = awaitFirstDown()
            ir(primero.position)
            primero.consume()
            while (true) {
                val c = awaitPointerEvent().changes.firstOrNull { it.id == primero.id } ?: break
                if (!c.pressed) break
                ir(c.position)
                c.consume()
            }
        }
    }
}

/** Cómo queda un color resaltado o un fondo. */
@Composable
internal fun MuestraTema(acento: Color, fondo: Color, tarjeta: Color, borde: Color) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(fondo).border(1.dp, borde, RoundedCornerShape(10.dp)).padding(10.dp)) {
        Text(tr("Así queda"), color = Colores.texto, fontSize = 12.sp)
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.clip(RoundedCornerShape(8.dp)).background(acento).padding(horizontal = 10.dp, vertical = 4.dp)) { Text(tr("Botón"), color = Color.Black, fontSize = 12.sp) }
            Spacer(Modifier.width(8.dp))
            Box(Modifier.clip(RoundedCornerShape(8.dp)).background(tarjeta).padding(horizontal = 10.dp, vertical = 4.dp)) { Text(tr("Texto"), color = acento, fontSize = 12.sp) }
        }
    }
}
