package com.duwongsoftware.NyAnime.Utiles

import com.duwongsoftware.nyanime.idioma.tr
import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Bundle
import android.util.Log
import com.duwongsoftware.NyAnime.Actividades.ExoPlayerActivity
import com.duwongsoftware.NyAnime.Clases.Persistencia.Favoritos.FavoritosEntity
import com.duwongsoftware.NyAnime.Clases.Persistencia.Historial.HistorialEntity
import com.duwongsoftware.NyAnime.Clases.Persistencia.Notificaciones.AnimeNewEpisodeDatabase
import com.duwongsoftware.NyAnime.Clases.Persistencia.Notificaciones.AnimeNewEpisodeEntity
import com.duwongsoftware.NyAnime.Clases.Persistencia.Notificaciones.AnimeNotifyDelete
import com.duwongsoftware.NyAnime.inicio.RoomInicio
import com.duwongsoftware.nyanime.salas.SERVIDOR_EN_LINEA
import com.duwongsoftware.nyanime.sincro.Almacen
import com.duwongsoftware.nyanime.sincro.ErrorSincro
import com.duwongsoftware.nyanime.sincro.Estadisticas
import com.duwongsoftware.nyanime.sincro.Fichas
import com.duwongsoftware.nyanime.sincro.Listas
import com.duwongsoftware.nyanime.sincro.Motor
import com.duwongsoftware.nyanime.sincro.Numeros
import com.duwongsoftware.nyanime.sincro.Registro
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File

/**
 * Sincronización con la PC: al abrir la app, al terminar de ver un episodio y al salir.
 * Lo que hace el trabajo está en salas-nucleo (Sincro.kt), que es el mismo código en la PC.
 */
object SincroAndroid {
    data class Estado(val vinculado: Boolean, val trabajando: Boolean = false, val ultima: Long = 0, val error: String? = null)

    private const val TAG = "Sincro"
    lateinit var motor: Motor
        private set
    /** Cuánto se vio, qué días y qué (lo anota el reproductor). */
    lateinit var estadisticas: Estadisticas
        private set

    /** "Para ver", "Pausados", "Abandonados" y las listas propias. */
    lateinit var listas: Listas
        private set
    private val _cambiosListas = MutableStateFlow(0)
    val cambiosListas: StateFlow<Int> = _cambiosListas

    private val _estado = MutableStateFlow(Estado(false))
    val estado: StateFlow<Estado> = _estado
    private val _recibidos = MutableStateFlow(0)
    /** Sube cada vez que llega algo de otro equipo, para que las pantallas se actualicen. */
    val recibidos: StateFlow<Int> = _recibidos

    fun iniciar(app: Application) {
        estadisticas = Estadisticas(File(app.filesDir, "estadisticas.json"))
        listas = Listas(File(app.filesDir, "listas.json")) { _cambiosListas.value++ }
        motor = Motor(File(app.filesDir, "sincro.json"), { SERVIDOR_EN_LINEA }, AlmacenAndroid(app))
        actualizar()
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            private var visibles = 0
            override fun onActivityStarted(a: Activity) { if (visibles++ == 0) sincronizar() }
            override fun onActivityStopped(a: Activity) {
                visibles--
                if (a is ExoPlayerActivity) RoomInicio.appScope.launch { estadisticas.guardar() }
                // Al salir de la app o del reproductor (que guarda el minuto al pausarse)
                if (visibles == 0 || a is ExoPlayerActivity) sincronizar(1_000)
            }
            override fun onActivityCreated(a: Activity, b: Bundle?) {}
            override fun onActivityResumed(a: Activity) {}
            override fun onActivityPaused(a: Activity) {}
            override fun onActivitySaveInstanceState(a: Activity, b: Bundle) {}
            override fun onActivityDestroyed(a: Activity) {}
        })
    }

    fun sincronizar(esperaMs: Long = 0) {
        if (!_estado.value.vinculado) return
        RoomInicio.appScope.launch {
            delay(esperaMs)
            _estado.value = _estado.value.copy(trabajando = true)
            try {
                val r = motor.sincronizar()
                Log.i(TAG, "Sincronizado: ${r.recibidos} recibidos, ${r.enviados} enviados")
                if (r.recibidos > 0) _recibidos.value++
                actualizar()
            } catch (e: Exception) {
                Log.w(TAG, "No se pudo sincronizar", e)
                actualizar(if (e is ErrorSincro) e.message else tr("Algo falló al sincronizar"))
            }
        }
    }

    /** Vuelve a leer cómo quedó (después de vincular o desvincular). */
    fun actualizar(error: String? = null) { _estado.value = Estado(motor.vinculado, false, motor.ultimaVez, error) }
}

private class AlmacenAndroid(private val ctx: Context) : Almacen {
    private val minutos get() = ctx.getSharedPreferences("Actividades.ExoPlayerActivity", Context.MODE_PRIVATE)
    private val vistos get() = ctx.getSharedPreferences("episodios_vistos", Context.MODE_PRIVATE)

    /** El historial de Android tiene una fila por episodio y solo el link del episodio: de ahí se saca la ficha. */
    private class Fila(val h: HistorialEntity, val ficha: String, val clave: String, val numero: Int, val fecha: Long, val imagen: String)

    private fun numeroDe(h: HistorialEntity) = Regex("\\d+").find(h.CapAnime)?.value?.toIntOrNull()
        ?: Regex("\\d+").findAll(h.name).lastOrNull()?.value?.toIntOrNull()

    /** Lo último de cada anime, del más nuevo al más viejo. */
    private fun ultimos(historial: List<HistorialEntity>): List<Fila> {
        val gustos = PerfilUsuario.interacciones(ctx)
        val perfil = gustos.associateBy { it.slug }
        // En algunas webs (Henaojara) el link del episodio no lleva al mismo slug que la ficha
        val porClave = gustos.filter { it.url.startsWith("http") }.associateBy { Fichas.clave(Fichas.deEpisodio(it.url) ?: it.url) }
        val salida = LinkedHashMap<String, Fila>()
        for (h in historial.sortedByDescending { it.id }) {
            val numero = numeroDe(h) ?: continue
            val slug = IndiceAnimes.slugDe(h.url)
            val gusto = perfil[slug]
            // El perfil a veces guarda el link de un episodio en lugar del de la ficha
            val ficha = IndiceAnimes.fichaDeSlug(slug) ?: gusto?.url?.takeIf { it.startsWith("http") }?.let { Fichas.deEpisodio(it) ?: it }
                ?: Fichas.deEpisodio(h.url, numero) ?: continue
            val clave = Fichas.clave(ficha) ?: continue
            val g = gusto ?: porClave[clave]
            if (clave !in salida) salida[clave] = Fila(h, ficha, clave, numero, g?.ultimaVez ?: 0, g?.imagen.orEmpty())
        }
        return salida.values.toList()
    }

    override fun leer(): List<Registro> {
        val salida = LinkedHashMap<String, Registro>()
        fun poner(tipo: Char, url: String, valor: JSONObject, fecha: Long = 0) {
            val k = "$tipo|" + (Fichas.clave(url) ?: return)
            if (k !in salida) salida[k] = Registro(k, valor.put("url", url), fecha)
        }
        val min = minutos
        for (f in ultimos(RoomInicio.database_historial.HistorialDao().getAllTasks())) {
            val d = min.getLong(f.h.url + "_dur", 0L) / 1000 * 1000
            val p = maxOf(0L, min.getLong(f.h.url, 0L)) / 1000 * 1000
            // El reproductor guarda 0 cuando se terminó el episodio
            poner('h', f.ficha, JSONObject().put("t", f.h.NombreAnime.ifBlank { f.h.name }).put("i", f.imagen).put("e", f.h.url).put("c", f.numero)
                .put("p", if (d > 0 && p == 0L) d else p).put("d", d).put("m", f.h.CapMax.toIntOrNull() ?: 0), f.fecha)
        }
        for (f in RoomInicio.database.FavoritosDao().getAllTasks()) poner('f', f.url, JSONObject().put("t", f.name).put("i", f.img))
        for ((url, v) in vistos.all) {
            val n = (v as? Set<*>)?.mapNotNull { it.toString().toIntOrNull() }.orEmpty()
            if (n.isNotEmpty()) poner('v', url, JSONObject().put("n", Numeros.texto(n)))
        }
        for (a in AnimeNewEpisodeDatabase.getInstance(ctx).animeDao().getAllAnime())
            poner('a', a.animeUrl, JSONObject().put("t", a.nombreAnime).put("i", "").put("u", a.ultimoEpisodio))
        for (r in SincroAndroid.estadisticas.registros() + SincroAndroid.listas.registros()) salida[r.clave] = r
        return salida.values.toList()
    }

    override fun aplicar(cambios: List<Registro>) {
        SincroAndroid.estadisticas.aplicar(cambios)
        SincroAndroid.listas.aplicar(cambios)
        val favoritos = RoomInicio.database.FavoritosDao()
        val avisos = AnimeNewEpisodeDatabase.getInstance(ctx).animeDao()
        for (c in cambios) {
            val v = c.valor
            val url = v?.optString("url").orEmpty()
            val clave = c.clave.drop(2)
            when (c.tipo) {
                'f' -> {
                    val mios = favoritos.getAllTasks().filter { Fichas.clave(it.url) == clave }
                    if (v == null) mios.forEach { favoritos.deleteTask(it) }
                    else if (mios.isEmpty()) favoritos.addTask(FavoritosEntity(name = v.optString("t"), url = url, img = v.optString("i"), isDone = true))
                }
                'v' -> {
                    val claves = vistos.all.keys.filter { Fichas.clave(it) == clave }
                    val editor = vistos.edit()
                    val n = v?.let { Numeros.leer(it.optString("n")) }.orEmpty().map { it.toString() }.toSet()
                    // Vacío y no borrado: sin la entrada, la app volvería a marcar los vistos del dato viejo
                    (claves.ifEmpty { listOf(url.trim().trimEnd('/')) }).filter { it.isNotEmpty() }.forEach { editor.putStringSet(it, n) }
                    editor.apply()
                }
                'a' -> {
                    val mios = avisos.getAllAnime().filter { Fichas.clave(it.animeUrl) == clave }
                    if (v == null) mios.forEach { avisos.EliminarAnime(AnimeNotifyDelete(it.animeUrl)) }
                    else if (mios.isEmpty()) avisos.insertAnime(AnimeNewEpisodeEntity(nombreAnime = v.optString("t"), animeUrl = url, ultimoEpisodio = v.optInt("u")))
                }
            }
        }
        historial(cambios.filter { it.tipo == 'h' && it.valor != null }.sortedBy { it.fecha })
    }

    /** "Continuar viendo" ordena por id, así que lo que llega se intercala según su fecha. */
    private fun historial(nuevos: List<Registro>) {
        if (nuevos.isEmpty()) return
        val editor = minutos.edit()
        for (r in nuevos) {
            val v = r.valor!!
            val e = v.optString("e")
            val d = v.optLong("d")
            val p = v.optLong("p")
            editor.putLong(e, if (d > 0 && p >= d - 120_000) 0L else p)
            if (d > 0) editor.putLong(e + "_dur", d)
            // Ficha y portada, que "Continuar viendo" busca en el perfil
            PerfilUsuario.registrar(ctx, v.optString("url"), v.optString("t"), v.optString("i"), PerfilUsuario.PESO_EPISODIO,
                cuando = if (r.fecha > 0) r.fecha else System.currentTimeMillis())
        }
        editor.apply()

        val dao = RoomInicio.database_historial.HistorialDao()
        fun filaDe(r: Registro) = r.valor!!.let { v ->
            HistorialEntity(name = "${v.optString("t")} Capitulo ${v.optInt("c")}", url = v.optString("e"), NombreAnime = v.optString("t"),
                CapAnime = "Capitulo ${v.optInt("c")}", CapMax = maxOf(v.optInt("m"), v.optInt("c")).toString())
        }
        RoomInicio.database_historial.runInTransaction(Runnable {
            val links = nuevos.map { it.valor!!.optString("e") }.toSet()
            val viejas = dao.getAllTasks().sortedByDescending { it.id }
            viejas.filter { it.url in links }.forEach { dao.deleteTask(it) }
            val quedan = viejas.filter { it.url !in links }
            // Fecha de cada fila: la conocida del anime, sin cambiar el orden que ya tenían
            val fechas = ultimos(quedan).associate { it.h.id to it.fecha }
            var tope = Long.MAX_VALUE
            val conocidas = quedan.map { h -> h to fechas[h.id]?.takeIf { it > 0 }?.let { f -> minOf(f, tope - 1).also { tope = it } } }
            // Las que no tienen fecha van pegadas a la anterior
            var previa = 0L
            val conFecha = conocidas.reversed().map { (h, f) -> (h to (f ?: previa + 1)).also { previa = it.second } }
            val masViejo = nuevos.minOf { if (it.fecha > 0) it.fecha else Long.MAX_VALUE }
            // Las que son más nuevas que lo que llega se vuelven a poner después
            val mover = conFecha.filter { it.second > masViejo }
            val todas = (mover.map { (h, f) -> f to h.copy(id = 0) } + nuevos.map { r -> (if (r.fecha > 0) r.fecha else Long.MAX_VALUE) to filaDe(r) }).sortedBy { it.first }
            mover.forEach { dao.deleteTask(it.first) }
            todas.forEach { dao.addTask(it.second) }
        })
    }
}
