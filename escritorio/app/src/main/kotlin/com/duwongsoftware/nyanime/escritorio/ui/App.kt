package com.duwongsoftware.nyanime.escritorio.ui

import com.duwongsoftware.nyanime.idioma.tr
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.WindowState
import com.duwongsoftware.nyanime.escritorio.nucleo.WebPreferida
import com.duwongsoftware.nyanime.api.EpisodioFuente

/** Las pantallas de la app. */
sealed interface Pantalla {
    data object Inicio : Pantalla
    data object Explorar : Pantalla
    data object Biblioteca : Pantalla
    data object Ajustes : Pantalla
    data object Salas : Pantalla
    data object Descargas : Pantalla
    data object QueMiro : Pantalla
    data object Estrenos : Pantalla
    /** [directa]: abrir justo esa, aunque para ese anime se prefiera otra web. */
    data class Ficha(val url: String, val titulo: String = "", val imagen: String = "", val directa: Boolean = false) : Pantalla
    data class Reproducir(
        val fuenteId: String,
        val urlAnime: String,
        val tituloAnime: String,
        val imagen: String,
        val episodios: List<EpisodioFuente>,
        val indice: Int
    ) : Pantalla
}

/** Pila de pantallas (como el "atrás" de Android). */
class Navegacion {
    val pila = mutableStateListOf<Pantalla>(Pantalla.Inicio)
    val actual: Pantalla get() = pila.last()
    val puedeVolver: Boolean get() = pila.size > 1

    /** El episodio que se está viendo en la ventana chica, mientras la app queda libre para usarla. */
    var chica by mutableStateOf<Pantalla.Reproducir?>(null)
        private set
    /** Lo que se está viendo, en grande o en la ventana chica. */
    val reproductor: Pantalla.Reproducir? get() = chica ?: actual as? Pantalla.Reproducir

    // Al abrir otro episodio se cierra el de la ventana chica: hay un solo reproductor
    fun ir(p: Pantalla) {
        if (p is Pantalla.Reproducir) chica = null
        val otra = (p as? Pantalla.Ficha)?.takeIf { !it.directa }?.let { WebPreferida.para(it.url) }
        pila.add(if (otra != null) Pantalla.Ficha(otra.url, otra.titulo, otra.imagen) else p)
    }
    fun reemplazar(p: Pantalla) { if (p is Pantalla.Reproducir) chica = null; pila[pila.lastIndex] = p }
    fun atras() { if (pila.size > 1) pila.removeAt(pila.lastIndex) }
    fun raiz(p: Pantalla) { pila.clear(); pila.add(p) }

    /** Pasa el video a la ventana chica y muestra lo que había abajo. */
    fun achicar() {
        val p = actual as? Pantalla.Reproducir ?: return
        atras()
        chica = p
    }

    fun agrandar() {
        val p = chica ?: return
        chica = null
        pila.add(p)
    }

    fun cerrarVideo() { if (chica != null) chica = null else if (actual is Pantalla.Reproducir) atras() }
}

val LocalNav = staticCompositionLocalOf<Navegacion> { error("Sin navegación") }
val LocalVentana = staticCompositionLocalOf<WindowState> { error("Sin ventana") }

@Composable
fun App() {
    val nav = remember { Navegacion() }
    // Órdenes del modo desarrollo (ver Desarrollo.kt)
    LaunchedEffect(Unit) {
        com.duwongsoftware.nyanime.escritorio.Desarrollo.ordenes.collect { o ->
            when (o) {
                "nav:inicio" -> nav.raiz(Pantalla.Inicio)
                "nav:explorar" -> nav.raiz(Pantalla.Explorar)
                "nav:biblioteca" -> nav.raiz(Pantalla.Biblioteca)
                "nav:ajustes" -> nav.raiz(Pantalla.Ajustes)
                "nav:salas" -> nav.raiz(Pantalla.Salas)
                "nav:atras" -> nav.atras()
                "cerrar-video" -> while (nav.reproductor != null) nav.cerrarVideo() // la ventana pasó a la bandeja
                else -> when {
                    o.startsWith("ficha:") -> nav.ir(Pantalla.Ficha(o.removePrefix("ficha:")))
                    o.startsWith("sala:") -> SalaActiva.abrirLink(o.removePrefix("sala:"))
                }
            }
        }
    }
    // Las pestañas guardan su estado aunque se abra una ficha encima
    CompositionLocalProvider(LocalNav provides nav) {
        TemaNyAnime {
            Surface(Modifier.fillMaxSize(), color = Colores.fondo) {
                val raiz = nav.pila.first()
                val actual = nav.actual
                // La pestaña de abajo queda armada (no pierde lo cargado ni el scroll) y lo demás se apila encima
                val encima = nav.pila.drop(1).lastOrNull { it !is Pantalla.Reproducir }
                Box(Modifier.fillMaxSize()) {
                    Row(Modifier.fillMaxSize()) {
                        BarraLateral(nav)
                        Box(Modifier.fillMaxSize()) {
                            key(raiz) { Contenido(raiz) }
                            if (encima != null) {
                                Box(Modifier.fillMaxSize().background(Colores.fondo).bloquearClicks()) {
                                    key(encima) { Contenido(encima) }
                                }
                            }
                        }
                    }
                    // Mientras se transmite a la tele, un botón para abrir el control remoto desde cualquier pantalla
                    @Suppress("UNUSED_VARIABLE") val cambio = EstadoTransmision.version
                    if (com.duwongsoftware.nyanime.escritorio.transmision.SesionTransmision.activa && actual !is Pantalla.Reproducir) {
                        var control by remember { mutableStateOf(false) }
                        ExtendedFloatingActionButton(
                            onClick = { control = true },
                            icon = { Icon(Icons.Filled.CastConnected, null) },
                            text = { Text(tr("Control de la TV")) },
                            containerColor = Colores.naranja, contentColor = androidx.compose.ui.graphics.Color.Black,
                            modifier = Modifier.align(Alignment.BottomEnd).padding(24.dp)
                        )
                        if (control) DialogoTransmitir(null, alCerrar = { control = false })
                    }
                    val reproductor = nav.reproductor
                    if (reproductor != null) {
                        // Es siempre el mismo Box: así el video sigue sin cortarse al pasar a la ventana chica o volver
                        val lugar = if (nav.chica != null) Modifier.size(0.dp)
                            else Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.Black).bloquearClicks()
                        Box(lugar) { key(reproductor) { PantallaReproductor(reproductor) } }
                    }
                    AvisoTele(Modifier.align(Alignment.BottomCenter))
                    if (actual !is Pantalla.Reproducir) AvisosSala(Modifier.align(Alignment.TopCenter).padding(top = 12.dp))
                    AvisoActualizacion(visible = actual !is Pantalla.Reproducir, Modifier.align(Alignment.TopEnd))
                    AvisosCuentas(nav)
                    if (actual !is Pantalla.Reproducir) AvisoCaptura(Modifier.align(Alignment.BottomCenter).padding(bottom = 24.dp))
                    AvisoLogro(visible = actual !is Pantalla.Reproducir, Modifier.align(Alignment.TopCenter).padding(top = 16.dp))
                    SeguirSala(nav)
                }
            }
        }
    }
}

@Composable
private fun Contenido(p: Pantalla) {
    when (p) {
        Pantalla.Inicio -> PantallaInicio()
        Pantalla.Explorar -> PantallaExplorar()
        Pantalla.Biblioteca -> PantallaBiblioteca()
        Pantalla.Ajustes -> PantallaAjustes()
        Pantalla.Salas -> PantallaSalas()
        Pantalla.Descargas -> PantallaDescargas()
        Pantalla.QueMiro -> PantallaQueMiro()
        Pantalla.Estrenos -> PantallaEstrenos()
        // Con key, al cambiar de web no queda ni un momento lo de la anterior
        is Pantalla.Ficha -> key(p.url) { PantallaFicha(p) }
        is Pantalla.Reproducir -> {}
    }
}

/** Que los clicks no pasen a la pantalla de abajo. */
@Composable
fun Modifier.bloquearClicks(): Modifier = this.then(
    Modifier.clickable(
        interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
        indication = null
    ) {}
)

@Composable
private fun BarraLateral(nav: Navegacion) {
    val raiz = nav.pila.first()
    Column(
        Modifier.fillMaxHeight().width(88.dp).background(Colores.superficie).padding(vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Image(painterResource("icono.png"), "NyAnime", Modifier.size(48.dp).clip(RoundedCornerShape(12.dp)))
        Spacer(Modifier.height(6.dp))
        Text("NyAnime", fontSize = 12.sp, color = Colores.naranja)
        Spacer(Modifier.height(20.dp))
        if (nav.puedeVolver) {
            BotonLateral(tr("Atrás"), Icons.AutoMirrored.Filled.ArrowBack, Icons.AutoMirrored.Filled.ArrowBack, false) { nav.atras() }
            HorizontalDivider(Modifier.padding(horizontal = 18.dp, vertical = 8.dp), color = Colores.borde)
        }
        BotonLateral(tr("Inicio"), Icons.Filled.Home, Icons.Outlined.Home, raiz == Pantalla.Inicio) { nav.raiz(Pantalla.Inicio) }
        BotonLateral(tr("Explorar"), Icons.Filled.Explore, Icons.Outlined.Explore, raiz == Pantalla.Explorar) { nav.raiz(Pantalla.Explorar) }
        BotonLateral(tr("Biblioteca"), Icons.Filled.VideoLibrary, Icons.Outlined.VideoLibrary, raiz == Pantalla.Biblioteca) { nav.raiz(Pantalla.Biblioteca) }
        BotonLateral(tr("Descargas"), Icons.Filled.DownloadForOffline, Icons.Outlined.DownloadForOffline, raiz == Pantalla.Descargas) { nav.raiz(Pantalla.Descargas) }
        BotonLateral(if (SalaActiva.activa) tr("En sala") else tr("Salas"), Icons.Filled.Groups, Icons.Outlined.Groups, raiz == Pantalla.Salas) { nav.raiz(Pantalla.Salas) }
        Spacer(Modifier.weight(1f))
        BotonLateral(tr("Ajustes"), Icons.Filled.Settings, Icons.Outlined.Settings, raiz == Pantalla.Ajustes) { nav.raiz(Pantalla.Ajustes) }
    }
}

@Composable
private fun BotonLateral(texto: String, lleno: ImageVector, vacio: ImageVector, elegido: Boolean, alClick: () -> Unit) {
    NavigationRailItem(
        selected = elegido,
        onClick = alClick,
        icon = { Icon(if (elegido) lleno else vacio, texto) },
        label = { Text(texto, fontSize = 12.sp) },
        colors = NavigationRailItemDefaults.colors(
            selectedIconColor = androidx.compose.ui.graphics.Color.Black,
            indicatorColor = Colores.naranja,
            selectedTextColor = Colores.naranja,
            unselectedIconColor = Colores.textoSuave,
            unselectedTextColor = Colores.textoSuave
        ),
        modifier = Modifier.padding(vertical = 2.dp)
    )
}


/** Cartel abajo cuando la tele se desconecta o deja de reproducir (para que no quede "transmitiendo"). */
@Composable
private fun AvisoTele(modifier: Modifier) {
    val cambio = EstadoTransmision.version
    var mostrado by remember { mutableStateOf<String?>(null) }
    var visible by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(cambio) {
        val sesion = com.duwongsoftware.nyanime.escritorio.transmision.SesionTransmision
        val error = sesion.ultimoError
        if (!sesion.activa && error != null && error != mostrado) {
            mostrado = error
            visible = error
            kotlinx.coroutines.delay(10_000)
            if (visible == error) visible = null
        }
    }
    val texto = visible ?: return
    Row(
        modifier.padding(24.dp).widthIn(max = 640.dp).clip(RoundedCornerShape(12.dp))
            .background(Colores.superficie2).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Filled.CastConnected, null, tint = Colores.rojo)
        Spacer(Modifier.width(12.dp))
        Text(texto, Modifier.weight(1f, fill = false), fontSize = 14.sp)
        Spacer(Modifier.width(8.dp))
        TextButton(onClick = { visible = null }) { Text(tr("Entendido")) }
    }
}
