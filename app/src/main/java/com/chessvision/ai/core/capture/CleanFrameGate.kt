package com.chessvision.ai.core.capture

/**
 * The contract behind capturing a frame with the drawing layer hidden.
 *
 * The layer is hidden before anything is acquired, a frame that was already queued (captured while the layer
 * was still drawn) is thrown away, and the gate then waits - bounded - for one that arrived after the hide.
 * The layer is restored as soon as that frame is in hand, never after a fixed delay, and never left hidden.
 *
 * It is a plain class with the side effects passed in so the contract can be tested without an Android
 * service: measured on the emulator, a frame captured with the arrow layer drawn read 0/64 while the same
 * board read 64/64 clean, so this contract is what DoD-1 rests on.
 */
class CleanFrameGate(
    private val hideLayer: () -> Unit,
    private val showLayer: () -> Unit,
    private val discardQueued: () -> Unit,
    /** Takes the next frame; true when one was acquired. */
    private val takeFrame: () -> Boolean,
    private val elapsedMs: () -> Long,
    private val pause: (Long) -> Unit,
    private val budgetMs: Long = 150L,
    private val pollMs: Long = 6L,
) {
    /** What the gate did, so a caller can say why a frame is missing instead of guessing. */
    data class Outcome(val taken: Boolean, val waitedMs: Long, val polls: Int)

    fun acquire(): Outcome {
        val started = elapsedMs()
        hideLayer()
        // Anything already in the queue was captured with the layer drawn.
        discardQueued()
        var polls = 0
        var taken = takeFrame()
        while (!taken && elapsedMs() - started < budgetMs) {
            polls++
            pause(pollMs)
            taken = takeFrame()
        }
        showLayer()
        return Outcome(taken, elapsedMs() - started, polls)
    }
}
