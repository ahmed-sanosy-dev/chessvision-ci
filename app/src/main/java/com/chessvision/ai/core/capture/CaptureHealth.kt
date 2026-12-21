package com.chessvision.ai.core.capture

/**
 * When the app must say that capture is running but delivering nothing.
 *
 * A device or Android build that will not hand over screen content looks exactly like a board with no pieces,
 * and showing an empty board in that state reads as "the app read a board and found nothing". The rule lives
 * here, apart from the screen, so it can be asserted: capture must be active, and at least
 * [BLANK_FRAMES_BEFORE_WARNING] frames in a row must have carried no picture.
 */
object CaptureHealth {

    const val BLANK_FRAMES_BEFORE_WARNING = 6

    /** A frame whose mean luma is below this carries no picture. */
    const val BLANK_MEAN_LUMA = 6f

    fun isBlank(meanLuma: Float): Boolean = meanLuma < BLANK_MEAN_LUMA

    fun shouldWarnBlank(active: Boolean, blankFrames: Int): Boolean =
        active && blankFrames >= BLANK_FRAMES_BEFORE_WARNING
}
