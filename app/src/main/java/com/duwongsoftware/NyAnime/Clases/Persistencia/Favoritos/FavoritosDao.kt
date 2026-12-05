package com.duwongsoftware.NyAnime.Clases.Persistencia.Favoritos

import androidx.room.*

@Dao
interface FavoritosDao{
    @Query("SELECT * FROM Favoritos")
    fun getAllTasks(): MutableList<FavoritosEntity>

    @Insert
    fun addTask(taskEntity : FavoritosEntity):Long

    @Query("SELECT * FROM Favoritos where id =:id")
    fun getTaskById(id: Long): FavoritosEntity

    @Delete(entity = FavoritosEntity::class)
    fun EliminarAnime(vararg animeEsp: AnimeEsp)

    @Delete
    fun deleteTask(taskEntity: FavoritosEntity):Int

    @Update
    fun updateTask(taskEntity: FavoritosEntity):Int


}