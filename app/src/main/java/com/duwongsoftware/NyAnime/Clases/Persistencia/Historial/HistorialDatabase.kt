package com.duwongsoftware.NyAnime.Clases.Persistencia.Historial

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(entities = arrayOf(HistorialEntity::class), version = 3,exportSchema = false)
abstract class HistorialDatabase: RoomDatabase() {
    abstract fun HistorialDao(): HistorialDao

}