package com.chessvision.ai.core.guard

/**
 * Keeps the app on the right side of its own rule: this is a training and review tool, not a
 * move assistant for a game in progress.
 *
 * The guard watches how fast the recognised board changes. Reviewing a finished game or studying a
 * position means moves appear slowly, or the user steps through them deliberately. A game being
 * played right now produces a steady stream of changes every few seconds, and that is exactly when
 * handing out engine suggestions would be cheating. When that pattern shows up, suggestion output
 * is suspended until the user explicitly confirms they are back in review mode.
 */
class ReviewGuard(
    private val fastMoveThresholdMs: Long = 9_000,
    private val movesToTrigger: Int = 3,
    private val quietResetMs: Long = 120_000,
) {
    data class State(
        val livePlaySuspected: Boolean = false,
        val suspended: Boolean = false,
        val recentPaceMs: List<Long> = emptyList(),
        val reason: String = "",
        val suspendedSince: Long = 0,
    ) {
        val suggestionsAllowed: Boolean get() = !suspended
    }

    private val changeTimestamps = ArrayDeque<Long>()
    private var state = State()
    private var lastChangeAt = 0L

    fun state(): State = state

    /** Called whenever a board change is observed (a real piece difference, not a re-read). */
    fun onBoardChanged(now: Long): State {
        lastChangeAt = now
        if (changeTimestamps.isNotEmpty()) {
            val gap = now - changeTimestamps.last()
            if (gap in 1 until quietResetMs) {
                // keep only the recent pace window
            }
        }
        changeTimestamps.addLast(now)
        while (changeTimestamps.size > 8) changeTimestamps.removeFirst()

        val gaps = ArrayList<Long>()
        val list = changeTimestamps.toList()
        for (i in 1 until list.size) gaps.add(list[i] - list[i - 1])
        val recent = gaps.takeLast(movesToTrigger - 1)
        val fast = recent.size >= movesToTrigger - 1 && recent.all { it in 1..fastMoveThresholdMs }
        state = if (fast) {
            state.copy(
                livePlaySuspected = true,
                suspended = true,
                recentPaceMs = recent,
                reason = "Moves detected every ${recent.average().toInt() / 1000}s - looks like a live game",
                suspendedSince = if (state.suspended) state.suspendedSince else now,
            )
        } else {
            state.copy(recentPaceMs = recent)
        }
        return state
    }

    /** The user says they are reviewing again. */
    fun resumeReview(now: Long): State {
        changeTimestamps.clear()
        lastChangeAt = now
        state = State(livePlaySuspected = false, suspended = false, reason = "")
        return state
    }

    /** A long quiet period means any live game is over; suggestions may come back on their own. */
    fun tick(now: Long): State {
        if (state.suspended && lastChangeAt > 0 && now - lastChangeAt > quietResetMs) {
            return resumeReview(now)
        }
        return state
    }

    fun suspend(reason: String, now: Long): State {
        state = state.copy(suspended = true, reason = reason, suspendedSince = now)
        return state
    }
}
