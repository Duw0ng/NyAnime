package com.duwongsoftware.NyAnime.Clases.Persistencia.Favoritos

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(entities = arrayOf(FavoritosEntity::class), version = 1, exportSchema = false)
abstract class FavoritosDatabase : RoomDatabase() {
    abstract fun FavoritosDao(): FavoritosDao
}