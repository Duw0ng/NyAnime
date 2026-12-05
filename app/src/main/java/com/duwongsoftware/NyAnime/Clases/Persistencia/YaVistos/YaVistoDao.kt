package com.duwongsoftware.NyAnime.Clases.Persistencia.YaVistos

import androidx.room.*

@Dao
interface YaVistoDao {
    @Query("SELECT * FROM YaVistos")
    fun getAllTasks(): MutableList<YaVistoEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun addTask(viewedEntity : YaVistoEntity):Long

    @Query("SELECT * FROM YaVistos where id =:id")
    fun getTaskById(id: Long): YaVistoEntity

    @Delete(entity = YaVistoEntity::class)
    fun EliminarAnime(vararg viewEsp: ViewEsp)

    @Delete
    fun deleteTask(viewedEntity: YaVistoEntity):Int

    @Update
    fun updateTask(viewedEntity: YaVistoEntity):Int

    @Query("SELECT COUNT() FROM YaVistos WHERE name = :name")
    fun count(name: String): Int

    @Query("SELECT YaVisto FROM YaVistos WHERE name = :name")
    fun Vistos(name: String): Int

    @Query("UPDATE YaVistos SET YaVisto= :YaVisto WHERE name =:name")
    fun update(YaVisto: Int?, name: String)
}