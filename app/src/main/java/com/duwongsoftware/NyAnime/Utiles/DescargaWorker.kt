package com.duwongsoftware.NyAnime.Utiles

import com.duwongsoftware.nyanime.idioma.tr
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import com.duwongsoftware.NyAnime.Utiles.Fuentes.Extensiones
import com.duwongsoftware.NyAnime.Utiles.Fuentes.Fuentes
import com.duwongsoftware.NyAnime.Utiles.Extractores.ResolverEpisodio
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.duwongsoftware.NyAnime.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.coroutines.resume

/**
 * Descarga un episodio y lo deja como video normal en la galería:
 *   Movies/NyAnime/<Anime>/<Capitulo>.mp4
 *
 * Soporta:
 *  - .m3u8 (HLS): elige la mejor calidad, baja todos los segmentos, descifra AES-128
 *    si vienen cifrados, los une y los convierte a .mp4 (sin recodificar, es rápido).
 *  - .mp4 directo: lo baja tal cual.
 *
 * Corre con WorkManager: sigue aunque el usuario cierre la pantalla, reintenta si se corta
 * internet y muestra el progreso en una notificación.
 * Uso: DescargaWorker.encolar(context, url, nombreAnime, capitulo)
 */
class DescargaWorker(contexto: Context, params: WorkerParameters) : CoroutineWorker(contexto, params) {

    companion object {
        private const val TAG = "DescargaWorker"
        private const val CANAL = "descargas"
        private const val K_URL = "url"
        private const val K_ANIME = "anime"
        private const val K_CAP = "cap"
        private const val K_ARCHIVO = "lista"   // lote: archivo con los episodios (la lista puede ser larga)
        private const val REINTENTOS_SEGMENTO = 4

        fun limpiar(nombre: String): String =
            nombre.replace(Regex("[^A-Za-z0-9 ]"), "").trim().ifEmpty { tr("Anime") }

        /** Carpeta dentro del almacenamiento compartido (visible en la galería). */
        fun carpetaRelativa(anime: String): String =
            "${Environment.DIRECTORY_MOVIES}/NyAnime/${limpiar(anime)}/"

        fun nombreArchivo(cap: String): String = "${limpiar(cap)}.mp4"

        fun encolar(context: Context, url: String, anime: String, cap: String, soloWifi: Boolean = false) {
            val pedido = OneTimeWorkRequestBuilder<DescargaWorker>()
                .setInputData(workDataOf(K_URL to url, K_ANIME to anime, K_CAP to cap))
                .setConstraints(Constraints.Builder().setRequiredNetworkType(if (soloWifi) NetworkType.UNMETERED else NetworkType.CONNECTED).build())
                .addTag("descarga")
                .build()
            // KEEP: si ya se está bajando ese mismo capítulo, no lo duplica
            WorkManager.getInstance(context).enqueueUniqueWork(
                "descarga_${limpiar(anime)}_${limpiar(cap)}", ExistingWorkPolicy.KEEP, pedido
            )
        }

        /**
         * Descarga varios episodios uno detrás de otro, en una sola tarea en segundo plano.
         * [episodios] = (link de la página del episodio, "Capitulo N"). Los que ya están descargados se saltean.
         */
        fun encolarVarios(context: Context, anime: String, episodios: List<Pair<String, String>>) {
            if (episodios.isEmpty()) return
            val arr = org.json.JSONArray()
            episodios.forEach { (url, cap) -> arr.put(org.json.JSONObject().put("u", url).put("c", cap)) }
            val archivo = File(context.filesDir, "cola_descargas_${System.currentTimeMillis()}.json")
            archivo.writeText(arr.toString())
            val pedido = OneTimeWorkRequestBuilder<DescargaWorker>()
                .setInputData(workDataOf(K_ARCHIVO to archivo.absolutePath, K_ANIME to anime, K_CAP to "lote"))
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .addTag("descarga")
                .build()
            // Si ya hay un lote de este anime, el nuevo se pone en fila detrás
            WorkManager.getInstance(context).enqueueUniqueWork(
                "lote_${limpiar(anime)}", ExistingWorkPolicy.APPEND_OR_REPLACE, pedido
            )
        }

        /**
         * Nombres de archivo (ej. "Capitulo 3.mp4") de todo lo descargado de un anime, con UNA sola
         * consulta (para la lista de episodios; preguntar episodio por episodio es lento).
         * Incluye la carpeta vieja Download/NyAnime(Descargas). Llamar en segundo plano.
         */
        fun descargadosDe(context: Context, anime: String): Set<String> {
            val nombres = mutableSetOf<String>()
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    context.contentResolver.query(
                        MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                        arrayOf(MediaStore.Video.Media.DISPLAY_NAME),
                        "${MediaStore.Video.Media.RELATIVE_PATH}=?",
                        arrayOf(carpetaRelativa(anime)), null
                    )?.use { c -> while (c.moveToNext()) c.getString(0)?.let { nombres += it } }
                } else {
                    @Suppress("DEPRECATION")
                    File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "NyAnime/${limpiar(anime)}")
                        .list()?.let { nombres += it }
                }
                @Suppress("DEPRECATION")
                File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "NyAnime(Descargas)/${limpiar(anime)}")
                    .list()?.let { lista -> nombres += lista; nombres += lista.map { "${limpiar(it.removeSuffix(".mp4"))}.mp4" } }
            } catch (e: Exception) {
                Log.w(TAG, "No se pudieron listar las descargas de $anime", e)
            }
            return nombres
        }

        /** true si el capítulo ya fue descargado con este descargador. */
        fun existe(context: Context, anime: String, cap: String): Boolean = try {
            val nombre = nombreArchivo(cap)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                context.contentResolver.query(
                    MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                    arrayOf(MediaStore.Video.Media._ID),
                    "${MediaStore.Video.Media.DISPLAY_NAME}=? AND ${MediaStore.Video.Media.RELATIVE_PATH}=?",
                    arrayOf(nombre, carpetaRelativa(anime)), null
                )?.use { it.count > 0 } ?: false
            } else {
                @Suppress("DEPRECATION")
                File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES),
                    "NyAnime/${limpiar(anime)}/$nombre").exists()
            }
        } catch (e: Exception) {
            Log.w(TAG, "No se pudo comprobar si existe", e); false
        }
    }

    private val notifId by lazy { ("${inputData.getString(K_ANIME)}|${inputData.getString(K_CAP)}").hashCode() }
    private var titulo = ""
    private var prefijo = ""      // "(3/12) " cuando es un lote
    private var esLote = false
    private var ultimoPorcentaje = -1

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val anime = inputData.getString(K_ANIME).orEmpty()
        val rutaLista = inputData.getString(K_ARCHIVO)
        esLote = rutaLista != null
        val lista: List<Pair<String, String>> = if (rutaLista != null) {
            try {
                val arr = org.json.JSONArray(File(rutaLista).readText())
                (0 until arr.length()).map { arr.getJSONObject(it).let { o -> o.getString("u") to o.getString("c") } }
            } catch (e: Exception) {
                Log.e(TAG, "No se pudo leer la lista de episodios", e); return@withContext Result.failure()
            }
        } else {
            listOf((inputData.getString(K_URL) ?: return@withContext Result.failure()) to inputData.getString(K_CAP).orEmpty())
        }
        titulo = if (esLote) tr("{0} - {1} episodios", anime, lista.size) else "$anime - ${lista.first().second}"

        crearCanal()
        try {
            setForeground(infoForeground(tr("Preparando descarga…"), 0, true))
        } catch (e: Exception) {
            // Android 12+ no deja pasar a primer plano si la app está en segundo plano; seguimos igual
            Log.w(TAG, "No se pudo pasar a primer plano", e)
        }

        var bajados = 0
        var yaEstaban = 0
        val fallidos = mutableListOf<String>()
        for ((i, episodio) in lista.withIndex()) {
            val (url, cap) = episodio
            titulo = "$anime - $cap"
            prefijo = if (esLote) "(${i + 1}/${lista.size}) " else ""
            if (esLote && existe(applicationContext, anime, cap)) { yaEstaban++; continue }
            try {
                descargarUno(url, anime, cap)
                bajados++
            } catch (e: CancellationException) {
                NotificationManagerCompat.from(applicationContext).cancel(notifId)
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Falló la descarga de $titulo ($url)", e)
                if (!esLote) {
                    return@withContext if (runAttemptCount < 2) {
                        progreso(tr("Error, se reintentará…"), 0, true)
                        Result.retry()
                    } else {
                        notificarError(e.message ?: tr("Error desconocido"))
                        Result.failure()
                    }
                }
                fallidos += cap
                notificarError(e.message ?: tr("Error desconocido"))
            }
        }
        if (esLote) {
            notificarResumen(anime, bajados, yaEstaban, fallidos)
            rutaLista?.let { File(it).delete() }
        }
        Result.success()
    }

    /** Encabezados que pide la web del episodio que se está bajando (Referer, Origin...). */
    private var encabezados: Map<String, String> = emptyMap()

    /** Baja un episodio y lo deja en la galería. [url] puede ser el video o la página del episodio. */
    private suspend fun descargarUno(url: String, anime: String, cap: String) {
        ultimoPorcentaje = -1
        // Si es la página de un episodio, el video y sus encabezados los da la extensión de esa web
        if (Extensiones.fuentes.isEmpty()) Extensiones.cargar(applicationContext)
        val fuente = Fuentes.porUrl(url)
        var esHls = false
        val linkVideo = if (fuente != null) {
            progreso(tr("Buscando el video…"), 0, true)
            // Igual que el reproductor: link de la extensión y, si no hay, cada servidor alternativo
            val video = ResolverEpisodio.resolver(fuente, url) { nombre ->
                try {
                    NotificationManagerCompat.from(applicationContext)
                        .notify(notifId, notificacionProgreso(tr("Probando {0}…", nombre), 0, true))
                } catch (e: SecurityException) { }
            }
                ?: throw IOException(tr("Ningún servidor de {0} dio el video de este episodio", fuente.nombre))
            encabezados = video.encabezados
            esHls = video.esHls
            video.url
        } else {
            encabezados = emptyMap()
            url
        }

        val id = "$anime|$cap".hashCode()
        val crudo = File(applicationContext.cacheDir, "descarga_$id.tmp")
        val mp4 = File(applicationContext.cacheDir, "descarga_$id.mp4")
        try {
            if (esHls || linkVideo.contains("m3u8", ignoreCase = true)) descargarHls(linkVideo, crudo) else descargarDirecto(linkVideo, crudo)

            progreso(tr("Convirtiendo a MP4…"), 100, true)
            val esMp4 = remuxearAMp4(crudo, mp4) && mp4.length() > crudo.length() / 2
            val archivo = if (esMp4) mp4 else crudo
            val nombre = if (esMp4) nombreArchivo(cap) else "${limpiar(cap)}.ts"
            val mime = if (esMp4) "video/mp4" else "video/mp2t"

            progreso(tr("Guardando en la galería…"), 100, true)
            val uri = guardarEnGaleria(archivo, anime, nombre, mime)
            notificarFin(uri, mime)
        } finally {
            crudo.delete()
            mp4.delete()
        }
    }

    // ---------------------------------------------------------------- red

    /** Mismas cabeceras que ExoPlayer: el servidor de video rechaza (403) los pedidos que no coinciden. */
    private fun abrir(url: String): HttpURLConnection {
        var actual = url
        repeat(6) {
            val c = URL(actual).openConnection() as HttpURLConnection
            c.connectTimeout = Red.TIMEOUT_MS
            c.readTimeout = Red.TIMEOUT_MS * 2
            c.instanceFollowRedirects = false
            c.setRequestProperty("User-Agent", Red.USER_AGENT)
            for ((clave, valor) in encabezados) c.setRequestProperty(clave, valor)
            val codigo = c.responseCode
            if (codigo in 300..399) {
                // HttpURLConnection no sigue redirecciones http <-> https solo
                val destino = c.getHeaderField("Location") ?: throw IOException(tr("Redirección sin destino"))
                c.disconnect()
                actual = URL(URL(actual), destino).toString()
                return@repeat
            }
            if (codigo !in 200..299) {
                c.disconnect(); throw IOException("HTTP $codigo en $actual")
            }
            return c
        }
        throw IOException(tr("Demasiadas redirecciones: {0}", url))
    }

    private fun bajarBytes(url: String): ByteArray {
        val c = abrir(url)
        try { return c.inputStream.use { it.readBytes() } } finally { c.disconnect() }
    }

    /** Devuelve (texto, url final) para resolver bien las rutas relativas. */
    private fun bajarTexto(url: String): Pair<String, String> {
        val c = abrir(url)
        try { return c.inputStream.use { it.readBytes().toString(Charsets.UTF_8) } to c.url.toString() } finally { c.disconnect() }
    }

    private suspend fun <T> conReintentos(accion: () -> T): T {
        var ultimoError: Exception? = null
        for (intento in 1..REINTENTOS_SEGMENTO) {
            if (isStopped) throw CancellationException(tr("Descarga cancelada"))
            try { return accion() } catch (e: IOException) {
                ultimoError = e
                Log.w(TAG, "Intento $intento falló", e)
                delay(1500L * intento)
            }
        }
        throw ultimoError ?: IOException(tr("Error de red"))
    }

    // ---------------------------------------------------------------- HLS

    private class Clave(val url: String, val iv: ByteArray?)
    private class Segmento(val url: String, val clave: Clave?, val secuencia: Long)

    private fun resolver(base: String, ruta: String): String = URL(URL(base), ruta.trim()).toString()

    private fun atributo(linea: String, nombre: String): String? =
        Regex("""(?:^|[:,])$nombre=("[^"]*"|[^,]*)""").find(linea)?.groupValues?.get(1)?.trim('"')

    private fun hexAIv(hex: String): ByteArray {
        val limpio = hex.removePrefix("0x").removePrefix("0X").padStart(32, '0').takeLast(32)
        return ByteArray(16) { i -> limpio.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
    }

    private suspend fun descargarHls(urlLista: String, destino: File) {
        var (texto, base) = conReintentos { bajarTexto(urlLista) }

        // Lista maestra -> elegir la variante de mayor calidad (mayor BANDWIDTH)
        if (texto.contains("#EXT-X-STREAM-INF")) {
            val lineas = texto.lines()
            var mejor: String? = null
            var mejorBw = -1L
            lineas.forEachIndexed { i, l ->
                if (l.startsWith("#EXT-X-STREAM-INF")) {
                    val bw = atributo(l, "BANDWIDTH")?.toLongOrNull() ?: 0L
                    val uri = lineas.drop(i + 1).firstOrNull { it.isNotBlank() && !it.startsWith("#") }
                    if (uri != null && bw > mejorBw) { mejorBw = bw; mejor = uri }
                }
            }
            val variante = resolver(base, mejor ?: throw IOException(tr("La lista maestra no tiene calidades")))
            val r = conReintentos { bajarTexto(variante) }
            texto = r.first; base = r.second
        }

        var secuencia = Regex("#EXT-X-MEDIA-SEQUENCE:(\\d+)").find(texto)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
        var claveActual: Clave? = null
        var init: String? = null
        val segmentos = mutableListOf<Segmento>()
        for (bruta in texto.lines()) {
            val l = bruta.trim()
            when {
                l.startsWith("#EXT-X-KEY") -> {
                    claveActual = when (val metodo = atributo(l, "METHOD")) {
                        null, "NONE" -> null
                        "AES-128" -> Clave(
                            resolver(base, atributo(l, "URI") ?: throw IOException(tr("Clave sin URI"))),
                            atributo(l, "IV")?.let { hexAIv(it) }
                        )
                        else -> throw IOException(tr("Cifrado no soportado: {0}", metodo))
                    }
                }
                l.startsWith("#EXT-X-MAP") -> init = atributo(l, "URI")?.let { resolver(base, it) }
                l.isNotEmpty() && !l.startsWith("#") -> {
                    segmentos += Segmento(resolver(base, l), claveActual, secuencia)
                    secuencia++
                }
            }
        }
        if (segmentos.isEmpty()) throw IOException(tr("La lista no tiene segmentos"))
        val esTs = init == null

        val claves = HashMap<String, ByteArray>()
        FileOutputStream(destino).use { salida ->
            init?.let { u -> salida.write(conReintentos { bajarBytes(u) }) }
            segmentos.forEachIndexed { i, s ->
                if (isStopped) throw CancellationException(tr("Descarga cancelada"))
                var datos = conReintentos { bajarBytes(s.url) }
                s.clave?.let { k ->
                    val clave = claves.getOrPut(k.url) { conReintentos { bajarBytes(k.url) } }
                    // Sin IV explícito, el estándar usa el número de secuencia del segmento
                    val iv = k.iv ?: ByteBuffer.allocate(16).putLong(8, s.secuencia).array()
                    val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
                    cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(clave, "AES"), IvParameterSpec(iv))
                    datos = cipher.doFinal(datos)
                }
                if (esTs) datos = quitarPrefijoFalso(datos)
                salida.write(datos)
                progreso(tr("Descargando… {0}/{1}", i + 1, segmentos.size), (i + 1) * 100 / segmentos.size, false)
            }
        }
    }

    /**
     * Algunos servidores disfrazan los segmentos .ts de imagen (.jpg/.png) agregando bytes
     * al principio. Un .ts real tiene el byte 0x47 cada 188 bytes: buscamos dónde empieza.
     */
    private fun quitarPrefijoFalso(datos: ByteArray): ByteArray {
        if (datos.isNotEmpty() && datos[0] == 0x47.toByte()) return datos
        val limite = minOf(datos.size - 377, 64 * 1024)
        for (i in 0 until maxOf(limite, 0)) {
            if (datos[i] == 0x47.toByte() && datos[i + 188] == 0x47.toByte() && datos[i + 376] == 0x47.toByte()) {
                return datos.copyOfRange(i, datos.size)
            }
        }
        return datos
    }

    // ---------------------------------------------------------------- MP4 directo

    private suspend fun descargarDirecto(url: String, destino: File) {
        conReintentos {
            val c = abrir(url)
            try {
                val total = c.contentLengthLong
                var bajado = 0L
                c.inputStream.use { entrada ->
                    FileOutputStream(destino).use { salida ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            if (isStopped) throw CancellationException(tr("Descarga cancelada"))
                            val n = entrada.read(buffer)
                            if (n < 0) break
                            salida.write(buffer, 0, n)
                            bajado += n
                            if (total > 0) progresoSync(tr("Descargando…"), (bajado * 100 / total).toInt())
                        }
                    }
                }
            } finally { c.disconnect() }
        }
    }

    // ---------------------------------------------------------------- conversión

    /** Pasa el video (TS o fMP4) a un MP4 común sin recodificar. Si falla, se guarda el original. */
    private fun remuxearAMp4(entrada: File, salida: File): Boolean {
        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        return try {
            extractor.setDataSource(entrada.absolutePath)
            muxer = MediaMuxer(salida.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val pistas = HashMap<Int, Int>()
            var tamBuffer = 4 * 1024 * 1024
            for (i in 0 until extractor.trackCount) {
                val formato = extractor.getTrackFormat(i)
                val mime = formato.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("video/") || mime.startsWith("audio/")) {
                    extractor.selectTrack(i)
                    pistas[i] = muxer.addTrack(formato)
                    if (formato.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                        tamBuffer = maxOf(tamBuffer, formato.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE))
                    }
                }
            }
            if (pistas.isEmpty()) return false
            muxer.start()
            val buffer = ByteBuffer.allocate(tamBuffer)
            val info = MediaCodec.BufferInfo()
            while (true) {
                if (isStopped) throw CancellationException(tr("Descarga cancelada"))
                val pista = extractor.sampleTrackIndex
                if (pista < 0) break
                info.offset = 0
                info.size = extractor.readSampleData(buffer, 0)
                if (info.size < 0) break
                info.presentationTimeUs = maxOf(0L, extractor.sampleTime)
                info.flags = if (extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0)
                    MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
                pistas[pista]?.let { muxer.writeSampleData(it, buffer, info) }
                extractor.advance()
            }
            muxer.stop()
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "No se pudo convertir a MP4, se guarda el archivo original", e)
            false
        } finally {
            try { muxer?.release() } catch (_: Exception) {}
            extractor.release()
        }
    }

    // ---------------------------------------------------------------- guardado

    private suspend fun guardarEnGaleria(archivo: File, anime: String, nombre: String, mime: String): Uri? {
        val resolver = applicationContext.contentResolver
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            // Android 10+: MediaStore, no necesita permisos de almacenamiento
            val valores = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, nombre)
                put(MediaStore.Video.Media.MIME_TYPE, mime)
                put(MediaStore.Video.Media.RELATIVE_PATH, carpetaRelativa(anime))
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, valores)
                ?: throw IOException(tr("No se pudo crear el archivo en la galería"))
            try {
                resolver.openOutputStream(uri)?.use { salida ->
                    archivo.inputStream().use { it.copyTo(salida, 256 * 1024) }
                } ?: throw IOException(tr("No se pudo escribir el archivo"))
                valores.clear()
                valores.put(MediaStore.Video.Media.IS_PENDING, 0)
                resolver.update(uri, valores, null, null)
                return uri
            } catch (e: Exception) {
                resolver.delete(uri, null, null)
                throw e
            }
        } else {
            // Android 7-9: archivo directo (usa el permiso WRITE_EXTERNAL_STORAGE) + aviso a la galería
            @Suppress("DEPRECATION")
            val carpeta = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES),
                "NyAnime/${limpiar(anime)}")
            carpeta.mkdirs()
            val destino = File(carpeta, nombre)
            archivo.copyTo(destino, overwrite = true)
            return suspendCancellableCoroutine { cont ->
                MediaScannerConnection.scanFile(applicationContext, arrayOf(destino.absolutePath), arrayOf(mime)) { _, uri ->
                    if (cont.isActive) cont.resume(uri)
                }
            }
        }
    }

    // ---------------------------------------------------------------- notificaciones

    private fun crearCanal() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val canal = NotificationChannel(CANAL, tr("Descargas"), NotificationManager.IMPORTANCE_LOW)
            canal.description = tr("Progreso de los episodios que se están descargando")
            applicationContext.getSystemService(NotificationManager::class.java)?.createNotificationChannel(canal)
        }
    }

    private fun notificacionProgreso(texto: String, porcentaje: Int, indeterminado: Boolean) =
        NotificationCompat.Builder(applicationContext, CANAL)
            .setSmallIcon(R.drawable.ic_stat_name)
            .setContentTitle(titulo)
            .setContentText(prefijo + texto)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setProgress(100, porcentaje, indeterminado)
            .addAction(0, tr("Cancelar"), WorkManager.getInstance(applicationContext).createCancelPendingIntent(id))
            .build()

    private fun infoForeground(texto: String, porcentaje: Int, indeterminado: Boolean): ForegroundInfo {
        val notif = notificacionProgreso(texto, porcentaje, indeterminado)
        // Android 14+ exige declarar el tipo de servicio en primer plano
        return if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q)
            ForegroundInfo(notifId, notif, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        else ForegroundInfo(notifId, notif)
    }

    private fun progresoSync(texto: String, porcentaje: Int) {
        if (porcentaje == ultimoPorcentaje) return
        ultimoPorcentaje = porcentaje
        try {
            NotificationManagerCompat.from(applicationContext).notify(notifId, notificacionProgreso(texto, porcentaje, false))
        } catch (e: SecurityException) { /* sin permiso de notificaciones: la descarga sigue igual */ }
    }

    private fun progreso(texto: String, porcentaje: Int, indeterminado: Boolean) {
        if (indeterminado) {
            ultimoPorcentaje = -1
            try {
                NotificationManagerCompat.from(applicationContext).notify(notifId, notificacionProgreso(texto, porcentaje, true))
            } catch (e: SecurityException) { }
        } else progresoSync(texto, porcentaje)
    }

    private fun notificarFin(uri: Uri?, mime: String) {
        val builder = NotificationCompat.Builder(applicationContext, CANAL)
            .setSmallIcon(R.drawable.ic_stat_name)
            .setContentTitle(tr("Descarga completa"))
            .setContentText(tr("{0} · tocá para verlo", titulo))
            .setAutoCancel(true)
        if (uri != null) {
            val ver = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, mime)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            builder.setContentIntent(PendingIntent.getActivity(applicationContext, "fin|$titulo".hashCode(), ver,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        }
        mostrarFinal(builder)
    }

    private fun notificarError(motivo: String) {
        mostrarFinal(NotificationCompat.Builder(applicationContext, CANAL)
            .setSmallIcon(R.drawable.ic_stat_name)
            .setContentTitle(tr("No se pudo descargar"))
            .setContentText("$titulo · $motivo")
            .setAutoCancel(true))
    }

    private fun notificarResumen(anime: String, bajados: Int, yaEstaban: Int, fallidos: List<String>) {
        val partes = mutableListOf("$bajados descargados")
        if (yaEstaban > 0) partes += tr("{0} ya estaban", yaEstaban)
        if (fallidos.isNotEmpty()) partes += "${fallidos.size} fallaron"
        val detalle = if (fallidos.isNotEmpty()) tr("\nFallaron: {0}", fallidos.joinToString()) else ""
        mostrarFinal(NotificationCompat.Builder(applicationContext, CANAL)
            .setSmallIcon(R.drawable.ic_stat_name)
            .setContentTitle(tr("{0}: descargas terminadas", anime))
            .setContentText(partes.joinToString(" · "))
            .setStyle(NotificationCompat.BigTextStyle().bigText(partes.joinToString(" · ") + detalle))
            .setAutoCancel(true), id = "resumen|$anime".hashCode())
    }

    /**
     * La notificación final usa otro id para que no se borre al terminar el trabajo en primer plano.
     * En un lote, la de progreso sigue hasta que terminan todos.
     */
    private fun mostrarFinal(builder: NotificationCompat.Builder, id: Int = "fin|$titulo".hashCode()) {
        val nm = NotificationManagerCompat.from(applicationContext)
        if (!esLote) nm.cancel(notifId)
        try { nm.notify(id, builder.build()) } catch (e: SecurityException) { }
    }
}
