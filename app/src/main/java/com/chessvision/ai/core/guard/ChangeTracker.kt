package com.chessvision.ai.core.guard

import com.chessvision.ai.core.chess.Board
import com.chessvision.ai.core.chess.Move
import com.chessvision.ai.core.vision.MoveInference

/**
 * Decides which recognised boards are real, settled moves.
 *
 * Screen recognition flickers: a highlight, an animation frame or a cursor can flip a few squares
 * for one frame and flip them back. Counting every difference as a move makes the live-play guard
 * fire on noise instead of on play. A reading is only accepted as a new position when
 *
 *  1. exactly one legal move of the current position explains it, and
 *  2. the same reading is seen twice in a row.
 *
 * A reading that is confirmed but cannot be explained by a legal move is still accepted for
 * display (the user needs to see, and correct, a board that was read wrong) but it is not reported
 * as a settled change, so it never counts towards the guard's pace.
 */
class ChangeTracker {

    data class Outcome(
        /** The board the rest of the app should treat as current. */
        val board: Board,
        /** The move that produced [board], when a single legal move explained it. */
        val move: Move? = null,
        /** True only for a confirmed, legally explained change. */
        val settledChange: Boolean = false,
        /** True while a difference is waiting to be seen a second time. */
        val awaitingConfirmation: Boolean = false,
        /** True for a confirmed board that no single legal move explains: shown, but not adopted. */
        val unexplained: Boolean = false,
    )

    private var reference: Board? = null
    private var pending: Board? = null

    fun reference(): Board? = reference

    /** Seeds the tracker, for example after a manual correction. */
    fun reset(board: Board?) {
        reference = board
        pending = null
    }

    fun observe(observed: Board): Outcome {
        val current = reference
        if (current == null) {
            reference = observed
            pending = null
            return Outcome(observed)
        }
        if (MoveInference.placementEquals(current, observed)) {
            pending = null
            return Outcome(current)
        }
        val confirmed = pending?.let { MoveInference.placementEquals(it, observed) } == true
        if (!confirmed) {
            pending = observed
            return Outcome(current, awaitingConfirmation = true)
        }
        pending = null
        val track = MoveInference.track(current, observed)
        return if (track.move != null) {
            reference = track.board
            Outcome(track.board, track.move, settledChange = true)
        } else {
            // Shown but not adopted (report R-6). A confirmed board that no legal move explains is as
            // likely to be a misread as a real move, and adopting it silently redefines every later
            // comparison, so the reference stays where the last legal move put it.
            Outcome(observed, unexplained = true)
        }
    }
}
