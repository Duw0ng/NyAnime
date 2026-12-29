package com.duwongsoftware.nyanime.escritorio.ui

import com.duwongsoftware.nyanime.idioma.tr
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.duwongsoftware.nyanime.escritorio.nucleo.ExtensionInstalada
import com.duwongsoftware.nyanime.escritorio.nucleo.ListasAjenas
import com.duwongsoftware.nyanime.extensiones.ListasExtensiones
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Extensiones publicadas por otras personas: agregar su lista e instalar desde acá. [alInstalar] pregunta si se confía en ella. */
@Composable
internal fun ListasDeOtros(instaladas: List<ExtensionInstalada>, alInstalar: (ExtensionInstalada) -> Unit) {
    var urls by remember { mutableStateOf(ListasAjenas.urls) }
    var resultado by remember { mutableStateOf<ListasAjenas.Resultado?>(null) }
    var campo by remember { mutableStateOf("") }
    var mensaje by remember { mutableStateOf<String?>(null) }
    var trabajando by remember { mutableStateOf<String?>(null) }
    val alcance = rememberCoroutineScope()
    LaunchedEffect(urls) { resultado = null; resultado = if (urls.isEmpty()) null else withContext(Dispatchers.IO) { ListasAjenas.traer() } }

    fun hacer(cual: String, tarea: suspend () -> Unit) {
        trabajando = cual
        mensaje = null
        alcance.launch {
            try { tarea() }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { mensaje = tr("No se pudo: {0}", e.message ?: tr("sin conexión")) }
            finally { trabajando = null }
        }
    }

    Spacer(Modifier.height(8.dp))
    Text(tr("Listas de otras personas"), fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
    Text(tr("Si alguien publica sus extensiones, agregá su lista y las vas a ver acá. NyAnime no las revisa: agregá solo las de gente en la que confíes."),
        color = Colores.textoSuave, fontSize = 13.sp, modifier = Modifier.padding(bottom = 8.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(campo, { campo = it; mensaje = null }, singleLine = true, modifier = Modifier.width(420.dp), placeholder = { Text(tr("usuario/repositorio, o el link a un .json")) })
        Spacer(Modifier.width(10.dp))
        Button(enabled = trabajando == null && campo.isNotBlank(), onClick = {
            val url = ListasExtensiones.normalizar(campo)
            if (url == null) mensaje = tr("Tiene que ser usuario/repositorio o un link https a un .json")
            else if (url in urls) mensaje = tr("Ya la agregaste")
            else hacer("lista") {
                val hay = withContext(Dispatchers.IO) { ListasExtensiones.traer(url, windows = true) }
                ListasAjenas.poner(urls + url)
                urls = urls + url
                campo = ""
                if (hay.isEmpty()) mensaje = tr("Agregada, pero todavía no tiene extensiones para Windows")
            }
        }) { Text(if (trabajando == "lista") tr("Agregando…") else tr("Agregar")) }
    }
    mensaje?.let { Text(it, color = Colores.textoSuave, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp)) }
    Spacer(Modifier.height(8.dp))
    for (u in urls) Row(verticalAlignment = Alignment.CenterVertically) {
        val nombre = ListasExtensiones.nombre(u)
        Text(nombre, fontSize = 14.sp)
        if (resultado?.caidas?.contains(nombre) == true) Text(tr("  no responde"), color = Colores.rojo, fontSize = 13.sp)
        TextButton(onClick = { ListasAjenas.poner(urls - u); urls = urls - u }) { Text(tr("Quitar")) }
    }
    // [instaladas] se lee para que la lista se actualice al instalar o quitar
    val faltan = remember(resultado, instaladas) { resultado?.extensiones.orEmpty().filter { !ListasAjenas.instalada(it) || ListasAjenas.esMasNueva(it) } }
    for (p in faltan) {
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Colores.superficie).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(p.nombre, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                val detalle = listOf("v${p.version}", tr("de {0}", p.lista), ListasExtensiones.idioma(p.idioma)).filter { it.isNotBlank() }.joinToString(" · ")
                Text(if (ListasAjenas.sirve(p)) detalle else tr("{0} · hecha para otra versión de NyAnime", detalle), color = Colores.textoSuave, fontSize = 13.sp)
            }
            Button(enabled = trabajando == null && ListasAjenas.sirve(p), onClick = {
                hacer(p.paquete) { alInstalar(withContext(Dispatchers.IO) { ListasAjenas.instalar(p) }) }
            }) { Text(if (trabajando == p.paquete) tr("Instalando…") else if (ListasAjenas.instalada(p)) tr("Actualizar") else tr("Instalar")) }
        }
        Spacer(Modifier.height(10.dp))
    }
}
