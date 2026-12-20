package com.chessvision.ai.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface GameDao {
    @Insert
    suspend fun insert(game: GameEntity): Long

    @Update
    suspend fun update(game: GameEntity)

    @Delete
    suspend fun delete(game: GameEntity)

    @Query("SELECT * FROM games ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<GameEntity>>

    @Query("SELECT * FROM games WHERE id = :id")
    suspend fun byId(id: Long): GameEntity?

    @Query("SELECT * FROM games WHERE id = :id")
    fun observeById(id: Long): Flow<GameEntity?>

    @Query("DELETE FROM games")
    suspend fun clear()
}

@Dao
interface MoveDao {
    @Insert
    suspend fun insert(move: MoveEntity): Long

    @Query("SELECT * FROM moves WHERE gameId = :gameId ORDER BY ply ASC")
    suspend fun forGame(gameId: Long): List<MoveEntity>

    @Query("SELECT * FROM moves WHERE gameId = :gameId ORDER BY ply ASC")
    fun observeForGame(gameId: Long): Flow<List<MoveEntity>>

    @Query("SELECT * FROM moves WHERE gameId = :gameId ORDER BY ply DESC LIMIT 1")
    suspend fun lastMove(gameId: Long): MoveEntity?

    @Query("DELETE FROM moves WHERE gameId = :gameId")
    suspend fun clearForGame(gameId: Long)
}

@Dao
interface AnalysisDao {
    @Insert
    suspend fun insert(analysis: AnalysisEntity): Long

    @Query("SELECT * FROM analyses WHERE gameId = :gameId ORDER BY createdAt DESC")
    fun observeForGame(gameId: Long): Flow<List<AnalysisEntity>>

    @Query("SELECT * FROM analyses ORDER BY createdAt DESC LIMIT :limit")
    fun observeRecent(limit: Int = 50): Flow<List<AnalysisEntity>>

    @Query("DELETE FROM analyses WHERE gameId = :gameId")
    suspend fun clearForGame(gameId: Long)
}

@Dao
interface TemplateDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun save(entity: TemplateEntity)

    @Query("SELECT * FROM templates WHERE theme = :theme")
    suspend fun load(theme: String): TemplateEntity?

    /** The most recently taught theme, used at startup before any board has been seen. */
    @Query("SELECT * FROM templates ORDER BY updatedAt DESC LIMIT 1")
    suspend fun latest(): TemplateEntity?

    @Query("SELECT theme FROM templates ORDER BY updatedAt DESC")
    suspend fun themes(): List<String>

    @Query("DELETE FROM templates")
    suspend fun clear()
}
