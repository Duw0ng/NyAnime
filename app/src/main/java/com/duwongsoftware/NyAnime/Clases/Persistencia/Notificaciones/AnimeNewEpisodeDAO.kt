package com.duwongsoftware.NyAnime.Clases.Persistencia.Notificaciones

import androidx.room.*

@Dao
interface AnimeNewEpisodeDAO {
    @Query("SELECT * FROM anime")
    fun getAllAnime(): List<AnimeNewEpisodeEntity>

    @Query("SELECT * FROM anime WHERE animeUrl = :animeUrl")
    suspend fun getAnimeByUrl(animeUrl: String): AnimeNewEpisodeEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insertAnime(anime: AnimeNewEpisodeEntity)

    @Query("UPDATE anime SET ultimoEpisodio = :newEpisode WHERE animeUrl = :animeUrl")
    fun updateLastEpisode(animeUrl: String, newEpisode: Int)

    @Delete(entity = AnimeNewEpisodeEntity::class)
    fun EliminarAnime(vararg animeNotifyDelete: AnimeNotifyDelete)

    @Delete
    suspend fun deleteAnime(anime: AnimeNewEpisodeEntity)
}