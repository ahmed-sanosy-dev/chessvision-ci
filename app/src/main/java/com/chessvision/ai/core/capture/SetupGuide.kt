package com.chessvision.ai.core.capture

/** Checkpoint 0..3 is the current step, 4 is finished and 5 is skipped. */
object SetupGuide {
    fun advance(checkpoint: Int, completedStep: Int): Int =
        if (checkpoint in 0..3 && checkpoint == completedStep) checkpoint + 1 else checkpoint

    fun canRun(checkpoint: Int, step: Int, prerequisite: Boolean): Boolean =
        checkpoint in 0..3 && checkpoint == step && prerequisite
}
