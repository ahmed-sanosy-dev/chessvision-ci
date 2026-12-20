package com.chessvision.ai.core.guard

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** In-memory state for one capture session. Only the capture service writes this value. */
class TrainingController {
    // Fail closed. The user's spec keeps engine output inside training and review, never as move
    // assistance in a game that is being played. Nothing here can tell a review from a live game
    // with certainty, so the default is no suggestions at all until the user says "review".
    private val _training = MutableStateFlow(false)
    val training = _training.asStateFlow()

    @Synchronized
    fun setTraining(requested: Boolean): Boolean {
        if (_training.value == requested) return false
        _training.value = requested
        return true
    }

    fun isTraining(): Boolean = _training.value
    fun shouldAnalyze(isLiveCapture: Boolean): Boolean = !isLiveCapture || isTraining()

    /**
     * The single decision about showing engine output, shared by the overlay and the tests.
     *
     * Suggestions need all three: the user asked for review, the pace of play does not look like a
     * live game, and a capture is actually running. Anything else means no suggestions - the app
     * says what to do instead rather than guessing.
     */
    fun suggestionsAllowed(
        isLiveCapture: Boolean,
        guard: com.chessvision.ai.core.guard.ReviewGuard.State,
        captureActive: Boolean,
    ): Boolean = shouldAnalyze(isLiveCapture) && guard.suggestionsAllowed && captureActive
    fun reset() = setTraining(false)
}
