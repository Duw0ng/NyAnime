package com.duwongsoftware.NyAnime.Clases.Persistencia.Favoritos

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "Favoritos")
data class FavoritosEntity (
    @PrimaryKey(autoGenerate = true)
    var id:Int = 0,
    var name:String = "",
    var url:String ="",
    var img:String="",
    var isDone:Boolean = true
)
data class AnimeEsp(
    val name: String
)