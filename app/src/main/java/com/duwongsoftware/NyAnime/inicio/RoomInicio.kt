package com.duwongsoftware.NyAnime.inicio

import com.duwongsoftware.nyanime.idioma.tr
import com.duwongsoftware.NyAnime.Utiles.Diseno
import android.app.Application
import androidx.room.Room
import com.duwongsoftware.NyAnime.Clases.Persistencia.Favoritos.FavoritosDatabase
import com.duwongsoftware.NyAnime.Clases.Persistencia.Historial.HistorialDatabase
import com.duwongsoftware.NyAnime.Clases.Persistencia.Historial.MigrationHistory
import com.duwongsoftware.NyAnime.Clases.Persistencia.Historial.MigrationHistoryV2
import com.duwongsoftware.NyAnime.Clases.Persistencia.YaVistos.MIGRATION_1_2
import com.duwongsoftware.NyAnime.Clases.Persistencia.YaVistos.YaVistoDatabase
import com.duwongsoftware.NyAnime.Utiles.PicassoConfig
import java.util.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class RoomInicio : Application() {
    companion object {
        lateinit var database: FavoritosDatabase
        lateinit var database_viewed : YaVistoDatabase
        lateinit var database_historial : HistorialDatabase

        /** Para escrituras cortas en la base de datos que deben terminar aunque se cierre la pantalla.
         *  Si una falla, no cancela a las demás (SupervisorJob). */
        val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }

    override fun onCreate() {
        super.onCreate()
        // Antes que nada: muchos textos quedan fijos la primera vez que se usan
        com.duwongsoftware.nyanime.idioma.Idioma.iniciar(getSharedPreferences("Configuracion General", MODE_PRIVATE).getString("idioma", null))
        com.duwongsoftware.NyAnime.Utiles.RegistroErrores.iniciar(this)
        PicassoConfig.init(this)
        Diseno.init(this)
        com.duwongsoftware.NyAnime.Utiles.Tema.iniciar(this)
        RoomInicio.database =  Room.databaseBuilder(this, FavoritosDatabase::class.java, tr("Favoritos")).build()
        RoomInicio.database_viewed =  Room.databaseBuilder(this, YaVistoDatabase::class.java, "YaVistos").addMigrations(
            MIGRATION_1_2).build()
        RoomInicio.database_historial =  Room.databaseBuilder(this, HistorialDatabase::class.java, tr("Historial")).addMigrations(
            MigrationHistory, MigrationHistoryV2).build()

        com.duwongsoftware.NyAnime.Utiles.Fuentes.Fuentes.iniciar(this)
        com.duwongsoftware.NyAnime.Utiles.Fuentes.WebPreferida.iniciar(this)
        com.duwongsoftware.NyAnime.Utiles.Logros.iniciar(this)
        com.duwongsoftware.NyAnime.Utiles.Salas.SalaAndroid.iniciar(this)
        com.duwongsoftware.nyanime.salas.Sincronizador.registro = { android.util.Log.i("Sala", it) }
        com.duwongsoftware.NyAnime.Utiles.Extractores.ServidorPreferido.iniciar(this)

        // Navegador interno que la app le presta a las extensiones (para páginas armadas con JavaScript)
        com.duwongsoftware.nyanime.api.Herramientas.navegador =
            com.duwongsoftware.NyAnime.Utiles.Fuentes.NavegadorWebView(this)

        // Sincronización con la PC: al abrir la app, al terminar un episodio y al salir
        com.duwongsoftware.NyAnime.Utiles.SincroAndroid.iniciar(this)

        // Extensiones de fuentes (APKs aparte): se cargan en segundo plano para no demorar el inicio
        appScope.launch { com.duwongsoftware.NyAnime.Utiles.Fuentes.Extensiones.cargar(this@RoomInicio) }

    }
}