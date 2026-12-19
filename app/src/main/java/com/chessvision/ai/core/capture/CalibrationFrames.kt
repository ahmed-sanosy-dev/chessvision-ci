package com.chessvision.ai.core.capture

/** Only committed external board frames can be offered for calibration. */
class CalibrationFrames<T : Any> {
    private var inForeground = true
    private var generation = 0L
    private var resumeAfterMs = 0L
    private var board: T? = null

    @Synchronized
    fun setForeground(foreground: Boolean, nowMs: Long) {
        inForeground = foreground
        generation++
        // Give the app transition time to finish after onStop; also flush a queued old frame.
        resumeAfterMs = nowMs + 400L
    }

    @Synchronized
    fun beginFrame(nowMs: Long): Long? =
        if (inForeground || nowMs < resumeAfterMs) null else generation

    @Synchronized
    fun commit(ticket: Long, boardFrame: T?, publish: () -> Unit): Boolean {
        if (inForeground || ticket != generation) return false
        if (boardFrame != null) board = boardFrame
        publish()
        return true
    }

    @Synchronized
    fun isForeground(): Boolean = inForeground

    @Synchronized
    fun latestBoard(): T? = board
}
