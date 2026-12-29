package com.duwongsoftware.nyanime.escritorio.ui

import com.duwongsoftware.nyanime.idioma.tr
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
import com.duwongsoftware.nyanime.escritorio.nucleo.AceleradorVideo
import com.duwongsoftware.nyanime.escritorio.nucleo.Ajustes
import com.duwongsoftware.nyanime.escritorio.nucleo.Datos
import com.duwongsoftware.nyanime.escritorio.nucleo.DiscordEstado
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
    val cambios by Extensiones.cambios.collectAsState()
    LaunchedEffect(cambios) { lista = Extensiones.instaladas }
    val alcance = rememberCoroutineScope()

    fun recargar() {
        alcance.launch {
            lista = withContext(Dispatchers.IO) { Extensiones.cargar() }
            principal = Fuentes.principal()?.id
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 32.dp, vertical = 24.dp)) {
        Text(tr("Ajustes"), fontSize = 30.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(20.dp))

        TituloSeccion(tr("Apariencia"))
        AjustesTema()

        Spacer(Modifier.height(24.dp))
        TituloSeccion(tr("Extensiones")) {
            TextButton(onClick = { recargar() }) { Icon(Icons.Filled.Refresh, null); Spacer(Modifier.width(4.dp)); Text(tr("Recargar")) }
            TextButton(onClick = { runCatching { Desktop.getDesktop().open(Extensiones.carpetaUsuario) } }) {
                Icon(Icons.Filled.FolderOpen, null); Spacer(Modifier.width(4.dp)); Text(tr("Abrir carpeta"))
            }
            Button(onClick = {
                val dialogo = FileDialog(null as Frame?, tr("Elegí una extensión de NyAnime (.jar)"), FileDialog.LOAD)
                dialogo.setFilenameFilter { _, nombre -> nombre.endsWith(".jar", true) }
                dialogo.isVisible = true
                val archivo = dialogo.file?.let { File(dialogo.directory, it) }
                if (archivo != null) {
                    Extensiones.agregar(archivo)
                    recargar()
                }
            }) { Icon(Icons.Filled.Add, null); Spacer(Modifier.width(4.dp)); Text(tr("Agregar .jar")) }
        }
        Text(
            tr("Las extensiones que vienen con NyAnime ya están activas. Las que agregues vos no se usan hasta que las marques como confiables: ") +
                tr("una extensión es código que corre en tu PC, instalá solo las que sepas de dónde vienen."),
            color = Colores.textoSuave, fontSize = 13.sp, modifier = Modifier.padding(bottom = 12.dp)
        )
        if (lista.isEmpty()) Text(tr("No hay extensiones."), color = Colores.textoSuave)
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

        ListasDeOtros(lista) { ext -> lista = Extensiones.instaladas; preguntar = ext }

        Spacer(Modifier.height(24.dp))
        TituloSeccion(tr("Reproductor"))
        OpcionSiNo("auto_saltar_opening", false, tr("Saltar los openings automáticamente"),
            tr("Si está apagado, aparece un botón para saltarlos (o la tecla S). En una sala no se saltan solos."))
        OpcionSiNo("auto_siguiente", true, tr("Pasar solo al siguiente episodio"),
            tr("Cuenta 10 segundos al empezar el ending. También vale para lo que se transmite a la tele."))
        OpcionSiNo("otra_web", true, tr("Si una web falla, seguir en otra"),
            tr("Busca el mismo episodio en tus otras extensiones y sigue en el mismo minuto. Tu historial queda en el anime de siempre."))
        OpcionSiNo(AceleradorVideo.CLAVE, true, tr("Usar la placa de video (GPU)"),
            tr("Alivia al procesador. Si la placa no sirve para un video, se usa el procesador. Los videos AV1 van siempre por procesador. Vale desde el próximo episodio."),
            alCambiar = { AceleradorVideo.reiniciar() })
        remember { AceleradorVideo.motivo?.let { tr("Se apagó sola: {0}. Podés volver a prenderla.", it) } ?: AceleradorVideo.nombre?.let { tr("Última que se usó: {0}", it) } }?.let {
            Text(it, color = Colores.textoSuave, fontSize = 13.sp)
        }
        OpcionSiNo("teclas_multimedia", true, tr("Usar las teclas multimedia"),
            tr("Pausa, siguiente y anterior funcionan aunque estés en otro programa. Mientras hay un episodio abierto, esas teclas no controlan la música."))

        Spacer(Modifier.height(24.dp))
        TituloSeccion(tr("Avisos y recomendaciones"))
        AjustesAvisos()

        Spacer(Modifier.height(24.dp))
        TituloSeccion(tr("Descargas"))
        AjustesDescargas()

        Spacer(Modifier.height(24.dp))
        TituloSeccion(tr("Seguimiento"))
        AjustesCuentas()

        Spacer(Modifier.height(24.dp))
        TituloSeccion(tr("Sincronización con el celular"))
        AjustesSincro()

        Spacer(Modifier.height(24.dp))
        TituloSeccion(tr("Control remoto"))
        AjustesControl()

        Spacer(Modifier.height(24.dp))
        TituloSeccion("Discord")
        OpcionSiNo(DiscordEstado.ACTIVO, false, tr("Mostrar en Discord lo que estoy viendo"),
            tr("El anime, el episodio y cuánto falta, con la portada. Lo ven tus amigos y la gente de tus servidores. Tiene que estar abierta la app de Discord en esta PC."))
        OpcionSiNo(DiscordEstado.CON_SALA, false, tr("Agregar un botón para unirse a mi sala"),
            tr("Solo en salas en línea. Cualquiera que vea tu perfil puede entrar."))

        Spacer(Modifier.height(24.dp))
        TituloSeccion(tr("Copia de seguridad"))
        AjustesRespaldo()

        Spacer(Modifier.height(24.dp))
        TituloSeccion(tr("Acerca de"))
        Text(tr("NyAnime para escritorio {0}", System.getProperty("nyanime.version") ?: "(desarrollo)"))
        Spacer(Modifier.height(8.dp))
        BuscarActualizaciones()
        OpcionSiNo("buscar_actualizaciones", true, tr("Avisarme cuando haya una versión nueva"), tr("Se fija en GitHub una vez por día, al abrir la app."))
        OpcionSiNo("extensiones_solas", false, tr("Actualizar las extensiones solas"),
            tr("Las que vienen con NyAnime, cuando una web cambia y sale la versión arreglada. Si está apagado, te aviso y elegís vos."))
        Spacer(Modifier.height(8.dp))
        BotonReporte()
        Text(tr("Datos guardados en: {0}", Datos.carpeta.absolutePath), color = Colores.textoSuave, fontSize = 13.sp)
        Row {
            TextButton(onClick = { runCatching { Desktop.getDesktop().open(Datos.carpeta) } }) { Text(tr("Abrir carpeta de datos")) }
            TextButton(onClick = { runCatching { Desktop.getDesktop().open(Datos.archivo("nyanime.log")) } }) { Text(tr("Ver registro")) }
        }
    }

    preguntar?.let { ext ->
        AlertDialog(
            onDismissRequest = { preguntar = null },
            title = { Text(tr("¿Confiar en {0}?", ext.nombre)) },
            text = {
                Text(tr("Esta extensión va a poder correr código en tu PC con los mismos permisos que NyAnime.\n\n") +
                    tr("Archivo: {0}\nHuella: {1}…", ext.archivo.name, ext.huella.take(16)))
            },
            confirmButton = { Button(onClick = { Extensiones.confiar(ext); preguntar = null; recargar() }) { Text(tr("Confiar")) } },
            dismissButton = { TextButton(onClick = { preguntar = null }) { Text(tr("Cancelar")) } }
        )
    }
}

/** Un ajuste de sí o no, que se guarda al tocarlo. */
@Composable
internal fun OpcionSiNo(clave: String, porDefecto: Boolean, titulo: String, detalle: String, alCambiar: (Boolean) -> Unit = {}) {
    var activo by remember { mutableStateOf(Ajustes.booleano(clave, porDefecto)) }
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Switch(activo, { activo = it; Ajustes.poner(clave, it); alCambiar(it) })
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(titulo, fontSize = 15.sp)
            Text(detalle, color = Colores.textoSuave, fontSize = 13.sp)
        }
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
                    Text(tr("Principal"), color = Colores.naranja, fontSize = 12.sp)
                }
            }
            val estado = when {
                ext.error != null -> tr("Error: {0}", ext.error)
                !ext.confiable -> tr("Sin activar (no es de confianza todavía)")
                else -> (if (ext.actualizada) tr("Actualizada por NyAnime") else if (ext.incluida) tr("Incluida con la app") else tr("Agregada por vos")) +
                    " · " + ext.fuentes.joinToString { it.dominio } +
                    ext.fuentes.map { com.duwongsoftware.nyanime.extensiones.ListasExtensiones.idioma(it.idioma) }.distinct().filter { it.isNotBlank() }.joinToString("") { " · $it" }
            }
            Text(estado, color = if (ext.error != null) Colores.rojo else Colores.textoSuave, fontSize = 13.sp)
        }
        if (ext.cargada) ProbarWeb(ext.fuentes)
        if (ext.cargada && !esPrincipal) TextButton(onClick = alHacerPrincipal) { Text(tr("Usar como principal")) }
        if (!ext.incluida) {
            if (ext.confiable) TextButton(onClick = alDesconfiar) { Text(tr("Desactivar")) }
            else Button(onClick = alConfiar) { Text(tr("Confiar")) }
            IconButton(onClick = alQuitar) { Icon(Icons.Filled.Delete, tr("Quitar"), tint = Colores.textoSuave) }
        }
    }
}
