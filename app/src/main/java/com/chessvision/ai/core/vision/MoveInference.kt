package com.chessvision.ai.core.vision

import com.chessvision.ai.core.chess.Board
import com.chessvision.ai.core.chess.Move
import com.chessvision.ai.core.chess.MoveGen

/**
 * Keeps a recognised position honest by snapping it to a legal move.
 *
 * Screen recognition is noisy: one cell can flip because of a highlight, an animation frame or a
 * cursor sitting on a piece. Instead of trusting 64 independent classifications, the tracker asks
 * which legal move of the previous position would produce the observed layout. A unique answer
 * means the reading is almost certainly right and gives us the move for free; no answer means the
 * position needs review.
 */
object MoveInference {

    data class Track(
        val move: Move?,
        val board: Board,
        val changedSquares: Int,
        val ambiguous: Boolean,
        val unexplained: Boolean,
    )

    fun changedSquares(a: Board, b: Board): Int {
        var count = 0
        for (i in 0..63) if (a.squares[i] != b.squares[i]) count++
        return count
    }

    fun placementEquals(a: Board, b: Board): Boolean {
        for (i in 0..63) if (a.squares[i] != b.squares[i]) return false
        return true
    }

    /** Legal moves of [previous] whose resulting placement equals [observed]. */
    fun candidates(previous: Board, observed: Board): List<Move> {
        val matches = ArrayList<Move>(2)
        for (move in MoveGen.legalMoves(previous)) {
            val result = MoveGen.applyMove(previous, move)
            if (placementEquals(result, observed)) matches.add(move)
        }
        return matches
    }

    /**
     * Interprets [observed] as the position after one move from [previous].
     *
     * With a single candidate the observed board is replaced by the legal result (which also
     * carries the correct side to move, castling rights and en passant square). With none, the
     * observation is kept as-is and flagged so the UI can ask for a correction.
     */
    fun track(previous: Board, observed: Board): Track {
        val changed = changedSquares(previous, observed)
        if (changed == 0) {
            return Track(null, previous, 0, ambiguous = false, unexplained = false)
        }
        val matches = candidates(previous, observed)
        return when (matches.size) {
            0 -> Track(null, observed, changed, ambiguous = false, unexplained = true)
            1 -> Track(matches[0], MoveGen.applyMove(previous, matches[0]), changed, ambiguous = false, unexplained = false)
            else -> Track(null, observed, changed, ambiguous = true, unexplained = false)
        }
    }
}
