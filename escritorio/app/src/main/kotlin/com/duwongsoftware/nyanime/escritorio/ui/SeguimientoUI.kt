package com.duwongsoftware.nyanime.escritorio.ui

import com.duwongsoftware.nyanime.idioma.tr
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.duwongsoftware.nyanime.escritorio.Desarrollo
import com.duwongsoftware.nyanime.escritorio.nucleo.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.awt.Desktop
import java.net.URI
import javax.swing.SwingUtilities
import kotlin.concurrent.thread

private fun abrirPagina(url: String): Boolean = runCatching { Desktop.getDesktop().browse(URI(url)) }.isSuccess

/** Conexión de cuentas en curso y el aviso con el resultado. */
object CuentasUI {
    var esperando by mutableStateOf<String?>(null)
    var aviso by mutableStateOf<String?>(null)

    fun conectar(r: Rastreador) {
        esperando = if (abrirPagina(Seguimiento.empezarLogin(r))) r.id else null
        if (esperando == null) aviso = tr("No se pudo abrir el navegador")
    }

    /** Volvió el navegador con un link nyanime://anilist… o nyanime://mal… */
    fun completar(link: String) {
        thread(isDaemon = true, name = "conectar-cuenta") {
            val texto = try {
                val r = Seguimiento.completarLogin(link)
                tr("{0} conectado{1}. Los episodios que veas se van a anotar solos.", r.nombre, r.usuario?.let { tr(" como {0}", it) }.orEmpty())
            } catch (e: Exception) {
                tr("No se pudo conectar la cuenta: {0}", e.message)
            }
            SwingUtilities.invokeLater { esperando = null; aviso = texto }
        }
    }
}

/** Sección de Ajustes: conectar AniList y MyAnimeList. */
@Composable
fun AjustesCuentas() {
    val guardados by CuentasGuardadas.cambios.collectAsState()
    var vueltas by remember { mutableStateOf(0) }
    val cambios = guardados to vueltas
    // Mientras se espera al navegador: la cuenta la puede haber conectado otra NyAnime abierta (la instalada)
    LaunchedEffect(CuentasUI.esperando) {
        val r = Seguimiento.rastreadores.firstOrNull { it.id == CuentasUI.esperando } ?: return@LaunchedEffect
        while (!r.conectado) delay(1500)
        vueltas++
        CuentasUI.esperando = null
    }
    var pedirId by remember { mutableStateOf<Rastreador?>(null) }
    Text(tr("Los episodios que veas se anotan solos en tu lista. Nunca se baja el progreso que ya tengas."),
        color = Colores.textoSuave, fontSize = 13.sp, modifier = Modifier.padding(bottom = 10.dp))
    // La cuenta se conecta con links nyanime://, que Windows le pasa a la NyAnime instalada
    if (Desarrollo.carpeta != null) Text(
        "Modo desarrollo: al autorizar, el navegador vuelve a la NyAnime instalada, que tiene que ser de esta versión. Después queda conectada también acá.",
        color = Colores.naranja, fontSize = 13.sp, modifier = Modifier.padding(bottom = 10.dp))
    Seguimiento.rastreadores.forEach { r ->
        val conectado = remember(cambios) { r.conectado }
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Colores.superficie).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(r.nombre, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                Text(
                    when {
                        conectado -> tr("Conectado") + remember(cambios) { r.usuario }?.let { tr(" como {0}", it) }.orEmpty()
                        CuentasUI.esperando == r.id -> tr("Terminá de autorizar en el navegador…")
                        !remember(cambios) { r.configurado } -> tr("Falta el Client ID (gratis, se crea una sola vez)")
                        else -> tr("Sin conectar")
                    },
                    color = if (conectado) Colores.verde else Colores.textoSuave, fontSize = 13.sp
                )
            }
            TextButton(onClick = { pedirId = r }) { Text("Client ID") }
            Spacer(Modifier.width(6.dp))
            if (conectado) OutlinedButton(onClick = { r.desconectar() }) { Text(tr("Desconectar")) }
            else Button(onClick = { if (r.configurado) CuentasUI.conectar(r) else pedirId = r }) { Text(tr("Conectar")) }
        }
        Spacer(Modifier.height(10.dp))
    }
    pedirId?.let { r -> DialogoClientId(r) { pedirId = null } }
}

@Composable
private fun DialogoClientId(r: Rastreador, alCerrar: () -> Unit) {
    var valor by remember { mutableStateOf(CuentasGuardadas.clientePropio(r.id)) }
    val esAniList = r == AniList
    AlertDialog(
        onDismissRequest = alCerrar,
        title = { Text(tr("Client ID de {0}", r.nombre)) },
        text = {
            Column {
                if (esAniList) Text(tr("Ya viene uno cargado: dejalo vacío para usarlo, o poné el tuyo.\n"), color = Colores.textoSuave)
                SelectionContainer {
                    Text(tr("1. Entrá a {0} con tu cuenta\n", r.paginaClientId) +
                        tr("2. Creá una app: nombre NyAnime") + (if (esAniList) "" else tr(", tipo android")) + "\n" +
                        "3. Redirect URL: ${r.redireccion}\n" +
                        tr("4. Copiá el ") + (if (esAniList) tr("ID (número)") else "Client ID") + tr(" y pegalo acá"))
                }
                TextButton(onClick = { abrirPagina(r.paginaClientId) }) { Text(tr("Abrir la página")) }
                OutlinedTextField(valor, { valor = it.trim() }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    label = { Text(if (esAniList) tr("Por defecto: {0}", AniList.CLIENTE_POR_DEFECTO) else "Client ID") })
            }
        },
        confirmButton = { Button(onClick = { CuentasGuardadas.ponerCliente(r, valor); alCerrar() }) { Text(tr("Guardar")) } },
        dismissButton = { TextButton(onClick = alCerrar) { Text(tr("Cancelar")) } }
    )
}

/** Primer inicio (una sola vez) y el resultado de conectar una cuenta. */
@Composable
fun AvisosCuentas(nav: Navegacion) {
    var bienvenida by remember {
        mutableStateOf(!Ajustes.booleano("seguimiento_bienvenida") && Seguimiento.conectados().isEmpty())
    }
    if (bienvenida && nav.actual !is Pantalla.Reproducir) {
        fun cerrar() { bienvenida = false; Ajustes.poner("seguimiento_bienvenida", true) }
        AlertDialog(
            onDismissRequest = { cerrar() },
            title = { Text(tr("¿Usás AniList o MyAnimeList?")) },
            text = { Text(tr("NyAnime puede anotar solo en tu lista los episodios que ves. Es opcional: lo podés hacer cuando quieras en Ajustes → Seguimiento.")) },
            confirmButton = { Button(onClick = { cerrar(); nav.raiz(Pantalla.Ajustes) }) { Text(tr("Conectar")) } },
            dismissButton = { TextButton(onClick = { cerrar() }) { Text(tr("Ahora no")) } }
        )
    }
    CuentasUI.aviso?.let { texto ->
        AlertDialog(
            onDismissRequest = { CuentasUI.aviso = null },
            title = { Text(tr("Seguimiento")) },
            text = { Text(texto) },
            confirmButton = { Button(onClick = { CuentasUI.aviso = null }) { Text(tr("Entendido")) } }
        )
    }
}

/** Desde la ficha: con qué anime de cada cuenta está vinculado, cambiarlo a mano o desvincularlo. */
@Composable
fun DialogoSeguimiento(urlAnime: String, tituloAnime: String, alCerrar: () -> Unit) {
    val cambios by CuentasGuardadas.cambios.collectAsState()
    val cuentas = remember(cambios) { Seguimiento.conectados() }
    var buscarEn by remember { mutableStateOf<Rastreador?>(null) }
    var texto by remember { mutableStateOf(tituloAnime) }
    var resultados by remember { mutableStateOf<List<AnimeRemoto>?>(null) }
    var ocupado by remember { mutableStateOf(false) }
    var mensaje by remember { mutableStateOf<String?>(null) }
    val alcance = rememberCoroutineScope()

    /** Corre [tarea] en segundo plano y muestra lo que devuelve (o el error). */
    fun hacer(r: Rastreador, tarea: () -> String?) {
        if (ocupado) return
        ocupado = true
        mensaje = null
        alcance.launch {
            try {
                mensaje = withContext(Dispatchers.IO) { tarea() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                mensaje = "${r.nombre}: ${e.message ?: tr("no respondió")}"
            } finally {
                ocupado = false
            }
        }
    }

    fun sincronizar(r: Rastreador) = hacer(r) {
        val maximo = Biblioteca.vistos(urlAnime).maxOrNull()
        val v = if (maximo != null) Seguimiento.sincronizar(r, urlAnime, tituloAnime, maximo, forzar = true) else Seguimiento.vinculo(r, urlAnime)
        when {
            v == null -> tr("No apareció con ese nombre exacto. Elegilo a mano.")
            maximo == null -> tr("Vinculado con {0}. Se actualiza cuando veas un episodio.", v.titulo)
            else -> tr("{0}: {1}, {2} episodios vistos", r.nombre, v.titulo, maximo)
        }
    }

    fun buscar(r: Rastreador) {
        val q = texto.trim()
        if (q.isBlank()) return
        hacer(r) {
            val lista = r.buscar(q)
            SwingUtilities.invokeLater { resultados = lista }
            if (lista.isEmpty()) tr("No apareció nada con ese nombre") else null
        }
    }

    AlertDialog(
        onDismissRequest = alCerrar,
        title = { Text(buscarEn?.let { tr("Buscar en {0}", it.nombre) } ?: tr("Seguimiento de este anime")) },
        text = {
            Column(Modifier.width(520.dp)) {
                val r = buscarEn
                if (r == null) {
                    if (cuentas.isEmpty()) Text(tr("No hay ninguna cuenta conectada."))
                    cuentas.forEach { c ->
                        val v = remember(cambios) { Seguimiento.vinculo(c, urlAnime) }
                        Text(c.nombre, fontWeight = FontWeight.SemiBold)
                        Text(v?.let { it.titulo + (it.total?.let { t -> tr(" · {0} episodios", t) } ?: "") } ?: tr("Sin vincular"), color = Colores.textoSuave, fontSize = 14.sp)
                        Row {
                            TextButton(enabled = !ocupado, onClick = { sincronizar(c) }) { Text(if (v == null) tr("Vincular solo") else tr("Actualizar ahora")) }
                            TextButton(enabled = !ocupado, onClick = { mensaje = null; resultados = null; buscarEn = c }) { Text(if (v == null) tr("Elegir a mano") else tr("Cambiar")) }
                            if (v != null) TextButton(enabled = !ocupado, onClick = { Seguimiento.desvincular(c, urlAnime) }) { Text(tr("Desvincular")) }
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(texto, { texto = it }, singleLine = true, modifier = Modifier.weight(1f))
                        Spacer(Modifier.width(8.dp))
                        Button(enabled = !ocupado, onClick = { buscar(r) }) { Text(tr("Buscar")) }
                    }
                    Spacer(Modifier.height(8.dp))
                    Column(Modifier.heightIn(max = 340.dp).verticalScroll(rememberScrollState())) {
                        resultados.orEmpty().forEach { a ->
                            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(enabled = !ocupado) {
                                Seguimiento.vincular(r, urlAnime, a)
                                buscarEn = null
                                sincronizar(r)
                            }.padding(10.dp)) {
                                Text(a.titulo)
                                Text(listOfNotNull(a.formato, a.anio?.toString(), a.episodios?.let { tr("{0} episodios", it) }).joinToString(" · "),
                                    color = Colores.textoSuave, fontSize = 13.sp)
                            }
                        }
                    }
                }
                if (ocupado) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp))
                mensaje?.let { Text(it, color = Colores.naranja, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp)) }
            }
        },
        confirmButton = {
            if (buscarEn != null) TextButton(onClick = { buscarEn = null; mensaje = null }) { Text(tr("Volver")) }
            else TextButton(onClick = alCerrar) { Text(tr("Cerrar")) }
        }
    )
}
