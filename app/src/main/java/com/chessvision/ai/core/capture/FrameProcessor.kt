package com.chessvision.ai.core.capture

import com.chessvision.ai.core.chess.Board
import com.chessvision.ai.core.guard.ChangeTracker
import com.chessvision.ai.core.guard.ReviewGuard
import com.chessvision.ai.core.vision.BoardQuad
import com.chessvision.ai.core.vision.BoardReader
import com.chessvision.ai.core.vision.PieceClassifier
import com.chessvision.ai.core.vision.RecognitionResult
import com.chessvision.ai.core.vision.TemplateBank
import com.chessvision.ai.core.vision.LumaImage
import com.chessvision.ai.data.SettingsRepository

/**
 * Runs one captured frame through detection, recognition and tracking.
 *
 * This class holds no Android dependencies beyond the settings holder, so the exact same code path
 * that runs on the phone is the one exercised by the JVM tests.
 *
 * [processBoard] is the whole tracking decision and takes a plain [Board], which is what lets a
 * desktop test drive the shipping logic without a screen.
 */
class FrameProcessor(
    private val bank: TemplateBank,
    private val visionState: VisionState,
    private val guard: ReviewGuard,
    private val settings: SettingsRepository? = null,
    private val guardEnabledProvider: (() -> Boolean)? = null,
    private val manualQuadProvider: (() -> BoardQuad?)? = null,
) {
    private val classifier = PieceClassifier(bank)
    private val tracker = ChangeTracker()

    /**
     * Whether the live-play guard is allowed to act.
     *
     * The user's switch in Settings wins; a test can supply its own answer. With no settings at
     * all (the desktop harness) the guard stays on, which is the shipped default.
     */
    private fun guardEnabled(): Boolean =
        guardEnabledProvider?.invoke() ?: settings?.settings?.value?.liveGuardEnabled ?: true

    /** Returns the recognition result, or null when no board was found. */
    fun process(image: LumaImage, ticket: Long, now: Long = System.currentTimeMillis()): RecognitionResult? {
        val started = System.currentTimeMillis()
        val result = BoardReader.read(
            image,
            classifier,
            tracker.reference(),
            forcedQuad = manualQuadProvider?.invoke(),
            requireGrid = manualQuadProvider?.invoke() == null,
        )
        val elapsed = System.currentTimeMillis() - started
        if (result == null) {
            // Keep the reason: "no board found" and "the board could not be read as a real position"
            // need different advice, and silence here is what left the user staring at a bad FEN.
            val reason = BoardReader.readOutcome(
                image,
                classifier,
                tracker.reference(),
                forcedQuad = manualQuadProvider?.invoke(),
                requireGrid = manualQuadProvider?.invoke() == null,
            ).second
            visionState.capture.value = visionState.capture.value.copy(
                framesProcessed = visionState.capture.value.framesProcessed + 1,
                lastFrameAt = now,
                lastFrameMillis = elapsed,
                error = if (reason.startsWith("not a readable position")) reason else null,
            )
            return null
        }

        // The previous projection frame may finish reading after the Activity has returned.
        val committed = visionState.calibrationFrames.commit(ticket, VisionState.BoardFrame(image, result)) {
            visionState.lastLuma = image
            val outcome = processBoard(result.board, now)
            visionState.recognition.value = result
            visionState.trackedBoard.value = outcome.board
            outcome.move?.let { visionState.lastMove.value = it }
            visionState.capture.value = visionState.capture.value.copy(
                framesProcessed = visionState.capture.value.framesProcessed + 1,
                lastFrameAt = now,
                lastFrameMillis = elapsed,
                error = null,
            )
        }
        return if (committed) result else null
    }

    /**
     * Feeds one recognised board through the change tracker and the live-play guard.
     *
     * Only a confirmed, legally explained move is handed to the guard, so a flickering square
     * cannot be mistaken for play. When the user has turned the guard off, nothing is counted and
     * any earlier suspension is lifted at once.
     */
    fun processBoard(observed: Board, now: Long = System.currentTimeMillis()): ChangeTracker.Outcome {
        val outcome = tracker.observe(observed)
        if (guardEnabled()) {
            if (outcome.settledChange) {
                visionState.guard.value = guard.onBoardChanged(now)
            }
        } else if (guard.state().suspended) {
            visionState.guard.value = guard.resumeReview(now)
        }
        return outcome
    }

    /** Seeds the tracker after a manual correction so the next frame is compared against it. */
    fun setReferenceBoard(board: Board) {
        tracker.reset(board)
        visionState.trackedBoard.value = board
    }

    fun resetReference() {
        tracker.reset(null)
    }

    fun confidenceThreshold(): Float = settings?.settings?.value?.confidenceThreshold ?: 0.6f
}
