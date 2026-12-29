package com.duwongsoftware.nyanime.escritorio.ui

import com.duwongsoftware.nyanime.idioma.tr
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.duwongsoftware.nyanime.escritorio.nucleo.Capturas
import kotlinx.coroutines.delay
import java.awt.Desktop
import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.Transferable
import java.awt.datatransfer.UnsupportedFlavorException
import java.io.File

/** "Captura guardada", con botones para copiarla o ver dónde quedó. */
@Composable
fun AvisoCaptura(modifier: Modifier) {
    val a = Capturas.aviso ?: return
    var copiado by remember(a) { mutableStateOf<String?>(null) }
    LaunchedEffect(a, copiado) {
        if (!a.trabajando) {
            delay(if (a.archivo != null && copiado == null) 8_000 else 4_000)
            if (Capturas.aviso === a) Capturas.aviso = null
        }
    }
    Row(
        modifier.widthIn(max = 620.dp).clip(RoundedCornerShape(12.dp)).background(Color(0xEE20242D)).padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp).heightIn(min = 40.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (a.trabajando) { CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp); Spacer(Modifier.width(12.dp)) }
        Text(copiado ?: a.texto, color = Color.White, fontSize = 14.sp, modifier = Modifier.weight(1f, fill = false))
        Spacer(Modifier.width(8.dp))
        a.archivo?.let { f ->
            TextButton(onClick = {
                copiado = runCatching {
                    Toolkit.getDefaultToolkit().systemClipboard.setContents(a.imagen?.let { ImagenCopiada(it) } ?: ArchivoCopiado(f), null)
                    tr("Listo: pegalo en Discord con Ctrl+V")
                }.getOrElse { tr("No se pudo copiar. Abrí la carpeta y arrastralo") }
            }) { Text(tr("Copiar")) }
            TextButton(onClick = { mostrarEnCarpeta(f) }) { Text(tr("Ver carpeta")) }
        }
    }
}

internal fun mostrarEnCarpeta(f: File) {
    runCatching {
        if (System.getProperty("os.name").orEmpty().startsWith("Windows")) ProcessBuilder("explorer.exe", "/select,", f.absolutePath).start()
        else Desktop.getDesktop().open(f.parentFile)
    }
}

/** Un archivo en el portapapeles, como si se hubiera copiado desde el Explorador. */
private class ArchivoCopiado(private val archivo: File) : Transferable {
    override fun getTransferDataFlavors() = arrayOf(DataFlavor.javaFileListFlavor)
    override fun isDataFlavorSupported(f: DataFlavor) = f == DataFlavor.javaFileListFlavor
    override fun getTransferData(f: DataFlavor): Any = if (f == DataFlavor.javaFileListFlavor) listOf(archivo) else throw UnsupportedFlavorException(f)
}
