package com.duwongsoftware.NyAnime.Fragmentos.FavoritosFragments

import com.duwongsoftware.nyanime.idioma.tr
import android.app.AlertDialog
import android.app.RecoverableSecurityException
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.text.format.Formatter
import android.util.Log
import android.util.LruCache
import android.util.Size
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.duwongsoftware.NyAnime.Actividades.ExoPlayerActivity
import com.duwongsoftware.NyAnime.R
import com.makeramen.roundedimageview.RoundedImageView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Pestaña "Descargas": muestra los episodios bajados por DescargaWorker
 * (Movies/NyAnime/<Anime>/) y los de la versión vieja (Download/NyAnime(Descargas)/).
 * Tocar uno lo reproduce sin internet en el reproductor de la app; la X lo borra.
 */
class DescargasFragment : Fragment() {

    data class Descarga(
        val uri: Uri,
        val anime: String,
        val capitulo: String,
        val tamanio: Long,
        val duracionMs: Long,
        val id: Long,
        val ruta: String? = null   // solo Android 7-9 (archivo directo)
    )

    private lateinit var recycler: RecyclerView
    private lateinit var vacio: TextView
    private var pendienteDeBorrar: Descarga? = null

    /** Android 10+: si el archivo no es "nuestro" (ej. tras reinstalar), el sistema pide confirmación. */
    private val pedirPermisoBorrar = registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        val d = pendienteDeBorrar
        pendienteDeBorrar = null
        if (r.resultCode == android.app.Activity.RESULT_OK && d != null) {
            // En Android 11+ el sistema ya lo borró; en Android 10 hay que reintentar
            if (Build.VERSION.SDK_INT == Build.VERSION_CODES.Q) borrar(d) else cargar()
        }
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        inflater.inflate(R.layout.fragment_descargas, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        recycler = view.findViewById(R.id.RecyclerDescargas)
        vacio = view.findViewById(R.id.SinDescargas)
        recycler.layoutManager = LinearLayoutManager(requireContext())
    }

    override fun onResume() {
        super.onResume()
        cargar() // al volver, aparecen las descargas que terminaron mientras tanto
    }

    private fun cargar() {
        viewLifecycleOwner.lifecycleScope.launch {
            val lista = withContext(Dispatchers.IO) {
                try { leerDescargas(requireContext().applicationContext) } catch (e: Exception) {
                    Log.e(TAG, "No se pudieron leer las descargas", e); emptyList()
                }
            }
            if (!isAdded) return@launch
            vacio.isVisible = lista.isEmpty()
            recycler.adapter = Adaptador(lista, viewLifecycleOwner.lifecycleScope,
                alTocar = { reproducir(it) },
                alBorrar = { confirmarBorrado(it) })
        }
    }

    // ------------------------------------------------------------------ lectura

    private fun leerDescargas(ctx: Context): List<Descarga> {
        val lista = mutableListOf<Descarga>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val proyeccion = arrayOf(
                MediaStore.Video.Media._ID, MediaStore.Video.Media.DISPLAY_NAME,
                MediaStore.Video.Media.RELATIVE_PATH, MediaStore.Video.Media.SIZE,
                MediaStore.Video.Media.DURATION
            )
            val seleccion = "${MediaStore.Video.Media.RELATIVE_PATH} LIKE ? OR ${MediaStore.Video.Media.RELATIVE_PATH} LIKE ?"
            val args = arrayOf("${Environment.DIRECTORY_MOVIES}/NyAnime/%", "${Environment.DIRECTORY_DOWNLOADS}/NyAnime(Descargas)/%")
            ctx.contentResolver.query(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, proyeccion, seleccion, args, null)?.use { c ->
                val iId = c.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                val iNombre = c.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
                val iRuta = c.getColumnIndexOrThrow(MediaStore.Video.Media.RELATIVE_PATH)
                val iTam = c.getColumnIndexOrThrow(MediaStore.Video.Media.SIZE)
                val iDur = c.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)
                while (c.moveToNext()) {
                    val id = c.getLong(iId)
                    lista += Descarga(
                        uri = ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id),
                        anime = c.getString(iRuta).orEmpty().trimEnd('/').substringAfterLast('/'),
                        capitulo = c.getString(iNombre).orEmpty().substringBeforeLast('.'),
                        tamanio = c.getLong(iTam),
                        duracionMs = c.getLong(iDur),
                        id = id
                    )
                }
            }
        } else {
            @Suppress("DEPRECATION")
            val raices = listOf(
                File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "NyAnime"),
                File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "NyAnime(Descargas)")
            )
            for (raiz in raices) {
                raiz.listFiles()?.filter { it.isDirectory }?.forEach { carpeta ->
                    carpeta.listFiles()?.filter { it.isFile && (it.extension == "mp4" || it.extension == "ts") }?.forEach { f ->
                        lista += Descarga(Uri.fromFile(f), carpeta.name, f.nameWithoutExtension, f.length(), 0L, -1L, f.absolutePath)
                    }
                }
            }
        }
        // Orden: por anime y después por número de capítulo (2 antes que 10)
        return lista.sortedWith(compareBy<Descarga>({ it.anime.lowercase() },
            { Regex("\\d+").find(it.capitulo)?.value?.toIntOrNull() ?: Int.MAX_VALUE }, { it.capitulo }))
    }

    // ------------------------------------------------------------------ acciones

    private fun reproducir(d: Descarga) {
        // El reproductor guarda el minuto por "link": usamos uno propio para cada descarga
        ExoPlayerActivity.url = d.uri.toString()
        ExoPlayerActivity.link = "offline:${d.anime}/${d.capitulo}"
        ExoPlayerActivity.NombreAnime = d.anime
        ExoPlayerActivity.EpisodioAnime = ""   // sin botón "siguiente": es un archivo suelto
        ExoPlayerActivity.CapsMax = ""         // sin selector de capítulos
        ExoPlayerActivity.referrer = ""
        startActivity(Intent(requireContext(), ExoPlayerActivity::class.java))
    }

    private fun confirmarBorrado(d: Descarga) {
        AlertDialog.Builder(requireContext(), R.style.CustomAlertDialogStyle)
            .setTitle(tr("Borrar descarga"))
            .setMessage(tr("¿Borrar «{0} - {1}» del teléfono? No se puede deshacer.", d.anime, d.capitulo))
            .setPositiveButton(tr("Borrar")) { _, _ -> borrar(d) }
            .setNegativeButton(tr("Cancelar"), null)
            .show()
    }

    private fun borrar(d: Descarga) {
        val ctx = requireContext()
        try {
            val ok = if (d.ruta != null) File(d.ruta).delete()
            else ctx.contentResolver.delete(d.uri, null, null) > 0
            Toast.makeText(ctx, if (ok) tr("Descarga borrada") else tr("No se pudo borrar"), Toast.LENGTH_SHORT).show()
            cargar()
        } catch (e: SecurityException) {
            // El archivo lo creó otra instalación de la app: Android pide permiso al usuario
            val pedido = when {
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.R ->
                    MediaStore.createDeleteRequest(ctx.contentResolver, listOf(d.uri)).intentSender
                Build.VERSION.SDK_INT == Build.VERSION_CODES.Q && e is RecoverableSecurityException ->
                    e.userAction.actionIntent.intentSender
                else -> null
            }
            if (pedido != null) {
                pendienteDeBorrar = d
                pedirPermisoBorrar.launch(IntentSenderRequest.Builder(pedido).build())
            } else {
                Toast.makeText(ctx, tr("No se pudo borrar"), Toast.LENGTH_SHORT).show()
            }
        }
    }

    // ------------------------------------------------------------------ lista

    private class Adaptador(
        private val lista: List<Descarga>,
        private val alcance: CoroutineScope,
        private val alTocar: (Descarga) -> Unit,
        private val alBorrar: (Descarga) -> Unit
    ) : RecyclerView.Adapter<Adaptador.VH>() {

        private val miniaturas = LruCache<Long, Bitmap>(40)

        class VH(v: View) : RecyclerView.ViewHolder(v) {
            val miniatura: RoundedImageView = v.findViewById(R.id.MiniaturaDescarga)
            val anime: TextView = v.findViewById(R.id.AnimeDescarga)
            val capitulo: TextView = v.findViewById(R.id.CapituloDescarga)
            val detalle: TextView = v.findViewById(R.id.DetalleDescarga)
            val borrar: ImageButton = v.findViewById(R.id.BorrarDescarga)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
            VH(LayoutInflater.from(parent.context).inflate(R.layout.item_descarga, parent, false))

        override fun getItemCount() = lista.size

        override fun onBindViewHolder(h: VH, position: Int) {
            val d = lista[position]
            val ctx = h.itemView.context
            h.anime.text = d.anime
            h.capitulo.text = d.capitulo
            val peso = Formatter.formatShortFileSize(ctx, d.tamanio)
            h.detalle.text = if (d.duracionMs > 0) "$peso · ${d.duracionMs / 60000} min" else peso
            h.itemView.setOnClickListener { alTocar(d) }
            h.borrar.setOnClickListener { alBorrar(d) }

            h.miniatura.tag = d.uri
            h.miniatura.setImageDrawable(null)
            miniaturas.get(d.id)?.let { h.miniatura.setImageBitmap(it); return }
            if (d.id < 0) return
            alcance.launch {
                val bmp = withContext(Dispatchers.IO) {
                    try {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
                            ctx.contentResolver.loadThumbnail(d.uri, Size(320, 180), null)
                        else null
                    } catch (e: Exception) { null }
                }
                if (bmp != null) {
                    miniaturas.put(d.id, bmp)
                    if (h.miniatura.tag == d.uri) h.miniatura.setImageBitmap(bmp)
                }
            }
        }
    }

    companion object { private const val TAG = "DescargasFragment" }
}
