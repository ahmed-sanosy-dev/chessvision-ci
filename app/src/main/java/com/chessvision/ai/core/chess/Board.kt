package com.chessvision.ai.core.chess

/** Castling availability flags, FEN order KQkq. */
data class CastlingRights(
    val whiteKingSide: Boolean = false,
    val whiteQueenSide: Boolean = false,
    val blackKingSide: Boolean = false,
    val blackQueenSide: Boolean = false,
) {
    val fen: String
        get() = buildString {
            if (whiteKingSide) append('K')
            if (whiteQueenSide) append('Q')
            if (blackKingSide) append('k')
            if (blackQueenSide) append('q')
            if (isEmpty()) append('-')
        }

    fun without(color: Color, kingSide: Boolean): CastlingRights = when {
        color == Color.WHITE && kingSide -> copy(whiteKingSide = false)
        color == Color.WHITE -> copy(whiteQueenSide = false)
        kingSide -> copy(blackKingSide = false)
        else -> copy(blackQueenSide = false)
    }

    fun withoutBoth(color: Color): CastlingRights = when (color) {
        Color.WHITE -> copy(whiteKingSide = false, whiteQueenSide = false)
        Color.BLACK -> copy(blackKingSide = false, blackQueenSide = false)
    }

    companion object {
        fun parse(text: String): CastlingRights {
            if (text == "-") return CastlingRights()
            return CastlingRights(
                whiteKingSide = text.contains('K'),
                whiteQueenSide = text.contains('Q'),
                blackKingSide = text.contains('k'),
                blackQueenSide = text.contains('q'),
            )
        }
    }
}

/**
 * An immutable chess position.
 *
 * [squares] is always 64 entries, a1 = 0 .. h8 = 63.
 */
data class Board(
    val squares: List<Piece?>,
    val sideToMove: Color = Color.WHITE,
    val castling: CastlingRights = CastlingRights(),
    val enPassant: Int? = null,
    val halfmoveClock: Int = 0,
    val fullmoveNumber: Int = 1,
) {
    init {
        require(squares.size == Squares.COUNT) { "board must have 64 squares, got ${squares.size}" }
    }

    fun pieceAt(square: Int): Piece? = if (square in 0..63) squares[square] else null

    fun pieceAt(name: String): Piece? = Squares.of(name)?.let { pieceAt(it) }

    fun withPiece(square: Int, piece: Piece?): Board {
        val copy = squares.toMutableList()
        copy[square] = piece
        return copy(squares = copy)
    }

    fun withSquares(newSquares: List<Piece?>): Board = copy(squares = newSquares)

    fun kingSquare(color: Color): Int? {
        for (i in 0..63) {
            val p = squares[i]
            if (p != null && p.type == PieceType.KING && p.color == color) return i
        }
        return null
    }

    fun pieces(color: Color): List<Pair<Int, Piece>> =
        squares.withIndex().mapNotNull { (i, p) -> if (p != null && p.color == color) i to p else null }

    fun count(type: PieceType, color: Color): Int =
        squares.count { it != null && it.type == type && it.color == color }

    /** FEN of the piece placement only (rank 8 first). */
    fun placementFen(): String {
        val sb = StringBuilder()
        for (rank in 7 downTo 0) {
            var empty = 0
            for (file in 0..7) {
                val p = squares[Squares.of(file, rank)]
                if (p == null) {
                    empty++
                } else {
                    if (empty > 0) { sb.append(empty); empty = 0 }
                    sb.append(p.fenChar)
                }
            }
            if (empty > 0) sb.append(empty)
            if (rank > 0) sb.append('/')
        }
        return sb.toString()
    }

    /** Full FEN string. */
    val fen: String
        get() = buildString {
            append(placementFen())
            append(' ')
            append(sideToMove.fenChar)
            append(' ')
            append(castling.fen)
            append(' ')
            append(enPassant?.let { Squares.name(it) } ?: "-")
            append(' ')
            append(halfmoveClock)
            append(' ')
            append(fullmoveNumber)
        }

    /** FEN with a caller-supplied side to move, used by the review screen. */
    fun fenWith(sideToMove: Color): String = copy(sideToMove = sideToMove).fen

    override fun toString(): String = fen

    companion object {
        const val START_FEN = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"

        val EMPTY: Board = Board(List(Squares.COUNT) { null })

        fun startPosition(): Board = fromFen(START_FEN)!!

        /**
         * Parses a FEN. Returns null when the string is not a syntactically valid FEN.
         * Semantic legality is checked separately by [PositionValidator].
         */
        fun fromFen(fen: String): Board? {
            val parts = fen.trim().split(Regex("\\s+"))
            if (parts.size < 4) return null
            val squares = MutableList<Piece?>(Squares.COUNT) { null }
            val rows = parts[0].split('/')
            if (rows.size != 8) return null
            for ((rowIndex, row) in rows.withIndex()) {
                val rank = 7 - rowIndex
                var file = 0
                for (ch in row) {
                    if (ch.isDigit()) {
                        val n = ch - '0'
                        if (n !in 1..8) return null
                        file += n
                    } else {
                        val piece = Piece.fromFen(ch) ?: return null
                        if (file > 7) return null
                        squares[Squares.of(file, rank)] = piece
                        file++
                    }
                }
                if (file != 8) return null
            }
            val side = Color.fromFen(parts[1].firstOrNull() ?: return null) ?: return null
            val castling = CastlingRights.parse(parts[2])
            val ep = if (parts[3] == "-") null else (Squares.of(parts[3]) ?: return null)
            val half = parts.getOrNull(4)?.toIntOrNull() ?: 0
            val full = parts.getOrNull(5)?.toIntOrNull() ?: 1
            return Board(squares, side, castling, ep, half, full)
        }
    }
}
