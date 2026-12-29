package com.duwongsoftware.NyAnime.Utiles

import com.duwongsoftware.nyanime.idioma.tr
import android.content.Context
import com.duwongsoftware.NyAnime.inicio.RoomInicio
import com.duwongsoftware.nyanime.logros.DatosLogros
import com.duwongsoftware.nyanime.logros.EstadoLogro
import com.duwongsoftware.nyanime.logros.LibroLogros
import com.duwongsoftware.nyanime.sincro.Fichas
import java.io.File

/** Los logros de la PC en el celular (menos los de capturas y clips, que acá no hay). Usa la base de datos: no llamar en el hilo de la pantalla. */
object Logros {
    private lateinit var app: Context
    private val libro by lazy { LibroLogros(File(app.filesDir, "logros.json"), sin = setOf("capturas", "clips")) }

    fun iniciar(context: Context) { app = context.applicationContext }

    fun marcar(que: String) = libro.marcar(que)

    private fun datos(): DatosLogros {
        val r = SincroAndroid.estadisticas.resumen()
        val porClave = HashMap<String, Set<Int>>()
        for ((u, n) in app.getSharedPreferences("episodios_vistos", Context.MODE_PRIVATE).all)
            Fichas.clave(u)?.let { k -> porClave[k] = porClave[k].orEmpty() + (n as? Set<*>)?.mapNotNull { it.toString().toIntOrNull() }.orEmpty() }
        val perfil = PerfilUsuario.interacciones(app).associateBy { it.slug }
        val alDia = RoomInicio.database_historial.HistorialDao().getAllTasks().mapNotNull { h ->
            val max = h.CapMax.toIntOrNull()?.takeIf { it > 0 } ?: return@mapNotNull null
            val cap = Regex("\\d+").find(h.CapAnime)?.value?.toIntOrNull()
            val clave = Fichas.deEpisodio(h.url, cap)?.let(Fichas::clave) ?: return@mapNotNull null
            clave.takeIf { (porClave[it]?.size ?: 0) >= max }
        }.distinct().size
        val generos = r.animes.flatMapTo(HashSet<String>()) { a ->
            IndiceAnimes.porUrl(a.url)?.let { IndiceGeneros.generosDe(it.id).toList() }.orEmpty()
                .ifEmpty { perfil[IndiceAnimes.slugDe(a.url)]?.generos.orEmpty().toList() }
        }
        return DatosLogros(
            horas = r.ms / 3_600_000,
            episodios = maxOf(porClave.values.sumOf { it.size }, r.episodios).toLong(),
            alDia = alDia.toLong(),
            racha = r.racha.toLong(),
            mejorDia = (r.mejorDia?.second ?: 0L) / 3_600_000,
            generos = generos.size.toLong(),
            favoritos = RoomInicio.database.FavoritosDao().getAllTasks().size.toLong(),
            listas = SincroAndroid.listas.todas().count { !it.fija }.toLong(),
            cuentas = libro.cuentas()
        )
    }

    /** Todos, con lo que falta de cada uno. */
    fun estado(): List<EstadoLogro> { val d = datos(); libro.revisar(d); return libro.estado(d) }

    /** Anota los que se cumplieron y devuelve qué avisar, o null si no hay nada nuevo. */
    fun revisar(): String? {
        val r = libro.revisar(datos())
        return when {
            r.nuevos.isEmpty() -> null
            r.nuevos.size == 1 -> tr("🏆 Logro conseguido: {0}", r.nuevos[0].nombre)
            r.primeraVez -> tr("🏆 Ya tenés {0} logros por lo que viste. Están en Ajustes → Configuración general", r.nuevos.size)
            else -> tr("🏆 Conseguiste {0} logros: {1}", r.nuevos.size, r.nuevos.joinToString { it.nombre })
        }
    }
}
