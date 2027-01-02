package com.duwongsoftware.nyanime.escritorio.ui

import com.duwongsoftware.nyanime.idioma.tr
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.duwongsoftware.nyanime.api.EpisodioFuente
import com.duwongsoftware.nyanime.escritorio.nucleo.FotoPerfil
import com.duwongsoftware.nyanime.escritorio.nucleo.Fuentes
import com.duwongsoftware.nyanime.salas.CuentaSala
import com.duwongsoftware.nyanime.salas.DescubridorSalas
import com.duwongsoftware.nyanime.salas.Medio
import com.duwongsoftware.nyanime.salas.Miembro
import com.duwongsoftware.nyanime.salas.PruebaWeb
import com.duwongsoftware.nyanime.salas.SalaEnRed
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection

val AVATARES = listOf("🐱", "🐶", "🦊", "🐼", "🐸", "🐧", "🦉", "🐙", "🐲", "👻", "🤖", "👾", "🍙", "🍥", "⭐", "🌸")
val REACCIONES = listOf("😂", "😮", "😍", "😭", "👏", "🔥")

private fun copiar(texto: String) =
    runCatching { Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(texto), null) }

// ===================================================================== seguir a la sala

/**
 * Va abierto siempre (en App): cuando la sala cambia de anime/episodio, abre el reproductor en ese episodio.
 * Si ya se está viendo ese mismo anime, el reproductor solo cambia de episodio (ver Reproductor.kt).
 */
@Composable
fun SeguirSala(nav: Navegacion) {
    val medio = SalaActiva.medio
    val pedido = SalaActiva.irAlMedio
    LaunchedEffect(medio?.urlEpisodio, pedido) {
        val m = medio ?: return@LaunchedEffect
        val actual = nav.reproductor
        if (actual != null && actual.urlAnime == m.urlAnime && actual.fuenteId == m.fuenteId) return@LaunchedEffect
        val fuente = Fuentes.porId(m.fuenteId)
        if (fuente == null) {
            SalaActiva.avisar(tr("La sala está viendo {0} con la extensión {1}, que no tenés activa", m.descripcion, m.fuenteNombre), true)
            return@LaunchedEffect
        }
        val lista = withContext(Dispatchers.IO) { runCatching { fuente.episodios(m.urlAnime) }.getOrNull() }.orEmpty()
        var i = lista.indexOfFirst { it.urlEpisodio == m.urlEpisodio }
        val episodios = if (i >= 0) lista else listOf(EpisodioFuente(m.numero, m.urlEpisodio, m.tituloEpisodio.ifBlank { tr("Episodio {0}", m.numero) })).also { i = 0 }
        if (SalaActiva.medio?.urlEpisodio != m.urlEpisodio) return@LaunchedEffect // cambió mientras se cargaba
        val pantalla = Pantalla.Reproducir(m.fuenteId, m.urlAnime, m.tituloAnime, m.imagen, episodios, i)
        if (nav.actual is Pantalla.Reproducir) nav.reemplazar(pantalla) else nav.ir(pantalla)
    }
    val pantalla = SalaActiva.pedirPantalla
    LaunchedEffect(pantalla) { if (pantalla > 0) nav.raiz(Pantalla.Salas) }
}

// ===================================================================== pantalla "Salas"

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PantallaSalas() {
    val scroll = rememberScrollState()
    var editarPerfil by remember { mutableStateOf(!SalaActiva.perfilListo) }
    LaunchedEffect(Unit) { SalaActiva.cargarCuenta() }
    Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(32.dp).widthIn(max = 980.dp)) {
        Text(tr("Salas"), fontSize = 30.sp, fontWeight = FontWeight.Bold, color = Colores.texto)
        Text(
            tr("Mirá anime con otras personas al mismo tiempo, con chat y reacciones. Funciona entre PC y Android."),
            color = Colores.textoSuave, fontSize = 15.sp
        )
        Spacer(Modifier.height(20.dp))

        if (editarPerfil || !SalaActiva.perfilListo) {
            EditorPerfil(alGuardar = { editarPerfil = false })
            return@Column
        }
        val perfil = SalaActiva.perfil()
        Row(
            Modifier.clip(RoundedCornerShape(14.dp)).background(Colores.superficie).padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Avatar(perfil.avatar, 44, foto = SalaActiva.cuenta?.urlFoto)
            Spacer(Modifier.width(12.dp))
            Column {
                Text(perfil.nombre, fontWeight = FontWeight.SemiBold, color = Colores.texto, fontSize = 17.sp)
                Text(tr("Así te ven los demás"), color = Colores.textoSuave, fontSize = 13.sp)
            }
            Spacer(Modifier.width(18.dp))
            TextButton(onClick = { editarPerfil = true }) { Text(tr("Cambiar")) }
        }
        CuentaDeSalas()
        Spacer(Modifier.height(20.dp))

        SalaActiva.pedidoClave?.let { p ->
            PedirClave(p)
            Spacer(Modifier.height(16.dp))
        }

        SalaActiva.invitacion?.let { inv ->
            Tarjeta {
                Text(tr("Te invitaron a una sala"), fontWeight = FontWeight.SemiBold, color = Colores.texto, fontSize = 18.sp)
                Text(tr("Código {0} · {1}", inv.second, inv.first.removePrefix("https://").removePrefix("http://")), color = Colores.textoSuave)
                Spacer(Modifier.height(12.dp))
                Row {
                    Button(onClick = { SalaActiva.invitacion = null; SalaActiva.unirse(inv.first, inv.second) }) { Text(tr("Unirme")) }
                    Spacer(Modifier.width(10.dp))
                    OutlinedButton(onClick = { SalaActiva.invitacion = null }) { Text(tr("Ahora no")) }
                }
            }
            Spacer(Modifier.height(16.dp))
        }

        SalaActiva.ultimoError?.let {
            Text(it, color = Colores.rojo, modifier = Modifier.padding(bottom = 12.dp))
        }

        when {
            SalaActiva.conectando -> Tarjeta {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(12.dp))
                    Text(tr("Conectando con la sala…"), color = Colores.texto)
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = { SalaActiva.salir() }) { Text(tr("Cancelar")) }
                }
            }
            SalaActiva.activa && SalaActiva.sala != null -> SalaActual()
            else -> CrearOUnirse()
        }
    }
}

@Composable
private fun Tarjeta(contenido: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Colores.superficie)
            .border(1.dp, Colores.borde, RoundedCornerShape(16.dp)).padding(20.dp),
        content = contenido
    )
}

@Composable
fun Avatar(emoji: String, tam: Int, borde: Color? = null, foto: String? = null) {
    Box(
        Modifier.size(tam.dp).clip(CircleShape).background(Colores.superficie2)
            .then(if (borde != null) Modifier.border(2.dp, borde, CircleShape) else Modifier),
        contentAlignment = Alignment.Center
    ) {
        Text(emoji, fontSize = (tam * 0.55f).sp)
        if (foto != null) ImagenRemota(foto, Modifier.fillMaxSize().padding(if (borde != null) 2.dp else 0.dp).clip(CircleShape), esperar = false)
    }
}

// ===================================================================== cuenta y contraseñas

/** Un campo que no muestra lo que se escribe. En el panel del reproductor evita que las letras sean atajos. */
@Composable
private fun CampoClave(valor: String, alCambiar: (String) -> Unit, titulo: String, modifier: Modifier = Modifier, alAceptar: () -> Unit) {
    DisposableEffect(Unit) { onDispose { AtajosTeclado.escribiendo = false } }
    OutlinedTextField(
        valor, { alCambiar(it.take(128)) }, label = { Text(titulo) }, singleLine = true, visualTransformation = PasswordVisualTransformation(),
        modifier = modifier.onFocusChanged { AtajosTeclado.escribiendo = it.isFocused }.onPreviewKeyEvent { e ->
            if (e.type == KeyEventType.KeyDown && e.key == Key.Enter) { alAceptar(); true } else false
        }
    )
}

@Composable
private fun PedirClave(p: SalaActiva.PedidoClave) {
    var clave by remember(p) { mutableStateOf("") }
    fun entrar() { if (clave.isNotEmpty()) SalaActiva.unirse(p.servidor, p.codigo, p.local, clave) }
    Tarjeta {
        Text(tr("La sala {0} tiene contraseña", p.codigo), fontWeight = FontWeight.SemiBold, color = Colores.texto, fontSize = 18.sp)
        Text(
            if (p.equivocada) tr("Esa no es la contraseña. Probá de nuevo.") else tr("Pedísela a quien te invitó."),
            color = if (p.equivocada) Colores.rojo else Colores.textoSuave
        )
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            CampoClave(clave, { clave = it }, tr("Contraseña de la sala"), Modifier.width(320.dp)) { entrar() }
            Spacer(Modifier.width(10.dp))
            Button(onClick = { entrar() }, enabled = clave.isNotEmpty()) { Text(tr("Entrar")) }
            Spacer(Modifier.width(6.dp))
            TextButton(onClick = { SalaActiva.pedidoClave = null }) { Text(tr("Cancelar")) }
        }
    }
}

private fun elegirFoto(): java.io.File? {
    val dialogo = java.awt.FileDialog(null as java.awt.Frame?, tr("Elegí una foto"), java.awt.FileDialog.LOAD)
    dialogo.file = "*.jpg;*.jpeg;*.png"
    dialogo.isVisible = true
    return dialogo.file?.let { java.io.File(dialogo.directory, it) }
}

/** La cuenta de las salas, debajo del perfil: es opcional y sirve para tener una foto. */
@Composable
private fun CuentaDeSalas() {
    val cuenta = SalaActiva.cuenta
    val ocupada = SalaActiva.cuentaOcupada
    var crear by remember { mutableStateOf<Boolean?>(null) } // null = cerrado
    LaunchedEffect(cuenta != null) { if (cuenta != null) crear = null }
    Column(Modifier.padding(top = 8.dp)) {
        if (cuenta != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(tr("Cuenta: @{0}", cuenta.usuario), color = Colores.textoSuave, fontSize = 14.sp)
                Spacer(Modifier.width(8.dp))
                TextButton(enabled = !ocupada, onClick = { elegirFoto()?.let { f -> SalaActiva.conCuenta { cuenta.conFoto(FotoPerfil.preparar(f)) } } }) {
                    Text(if (cuenta.foto.isBlank()) tr("Poner una foto") else tr("Cambiar foto"))
                }
                if (cuenta.foto.isNotBlank()) TextButton(enabled = !ocupada, onClick = { SalaActiva.conCuenta { cuenta.sinFoto() } }) { Text(tr("Quitar foto")) }
                TextButton(enabled = !ocupada, onClick = { SalaActiva.cerrarCuenta() }) { Text(tr("Cerrar sesión")) }
            }
            if (SalaActiva.sala != null && SalaActiva.cliente?.conCuenta == false && !SalaActiva.esLocal)
                Text(tr("Salí de la sala y volvé a entrar para usar tu cuenta."), color = Colores.textoSuave, fontSize = 13.sp)
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { crear = if (crear == false) null else false; SalaActiva.errorCuenta = null }) { Text(tr("Ingresar")) }
                TextButton(onClick = { crear = if (crear == true) null else true; SalaActiva.errorCuenta = null }) { Text(tr("Crear cuenta")) }
                Text(tr("Con una cuenta podés tener una foto en vez del dibujo, y entrar a tus salas permanentes. Es opcional."), color = Colores.textoSuave, fontSize = 13.sp)
            }
            crear?.let { FormularioCuenta(it) }
        }
        if (ocupada) LinearProgressIndicator(Modifier.width(260.dp).padding(top = 8.dp))
        SalaActiva.errorCuenta?.let { Text(it, color = Colores.rojo, fontSize = 14.sp, modifier = Modifier.padding(top = 6.dp)) }
    }
}

@Composable
private fun FormularioCuenta(crear: Boolean) {
    var usuario by remember { mutableStateOf("") }
    var nombre by remember { mutableStateOf(SalaActiva.perfil().nombre) }
    var clave by remember { mutableStateOf("") }
    fun enviar() {
        val (u, n, c) = Triple(usuario, nombre, clave)
        val servidor = SalaActiva.servidorEnLinea
        if (u.isNotBlank() && c.isNotEmpty()) SalaActiva.conCuenta { if (crear) CuentaSala.crear(servidor, u, n, c) else CuentaSala.ingresar(servidor, u, c) }
    }
    Tarjeta {
        Text(
            if (crear) tr("Es la misma cuenta que en la web de las salas. La contraseña lleva 12 caracteres o más y todavía no se puede recuperar: guardala bien.")
            else tr("Con la cuenta que usás en la web de las salas."),
            color = Colores.textoSuave, fontSize = 13.sp
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(usuario, { usuario = it.take(24) }, label = { Text(tr("Usuario")) }, singleLine = true, modifier = Modifier.width(320.dp))
        if (crear) OutlinedTextField(nombre, { nombre = it.take(32) }, label = { Text(tr("Nombre visible")) }, singleLine = true, modifier = Modifier.width(320.dp))
        CampoClave(clave, { clave = it }, tr("Contraseña"), Modifier.width(320.dp)) { enviar() }
        Spacer(Modifier.height(10.dp))
        Button(onClick = { enviar() }, enabled = !SalaActiva.cuentaOcupada && usuario.isNotBlank() && clave.isNotEmpty()) {
            Text(if (crear) tr("Crear cuenta") else tr("Ingresar"))
        }
    }
}

/** El anfitrión pone, cambia o quita la contraseña de la sala. */
@Composable
private fun ClaveDeLaSala() {
    val sala = SalaActiva.sala ?: return
    var abierto by remember { mutableStateOf(false) }
    var clave by remember { mutableStateOf("") }
    fun guardar() { if (clave.length >= CuentaSala.CLAVE_MINIMA) { SalaActiva.cliente?.ponerClave(clave); clave = ""; abierto = false } }
    TextButton(onClick = { abierto = !abierto; clave = "" }) {
        Text(if (sala.protegida) tr("Cambiar o quitar la contraseña") else tr("Poner contraseña a la sala"))
    }
    if (abierto) Column {
        Text(tr("12 caracteres o más. Se pide a quien entre desde ahora; quienes ya están, siguen. No va en la invitación: pasala aparte."),
            color = Colores.textoSuave, fontSize = 13.sp)
        CampoClave(clave, { clave = it }, tr("Contraseña nueva"), Modifier.fillMaxWidth().widthIn(max = 320.dp)) { guardar() }
        Row(Modifier.padding(top = 6.dp)) {
            Button(onClick = { guardar() }, enabled = clave.length >= CuentaSala.CLAVE_MINIMA) { Text(tr("Guardar")) }
            if (sala.protegida) TextButton(onClick = { SalaActiva.cliente?.ponerClave(""); abierto = false }) { Text(tr("Quitar contraseña")) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EditorPerfil(alGuardar: () -> Unit) {
    var nombre by remember { mutableStateOf(if (SalaActiva.perfilListo) SalaActiva.perfil().nombre else "") }
    var avatar by remember { mutableStateOf(if (SalaActiva.perfilListo) SalaActiva.perfil().avatar else AVATARES.first()) }
    Tarjeta {
        Text(tr("Tu perfil para las salas"), fontWeight = FontWeight.SemiBold, color = Colores.texto, fontSize = 18.sp)
        Text(tr("Solo un nombre y un avatar: no hace falta cuenta."), color = Colores.textoSuave)
        Spacer(Modifier.height(14.dp))
        OutlinedTextField(nombre, { nombre = it.take(24) }, label = { Text(tr("Nombre")) }, singleLine = true, modifier = Modifier.width(320.dp))
        Spacer(Modifier.height(14.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            AVATARES.forEach { a ->
                Box(Modifier.clickable { avatar = a }) { Avatar(a, 48, if (a == avatar) Colores.naranja else null) }
            }
        }
        Spacer(Modifier.height(16.dp))
        Button(onClick = { SalaActiva.guardarPerfil(nombre, avatar); alGuardar() }, enabled = nombre.isNotBlank()) { Text(tr("Guardar")) }
    }
}

@Composable
private fun CrearOUnirse() {
    var nombreSala by remember { mutableStateOf("") }
    var codigo by remember { mutableStateOf("") }
    Tarjeta {
        Text(tr("Crear una sala"), fontWeight = FontWeight.SemiBold, color = Colores.texto, fontSize = 18.sp)
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(nombreSala, { nombreSala = it.take(40) }, label = { Text(tr("Nombre de la sala (opcional)")) },
            singleLine = true, modifier = Modifier.width(420.dp))
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Button(onClick = { SalaActiva.crearEnLinea(nombreSala) }) {
                Icon(Icons.Filled.Public, null); Spacer(Modifier.width(8.dp)); Text(tr("Sala en línea"))
            }
            Spacer(Modifier.width(10.dp))
            OutlinedButton(onClick = { SalaActiva.crearLocal(nombreSala) }) {
                Icon(Icons.Filled.Wifi, null); Spacer(Modifier.width(8.dp)); Text(tr("Sala en mi red (wifi)"))
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            tr("En línea: se puede entrar desde cualquier lugar con el código o el link. En mi red: solo equipos conectados al mismo wifi, sin internet de por medio."),
            color = Colores.textoSuave, fontSize = 13.sp
        )
    }
    Spacer(Modifier.height(16.dp))
    Tarjeta {
        Text(tr("Unirse a una sala"), fontWeight = FontWeight.SemiBold, color = Colores.texto, fontSize = 18.sp)
        Spacer(Modifier.height(10.dp))
        val inv = SalaActiva.interpretar(codigo)
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(codigo, { codigo = it.take(300) }, label = { Text(tr("Código o link")) }, singleLine = true,
                modifier = Modifier.width(420.dp))
            Spacer(Modifier.width(10.dp))
            Button(onClick = { inv?.let { SalaActiva.unirse(it.first, it.second) } }, enabled = inv != null) { Text(tr("Unirme")) }
        }
    }
    Spacer(Modifier.height(16.dp))
    SalasEnLaRed()
    Spacer(Modifier.height(16.dp))
    ServidorAvanzado()
}

@Composable
private fun SalasEnLaRed() {
    var salas by remember { mutableStateOf<List<SalaEnRed>>(emptyList()) }
    DisposableEffect(Unit) {
        val d = DescubridorSalas { lista -> javax.swing.SwingUtilities.invokeLater { salas = lista } }
        d.iniciar()
        onDispose { d.detener() }
    }
    Tarjeta {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(tr("Salas en tu red"), fontWeight = FontWeight.SemiBold, color = Colores.texto, fontSize = 18.sp)
            Spacer(Modifier.width(10.dp))
            CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp, color = Colores.textoSuave)
        }
        Spacer(Modifier.height(8.dp))
        if (salas.isEmpty()) Text(tr("Buscando salas en el wifi… (aparecen solas cuando alguien crea una)"), color = Colores.textoSuave, fontSize = 13.sp)
        salas.forEach { s ->
            Row(
                Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(RoundedCornerShape(10.dp)).background(Colores.superficie2)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(s.nombre, color = Colores.texto, fontWeight = FontWeight.Medium)
                    Text(
                        tr("de {0} · {1} {2}", s.anfitrion, s.miembros, if (s.miembros == 1) tr("persona") else tr("personas")) +
                            (s.viendo.takeIf { it.isNotBlank() }?.let { tr(" · viendo {0}", it) } ?: ""),
                        color = Colores.textoSuave, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                }
                Button(onClick = { SalaActiva.unirse(s.servidor, s.codigo, local = true) }) { Text(tr("Unirme")) }
            }
        }
    }
}

@Composable
private fun ServidorAvanzado() {
    var abierto by remember { mutableStateOf(false) }
    var url by remember { mutableStateOf(SalaActiva.servidorEnLinea) }
    TextButton(onClick = { abierto = !abierto }) { Text(if (abierto) tr("Ocultar opciones avanzadas") else tr("Opciones avanzadas")) }
    if (abierto) Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(url, { url = it }, label = { Text(tr("Servidor de salas en línea")) }, singleLine = true, modifier = Modifier.width(480.dp))
        Spacer(Modifier.width(10.dp))
        OutlinedButton(onClick = { SalaActiva.servidorEnLinea = url }) { Text(tr("Guardar")) }
        Spacer(Modifier.width(6.dp))
        TextButton(onClick = { SalaActiva.servidorEnLinea = ""; url = SalaActiva.servidorEnLinea }) { Text(tr("Restablecer")) }
    }
}

@Composable
private fun SalaActual() {
    val sala = SalaActiva.sala ?: return
    val link = SalaActiva.linkInvitacion()
    Tarjeta {
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Text(sala.nombre, fontWeight = FontWeight.Bold, color = Colores.texto, fontSize = 22.sp)
                Text(if (SalaActiva.esLocal) tr("Sala en tu red") else tr("Sala en línea"), color = Colores.textoSuave)
                Spacer(Modifier.height(14.dp))
                Text(tr("Código"), color = Colores.textoSuave, fontSize = 13.sp)
                Text(sala.codigo, color = Colores.naranja, fontSize = 34.sp, fontWeight = FontWeight.Bold, letterSpacing = 4.sp)
                Spacer(Modifier.height(10.dp))
                if (link != null) {
                    Text(link, color = Colores.texto, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(8.dp))
                    Row {
                        OutlinedButton(onClick = { copiar(link); SalaActiva.avisar(tr("Link copiado")) }) {
                            Icon(Icons.Filled.ContentCopy, null); Spacer(Modifier.width(6.dp)); Text(tr("Copiar link"))
                        }
                        Spacer(Modifier.width(8.dp))
                        OutlinedButton(onClick = { copiar(sala.codigo); SalaActiva.avisar(tr("Código copiado")) }) { Text(tr("Copiar código")) }
                    }
                }
                Spacer(Modifier.height(16.dp))
                val medio = sala.medio
                Text(
                    if (medio != null) tr("Viendo: {0}", medio.descripcion)
                    else if (SalaActiva.puedoControlar) tr("Elegí cualquier episodio (desde Explorar, Inicio o la Biblioteca) y se abre para todos.")
                    else tr("Esperando a que el anfitrión elija un episodio…"),
                    color = Colores.texto
                )
                Spacer(Modifier.height(12.dp))
                Row {
                    if (medio != null) Button(onClick = { SalaActiva.irAlMedio++ }) {
                        Icon(Icons.Filled.PlayArrow, null); Spacer(Modifier.width(6.dp)); Text(tr("Ir al reproductor"))
                    }
                    Spacer(Modifier.width(8.dp))
                    OutlinedButton(onClick = { SalaActiva.salir() }, colors = ButtonDefaults.outlinedButtonColors(contentColor = Colores.rojo)) {
                        Text(tr("Salir de la sala"))
                    }
                }
            }
            if (link != null) {
                Spacer(Modifier.width(20.dp))
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CodigoQr(link, 190)
                    Spacer(Modifier.height(6.dp))
                    Text(tr("Escanealo con el celular"), color = Colores.textoSuave, fontSize = 12.sp)
                }
            }
        }
    }
    Spacer(Modifier.height(16.dp))
    Tarjeta {
        Text(tr("Votar qué ver"), fontWeight = FontWeight.SemiBold, color = Colores.texto, fontSize = 18.sp)
        Spacer(Modifier.height(8.dp))
        Votacion()
    }
    Spacer(Modifier.height(16.dp))
    Tarjeta {
        Text(tr("Personas ({0})", sala.miembros.size), fontWeight = FontWeight.SemiBold, color = Colores.texto, fontSize = 18.sp)
        Spacer(Modifier.height(8.dp))
        ListaMiembros()
        if (SalaActiva.soyAnfitrion) {
            Spacer(Modifier.height(10.dp))
            AjustesAnfitrion()
        }
    }
}

@Composable
fun CodigoQr(texto: String, tam: Int) {
    val matriz = remember(texto) {
        runCatching { QRCodeWriter().encode(texto, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.MARGIN to 1)) }.getOrNull()
    } ?: return
    Canvas(Modifier.size(tam.dp).clip(RoundedCornerShape(8.dp)).background(Color.White)) {
        val n = matriz.width
        val celda = size.width / n
        for (y in 0 until n) for (x in 0 until n) {
            if (matriz.get(x, y)) drawRect(Color.Black, Offset(x * celda, y * celda), Size(celda + 0.5f, celda + 0.5f))
        }
    }
}

// ===================================================================== partes compartidas (pantalla y panel)

@Composable
private fun ListaMiembros() {
    val sala = SalaActiva.sala ?: return
    val yo = SalaActiva.cliente?.miId
    sala.miembros.forEach { m -> FilaMiembro(m, m.id == yo) }
}

@Composable
private fun FilaMiembro(m: Miembro, soyYo: Boolean) {
    var menu by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Avatar(m.avatar, 34, if (m.anfitrion) Colores.naranja else null, SalaActiva.foto(m.foto))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(m.nombre + if (soyYo) tr(" (vos)") else "", color = Colores.texto, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                buildString {
                    append(m.equipo)
                    if (m.anfitrion) append(tr(" · anfitrión")) else if (m.puedeControlar) append(tr(" · puede controlar"))
                    if (m.cargando) append(tr(" · cargando…"))
                },
                color = if (m.cargando) Colores.naranja else Colores.textoSuave, fontSize = 12.sp
            )
        }
        if (SalaActiva.soyAnfitrion && !soyYo) Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, tr("Opciones"), tint = Colores.textoSuave) }
            DropdownMenu(menu, onDismissRequest = { menu = false }) {
                val sala = SalaActiva.sala
                if (sala?.controlLibre != true) DropdownMenuItem(
                    text = { Text(if (m.puedeControlar) tr("Quitar permiso de control") else tr("Dejar que controle")) },
                    onClick = { menu = false; SalaActiva.cliente?.darPermiso(m.id, !m.puedeControlar) }
                )
                DropdownMenuItem(text = { Text(tr("Hacer anfitrión")) }, onClick = { menu = false; SalaActiva.cliente?.pasarAnfitrion(m.id) })
                DropdownMenuItem(text = { Text(tr("Sacar de la sala"), color = Colores.rojo) }, onClick = { menu = false; SalaActiva.cliente?.expulsar(m.id) })
            }
        }
    }
}

@Composable
private fun AjustesAnfitrion() {
    val sala = SalaActiva.sala ?: return
    Interruptor(tr("Todos pueden pausar, adelantar y elegir episodio"), sala.controlLibre) { SalaActiva.cliente?.ajustes(controlLibre = it) }
    Interruptor(tr("Esperar a todos (si a alguien se le traba, se pausa hasta que cargue)"), sala.esperarATodos) {
        SalaActiva.cliente?.ajustes(esperarATodos = it)
    }
    if (SalaActiva.cliente?.permiteClave == true) ClaveDeLaSala()
}

@Composable
private fun Interruptor(texto: String, valor: Boolean, alCambiar: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { alCambiar(!valor) }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(texto, color = Colores.texto, fontSize = 14.sp, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(8.dp))
        Switch(valor, alCambiar, colors = SwitchDefaults.colors(checkedTrackColor = Colores.naranja))
    }
}

// ===================================================================== el video en la página web de la sala

/** Prueba los servidores del episodio y muestra en la web el primero que sirve. En la PC se sigue viendo lo mismo. */
@Composable
private fun VideoEnLaWeb(urlEpisodio: String, servidores: () -> List<PruebaWeb.Servidor>) {
    val cambios = SalaActiva.cambiosWeb // VideoDeLaSala avisa desde otro hilo
    val p = remember(cambios, urlEpisodio) { SalaActiva.videoWeb.prueba?.takeIf { it.urlEpisodio == urlEpisodio } }
    fun usar(p: PruebaWeb, f: PruebaWeb.Fila) {
        val c = SalaActiva.cliente ?: return
        if (!SalaActiva.videoWeb.usar(c, p, f)) SalaActiva.avisar(tr("La sala ya no está en este episodio"), true)
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp)) {
        if (p == null) {
            OutlinedButton(onClick = {
                SalaActiva.cliente?.let { SalaActiva.videoWeb.buscar(it, urlEpisodio, servidores) }
            }, modifier = Modifier.fillMaxWidth()) { Text(tr("Mostrar el video en la web")) }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(tr("Ver en la web"), Modifier.weight(1f), color = Colores.texto, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                TextButton(onClick = { SalaActiva.videoWeb.buscar(SalaActiva.cliente ?: return@TextButton, urlEpisodio, servidores) }, enabled = !p.trabajando) { Text(tr("Probar de nuevo")) }
            }
            Column(Modifier.fillMaxWidth().heightIn(max = 220.dp).verticalScroll(rememberScrollState())) {
                p.filas.forEach { f ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val elegida = f === p.elegida
                        val (signo, detalle) = when (f.estado) {
                            PruebaWeb.Estado.ESPERA -> "·" to ""
                            PruebaWeb.Estado.PROBANDO -> "…" to tr("probando")
                            PruebaWeb.Estado.SIRVE -> "✓" to if (elegida) tr("se ve en la web") else ""
                            PruebaWeb.Estado.NO -> "✕" to f.motivo
                        }
                        Text("$signo  ${f.nombre}" + if (detalle.isBlank()) "" else "  ($detalle)", Modifier.weight(1f).padding(vertical = 4.dp),
                            color = if (elegida) Colores.naranja else if (f.estado == PruebaWeb.Estado.SIRVE) Colores.texto else Colores.textoSuave, fontSize = 13.sp)
                        if (f.estado == PruebaWeb.Estado.SIRVE && !elegida) TextButton(onClick = { usar(p, f) }) { Text(tr("Usar")) }
                    }
                }
            }
            when {
                p.trabajando -> if (p.filas.isEmpty()) Text(tr("Buscando los servidores…"), color = Colores.textoSuave, fontSize = 12.sp)
                p.filas.isEmpty() -> Text(tr("No se encontraron servidores"), color = Colores.textoSuave, fontSize = 12.sp)
                !p.terminada -> TextButton(onClick = { p.probar(todos = true) }) { Text(tr("Probar los demás")) }
                p.filas.none { it.estado == PruebaWeb.Estado.SIRVE } ->
                    Text(tr("Ninguno de estos servidores se puede ver en una página web. En NyAnime se sigue viendo normal."), color = Colores.textoSuave, fontSize = 12.sp)
            }
        }
        Row(Modifier.clickable { SalaActiva.ponerWebAutomatica(!SalaActiva.webAutomatica) }, verticalAlignment = Alignment.CenterVertically) {
            Checkbox(SalaActiva.webAutomatica, { SalaActiva.ponerWebAutomatica(it) })
            Text(tr("Hacerlo solo en cada episodio"), color = Colores.textoSuave, fontSize = 13.sp)
        }
    }
}

// ===================================================================== panel de la sala en el reproductor

private enum class Pestana { Chat, Personas, Votar, Cola }

/** Panel lateral del reproductor: chat, personas y cola. [siguienteEpisodio]: para el botón "agregar el próximo". */
@Composable
fun PanelSala(modifier: Modifier, siguienteEpisodio: Medio?, servidoresWeb: (() -> List<PruebaWeb.Servidor>)? = null, alCerrar: () -> Unit) {
    val sala = SalaActiva.sala
    var pestana by remember { mutableStateOf(Pestana.Chat) }
    LaunchedEffect(pestana, SalaActiva.mensajesNuevos) { if (pestana == Pestana.Chat) SalaActiva.mensajesNuevos = 0 }
    Column(modifier.background(Colores.superficie)) {
        Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 4.dp, top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(sala?.nombre ?: tr("Sala"), color = Colores.texto, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val estado = when {
                    SalaActiva.reconectando > 0 -> tr("Reconectando… ({0})", SalaActiva.reconectando)
                    sala?.esperando != null -> tr("Esperando a {0}…", sala.esperando)
                    else -> tr("Código {0}", sala?.codigo ?: "…")
                }
                Text(estado, color = if (SalaActiva.reconectando > 0 || sala?.esperando != null) Colores.naranja else Colores.textoSuave, fontSize = 12.sp)
            }
            SalaActiva.linkInvitacion()?.let { link ->
                IconButton(onClick = { copiar(link); SalaActiva.avisar(tr("Link de invitación copiado")) }) {
                    Icon(Icons.Filled.PersonAdd, tr("Copiar link de invitación"), tint = Colores.texto)
                }
            }
            IconButton(onClick = alCerrar) { Icon(Icons.Filled.Close, tr("Cerrar panel"), tint = Colores.textoSuave) }
        }
        val viendo = sala?.medio
        if (servidoresWeb != null && viendo != null && SalaActiva.cliente?.permiteVideoWeb == true && SalaActiva.puedoControlar)
            key(viendo.urlEpisodio) { VideoEnLaWeb(viendo.urlEpisodio, servidoresWeb) }
        // Reacciones
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
            REACCIONES.forEach { r ->
                Box(Modifier.clip(CircleShape).clickable { SalaActiva.reaccionar(r) }.padding(6.dp)) { Text(r, fontSize = 22.sp) }
            }
        }
        TabRow(pestana.ordinal, containerColor = Colores.superficie, contentColor = Colores.naranja) {
            Pestana.entries.forEach { p ->
                Tab(p == pestana, onClick = { pestana = p }, text = {
                    Text(
                        when (p) {
                            Pestana.Chat -> tr("Chat")
                            Pestana.Personas -> tr("Gente ({0})", sala?.miembros?.size ?: 0)
                            Pestana.Votar -> tr("Votar ({0})", sala?.opciones?.size ?: 0)
                            Pestana.Cola -> tr("Cola ({0})", sala?.cola?.size ?: 0)
                        }, fontSize = 13.sp
                    )
                })
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (pestana) {
                Pestana.Chat -> Chat()
                Pestana.Personas -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp)) {
                    ListaMiembros()
                    if (SalaActiva.soyAnfitrion) {
                        HorizontalDivider(Modifier.padding(vertical = 8.dp), color = Colores.borde)
                        AjustesAnfitrion()
                    }
                    Spacer(Modifier.height(12.dp))
                    TextButton(onClick = { SalaActiva.salir() }) { Text(tr("Salir de la sala"), color = Colores.rojo) }
                }
                Pestana.Votar -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp)) { Votacion() }
                Pestana.Cola -> Cola(siguienteEpisodio)
            }
        }
    }
}

@Composable
private fun Chat() {
    val estado = rememberLazyListState()
    val mensajes = SalaActiva.chat
    val yo = SalaActiva.cliente?.miId
    LaunchedEffect(mensajes.size) { if (mensajes.isNotEmpty()) estado.animateScrollToItem(mensajes.lastIndex) }
    Column(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 10.dp), state = estado) {
            if (mensajes.isEmpty()) item {
                Text(tr("Todavía no hay mensajes. ¡Saludá!"), color = Colores.textoSuave, fontSize = 13.sp, modifier = Modifier.padding(12.dp))
            }
            itemsIndexed(mensajes, key = { _, m -> m.id }) { i, m ->
                val seguido = i > 0 && mensajes[i - 1].de == m.de
                val sistema = m.de.isBlank()
                if (sistema) {
                    Text(m.texto, color = Colores.textoSuave, fontSize = 12.sp, textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp))
                } else Row(Modifier.fillMaxWidth().padding(top = if (seguido) 2.dp else 8.dp)) {
                    if (!seguido) Avatar(m.avatar, 28, foto = SalaActiva.foto(m.foto)) else Spacer(Modifier.width(28.dp))
                    Spacer(Modifier.width(8.dp))
                    Column {
                        if (!seguido) Text(m.nombre, color = if (m.de == yo) Colores.naranja else Colores.texto, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        Text(m.texto, color = Colores.texto, fontSize = 14.sp)
                    }
                }
            }
        }
        var texto by remember { mutableStateOf("") }
        fun enviar() { SalaActiva.enviarChat(texto); texto = "" }
        DisposableEffect(Unit) { onDispose { AtajosTeclado.escribiendo = false } }
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                texto, { texto = it.take(500) }, placeholder = { Text(tr("Escribí algo…")) }, maxLines = 3,
                modifier = Modifier.weight(1f)
                    .onFocusChanged { AtajosTeclado.escribiendo = it.isFocused }
                    .onPreviewKeyEvent { e ->
                        if (e.type == KeyEventType.KeyDown && e.key == Key.Enter && !e.isShiftPressed) { enviar(); true } else false
                    }
            )
            IconButton(onClick = { enviar() }, enabled = texto.isNotBlank()) {
                Icon(Icons.AutoMirrored.Filled.Send, tr("Enviar"), tint = if (texto.isNotBlank()) Colores.naranja else Colores.textoSuave)
            }
        }
    }
}

/** Las propuestas con sus votos: se toca una para votarla. Quien puede controlar pone la más votada. */
@Composable
private fun Votacion() {
    val sala = SalaActiva.sala ?: return
    val yo = SalaActiva.cliente?.miId
    Column {
        if (sala.opciones.isEmpty()) Text(
            tr("Todavía no hay propuestas. Abrí la ficha de un anime y tocá \"Proponer\". Cualquiera puede proponer y votar."),
            color = Colores.textoSuave, fontSize = 13.sp
        )
        val votaron = sala.opciones.sumOf { it.votos.size }
        val maximo = sala.opciones.maxOfOrNull { it.votos.size } ?: 0
        sala.opciones.forEach { o ->
            val mio = yo in o.votos
            Column(
                Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(RoundedCornerShape(10.dp)).background(Colores.superficie2)
                    .border(1.dp, if (mio) Colores.naranja else Color.Transparent, RoundedCornerShape(10.dp))
                    .clickable { SalaActiva.cliente?.votar(o.id) }.padding(10.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(o.medio.tituloAnime, color = Colores.texto, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        val quien = if (o.de == yo) "vos" else sala.miembros.firstOrNull { it.id == o.de }?.nombre
                        Text(tr("Episodio {0}", o.medio.numero) + (quien?.let { tr(" · propuesto por {0}", it) } ?: ""), color = Colores.textoSuave, fontSize = 12.sp)
                    }
                    Spacer(Modifier.width(8.dp))
                    Text("${o.votos.size}", color = if (maximo > 0 && o.votos.size == maximo) Colores.naranja else Colores.textoSuave, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = { if (votaron == 0) 0f else o.votos.size.toFloat() / votaron },
                    modifier = Modifier.fillMaxWidth(), color = Colores.naranja, trackColor = Colores.borde
                )
            }
        }
        if (sala.opciones.isNotEmpty()) {
            Text(tr("Votaron {0} de {1}", votaron, sala.miembros.size), color = Colores.textoSuave, fontSize = 12.sp, modifier = Modifier.padding(vertical = 6.dp))
            if (SalaActiva.puedoControlar) Row {
                Button(onClick = { SalaActiva.cliente?.cerrarVotacion() }) { Text(tr("Ver la más votada")) }
                TextButton(onClick = { SalaActiva.cliente?.cancelarVotacion() }) { Text(tr("Cancelar")) }
            } else Text(tr("El anfitrión cierra la votación."), color = Colores.textoSuave, fontSize = 12.sp)
        }
    }
}

@Composable
private fun Cola(siguienteEpisodio: Medio?) {
    val sala = SalaActiva.sala ?: return
    val puede = SalaActiva.puedoControlar
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp)) {
        if (sala.cola.isEmpty()) Text(
            tr("La cola está vacía. Cuando termina un episodio, sigue el siguiente de la cola; si no hay, el anfitrión pasa al próximo episodio."),
            color = Colores.textoSuave, fontSize = 13.sp
        )
        sala.cola.forEachIndexed { i, m ->
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${i + 1}.", color = Colores.textoSuave, modifier = Modifier.width(24.dp))
                Column(Modifier.weight(1f)) {
                    Text(m.tituloAnime, color = Colores.texto, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(tr("Episodio {0}", m.numero), color = Colores.textoSuave, fontSize = 12.sp)
                }
                if (puede) IconButton(onClick = { SalaActiva.cliente?.colaQuitar(i) }) {
                    Icon(Icons.Filled.Close, tr("Quitar"), tint = Colores.textoSuave, modifier = Modifier.size(18.dp))
                }
            }
        }
        if (puede) {
            Spacer(Modifier.height(10.dp))
            if (siguienteEpisodio != null && sala.cola.none { it.urlEpisodio == siguienteEpisodio.urlEpisodio })
                OutlinedButton(onClick = { SalaActiva.agregarACola(siguienteEpisodio) }) { Text(tr("Agregar episodio {0}", siguienteEpisodio.numero)) }
            if (sala.cola.isNotEmpty()) TextButton(onClick = { SalaActiva.cliente?.colaSiguiente() }) { Text(tr("Pasar al siguiente de la cola")) }
            Text(
                tr("Para agregar otro anime: abrí su ficha y tocá el ícono de cola al lado de cada episodio."),
                color = Colores.textoSuave, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp)
            )
        }
    }
}

// ===================================================================== reacciones y avisos sobre el video

/** Los emojis que manda la gente suben flotando por encima del video. */
@Composable
fun ReaccionesFlotantes(modifier: Modifier) {
    var alto by remember { mutableStateOf(600) }
    var ancho by remember { mutableStateOf(800) }
    Box(modifier.onSizeChanged { alto = it.height; ancho = it.width }) {
        SalaActiva.reacciones.forEach { r ->
            key(r.id) {
                val avance = remember { Animatable(0f) }
                LaunchedEffect(Unit) { avance.animateTo(1f, tween(3000, easing = LinearEasing)) }
                val v = avance.value
                Column(
                    Modifier.offset { IntOffset((r.x * ancho).toInt() + (kotlin.math.sin(v * 9f) * 18f).toInt(), (alto * (0.85f - v * 0.7f)).toInt()) }
                        .alpha(if (v > 0.7f) (1f - v) / 0.3f else 1f),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(r.emoji, fontSize = 38.sp)
                    Text(r.nombre, color = Color.White, fontSize = 11.sp,
                        modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(Color(0x88000000)).padding(horizontal = 6.dp, vertical = 1.dp))
                }
            }
        }
    }
}

/** Avisos cortos de la sala ("Ana pausó", "Beto entró") arriba en el centro. */
@Composable
fun AvisosSala(modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        SalaActiva.avisos.forEach { a ->
            key(a.id) {
                Text(
                    a.texto, color = Color.White, fontSize = 14.sp,
                    modifier = Modifier.padding(top = 6.dp).clip(RoundedCornerShape(10.dp))
                        .background(if (a.error) Colores.rojo.copy(alpha = 0.85f) else Color(0xCC20242D))
                        .padding(horizontal = 14.dp, vertical = 7.dp)
                )
            }
        }
    }
}

/** Diálogo para armar una sala desde el reproductor (con el episodio que se está viendo). */
@Composable
fun DialogoCrearSala(alCerrar: () -> Unit) {
    var editar by remember { mutableStateOf(!SalaActiva.perfilListo) }
    AlertDialog(
        onDismissRequest = alCerrar,
        title = { Text(tr("Ver con otras personas")) },
        text = {
            Column {
                if (editar) EditorPerfil(alGuardar = { editar = false })
                else Text(tr("Se crea una sala con este episodio. Después compartís el código o el link desde el panel de la sala."))
            }
        },
        confirmButton = {
            if (!editar) Row {
                OutlinedButton(onClick = { SalaActiva.crearLocal(""); alCerrar() }) { Text(tr("En mi red")) }
                Spacer(Modifier.width(8.dp))
                Button(onClick = { SalaActiva.crearEnLinea(""); alCerrar() }) { Text(tr("Sala en línea")) }
            }
        },
        dismissButton = { TextButton(onClick = alCerrar) { Text(tr("Cancelar")) } }
    )
}
