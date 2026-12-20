package com.chessvision.ai.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/** A saved review session: a game or a single analysed position. */
@Entity(tableName = "games")
data class GameEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val createdAt: Long,
    val updatedAt: Long,
    val startFen: String,
    val currentFen: String,
    val moveCount: Int,
    val source: String,
    val note: String = "",
)

/** One played move inside a session, with the engine's verdict on the resulting position. */
@Entity(
    tableName = "moves",
    foreignKeys = [
        ForeignKey(
            entity = GameEntity::class,
            parentColumns = ["id"],
            childColumns = ["gameId"],
            onDelete = ForeignKey.CASCADE,
        )
    ],
    indices = [Index("gameId")],
)
data class MoveEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val gameId: Long,
    val ply: Int,
    val uci: String,
    val san: String,
    val fenAfter: String,
    val evalCp: Int? = null,
    val mateIn: Int? = null,
    val createdAt: Long,
)

/** A stored engine analysis, kept so history can show what the engine said and when. */
@Entity(
    tableName = "analyses",
    foreignKeys = [
        ForeignKey(
            entity = GameEntity::class,
            parentColumns = ["id"],
            childColumns = ["gameId"],
            onDelete = ForeignKey.CASCADE,
        )
    ],
    indices = [Index("gameId")],
)
data class AnalysisEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val gameId: Long?,
    val fen: String,
    val depth: Int,
    val evalCp: Int? = null,
    val mateIn: Int? = null,
    val bestMove: String? = null,
    val principalVariation: String = "",
    val nodes: Long = 0,
    val createdAt: Long,
)

/**
 * The learned piece-template bank for one board theme, stored as one opaque blob.
 *
 * Templates only transfer between boards that look alike: a bank learned on a brown board reads a green
 * board badly. Keying the row by the theme's own colours and cell size keeps one bank per theme instead of
 * letting the newest board overwrite the design the user taught for the other app.
 */
@Entity(tableName = "templates")
data class TemplateEntity(
    @PrimaryKey val theme: String,
    val payload: ByteArray,
    val updatedAt: Long,
)

/** A session with its moves, for the history list and detail screen. */
data class GameWithMoves(
    val game: GameEntity,
    val moves: List<MoveEntity>,
)
