package com.duwongsoftware.NyAnime.Widget

import com.duwongsoftware.nyanime.idioma.tr
import android.app.Activity
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.View
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import android.widget.Toast
import com.duwongsoftware.NyAnime.ExtractCookiesActivity
import com.duwongsoftware.NyAnime.R
import com.duwongsoftware.NyAnime.Utiles.ContinuarViendo
import com.duwongsoftware.NyAnime.Utiles.Fuentes.Extensiones
import com.duwongsoftware.NyAnime.Utiles.Fuentes.Fuentes
import com.duwongsoftware.NyAnime.Utiles.Tema
import com.squareup.picasso.Picasso
import kotlinx.coroutines.runBlocking

/** Widget "Continuar viendo" para la pantalla de inicio del celular: se toca un anime y sigue donde quedó. */
class WidgetContinuar : AppWidgetProvider() {
    override fun onUpdate(c: Context, manager: AppWidgetManager, ids: IntArray) {
        ids.forEach { id ->
            val v = RemoteViews(c.packageName, R.layout.widget_continuar)
            v.setTextViewText(R.id.WidgetTitulo, tr("Continuar viendo"))
            v.setTextViewText(R.id.WidgetVacio, tr("Mirá un episodio y va a aparecer acá"))
            v.setTextColor(R.id.WidgetTitulo, Tema.acento.claro)
            v.setOnClickPendingIntent(R.id.WidgetTitulo, PendingIntent.getActivity(c, 0,
                Intent(c, ExtractCookiesActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
            val servicio = Intent(c, WidgetContinuarServicio::class.java).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
            servicio.data = Uri.parse(servicio.toUri(Intent.URI_INTENT_SCHEME)) // para que cada widget tenga el suyo
            v.setRemoteAdapter(R.id.WidgetLista, servicio)
            v.setEmptyView(R.id.WidgetLista, R.id.WidgetVacio)
            // Tiene que ser modificable: cada renglón le agrega su episodio
            v.setPendingIntentTemplate(R.id.WidgetLista, PendingIntent.getActivity(c, 1, Intent(c, WidgetAbrirActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0))
            manager.updateAppWidget(id, v)
            manager.notifyAppWidgetViewDataChanged(id, R.id.WidgetLista)
        }
    }

    companion object {
        /** Cambió algo de lo que se está viendo. */
        fun actualizar(contexto: Context) {
            val c = contexto.applicationContext
            try {
                val m = AppWidgetManager.getInstance(c) ?: return
                val ids = m.getAppWidgetIds(ComponentName(c, WidgetContinuar::class.java))
                if (ids.isNotEmpty()) m.notifyAppWidgetViewDataChanged(ids, R.id.WidgetLista)
            } catch (e: Exception) { Log.w("Widget", "No se pudo actualizar", e) }
        }
    }
}

class WidgetContinuarServicio : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory = Fabrica(applicationContext)

    private class Fabrica(private val c: Context) : RemoteViewsFactory {
        private var items: List<ContinuarViendo.Item> = emptyList()

        override fun onCreate() {}
        override fun onDestroy() { items = emptyList() }

        /** Android la llama en segundo plano: acá se puede leer y esperar. */
        override fun onDataSetChanged() {
            if (Fuentes.todas.isEmpty()) Extensiones.cargar(c) // el celular abrió la app solo para el widget
            items = runBlocking { ContinuarViendo.lista(c) }.take(8)
        }

        override fun getCount() = items.size
        override fun getItemId(i: Int) = i.toLong()
        override fun hasStableIds() = false
        override fun getViewTypeCount() = 1
        override fun getLoadingView(): RemoteViews? = null

        override fun getViewAt(i: Int): RemoteViews {
            val v = RemoteViews(c.packageName, R.layout.widget_continuar_item)
            val x = items.getOrNull(i) ?: return v
            v.setTextViewText(R.id.WidgetAnime, x.titulo)
            v.setTextViewText(R.id.WidgetDetalle, x.subtitulo)
            v.setViewVisibility(R.id.WidgetProgreso, if (x.progreso > 0) View.VISIBLE else View.GONE)
            v.setProgressBar(R.id.WidgetProgreso, 100, x.progreso.coerceAtLeast(0), false)
            val portada = if (x.imagen.isBlank()) null else try {
                Picasso.get().load(x.imagen).resize(120, 170).centerCrop().get()
            } catch (e: Exception) { null }
            if (portada != null) v.setImageViewBitmap(R.id.WidgetPortada, portada) else v.setImageViewResource(R.id.WidgetPortada, R.mipmap.ic_launcher)
            v.setOnClickFillInIntent(R.id.WidgetRenglon, Intent().putExtra("titulo", x.titulo).putExtra("ficha", x.ficha).apply {
                x.episodio?.let { putExtra("link", it.link).putExtra("cap", it.cap ?: -1).putExtra("capMax", it.capMax).putExtra("nuevo", it.nuevo) }
            })
            return v
        }
    }
}

/** Pantalla invisible que abre lo que se tocó en el widget (primero espera a que se carguen las extensiones). */
class WidgetAbrirActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val titulo = intent.getStringExtra("titulo").orEmpty()
        val ficha = intent.getStringExtra("ficha").orEmpty()
        val link = intent.getStringExtra("link")
        kotlin.concurrent.thread(isDaemon = true) {
            if (Fuentes.todas.isEmpty()) runCatching { Extensiones.cargar(applicationContext) }
            runOnUiThread {
                if (isFinishing) return@runOnUiThread
                when {
                    link != null && Fuentes.sePuedeAbrir(link) -> ContinuarViendo.abrir(this, titulo, ContinuarViendo.Episodio(
                        link, intent.getIntExtra("cap", -1).takeIf { it >= 0 }, intent.getStringExtra("capMax").orEmpty(), intent.getBooleanExtra("nuevo", false)), desdeAfuera = true)
                    ficha.isNotBlank() && Fuentes.sePuedeAbrir(ficha) -> ContinuarViendo.abrirFicha(this, titulo, ficha, desdeAfuera = true)
                    else -> Toast.makeText(this, tr("Falta la extensión de esa web"), Toast.LENGTH_SHORT).show()
                }
                finish()
            }
        }
    }
}
