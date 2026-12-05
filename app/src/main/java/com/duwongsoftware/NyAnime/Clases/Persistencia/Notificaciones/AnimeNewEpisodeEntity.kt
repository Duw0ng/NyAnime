package com.duwongsoftware.NyAnime.Clases.Persistencia.Notificaciones

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "anime")
data class AnimeNewEpisodeEntity(
    @PrimaryKey(autoGenerate = true)
    var id:Int = 0,
    val nombreAnime: String,
    val animeUrl: String,
    var ultimoEpisodio: Int
)
data class AnimeNotifyDelete(
    val animeUrl: String
)