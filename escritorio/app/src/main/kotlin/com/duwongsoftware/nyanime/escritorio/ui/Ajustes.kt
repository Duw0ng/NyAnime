package com.duwongsoftware.nyanime.escritorio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.duwongsoftware.nyanime.escritorio.nucleo.Datos
import com.duwongsoftware.nyanime.escritorio.nucleo.ExtensionInstalada
import com.duwongsoftware.nyanime.escritorio.nucleo.Extensiones
import com.duwongsoftware.nyanime.escritorio.nucleo.Fuentes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.awt.Desktop
import java.awt.FileDialog
import java.awt.Frame
import java.io.File

@Composable
fun PantallaAjustes() {
    var lista by remember { mutableStateOf(Extensiones.instaladas) }
    var principal by remember { mutableStateOf(Fuentes.principal()?.id) }
    var preguntar by remember { mutableStateOf<ExtensionInstalada?>(null) }
    val alcance = rememberCoroutineScope()

    fun recargar() {
        alcance.launch {
            lista = withContext(Dispatchers.IO) { Extensiones.cargar() }
            principal = Fuentes.principal()?.id
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 32.dp, vertical = 24.dp)) {
        Text("Ajustes", fontSize = 30.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(20.dp))

        TituloSeccion("Extensiones") {
            TextButton(onClick = { recargar() }) { Icon(Icons.Filled.Refresh, null); Spacer(Modifier.width(4.dp)); Text("Recargar") }
            TextButton(onClick = { runCatching { Desktop.getDesktop().open(Extensiones.carpetaUsuario) } }) {
                Icon(Icons.Filled.FolderOpen, null); Spacer(Modifier.width(4.dp)); Text("Abrir carpeta")
            }
            Button(onClick = {
                val dialogo = FileDialog(null as Frame?, "Elegí una extensión de NyAnime (.jar)", FileDialog.LOAD)
                dialogo.setFilenameFilter { _, nombre -> nombre.endsWith(".jar", true) }
                dialogo.isVisible = true
                val archivo = dialogo.file?.let { File(dialogo.directory, it) }
                if (archivo != null) {
                    Extensiones.agregar(archivo)
                    recargar()
                }
            }) { Icon(Icons.Filled.Add, null); Spacer(Modifier.width(4.dp)); Text("Agregar .jar") }
        }
        Text(
            "Las extensiones que vienen con NyAnime ya están activas. Las que agregues vos no se usan hasta que las marques como confiables: " +
                "una extensión es código que corre en tu PC, instalá solo las que sepas de dónde vienen.",
            color = Colores.textoSuave, fontSize = 13.sp, modifier = Modifier.padding(bottom = 12.dp)
        )
        if (lista.isEmpty()) Text("No hay extensiones.", color = Colores.textoSuave)
        lista.forEach { ext ->
            FilaExtension(
                ext,
                esPrincipal = ext.fuentes.any { it.id == principal },
                alConfiar = { preguntar = ext },
                alDesconfiar = { Extensiones.dejarDeConfiar(ext); recargar() },
                alQuitar = { Extensiones.quitar(ext); recargar() },
                alHacerPrincipal = { ext.fuentes.firstOrNull()?.let { Fuentes.elegirPrincipal(it); principal = it.id } }
            )
            Spacer(Modifier.height(10.dp))
        }

        Spacer(Modifier.height(24.dp))
        TituloSeccion("Acerca de")
        Text("NyAnime para escritorio ${System.getProperty("nyanime.version") ?: "(desarrollo)"}")
        Text("Datos guardados en: ${Datos.carpeta.absolutePath}", color = Colores.textoSuave, fontSize = 13.sp)
        Row {
            TextButton(onClick = { runCatching { Desktop.getDesktop().open(Datos.carpeta) } }) { Text("Abrir carpeta de datos") }
            TextButton(onClick = { runCatching { Desktop.getDesktop().open(Datos.archivo("nyanime.log")) } }) { Text("Ver registro") }
        }
    }

    preguntar?.let { ext ->
        AlertDialog(
            onDismissRequest = { preguntar = null },
            title = { Text("¿Confiar en ${ext.nombre}?") },
            text = {
                Text("Esta extensión va a poder correr código en tu PC con los mismos permisos que NyAnime.\n\n" +
                    "Archivo: ${ext.archivo.name}\nHuella: ${ext.huella.take(16)}…")
            },
            confirmButton = { Button(onClick = { Extensiones.confiar(ext); preguntar = null; recargar() }) { Text("Confiar") } },
            dismissButton = { TextButton(onClick = { preguntar = null }) { Text("Cancelar") } }
        )
    }
}

@Composable
private fun FilaExtension(
    ext: ExtensionInstalada,
    esPrincipal: Boolean,
    alConfiar: () -> Unit,
    alDesconfiar: () -> Unit,
    alQuitar: () -> Unit,
    alHacerPrincipal: () -> Unit
) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Colores.superficie).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Outlined.Extension, null, tint = if (ext.cargada) Colores.naranja else Colores.textoSuave, modifier = Modifier.size(32.dp))
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(ext.nombre, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                Spacer(Modifier.width(8.dp))
                Text("v${ext.version}", color = Colores.textoSuave, fontSize = 13.sp)
                if (esPrincipal) {
                    Spacer(Modifier.width(8.dp))
                    Text("Principal", color = Colores.naranja, fontSize = 12.sp)
                }
            }
            val estado = when {
                ext.error != null -> "Error: ${ext.error}"
                !ext.confiable -> "Sin activar (no es de confianza todavía)"
                else -> (if (ext.incluida) "Incluida con la app" else "Agregada por vos") +
                    " · " + ext.fuentes.joinToString { it.dominio }
            }
            Text(estado, color = if (ext.error != null) Colores.rojo else Colores.textoSuave, fontSize = 13.sp)
        }
        if (ext.cargada && !esPrincipal) TextButton(onClick = alHacerPrincipal) { Text("Usar como principal") }
        if (!ext.incluida) {
            if (ext.confiable) TextButton(onClick = alDesconfiar) { Text("Desactivar") }
            else Button(onClick = alConfiar) { Text("Confiar") }
            IconButton(onClick = alQuitar) { Icon(Icons.Filled.Delete, "Quitar", tint = Colores.textoSuave) }
        }
    }
}
