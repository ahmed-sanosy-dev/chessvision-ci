package com.chessvision.ai.core.guard

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** In-memory state for one capture session. Only the capture service writes this value. */
class TrainingController {
    // Analysis is on from the first frame. The user's spec is a training and review tool, and the
    // guard - not a hidden switch - is what suspends suggestions when a competitive game's pace
    // shows up. Starting off made live capture look broken: the overlay said "analysis off during
    // capture" and nothing was ever analysed.
    private val _training = MutableStateFlow(true)
    val training = _training.asStateFlow()

    @Synchronized
    fun setTraining(requested: Boolean): Boolean {
        if (_training.value == requested) return false
        _training.value = requested
        return true
    }

    fun isTraining(): Boolean = _training.value
    fun shouldAnalyze(isLiveCapture: Boolean): Boolean = !isLiveCapture || isTraining()
    fun reset() = setTraining(true)
}
