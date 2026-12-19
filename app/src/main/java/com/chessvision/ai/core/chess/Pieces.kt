package com.chessvision.ai.core.chess

/** Side to move. */
enum class Color {
    WHITE, BLACK;

    fun opposite(): Color = if (this == Color.WHITE) Color.BLACK else Color.WHITE

    val fenChar: Char get() = if (this == Color.WHITE) 'w' else 'b'

    val label: String get() = if (this == Color.WHITE) "White" else "Black"

    companion object {
        fun fromFen(c: Char): Color? = when (c) {
            'w' -> WHITE
            'b' -> BLACK
            else -> null
        }
    }
}

/** Piece kind, independent of colour. */
enum class PieceType(val letter: Char, val value: Int) {
    PAWN('p', 1),
    KNIGHT('n', 3),
    BISHOP('b', 3),
    ROOK('r', 5),
    QUEEN('q', 9),
    KING('k', 0);

    val fenChar: Char get() = letter

    val displayName: String
        get() = when (this) {
            PAWN -> "Pawn"
            KNIGHT -> "Knight"
            BISHOP -> "Bishop"
            ROOK -> "Rook"
            QUEEN -> "Queen"
            KING -> "King"
        }

    /** Filled glyph used by the board renderer. */
    fun glyph(color: Color): String = when (this) {
        KING -> if (color == Color.WHITE) "\u2654" else "\u265A"
        QUEEN -> if (color == Color.WHITE) "\u2655" else "\u265B"
        ROOK -> if (color == Color.WHITE) "\u2656" else "\u265C"
        BISHOP -> if (color == Color.WHITE) "\u2657" else "\u265D"
        KNIGHT -> if (color == Color.WHITE) "\u2658" else "\u265E"
        PAWN -> if (color == Color.WHITE) "\u2659" else "\u265F"
    }

    companion object {
        fun fromFen(c: Char): PieceType? = when (c.lowercaseChar()) {
            'p' -> PAWN
            'n' -> KNIGHT
            'b' -> BISHOP
            'r' -> ROOK
            'q' -> QUEEN
            'k' -> KING
            else -> null
        }

        fun fromLetter(c: Char): PieceType? = when (c.uppercaseChar()) {
            'P' -> PAWN
            'N' -> KNIGHT
            'B' -> BISHOP
            'R' -> ROOK
            'Q' -> QUEEN
            'K' -> KING
            else -> null
        }
    }
}

/** A piece on the board. */
data class Piece(val type: PieceType, val color: Color) {
    val fenChar: Char
        get() = if (color == Color.WHITE) type.fenChar.uppercaseChar() else type.fenChar

    val glyph: String get() = type.glyph(color)

    companion object {
        fun fromFen(c: Char): Piece? {
            val type = PieceType.fromFen(c) ?: return null
            val color = if (c.isUpperCase()) Color.WHITE else Color.BLACK
            return Piece(type, color)
        }
    }
}

/**
 * Squares are indexed 0..63 with a1 = 0 and h8 = 63.
 * file = index % 8 (a..h), rank = index / 8 (1..8).
 */
object Squares {
    const val COUNT = 64

    fun of(file: Int, rank: Int): Int = rank * 8 + file

    fun of(name: String): Int? {
        if (name.length != 2) return null
        val f = name[0].lowercaseChar() - 'a'
        val r = name[1] - '1'
        if (f !in 0..7 || r !in 0..7) return null
        return of(f, r)
    }

    fun file(sq: Int): Int = sq and 7

    fun rank(sq: Int): Int = sq shr 3

    fun name(sq: Int): String {
        if (sq !in 0..63) return "--"
        return "${('a' + file(sq))}${rank(sq) + 1}"
    }

    fun isLight(sq: Int): Boolean = (file(sq) + rank(sq)) % 2 == 1
}
