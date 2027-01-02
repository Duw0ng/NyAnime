package com.duwongsoftware.nyanime.escritorio.ui

import com.duwongsoftware.nyanime.idioma.trFrase
import com.duwongsoftware.nyanime.idioma.tr
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.duwongsoftware.nyanime.api.RedFuente
import com.duwongsoftware.nyanime.escritorio.nucleo.CopiaInicio
import com.duwongsoftware.nyanime.escritorio.nucleo.Datos
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.security.MessageDigest
import java.time.Duration

// ------------------------------------------------------------------ carga en segundo plano

sealed interface Carga<out T> {
    data object Cargando : Carga<Nothing>
    data class Error(val mensaje: String) : Carga<Nothing>
    /** [deAntes]: de cuándo es, si se muestra algo guardado porque la web no responde. */
    data class Listo<T>(val valor: T, val deAntes: Long? = null) : Carga<T>
}

/** Corre [bloque] en segundo plano (red, extensiones) y devuelve el estado para mostrar. */
@Composable
fun <T> rememberCarga(vararg claves: Any?, bloque: suspend () -> T): State<Carga<T>> =
    produceState<Carga<T>>(Carga.Cargando, *claves) {
        value = try {
            Carga.Listo(withContext(Dispatchers.IO) { bloque() })
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            android.util.Log.w("Carga", "Falló una carga", e)
            Carga.Error(e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName)
        }
    }

/**
 * Una sección del inicio. Siempre pide lo último; si la web falla, muestra lo [guardado] y la vuelve a pedir sola
 * dos veces antes de darse por vencida.
 */
@Composable
fun <T> rememberSeccion(web: String, recarga: Int, guardado: () -> CopiaInicio.Copia<T>?, guardar: (List<T>) -> Unit, bloque: () -> List<T>): State<Carga<List<T>>> {
    val estado = remember(web) { mutableStateOf<Carga<List<T>>>(Carga.Cargando) }
    LaunchedEffect(web, recarga) {
        var intento = 0
        while (true) {
            try {
                val l = withContext(Dispatchers.IO) { bloque().also { x -> runCatching { guardar(x) } } }
                estado.value = Carga.Listo(l)
                return@LaunchedEffect
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                android.util.Log.w("Carga", "Falló una sección del inicio de $web (intento ${intento + 1}): ${e.message ?: e.javaClass.simpleName}")
                val copia = withContext(Dispatchers.IO) { guardado() }
                if (copia != null) estado.value = Carga.Listo(copia.lista, copia.fecha)
                else if (intento >= 2) estado.value = Carga.Error(e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName)
                if (intento++ >= 2) return@LaunchedEffect
                delay(intento * 4_000L)
            }
        }
    }
    return estado
}

@Composable
fun Cargando(modifier: Modifier = Modifier, texto: String? = null) {
    Column(modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        CircularProgressIndicator(Modifier.size(36.dp), strokeWidth = 3.dp)
        if (texto != null) {
            Spacer(Modifier.height(12.dp))
            Text(texto, color = Colores.textoSuave, fontSize = 14.sp)
        }
    }
}

@Composable
fun MensajeError(mensaje: String, modifier: Modifier = Modifier, reintentar: (() -> Unit)? = null) {
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Colores.superficie).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Outlined.ErrorOutline, null, tint = Colores.rojo)
        Spacer(Modifier.width(12.dp))
        Text(mensaje, Modifier.weight(1f), color = Colores.textoSuave, fontSize = 14.sp)
        if (reintentar != null) TextButton(onClick = reintentar) { Text(tr("Reintentar")) }
    }
}

@Composable
fun TituloSeccion(texto: String, modifier: Modifier = Modifier, accion: (@Composable () -> Unit)? = null) {
    Row(modifier.fillMaxWidth().padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(4.dp, 20.dp).clip(RoundedCornerShape(2.dp)).background(Colores.naranja))
        Spacer(Modifier.width(10.dp))
        Text(texto, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        accion?.invoke()
    }
}

// ------------------------------------------------------------------ tarjetas

/** Tarjeta de anime con póster (la que se usa en todas las listas). */
@Composable
fun TarjetaAnime(
    titulo: String,
    imagen: String,
    modifier: Modifier = Modifier,
    ancho: Dp = 160.dp,
    etiqueta: String? = null,
    subtitulo: String? = null,
    progreso: Float? = null,
    alClick: () -> Unit
) {
    val interaccion = remember { MutableInteractionSource() }
    val encima by interaccion.collectIsHoveredAsState()
    Column(
        modifier.width(ancho).hoverable(interaccion).clip(RoundedCornerShape(10.dp)).clickable(onClick = alClick)
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(0.7f).clip(RoundedCornerShape(10.dp)).background(Colores.superficie2)) {
            ImagenRemota(imagen, Modifier.fillMaxSize().scale(if (encima) 1.05f else 1f))
            if (etiqueta != null) {
                Text(
                    trFrase(etiqueta), fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color.Black,
                    modifier = Modifier.padding(6.dp).clip(RoundedCornerShape(6.dp)).background(Colores.naranja)
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
            if (progreso != null && progreso > 0f) {
                Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(4.dp).background(Color(0x99000000))) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(progreso).background(Colores.naranja))
                }
            }
            if (encima) Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Colores.naranja.copy(alpha = 0.33f)))))
        }
        Spacer(Modifier.height(6.dp))
        Text(
            titulo, maxLines = 2, overflow = TextOverflow.Ellipsis, fontSize = 14.sp,
            fontWeight = FontWeight.Medium, color = if (encima) Colores.naranja else Colores.texto,
            modifier = Modifier.padding(horizontal = 2.dp)
        )
        if (!subtitulo.isNullOrBlank()) {
            Text(subtitulo, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 12.sp,
                color = Colores.textoSuave, modifier = Modifier.padding(horizontal = 2.dp))
        }
        Spacer(Modifier.height(4.dp))
    }
}

/** Fila horizontal de tarjetas con su título; muestra carga/error/vacío. */
@Composable
fun <T> FilaAnimes(
    titulo: String,
    carga: Carga<List<T>>,
    clave: (T) -> Any,
    reintentar: (() -> Unit)? = null,
    tarjeta: @Composable (T) -> Unit
) {
    if (carga is Carga.Listo && carga.valor.isEmpty()) return
    Column(Modifier.fillMaxWidth().padding(bottom = 28.dp)) {
        TituloSeccion(titulo)
        when (carga) {
            is Carga.Cargando -> Box(Modifier.height(260.dp).fillMaxWidth(), contentAlignment = Alignment.Center) { Cargando() }
            is Carga.Error -> MensajeError(carga.mensaje, reintentar = reintentar)
            is Carga.Listo -> LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                items(carga.valor, key = { clave(it) }) { tarjeta(it) }
            }
        }
    }
}

// ------------------------------------------------------------------ imágenes de internet

/** Baja y guarda imágenes (en memoria y en disco), con el user agent y referer de la web. */
object Imagenes {
    private val memoria = object : LinkedHashMap<String, ImageBitmap>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageBitmap>?) = size > 300
    }
    private val disco: File by lazy { File(Datos.carpeta, "cache/imagenes").apply { mkdirs() } }
    private val permisos = Semaphore(6)
    private val cliente = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL)
        .connectTimeout(Duration.ofSeconds(15)).build()

    fun enMemoria(url: String): ImageBitmap? = synchronized(memoria) { memoria[url] }

    suspend fun cargar(url: String): ImageBitmap? {
        if (url.isBlank()) return null
        enMemoria(url)?.let { return it }
        return permisos.withPermit {
            withContext(Dispatchers.IO) {
                val archivo = File(disco, sha1(url))
                val bytes = if (archivo.exists()) archivo.readBytes() else bajar(url)?.also { runCatching { archivo.writeBytes(it) } }
                bytes?.let { runCatching { org.jetbrains.skia.Image.makeFromEncoded(it).toComposeImageBitmap() }.getOrNull() }
                    ?.also { synchronized(memoria) { memoria[url] = it } }
            }
        }
    }

    private fun bajar(url: String): ByteArray? = runCatching {
        val uri = URI(url.replace(" ", "%20"))
        val pedido = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(20))
            .header("User-Agent", RedFuente.USER_AGENT)
            .header("Referer", "${uri.scheme}://${uri.host}/")
            .header("Accept", "image/avif,image/webp,image/png,image/jpeg,*/*")
            .GET().build()
        val r = cliente.send(pedido, HttpResponse.BodyHandlers.ofByteArray())
        if (r.statusCode() in 200..299) r.body() else null
    }.getOrNull()

    private fun sha1(s: String) = MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
}

@Composable
fun ImagenRemota(url: String, modifier: Modifier = Modifier, escala: ContentScale = ContentScale.Crop, esperar: Boolean = true) {
    var imagen by remember(url) { mutableStateOf(Imagenes.enMemoria(url)) }
    LaunchedEffect(url) { if (imagen == null) imagen = Imagenes.cargar(url) }
    val img = imagen
    if (img != null) Image(img, null, modifier, contentScale = escala)
    else if (esperar) Box(modifier.background(Colores.superficie2)) // si no, se sigue viendo lo que hay detrás
}
