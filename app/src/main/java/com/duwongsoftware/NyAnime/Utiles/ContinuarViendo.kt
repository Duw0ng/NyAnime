package com.duwongsoftware.NyAnime.Utiles

import com.duwongsoftware.nyanime.idioma.tr
import android.content.Context
import android.content.Intent
import android.util.Log
import com.duwongsoftware.NyAnime.Actividades.Animes_Info_Activity
import com.duwongsoftware.NyAnime.Actividades.VideoExtractor
import com.duwongsoftware.NyAnime.Clases.Persistencia.Historial.HistorialEntity
import com.duwongsoftware.NyAnime.MainActivity
import com.duwongsoftware.NyAnime.Utiles.Fuentes.Fuentes
import com.duwongsoftware.NyAnime.Utiles.Fuentes.WebPreferida
import com.duwongsoftware.NyAnime.inicio.RoomInicio
import com.duwongsoftware.nyanime.sugerir.Titulos
import kotlinx.coroutines.launch

/** Lo último del historial, un anime por renglón. Lo usan el inicio y el widget. */
object ContinuarViendo {
    /** Archivo donde ExoPlayerActivity guarda el minuto visto (Activity.getPreferences usa este nombre). */
    private const val PREFS_REPRODUCTOR = "Actividades.ExoPlayerActivity"

    /** El episodio que hay que abrir. [nuevo]: todavía no está en el historial. */
    class Episodio(val link: String, val cap: Int?, val capMax: String, val nuevo: Boolean)

    /** [ficha]: link del anime. [episodio] null = se abre la ficha. */
    class Item(val titulo: String, val imagen: String, val ficha: String, val subtitulo: String, val etiqueta: String,
               val progreso: Int, val episodio: Episodio?)

    /** Lee las bases de datos: llamar en segundo plano. */
    suspend fun lista(contexto: Context): List<Item> = try {
        val ctx = contexto.applicationContext
        val historial = RoomInicio.database_historial.HistorialDao().getAllTasks()
        val favoritos = RoomInicio.database.FavoritosDao().getAllTasks()
        // La primera vez se arma el perfil de gustos con lo que ya había en la app
        PerfilUsuario.importarSiHaceFalta(ctx,
            favoritos.map { Triple(it.name, it.url, it.img) },
            historial.sortedBy { it.id }.map { (it.NombreAnime.ifBlank { it.name }) to it.url })
        val perfil = PerfilUsuario.interacciones(ctx).associateBy { it.slug }
        val minutos = ctx.getSharedPreferences(PREFS_REPRODUCTOR, Context.MODE_PRIVATE)
        historial.sortedByDescending { it.id }
            // Solo episodios de webs con una extensión activa (ej. sin la de jkanime,
            // lo visto en jkanime no se puede abrir ni reproducir)
            .filter { Fuentes.sePuedeAbrir(it.url) }
            .distinctBy { IndiceAnimes.slugDe(it.url) }
            .take(15)
            .mapNotNull { h ->
                val slug = IndiceAnimes.slugDe(h.url)
                if (slug.isEmpty()) return@mapNotNull null
                val anime = IndiceAnimes.porUrl(h.url)
                val nombre = h.NombreAnime.ifBlank { anime?.titulo ?: h.name }
                val cap = Regex("\\d+").find(h.CapAnime)?.value?.toIntOrNull()
                val max = h.CapMax.toIntOrNull()
                val visto = minutos.getLong(h.url, 0L)
                val duracion = minutos.getLong(h.url + "_dur", 0L)
                val imagen = perfil[slug]?.imagen?.takeIf { it.isNotBlank() } ?: anime?.imagen.orEmpty()
                // Link de la ficha: en jkanime se arma con el slug; en otras webs es el que
                // se guardó al abrir la ficha (perfil). El del episodio NO sirve como ficha.
                val esJk = h.url.contains("jkanime.net")
                val ficha = IndiceAnimes.fichaDeSlug(slug) ?: perfil[slug]?.url?.takeIf { Fuentes.sePuedeAbrir(it) } ?: ""
                when {
                    // Otra web y lo terminó: el link del siguiente no se puede adivinar
                    // (ej. AnimeFLV pone la fecha en el link) -> se abre la ficha para elegirlo
                    !esJk && duracion > 0 && visto == 0L && cap != null -> {
                        if (max != null && cap >= max) return@mapNotNull null  // serie terminada
                        if (ficha.isEmpty()) return@mapNotNull null
                        Item(nombre, imagen, ficha, tr("Siguiente: episodio {0}", cap + 1), "Ep ${cap + 1}", 0, null)
                    }
                    // Lo terminó (el reproductor pone 0 al llegar al final) -> ofrecer el siguiente
                    duracion > 0 && visto == 0L && cap != null -> {
                        if (max != null && cap >= max) return@mapNotNull null  // serie terminada
                        val siguiente = cap + 1
                        Item(nombre, imagen, ficha, tr("Siguiente: episodio {0}", siguiente), "Ep $siguiente", 0,
                            Episodio("https://jkanime.net/$slug/$siguiente/", siguiente, h.CapMax, nuevo = true))
                    }
                    // A medio ver -> retomar en el minuto exacto
                    visto > 0 -> {
                        val resta = if (duracion > visto) (duracion - visto) / 60000 else -1
                        Item(nombre, imagen, ficha,
                            when {
                                resta > 0 -> tr("Ep {0} · quedan {1} min", cap ?: "?", resta)
                                resta == 0L -> tr("Ep {0} · menos de 1 min", cap ?: "?")
                                else -> tr("Ep {0} · {1} min vistos", cap ?: "?", visto / 60000)
                            },
                            cap?.let { "Ep $it" } ?: "",
                            if (duracion > 0) (visto * 100 / duracion).toInt().coerceIn(1, 100) else -1,
                            Episodio(h.url, cap, h.CapMax, nuevo = false))
                    }
                    // Sin datos de minuto (historial viejo) -> abrir ese episodio desde el principio
                    else -> Item(nombre, imagen, ficha,
                        if (cap != null && max != null && max > 0) tr("Ep {0} de {1}", cap, max) else h.CapAnime,
                        cap?.let { "Ep $it" } ?: "", -1, Episodio(h.url, cap, h.CapMax, nuevo = false))
                }
            }
            // El mismo anime visto en dos webs va una sola vez: lo último que se vio
            .distinctBy { t -> if (t.ficha.isBlank()) t.titulo else WebPreferida.clave(t.ficha) }
            .let { l -> Titulos.sinRepetir(l) { it.titulo } }
    } catch (e: Exception) {
        Log.e("ContinuarViendo", "No se pudo leer el historial", e)
        emptyList()
    }

    /** Abre un episodio directo en el reproductor (el reproductor ofrece seguir desde el minuto guardado). */
    fun abrir(c: Context, anime: String, ep: Episodio, desdeAfuera: Boolean = false) {
        val capTexto = ep.cap?.let { "Capitulo $it" } ?: ""
        if (ep.nuevo) {
            // Se agrega al historial para que la próxima vez "Continuar viendo" siga desde este
            RoomInicio.appScope.launch {
                RoomInicio.database_historial.HistorialDao().addTask(HistorialEntity(
                    name = "$anime $capTexto", url = ep.link, NombreAnime = anime,
                    CapAnime = capTexto, CapMax = ep.capMax))
            }
        }
        VideoExtractor.Descargar = "No"
        VideoExtractor.url = ep.link
        VideoExtractor.CapsMax = ep.capMax
        VideoExtractor.NombreAnime = anime
        VideoExtractor.CapActual = capTexto
        Animes_Info_Activity.TituloSecundario = "$anime $capTexto"
        lanzar(c, Intent(c, VideoExtractor::class.java), desdeAfuera)
    }

    fun abrirFicha(c: Context, titulo: String, ficha: String, desdeAfuera: Boolean = false) {
        Animes_Info_Activity.url = ficha
        Animes_Info_Activity.TituloSecundario = titulo
        lanzar(c, Intent(c, Animes_Info_Activity::class.java), desdeAfuera)
    }

    /** Desde el widget va con el inicio debajo: al cerrar el video se vuelve a la app, y el reproductor no se queda sin pantalla. */
    private fun lanzar(c: Context, pantalla: Intent, desdeAfuera: Boolean) {
        if (!desdeAfuera) { c.startActivity(pantalla); return }
        c.startActivities(arrayOf(Intent(c, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP), pantalla))
    }
}
