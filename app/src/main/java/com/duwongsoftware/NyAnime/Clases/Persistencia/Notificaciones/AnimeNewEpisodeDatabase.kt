package com.duwongsoftware.NyAnime.Clases.Persistencia.Notificaciones

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(entities = [AnimeNewEpisodeEntity::class], version = 1,exportSchema = false)
abstract class AnimeNewEpisodeDatabase : RoomDatabase() {
    abstract fun animeDao(): AnimeNewEpisodeDAO

    companion object {
        @Volatile
        private var INSTANCE: AnimeNewEpisodeDatabase? = null

        fun getInstance(context: Context): AnimeNewEpisodeDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AnimeNewEpisodeDatabase::class.java,
                    "anime_database"
                ).build().also { INSTANCE = it }
            }
    }
}