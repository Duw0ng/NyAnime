package com.duwongsoftware.nyanime.escritorio.ui

import com.duwongsoftware.nyanime.idioma.tr
import android.util.Log
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.duwongsoftware.nyanime.escritorio.nucleo.Respaldo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import java.time.LocalDate

/** Sección de Ajustes: exportar e importar los datos (el mismo archivo sirve en Android y en la PC). */
@Composable
fun AjustesRespaldo() {
    var ocupado by remember { mutableStateOf(false) }
    var mensaje by remember { mutableStateOf<String?>(null) }
    val alcance = rememberCoroutineScope()

    fun hacer(tarea: () -> String) {
        ocupado = true
        mensaje = null
        alcance.launch {
            try {
                mensaje = withContext(Dispatchers.IO) { tarea() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("Respaldo", "Falló el respaldo", e)
                mensaje = tr("No se pudo completar: {0}", e.message ?: tr("error desconocido"))
            } finally {
                ocupado = false
            }
        }
    }

    fun elegir(modo: Int, titulo: String): File? {
        val dialogo = FileDialog(null as Frame?, titulo, modo)
        dialogo.file = if (modo == FileDialog.SAVE) "NyAnime-respaldo-${LocalDate.now()}.json" else "*.json"
        dialogo.isVisible = true
        return dialogo.file?.let { File(dialogo.directory, it) }
    }

    Text(tr("Favoritos, historial con el minuto visto, episodios vistos, avisos y vínculos de seguimiento. El archivo sirve también en la app de Android ") +
        tr("(Ajustes → Respaldo). Importar suma lo del archivo: no borra nada. No incluye tus cuentas ni los ajustes."),
        color = Colores.textoSuave, fontSize = 13.sp, modifier = Modifier.padding(bottom = 10.dp))
    Row {
        Button(enabled = !ocupado, onClick = {
            elegir(FileDialog.SAVE, tr("Guardar respaldo"))?.let { f ->
                val destino = if (f.name.endsWith(".json", true)) f else File(f.path + ".json")
                hacer { destino.writeText(Respaldo.exportar(), Charsets.UTF_8); tr("Respaldo guardado en {0}", destino.path) }
            }
        }) { Icon(Icons.Filled.FileUpload, null); Spacer(Modifier.width(6.dp)); Text(tr("Exportar")) }
        Spacer(Modifier.width(10.dp))
        OutlinedButton(enabled = !ocupado, onClick = {
            elegir(FileDialog.LOAD, tr("Elegí un respaldo de NyAnime"))?.let { f -> hacer { Respaldo.importar(f.readText(Charsets.UTF_8)) } }
        }) { Icon(Icons.Filled.FileDownload, null); Spacer(Modifier.width(6.dp)); Text(tr("Importar")) }
    }
    if (ocupado) LinearProgressIndicator(Modifier.width(260.dp).padding(top = 10.dp))
    mensaje?.let { Text(it, color = Colores.naranja, fontSize = 14.sp, modifier = Modifier.padding(top = 10.dp)) }
}
