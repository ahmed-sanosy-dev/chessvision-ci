package com.chessvision.ai.core.chess

/** A single move, plus the position it produces. */
data class Move(
    val from: Int,
    val to: Int,
    val piece: Piece,
    val captured: Piece? = null,
    val promotion: PieceType? = null,
    val isEnPassant: Boolean = false,
    val isCastleKingSide: Boolean = false,
    val isCastleQueenSide: Boolean = false,
) {
    val isCastle: Boolean get() = isCastleKingSide || isCastleQueenSide
    val isCapture: Boolean get() = captured != null || isEnPassant

    /** Long algebraic form used by the engine and by the UI: e2e4, e7e8q. */
    val uci: String
        get() = buildString {
            append(Squares.name(from))
            append(Squares.name(to))
            promotion?.let { append(it.letter) }
        }

    /** Compact readable form for the history list: Nf3, exd5, O-O. */
    val san: String
        get() = buildString {
            if (isCastleKingSide) { append("O-O"); return@buildString }
            if (isCastleQueenSide) { append("O-O-O"); return@buildString }
            if (piece.type != PieceType.PAWN) append(piece.type.letter.uppercaseChar())
            if (isCapture) {
                if (piece.type == PieceType.PAWN) append(Squares.name(from).first())
                append('x')
            }
            append(Squares.name(to))
            promotion?.let { append('=').append(it.letter.uppercaseChar()) }
        }

    override fun toString(): String = uci
}

object MoveGen {
    private val KNIGHT_STEPS = arrayOf(
        intArrayOf(1, 2), intArrayOf(2, 1), intArrayOf(2, -1), intArrayOf(1, -2),
        intArrayOf(-1, -2), intArrayOf(-2, -1), intArrayOf(-2, 1), intArrayOf(-1, 2),
    )
    private val KING_STEPS = arrayOf(
        intArrayOf(1, 0), intArrayOf(1, 1), intArrayOf(0, 1), intArrayOf(-1, 1),
        intArrayOf(-1, 0), intArrayOf(-1, -1), intArrayOf(0, -1), intArrayOf(1, -1),
    )
    private val BISHOP_DIRS = arrayOf(intArrayOf(1, 1), intArrayOf(1, -1), intArrayOf(-1, 1), intArrayOf(-1, -1))
    private val ROOK_DIRS = arrayOf(intArrayOf(1, 0), intArrayOf(-1, 0), intArrayOf(0, 1), intArrayOf(0, -1))

    /** True when [square] is attacked by any piece of [byColor]. */
    fun isSquareAttacked(board: Board, square: Int, byColor: Color): Boolean {
        val f = Squares.file(square)
        val r = Squares.rank(square)

        // Pawns: a white pawn attacks upward (rank+1), so it must sit one rank below the target.
        val pawnRank = if (byColor == Color.WHITE) r - 1 else r + 1
        if (pawnRank in 0..7) {
            for (df in intArrayOf(-1, 1)) {
                val pf = f + df
                if (pf in 0..7) {
                    val p = board.pieceAt(Squares.of(pf, pawnRank))
                    if (p != null && p.color == byColor && p.type == PieceType.PAWN) return true
                }
            }
        }
        for (step in KNIGHT_STEPS) {
            val nf = f + step[0]
            val nr = r + step[1]
            if (nf in 0..7 && nr in 0..7) {
                val p = board.pieceAt(Squares.of(nf, nr))
                if (p != null && p.color == byColor && p.type == PieceType.KNIGHT) return true
            }
        }
        for (step in KING_STEPS) {
            val nf = f + step[0]
            val nr = r + step[1]
            if (nf in 0..7 && nr in 0..7) {
                val p = board.pieceAt(Squares.of(nf, nr))
                if (p != null && p.color == byColor && p.type == PieceType.KING) return true
            }
        }
        if (slidingAttack(board, f, r, BISHOP_DIRS, byColor, PieceType.BISHOP)) return true
        if (slidingAttack(board, f, r, ROOK_DIRS, byColor, PieceType.ROOK)) return true
        return false
    }

    private fun slidingAttack(
        board: Board,
        f: Int,
        r: Int,
        dirs: Array<IntArray>,
        byColor: Color,
        sliderType: PieceType,
    ): Boolean {
        for (dir in dirs) {
            var nf = f + dir[0]
            var nr = r + dir[1]
            while (nf in 0..7 && nr in 0..7) {
                val p = board.pieceAt(Squares.of(nf, nr))
                if (p != null) {
                    if (p.color == byColor && (p.type == sliderType || p.type == PieceType.QUEEN)) return true
                    break
                }
                nf += dir[0]
                nr += dir[1]
            }
        }
        return false
    }

    fun isInCheck(board: Board, color: Color): Boolean {
        val king = board.kingSquare(color) ?: return false
        return isSquareAttacked(board, king, color.opposite())
    }

    /** Moves for [color] that leave the king safe. */
    fun legalMoves(board: Board, color: Color = board.sideToMove): List<Move> =
        pseudoLegalMoves(board, color).filter { !isInCheck(applyMove(board, it), color) }

    fun pseudoLegalMoves(board: Board, color: Color = board.sideToMove): List<Move> {
        val moves = ArrayList<Move>(64)
        for (sq in 0..63) {
            val piece = board.pieceAt(sq) ?: continue
            if (piece.color != color) continue
            when (piece.type) {
                PieceType.PAWN -> pawnMoves(board, sq, piece, moves)
                PieceType.KNIGHT -> stepMoves(board, sq, piece, KNIGHT_STEPS, moves)
                PieceType.BISHOP -> slideMoves(board, sq, piece, BISHOP_DIRS, moves)
                PieceType.ROOK -> slideMoves(board, sq, piece, ROOK_DIRS, moves)
                PieceType.QUEEN -> {
                    slideMoves(board, sq, piece, BISHOP_DIRS, moves)
                    slideMoves(board, sq, piece, ROOK_DIRS, moves)
                }
                PieceType.KING -> {
                    stepMoves(board, sq, piece, KING_STEPS, moves)
                    castleMoves(board, sq, piece, moves)
                }
            }
        }
        return moves
    }

    private fun stepMoves(
        board: Board,
        sq: Int,
        piece: Piece,
        steps: Array<IntArray>,
        out: MutableList<Move>,
    ) {
        val f = Squares.file(sq)
        val r = Squares.rank(sq)
        for (step in steps) {
            val nf = f + step[0]
            val nr = r + step[1]
            if (nf !in 0..7 || nr !in 0..7) continue
            val to = Squares.of(nf, nr)
            val target = board.pieceAt(to)
            if (target == null) out.add(Move(sq, to, piece))
            else if (target.color != piece.color) out.add(Move(sq, to, piece, captured = target))
        }
    }

    private fun slideMoves(
        board: Board,
        sq: Int,
        piece: Piece,
        dirs: Array<IntArray>,
        out: MutableList<Move>,
    ) {
        for (dir in dirs) {
            var nf = Squares.file(sq) + dir[0]
            var nr = Squares.rank(sq) + dir[1]
            while (nf in 0..7 && nr in 0..7) {
                val to = Squares.of(nf, nr)
                val target = board.pieceAt(to)
                if (target == null) {
                    out.add(Move(sq, to, piece))
                } else {
                    if (target.color != piece.color) out.add(Move(sq, to, piece, captured = target))
                    break
                }
                nf += dir[0]
                nr += dir[1]
            }
        }
    }

    private fun pawnMoves(board: Board, sq: Int, piece: Piece, out: MutableList<Move>) {
        val f = Squares.file(sq)
        val r = Squares.rank(sq)
        val dir = if (piece.color == Color.WHITE) 1 else -1
        val startRank = if (piece.color == Color.WHITE) 1 else 6
        val promoRank = if (piece.color == Color.WHITE) 7 else 0

        val oneRank = r + dir
        if (oneRank in 0..7) {
            val one = Squares.of(f, oneRank)
            if (board.pieceAt(one) == null) {
                addPawnMove(sq, one, piece, null, promoRank, out)
                if (r == startRank) {
                    val two = Squares.of(f, r + 2 * dir)
                    if (board.pieceAt(two) == null) out.add(Move(sq, two, piece))
                }
            }
            for (df in intArrayOf(-1, 1)) {
                val cf = f + df
                if (cf !in 0..7) continue
                val target = Squares.of(cf, oneRank)
                val occupant = board.pieceAt(target)
                if (occupant != null && occupant.color != piece.color) {
                    addPawnMove(sq, target, piece, occupant, promoRank, out)
                } else if (occupant == null && board.enPassant == target) {
                    val capturedSq = Squares.of(cf, r)
                    val captured = board.pieceAt(capturedSq)
                    if (captured != null && captured.type == PieceType.PAWN && captured.color != piece.color) {
                        out.add(Move(sq, target, piece, captured = captured, isEnPassant = true))
                    }
                }
            }
        }
    }

    private fun addPawnMove(
        from: Int,
        to: Int,
        piece: Piece,
        captured: Piece?,
        promoRank: Int,
        out: MutableList<Move>,
    ) {
        if (Squares.rank(to) == promoRank) {
            for (promo in arrayOf(PieceType.QUEEN, PieceType.ROOK, PieceType.BISHOP, PieceType.KNIGHT)) {
                out.add(Move(from, to, piece, captured, promotion = promo))
            }
        } else {
            out.add(Move(from, to, piece, captured))
        }
    }

    private fun castleMoves(board: Board, sq: Int, king: Piece, out: MutableList<Move>) {
        if (king.type != PieceType.KING) return
        val color = king.color
        val rank = if (color == Color.WHITE) 0 else 7
        if (sq != Squares.of(4, rank)) return
        val enemy = color.opposite()
        if (isSquareAttacked(board, sq, enemy)) return

        val kingSideRight = if (color == Color.WHITE) board.castling.whiteKingSide else board.castling.blackKingSide
        if (kingSideRight) {
            val f5 = Squares.of(5, rank)
            val g6 = Squares.of(6, rank)
            val h7 = Squares.of(7, rank)
            val rook = board.pieceAt(h7)
            if (rook != null && rook.type == PieceType.ROOK && rook.color == color &&
                board.pieceAt(f5) == null && board.pieceAt(g6) == null &&
                !isSquareAttacked(board, f5, enemy) && !isSquareAttacked(board, g6, enemy)
            ) {
                out.add(Move(sq, g6, king, isCastleKingSide = true))
            }
        }
        val queenSideRight = if (color == Color.WHITE) board.castling.whiteQueenSide else board.castling.blackQueenSide
        if (queenSideRight) {
            val d3 = Squares.of(3, rank)
            val c2 = Squares.of(2, rank)
            val b1 = Squares.of(1, rank)
            val a0 = Squares.of(0, rank)
            val rook = board.pieceAt(a0)
            if (rook != null && rook.type == PieceType.ROOK && rook.color == color &&
                board.pieceAt(d3) == null && board.pieceAt(c2) == null && board.pieceAt(b1) == null &&
                !isSquareAttacked(board, d3, enemy) && !isSquareAttacked(board, c2, enemy)
            ) {
                out.add(Move(sq, c2, king, isCastleQueenSide = true))
            }
        }
    }

    /** Applies [move] without validating it. */
    fun applyMove(board: Board, move: Move): Board {
        val squares = board.squares.toMutableList()
        val piece = board.pieceAt(move.from) ?: move.piece
        squares[move.from] = null
        squares[move.to] = if (move.promotion != null) Piece(move.promotion, piece.color) else piece

        if (move.isEnPassant) {
            val capturedRank = if (piece.color == Color.WHITE) Squares.rank(move.to) - 1 else Squares.rank(move.to) + 1
            squares[Squares.of(Squares.file(move.to), capturedRank)] = null
        }
        if (move.isCastleKingSide) {
            val rank = Squares.rank(move.from)
            squares[Squares.of(5, rank)] = squares[Squares.of(7, rank)]
            squares[Squares.of(7, rank)] = null
        }
        if (move.isCastleQueenSide) {
            val rank = Squares.rank(move.from)
            squares[Squares.of(3, rank)] = squares[Squares.of(0, rank)]
            squares[Squares.of(0, rank)] = null
        }

        var castling = board.castling
        if (piece.type == PieceType.KING) castling = castling.withoutBoth(piece.color)
        if (piece.type == PieceType.ROOK) {
            when (move.from) {
                Squares.of(0, 0) -> castling = castling.copy(whiteQueenSide = false)
                Squares.of(7, 0) -> castling = castling.copy(whiteKingSide = false)
                Squares.of(0, 7) -> castling = castling.copy(blackQueenSide = false)
                Squares.of(7, 7) -> castling = castling.copy(blackKingSide = false)
            }
        }
        // A rook captured on its home square kills that castling right too.
        when (move.to) {
            Squares.of(0, 0) -> castling = castling.copy(whiteQueenSide = false)
            Squares.of(7, 0) -> castling = castling.copy(whiteKingSide = false)
            Squares.of(0, 7) -> castling = castling.copy(blackQueenSide = false)
            Squares.of(7, 7) -> castling = castling.copy(blackKingSide = false)
        }

        val epTarget = if (piece.type == PieceType.PAWN && kotlin.math.abs(Squares.rank(move.to) - Squares.rank(move.from)) == 2) {
            Squares.of(Squares.file(move.from), (Squares.rank(move.from) + Squares.rank(move.to)) / 2)
        } else {
            null
        }

        val resetClock = piece.type == PieceType.PAWN || move.isCapture
        return Board(
            squares = squares,
            sideToMove = board.sideToMove.opposite(),
            castling = castling,
            enPassant = epTarget,
            halfmoveClock = if (resetClock) 0 else board.halfmoveClock + 1,
            fullmoveNumber = if (board.sideToMove == Color.BLACK) board.fullmoveNumber + 1 else board.fullmoveNumber,
        )
    }

    /** All legal moves in UCI form, for debugging and tests. */
    fun legalMovesUci(board: Board, color: Color = board.sideToMove): List<String> =
        legalMoves(board, color).map { it.uci }.sorted()
}

/** Terminal / non-terminal state of a position. */
enum class GameStatus { ONGOING, CHECK, CHECKMATE, STALEMATE, DRAW_FIFTY, DRAW_MATERIAL, DRAW_REPETITION }

object GameState {
    fun status(board: Board, repetitions: Int = 1): GameStatus {
        val moves = MoveGen.legalMoves(board)
        val inCheck = MoveGen.isInCheck(board, board.sideToMove)
        if (moves.isEmpty()) return if (inCheck) GameStatus.CHECKMATE else GameStatus.STALEMATE
        if (board.halfmoveClock >= 100) return GameStatus.DRAW_FIFTY
        if (repetitions >= 3) return GameStatus.DRAW_REPETITION
        if (isInsufficientMaterial(board)) return GameStatus.DRAW_MATERIAL
        return if (inCheck) GameStatus.CHECK else GameStatus.ONGOING
    }

    fun isInsufficientMaterial(board: Board): Boolean {
        val pieces = board.squares.filterNotNull()
        if (pieces.any { it.type == PieceType.PAWN || it.type == PieceType.ROOK || it.type == PieceType.QUEEN }) return false
        val knights = pieces.count { it.type == PieceType.KNIGHT }
        val bishops = pieces.count { it.type == PieceType.BISHOP }
        val kings = pieces.count { it.type == PieceType.KING }
        if (kings != 2) return false
        // K vs K, K+N vs K, K+B vs K, K+B vs K+B
        if (knights + bishops <= 1) return true
        return bishops == 2 && knights == 0
    }

    fun describe(status: GameStatus): String = when (status) {
        GameStatus.ONGOING -> "Game in progress"
        GameStatus.CHECK -> "Check"
        GameStatus.CHECKMATE -> "Checkmate"
        GameStatus.STALEMATE -> "Stalemate"
        GameStatus.DRAW_FIFTY -> "Draw by 50-move rule"
        GameStatus.DRAW_MATERIAL -> "Draw by insufficient material"
        GameStatus.DRAW_REPETITION -> "Draw by repetition"
    }
}
