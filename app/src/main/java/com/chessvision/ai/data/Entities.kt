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

/** The learned piece-template bank, stored as one opaque blob. */
@Entity(tableName = "templates")
data class TemplateEntity(
    @PrimaryKey val id: Int = 1,
    val payload: ByteArray,
    val updatedAt: Long,
)

/** A session with its moves, for the history list and detail screen. */
data class GameWithMoves(
    val game: GameEntity,
    val moves: List<MoveEntity>,
)
