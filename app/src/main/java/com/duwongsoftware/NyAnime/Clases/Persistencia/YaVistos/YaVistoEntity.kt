package com.duwongsoftware.NyAnime.Clases.Persistencia.YaVistos

import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Entity(tableName = "YaVistos")
data class YaVistoEntity (
    @PrimaryKey(autoGenerate = true)
    var id:Int = 0,
    var name:String = "",
    var url:String ="",
    var img:String="",
    var YaVisto:Int =0,
    var isDone:Boolean = true
)

val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(database: SupportSQLiteDatabase) {
        database.execSQL(
            "ALTER TABLE YaVistos ADD COLUMN YaVisto INTEGER NOT NULL DEFAULT''")
    }
}

data class ViewEsp(
    val name: String
)