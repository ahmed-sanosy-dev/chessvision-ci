package com.chessvision.ai.core.vision

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Builds the board grid out of the board's own lines instead of dividing a rectangle by eight.
 *
 * Every chess board, whatever its colours, draws a line between two squares. Those lines run the
 * full width or height of the board, so a column of the image that sits on a line has a strong
 * brightness step along its whole length, while a piece edge only has one over part of it. Taking
 * the median step down a column therefore finds lines and ignores pieces.
 *
 * The nine lines of each axis are then fitted with a straight line (position + even spacing). The
 * spacing has to be even to within 2%, and the two axes have to agree on the same square size to
 * within 2%, or the fit is rejected and the caller has to fall back to manual corners. A grid that
 * is not the board's grid is worse than no grid at all.
 */
object GridLines {

    /** Lines of one axis: first line, spacing between lines, and how even that spacing is. */
    data class Axis(val start: Float, val step: Float, val gapCv: Float, val strength: Float)

    data class Fit(
        val quad: BoardQuad,
        val side: Float,
        val gapCvX: Float,
        val gapCvY: Float,
        val squareness: Float,
    )

    data class Result(val fit: Fit?, val reason: String)

    /** Lines this uneven are not a grid. */
    const val MAX_GAP_CV = 0.02f
    /** The two axes disagreeing this much on square size means the fit is wrong. */
    const val MAX_SQUARE_ERROR = 0.02f

    /**
     * Median brightness step across every position of one axis.
     *
     * The median is the point: a grid line steps down every sampled row, a piece edge steps down
     * only where the piece is, so the median keeps the line and drops the piece.
     */
    private fun profile(
        image: LumaImage,
        lo: Int,
        hi: Int,
        otherLo: Int,
        otherHi: Int,
        vertical: Boolean,
        delta: Float,
    ): FloatArray {
        val n = (hi - lo).coerceAtLeast(1)
        val out = FloatArray(n)
        val samples = 40
        val values = FloatArray(samples)
        val otherSpan = (otherHi - otherLo).toFloat()
        for (i in 0 until n) {
            val p = (lo + i).toFloat() + 0.5f
            for (s in 0 until samples) {
                val q = otherLo + otherSpan * (s + 0.5f) / samples
                val a: Float
                val b: Float
                if (vertical) {
                    a = image.atFloat(p + delta, q)
                    b = image.atFloat(p - delta, q)
                } else {
                    a = image.atFloat(q, p + delta)
                    b = image.atFloat(q, p - delta)
                }
                values[s] = abs(a - b)
            }
            out[i] = medianInPlace(values)
        }
        return out
    }

    private fun medianInPlace(values: FloatArray): Float {
        val copy = values.copyOf()
        copy.sort()
        return copy[copy.size / 2]
    }

    /** Human-readable look at what the line finder saw; used by tools/GridDiag.java. */
    fun diagnostics(image: LumaImage, coarse: BoardQuad, margin: Float = 0.22f): String {
        val w = coarse.x1 - coarse.x0
        val h = coarse.y3 - coarse.y0
        val xLo = (coarse.x0 - w * margin).toInt().coerceAtLeast(1)
        val xHi = (coarse.x0 + w * (1f + margin)).toInt().coerceAtMost(image.width - 2)
        val yLo = (coarse.y0 - h * margin).toInt().coerceAtLeast(1)
        val yHi = (coarse.y0 + h * (1f + margin)).toInt().coerceAtMost(image.height - 2)
        val px = profile(image, xLo, xHi, coarse.y0.toInt(), coarse.y3.toInt(), true, max(1.5f, w / 8f * 0.05f))
        val py = profile(image, yLo, yHi, coarse.x0.toInt(), coarse.x1.toInt(), false, max(1.5f, h / 8f * 0.05f))
        val xs = latticeCandidates(px, xLo, w / 8f)
        val ys = latticeCandidates(py, yLo, h / 8f)
        return "  expectedStepX=" + w / 8f + " expectedStepY=" + h / 8f +
            "  candidatesX=" + xs.take(3) + "  candidatesY=" + ys.take(3) + "\n"
    }

    /**
     * [strict] false returns the best-scoring grid even when its lines are not even enough to trust.
     * Only for measurement tools: the app itself must never read a grid it cannot vouch for.
     */
    fun find(image: LumaImage, coarse: BoardQuad, margin: Float = 0.22f, strict: Boolean = true): Result {
        val w = coarse.x1 - coarse.x0
        val h = coarse.y3 - coarse.y0
        if (w < 40f || h < 40f) return Result(null, "board too small")

        val xLo = (coarse.x0 - w * margin).toInt().coerceAtLeast(1)
        val xHi = (coarse.x0 + w * (1f + margin)).toInt().coerceAtMost(image.width - 2)
        val yLo = (coarse.y0 - h * margin).toInt().coerceAtLeast(1)
        val yHi = (coarse.y0 + h * (1f + margin)).toInt().coerceAtMost(image.height - 2)
        if (xHi - xLo < 48 || yHi - yLo < 48) return Result(null, "board runs off the frame")

        val deltaX = max(1.5f, w / 8f * 0.05f)
        val deltaY = max(1.5f, h / 8f * 0.05f)
        val profileX = profile(image, xLo, xHi, coarse.y0.toInt(), coarse.y3.toInt(), vertical = true, delta = deltaX)
        val profileY = profile(image, yLo, yHi, coarse.x0.toInt(), coarse.x1.toInt(), vertical = false, delta = deltaY)

        val xs = latticeCandidates(profileX, xLo, w / 8f)
        val ys = latticeCandidates(profileY, yLo, h / 8f)
        if (xs.isEmpty()) return Result(null, "no vertical grid lines")
        if (ys.isEmpty()) return Result(null, "no horizontal grid lines")

        var best: Fit? = null
        var bestScore = -Float.MAX_VALUE
        var bestReason = "no grid fits the board"
        for (x in xs) {
            for (y in ys) {
                val squareError = abs(x.step - y.step) / max(x.step, y.step)
                if (squareError > MAX_SQUARE_ERROR) continue
                val side = (x.step + y.step) / 2f
                val quad = BoardQuad.square(x.start, y.start, side * 8f)
                if (quad.x0 < 0f || quad.y0 < 0f || quad.x2 > image.width || quad.y2 > image.height) continue
                val evenness = 1f - min(1f, max(x.gapCv, y.gapCv) * 25f)
                val contrast = checkerContrast(image, quad)
                val strength = (x.strength + y.strength) / 2f
                val score = contrast * 1.0f + evenness * 6f + strength * 0.05f
                if (score > bestScore) {
                    bestScore = score
                    best = Fit(quad, side, x.gapCv, y.gapCv, squareError)
                    bestReason = "ok"
                }
            }
        }
        val fit = best ?: return Result(null, bestReason)
        if (strict && (fit.gapCvX > MAX_GAP_CV || fit.gapCvY > MAX_GAP_CV)) {
            return Result(null, "grid lines are uneven")
        }
        return Result(fit, "ok")
    }

    /**
     * How strongly the 64 cells of [quad] alternate between two colours.
     *
     * This is what separates the board from anything else in the frame that happens to have edges
     * (a clock bar, a chat bubble, a toolbar): those are flat, a chessboard alternates.
     */
    fun checkerContrast(image: LumaImage, quad: BoardQuad): Float {
        val stepX = (quad.x1 - quad.x0) / 8f
        val stepY = (quad.y2 - quad.y0) / 8f
        var evenSum = 0f
        var oddSum = 0f
        var evenCount = 0
        var oddCount = 0
        for (row in 0..7) {
            for (col in 0..7) {
                val x0 = (quad.x0 + col * stepX + stepX * 0.25f).toInt()
                val x1 = (quad.x0 + col * stepX + stepX * 0.75f).toInt()
                val y0 = (quad.y0 + row * stepY + stepY * 0.25f).toInt()
                val y1 = (quad.y0 + row * stepY + stepY * 0.75f).toInt()
                val mean = image.boxMean(x0, y0, x1, y1)
                if ((row + col) % 2 == 0) { evenSum += mean; evenCount++ } else { oddSum += mean; oddCount++ }
            }
        }
        if (evenCount == 0 || oddCount == 0) return 0f
        return abs(evenSum / evenCount - oddSum / oddCount)
    }

    /**
     * Finds the nine evenly spaced lines by sweeping start and spacing, then refines them.
     *
     * A board that fills the screen has its outer lines on the image edge, so the search cannot
     * require nine visible peaks. It sweeps every start and spacing near the coarse guess, scores
     * the nine predicted positions against the profile, refines each to sub-pixel, and finally
     * reports how far the refined lines sit from a perfect lattice. That residual is the number the
     * caller uses to decide whether this is really the board's grid.
     */
    private fun lattice(profile: FloatArray, offset: Int, expectedStep: Float): Axis? =
        latticeCandidates(profile, offset, expectedStep, 1).firstOrNull()

    /** The best few lattices of one axis, best first, so the grid can be scored as a whole. */
    fun latticeCandidates(
        profile: FloatArray,
        offset: Int,
        expectedStep: Float,
        limit: Int = 6,
    ): List<Axis> {
        if (profile.size < 24 || expectedStep < 4f) return emptyList()
        var maxValue = 0f
        for (v in profile) if (v > maxValue) maxValue = v
        val sorted = profile.copyOf()
        sorted.sort()
        val median = sorted[sorted.size / 2]
        if (maxValue < 4f) return emptyList()

        // Sweep spacing and phase, keep the strongest few, then refine each. Keeping several is what
        // lets the caller score the whole 8x8 grid instead of trusting one axis on its own.
        val raw = ArrayList<FloatArray>(limit * 4)
        val stepLo = expectedStep * 0.70f
        val stepHi = expectedStep * 1.40f
        var step = stepLo
        while (step <= stepHi) {
            var startPos = 0f
            while (startPos <= step) {
                var score = 0f
                var valid = true
                for (k in 0 until 9) {
                    val p = startPos + k * step
                    if (p < 1f || p > profile.size - 2f) { valid = false; break }
                    score += sample(profile, p)
                }
                if (valid) raw.add(floatArrayOf(score, startPos, step))
                startPos += 0.5f
            }
            step += 0.25f
        }
        if (raw.isEmpty()) return emptyList()
        raw.sortByDescending { it[0] }

        val out = ArrayList<Axis>(limit)
        for (candidate in raw) {
            val seedStart = candidate[1]
            val seedStep = candidate[2]
            if (out.any { abs(it.step - seedStep) < seedStep * 0.05f && abs(it.start - (seedStart + offset)) < seedStep * 0.25f }) continue
            val refined = refineLattice(profile, seedStart, seedStep, median, offset, expectedStep) ?: continue
            out.add(refined)
            if (out.size >= limit) break
        }
        return out
    }

    /** Pulls a seed lattice onto the profile's line centroids and reports how even it is. */
    private fun refineLattice(
        profile: FloatArray,
        seedStart: Float,
        seedStep: Float,
        median: Float,
        offset: Int,
        expectedStep: Float,
    ): Axis? {
        var a = seedStart
        var b = seedStep
        var residuals = DoubleArray(9)
        repeat(4) {
            val positions = FloatArray(9)
            for (k in 0 until 9) positions[k] = centroid(profile, a + k * b, b * 0.30f, median)
            var sumK = 0f; var sumP = 0f; var sumKK = 0f; var sumKP = 0f
            for (k in 0 until 9) { sumK += k; sumP += positions[k]; sumKK += k * k; sumKP += k * positions[k] }
            val denominator = 9f * sumKK - sumK * sumK
            if (denominator == 0f) return null
            b = (9f * sumKP - sumK * sumP) / denominator
            a = (sumP - b * sumK) / 9f
            for (k in 0 until 9) residuals[k] = (positions[k] - (a + k * b)).toDouble()
        }
        if (b < expectedStep * 0.6f || b > expectedStep * 1.5f) return null
        // Median deviation, not the worst one: one line hidden behind a piece must not condemn a
        // grid that is otherwise exactly on the board.
        val sortedResiduals = residuals.sorted()
        val medianResidual = sortedResiduals[sortedResiduals.size / 2].toFloat()
        val cv = abs(medianResidual) / max(1e-3f, b)
        var strength = 0f
        for (k in 0 until 9) strength += sample(profile, a + k * b)
        strength /= 9f
        if (strength < median * 2f) return null
        return Axis(a + offset, b, cv, strength)
    }

    /**
     * Weighted centroid of the profile around [predicted].
     *
     * Weighting by the square of the excess over the profile median keeps the line's own edge and
     * drops the flat floor between lines, which is what makes the position sub-pixel.
     */
    private fun centroid(profile: FloatArray, predicted: Float, radius: Float, floor: Float): Float {
        val lo = (predicted - radius).toInt().coerceAtLeast(0)
        val hi = (predicted + radius).toInt().coerceAtMost(profile.size - 1)
        var weightSum = 0f
        var weighted = 0f
        for (i in lo..hi) {
            val excess = profile[i] - floor
            if (excess <= 0f) continue
            val w = excess * excess
            weightSum += w
            weighted += w * i
        }
        return if (weightSum <= 0f) predicted else weighted / weightSum
    }

    /** Linear interpolation into the profile. */
    private fun sample(profile: FloatArray, position: Float): Float {
        val i = position.toInt()
        if (i < 0 || i >= profile.size - 1) return 0f
        val f = position - i
        return profile[i] * (1f - f) + profile[i + 1] * f
    }

    private fun refine(profile: FloatArray, index: Int): Float {
        if (index <= 0 || index >= profile.size - 1) return index.toFloat()
        val left = profile[index - 1]
        val centre = profile[index]
        val right = profile[index + 1]
        val denominator = left - 2f * centre + right
        if (abs(denominator) < 1e-4f) return index.toFloat()
        val shift = 0.5f * (left - right) / denominator
        return index + shift.coerceIn(-0.5f, 0.5f)
    }
}
