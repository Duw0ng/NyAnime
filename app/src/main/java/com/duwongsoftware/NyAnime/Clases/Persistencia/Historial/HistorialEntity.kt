package com.duwongsoftware.NyAnime.Clases.Persistencia.Historial

import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Entity(tableName = "Historial")
data class HistorialEntity (
    @PrimaryKey(autoGenerate = true)
    var id:Int = 0,
    var name:String = "",
    var url:String="",
    var NombreAnime: String ="",
    var CapAnime: String ="",
    var CapMax:String="",
    var isDone:Boolean = false
)

val MigrationHistory = object : Migration(1, 2) {
    override fun migrate(database: SupportSQLiteDatabase) {
        // Agrega las columnas faltantes a la tabla existente

        // 1. Agrega la columna 'NombreAnime' con un valor predeterminado
        database.execSQL("ALTER TABLE Historial ADD COLUMN NombreAnime TEXT NOT NULL DEFAULT ''")

        // 2. Agrega la columna 'CapAnime' con un valor predeterminado
        database.execSQL("ALTER TABLE Historial ADD COLUMN CapAnime TEXT NOT NULL DEFAULT ''")
    }
}

val MigrationHistoryV2 = object : Migration(2, 3) {
    override fun migrate(database: SupportSQLiteDatabase) {
        // Agrega las columnas faltantes a la tabla existente

        // 1. Agrega la columna 'NombreAnime' con un valor predeterminado
        database.execSQL("ALTER TABLE Historial ADD COLUMN CapMax TEXT NOT NULL DEFAULT ''")
    }
}

data class AnimeEsp(
    val name: String
)