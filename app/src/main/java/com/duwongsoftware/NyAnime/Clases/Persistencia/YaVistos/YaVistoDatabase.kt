package com.duwongsoftware.NyAnime.Clases.Persistencia.YaVistos

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(entities = arrayOf(YaVistoEntity::class), version = 2, exportSchema = false)
abstract class YaVistoDatabase : RoomDatabase() {
    abstract fun YaVistoDao(): YaVistoDao
}