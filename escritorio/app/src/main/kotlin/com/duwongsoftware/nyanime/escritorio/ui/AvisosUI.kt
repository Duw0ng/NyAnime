package com.duwongsoftware.nyanime.escritorio.ui

import androidx.compose.foundation.ContextMenuArea
import androidx.compose.foundation.ContextMenuItem
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.outlined.NotificationAdd
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.duwongsoftware.nyanime.api.Fuente
import com.duwongsoftware.nyanime.escritorio.nucleo.Avisos
import com.duwongsoftware.nyanime.escritorio.nucleo.CatalogoJk
import com.duwongsoftware.nyanime.escritorio.nucleo.Recomendaciones
import com.duwongsoftware.nyanime.escritorio.nucleo.Recomendado
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** En la ficha: avisar (o no) cuando salga un episodio. [ultimo] es null mientras no se sepan los episodios. */
@Composable
fun BotonAviso(urlAnime: String, titulo: String, imagen: String, ultimo: Int?) {
    val lista by Avisos.lista.collectAsState()
    val activo = remember(lista, urlAnime) { Avisos.tiene(urlAnime) }
    LaunchedEffect(urlAnime, ultimo) { if (ultimo != null) Avisos.visto(urlAnime, ultimo) }
    val descarga = remember(lista, urlAnime) { Avisos.descarga(urlAnime) }
    var menu by remember { mutableStateOf(false) }
    var preguntar by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(
            enabled = activo || (ultimo != null && titulo.isNotBlank()),
            onClick = {
                if (activo) menu = true
                else { Avisos.activar(urlAnime, titulo, imagen, ultimo ?: 0); preguntar = true }
            },
            modifier = Modifier.height(48.dp)
        ) {
            Icon(if (activo) Icons.Filled.NotificationsActive else Icons.Outlined.NotificationAdd, null, tint = if (activo) Colores.naranja else Colores.texto)
            Spacer(Modifier.width(6.dp))
            Text(if (!activo) "Avisarme" else if (descarga) "Aviso y descarga" else "Con aviso")
        }
        DropdownMenu(menu, { menu = false }) {
            DropdownMenuItem(text = { Text("Descargar solos los episodios nuevos") },
                leadingIcon = { if (descarga) Icon(Icons.Filled.Check, "Activado", tint = Colores.naranja) else Spacer(Modifier.size(24.dp)) },
                onClick = { menu = false; Avisos.descargarSolos(urlAnime, !descarga) })
            DropdownMenuItem(text = { Text("Quitar el aviso") }, leadingIcon = { Spacer(Modifier.size(24.dp)) },
                onClick = { menu = false; Avisos.quitar(urlAnime) })
        }
    }
    if (preguntar) AlertDialog(
        onDismissRequest = { preguntar = false },
        title = { Text("¿Querés que los episodios nuevos se descarguen solos?") },
        text = { Text("Te aviso cuando salga un episodio de $titulo. Si querés, además lo descargo para que lo tengas listo. " +
            "Se revisa una vez por día, mientras NyAnime está abierta o en la bandeja.") },
        confirmButton = { TextButton(onClick = { Avisos.descargarSolos(urlAnime, true); preguntar = false }) { Text("Sí, descargarlos") } },
        dismissButton = { TextButton(onClick = { preguntar = false }) { Text("No, solo avisarme") } }
    )
}

/** En el inicio: los animes con aviso que tienen un episodio sin mirar. */
@Composable
fun FilaEpisodiosNuevos() {
    val nav = LocalNav.current
    val lista by Avisos.lista.collectAsState()
    val nuevos = lista.filter { it.nuevo > 0 }
    if (nuevos.isEmpty()) return
    FilaAnimes("Episodios nuevos", Carga.Listo(nuevos), clave = { it.urlAnime }) { a ->
        TarjetaAnime(a.titulo, a.imagen, etiqueta = "Ep ${a.nuevo} nuevo") { nav.ir(Pantalla.Ficha(a.urlAnime, a.titulo, a.imagen)) }
    }
}

/** En el inicio: "Para vos", "Porque viste…" y "Lo mejor de…". Si todavía no hay con qué recomendar, no se muestra nada. */
@Composable
fun FilasRecomendadas(f: Fuente, recarga: Int) {
    val nav = LocalNav.current
    var ocultados by remember { mutableStateOf(0) }
    val catalogo by CatalogoJk.estado.collectAsState()
    val listo = catalogo.paso == CatalogoJk.Paso.LISTO
    var resultado by remember(f.id) { mutableStateOf<Recomendaciones.Resultado?>(null) }
    LaunchedEffect(f.id) { CatalogoJk.despertar() } // si se eligió JKAnime, hace falta su catálogo
    LaunchedEffect(f.id, recarga, ocultados, listo) {
        if (resultado == null) delay(1500) // primero lo principal del inicio
        try {
            resultado = withContext(Dispatchers.IO) {
                Recomendaciones.calcular(f, forzar = recarga > 0) { parcial -> if (resultado == null || recarga == 0 && ocultados == 0) resultado = parcial }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            android.util.Log.w("Recomendaciones", "No se pudieron calcular", e)
        }
    }
    val r = resultado ?: return

    @Composable fun fila(titulo: String, animes: List<Recomendado>) {
        FilaAnimes(titulo, Carga.Listo(animes), clave = { it.anime.urlAnime }) { x ->
            ContextMenuArea(items = { listOf(ContextMenuItem("No me interesa") { Recomendaciones.ocultar(x.anime); ocultados++ }) }) {
                TarjetaAnime(x.anime.titulo, x.anime.imagen, etiqueta = x.anime.tipo.ifBlank { null }, subtitulo = x.motivo.ifBlank { null }) {
                    nav.ir(Pantalla.Ficha(x.anime.urlAnime, x.anime.titulo, x.anime.imagen))
                }
            }
        }
    }
    fila("Para vos", r.paraVos)
    r.porqueViste?.let { (titulo, animes) -> fila("Porque viste $titulo", animes) }
    r.loMejorDe?.let { (genero, animes) -> fila("Lo mejor de $genero", animes) }
}

/** Sección de Ajustes. */
@Composable
fun AjustesAvisos() {
    val lista by Avisos.lista.collectAsState()
    OpcionSiNo("avisos", true, "Avisar cuando salga un episodio nuevo",
        if (lista.isEmpty()) "Elegí de qué animes con el botón \"Avisarme\" de cada ficha. Se revisa una vez por día mientras NyAnime está abierta."
        else "${lista.size} animes con aviso" + (lista.count { it.descargar }.let { if (it > 0) ", $it con descarga automática" else "" }) + ". Se revisa una vez por día mientras NyAnime está abierta.")
    OpcionSiNo("segundo_plano", false, "Seguir en la bandeja al cerrar la ventana",
        "Así llegan los avisos y siguen las descargas. Para cerrarla del todo: clic derecho en el ícono, al lado del reloj, y Salir.",
        alCambiar = { Avisos.enSegundoPlano.value = it })
    OpcionSiNo(CatalogoJk.CLAVE_BETA, false, "Recomendaciones precisas en todas las webs (beta)",
        "Usa el catálogo de JKAnime para elegir y muestra los animes que también están en la web elegida. La primera vez baja el catálogo de a poco, " +
            "en segundo plano. Con JKAnime elegida se usa siempre.",
        alCambiar = { CatalogoJk.despertar() })
    val catalogo by CatalogoJk.estado.collectAsState()
    val texto = when (catalogo.paso) {
        CatalogoJk.Paso.NADA -> null
        CatalogoJk.Paso.SIN_EXTENSION -> "Para bajar el catálogo hace falta tener activa la extensión de JKAnime."
        CatalogoJk.Paso.ANIMES, CatalogoJk.Paso.GENEROS -> "Bajando el catálogo: ${catalogo.progreso} %. Si cerrás NyAnime, después sigue desde ahí."
        CatalogoJk.Paso.LISTO -> "Catálogo listo: ${catalogo.cuantos} animes."
        CatalogoJk.Paso.CORTADO -> "Se cortó la descarga del catálogo en ${catalogo.progreso} %. Se vuelve a intentar en unos minutos."
    }
    if (texto != null) Text(texto, color = Colores.textoSuave, fontSize = 13.sp)
    var ocultos by remember { mutableStateOf(Recomendaciones.cuantosOcultos()) }
    if (ocultos > 0) TextButton(onClick = { Recomendaciones.mostrarOcultos(); ocultos = 0 }) {
        Text("Volver a recomendar los $ocultos marcados como \"No me interesa\"", fontSize = 13.sp)
    }
}
