package com.duwongsoftware.NyAnime.Clases.Persistencia.Historial

import androidx.room.*
import com.duwongsoftware.NyAnime.Clases.Persistencia.Favoritos.AnimeEsp

@Dao
interface HistorialDao {
    @Query("SELECT * FROM Historial")
    fun getAllTasks(): MutableList<HistorialEntity>

    @Insert
    fun addTask(historyEntity : HistorialEntity):Long

    @Query("SELECT * FROM Historial where id =:id")
    fun getTaskById(id: Long): HistorialEntity

    @Delete(entity = HistorialEntity::class)
    fun EliminarAnime(vararg animeEsp: AnimeEsp)

    @Delete
    fun deleteTask(historyEntity: HistorialEntity):Int

    @Update
    fun updateTask(historyEntity: HistorialEntity):Int
}