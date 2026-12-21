package com.chessvision.ai.core.chess

/**
 * Semantic legality checks for a recognised position.
 *
 * Screen recognition can produce a piece layout that parses as FEN but could never occur in a
 * real game (two kings, a pawn on the back rank, nine black pawns, the side that just moved
 * standing in check). Those layouts are reported here so the UI can ask for a correction
 * instead of feeding a bogus FEN to the engine.
 */
object PositionValidator {

    /** What is wrong, as data, so the UI can say it in Arabic instead of printing English. */
    enum class IssueKind {
        WHITE_KINGS, BLACK_KINGS, PAWNS_OVER, PIECES_OVER, PROMOTED_OVER,
        PAWN_ON_BACK_RANK, KINGS_ADJACENT, WRONG_SIDE_IN_CHECK, EN_PASSANT_UNUSUAL, INSUFFICIENT_MATERIAL,
    }

    data class Issue(
        val kind: IssueKind,
        val color: Color? = null,
        val square: String? = null,
        val count: Int = 0,
    )

    data class Result(
        val isLegal: Boolean,
        val problems: List<String> = emptyList(),
        val warnings: List<String> = emptyList(),
        val issues: List<Issue> = emptyList(),
        val warnIssues: List<Issue> = emptyList(),
    ) {
        val summary: String
            get() = when {
                isLegal && warnings.isEmpty() -> "Position is legal"
                isLegal -> warnings.joinToString("; ")
                else -> problems.joinToString("; ")
            }
    }

    fun validate(board: Board): Result {
        val problems = ArrayList<String>()
        val warnings = ArrayList<String>()
        val issues = ArrayList<Issue>()
        val warnIssues = ArrayList<Issue>()

        val whiteKings = board.count(PieceType.KING, Color.WHITE)
        val blackKings = board.count(PieceType.KING, Color.BLACK)
        if (whiteKings != 1) { problems.add("White has $whiteKings kings"); issues.add(Issue(IssueKind.WHITE_KINGS, count = whiteKings)) }
        if (blackKings != 1) { problems.add("Black has $blackKings kings"); issues.add(Issue(IssueKind.BLACK_KINGS, count = blackKings)) }

        for (color in Color.entries) {
            val pawns = board.count(PieceType.PAWN, color)
            if (pawns > 8) { problems.add("${color.name} has $pawns pawns"); issues.add(Issue(IssueKind.PAWNS_OVER, color, count = pawns)) }
            val total = board.pieces(color).size
            if (total > 16) { problems.add("${color.name} has $total pieces"); issues.add(Issue(IssueKind.PIECES_OVER, color, count = total)) }
            if (pawns < 8) {
                val promoted = total - pawns - 1 - (8 - pawns)
                // Pieces beyond the original set must have come from promotions; that is legal,
                // but a total above 16 already covers the impossible cases.
                if (promoted > 8 - pawns + 8) {
                    problems.add("${color.name} has too many promoted pieces")
                    issues.add(Issue(IssueKind.PROMOTED_OVER, color))
                }
            }
            for ((square, piece) in board.pieces(color)) {
                if (piece.type == PieceType.PAWN && (Squares.rank(square) == 0 || Squares.rank(square) == 7)) {
                    problems.add("${color.name} pawn on ${Squares.name(square)}")
                    issues.add(Issue(IssueKind.PAWN_ON_BACK_RANK, color, Squares.name(square)))
                }
            }
        }

        if (whiteKings == 1 && blackKings == 1) {
            val wk = board.kingSquare(Color.WHITE)!!
            val bk = board.kingSquare(Color.BLACK)!!
            val df = kotlin.math.abs(Squares.file(wk) - Squares.file(bk))
            val dr = kotlin.math.abs(Squares.rank(wk) - Squares.rank(bk))
            if (df <= 1 && dr <= 1) { problems.add("Kings are adjacent"); issues.add(Issue(IssueKind.KINGS_ADJACENT)) }

            // The side that is not to move must not be in check: it would have had to move out of it.
            val waiting = board.sideToMove.opposite()
            if (MoveGen.isInCheck(board, waiting)) {
                problems.add("${waiting.name} is in check but it is ${board.sideToMove.name}'s turn")
                issues.add(Issue(IssueKind.WRONG_SIDE_IN_CHECK, waiting, board.sideToMove.name))
            }
        }

        board.enPassant?.let { ep ->
            val expectedRank = if (board.sideToMove == Color.WHITE) 5 else 2
            if (Squares.rank(ep) != expectedRank) {
                warnings.add("En passant square ${Squares.name(ep)} looks unusual")
                warnIssues.add(Issue(IssueKind.EN_PASSANT_UNUSUAL, square = Squares.name(ep)))
            }
        }

        if (problems.isEmpty()) {
            val status = GameState.status(board)
            if (status == GameStatus.DRAW_MATERIAL) {
                warnings.add("Insufficient material to mate")
                warnIssues.add(Issue(IssueKind.INSUFFICIENT_MATERIAL))
            }
        }
        return Result(problems.isEmpty(), problems, warnings, issues, warnIssues)
    }

    /**
     * Picks the side to move that makes the layout legal, when exactly one of the two choices is.
     * Screen recognition cannot see whose turn it is, so this resolves it from the position.
     */
    fun inferSideToMove(board: Board): Color {
        val asWhite = validate(board.copy(sideToMove = Color.WHITE))
        val asBlack = validate(board.copy(sideToMove = Color.BLACK))
        return when {
            asWhite.isLegal && !asBlack.isLegal -> Color.WHITE
            asBlack.isLegal && !asWhite.isLegal -> Color.BLACK
            asWhite.isLegal && asBlack.isLegal -> board.sideToMove
            else -> board.sideToMove
        }
    }
}
