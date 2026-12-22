package com.chessvision.ai.core.capture

/**
 * When the app must say that capture is running but delivering nothing.
 *
 * A device or Android build that will not hand over screen content looks exactly like a board with no pieces,
 * and showing an empty board in that state reads as "the app read a board and found nothing". The rule lives
 * here, apart from the screen, so it can be asserted: capture must be active, and at least
 * [BLANK_FRAMES_BEFORE_WARNING] frames in a row must have carried no picture.
 */
/**
 * What one captured frame actually holds.
 *
 * "The frame is black" and "the frame is fine but has no board in it" are different problems with different
 * fixes, and the user was shown the same sentence for both. These three numbers tell them apart: a black frame
 * has a mean near 0, a max near 0 and one colour; a real screen has hundreds of colours.
 */
data class FrameStats(val meanLuma: Float, val maxLuma: Int, val uniqueColours: Int) {
    val isBlack: Boolean get() = meanLuma < CaptureHealth.BLANK_MEAN_LUMA || (maxLuma <= 16 && uniqueColours <= 2)
}

object CaptureHealth {

    /** Counts are taken from every Nth pixel; a full frame is 2.6 M pixels and the answer does not change. */
    private const val SAMPLE_STRIDE = 7
    private const val MAX_TRACKED_COLOURS = 4096

    fun statsOf(width: Int, height: Int, luma: IntArray, rgb: IntArray?): FrameStats {
        if (luma.isEmpty()) return FrameStats(0f, 0, 0)
        var sum = 0L
        var max = 0
        var count = 0
        var i = 0
        while (i < luma.size) {
            val v = luma[i]
            sum += v
            if (v > max) max = v
            count++
            i += SAMPLE_STRIDE
        }
        val mean = if (count > 0) sum.toFloat() / count else 0f
        val colours = if (rgb != null) {
            val seen = HashSet<Int>()
            var j = 0
            while (j < rgb.size && seen.size < MAX_TRACKED_COLOURS) {
                seen.add(rgb[j])
                j += SAMPLE_STRIDE
            }
            seen.size
        } else {
            val seen = BooleanArray(256)
            var unique = 0
            var j = 0
            while (j < luma.size) {
                val v = luma[j].coerceIn(0, 255)
                if (!seen[v]) { seen[v] = true; unique++ }
                j += SAMPLE_STRIDE
            }
            unique
        }
        return FrameStats(mean, max, colours)
    }

    const val BLANK_FRAMES_BEFORE_WARNING = 6

    /** A frame whose mean luma is below this carries no picture. */
    const val BLANK_MEAN_LUMA = 6f

    fun isBlank(meanLuma: Float): Boolean = meanLuma < BLANK_MEAN_LUMA

    fun shouldWarnBlank(active: Boolean, blankFrames: Int): Boolean =
        active && blankFrames >= BLANK_FRAMES_BEFORE_WARNING
}
