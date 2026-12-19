package com.chessvision.ai.core.guard

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** In-memory state for one capture session. Only the capture service writes this value. */
class TrainingController {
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
    fun reset() = setTraining(false)
}
