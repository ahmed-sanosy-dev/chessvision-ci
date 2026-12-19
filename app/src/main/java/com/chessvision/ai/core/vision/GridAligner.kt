package com.chessvision.ai.core.vision

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Snaps a detected board rectangle onto the board's own grid lines.
 *
 * A detected rectangle can be a few percent off, or it can include a margin the app draws around
 * the board (coordinates, a frame, a shadow). Dividing such a rectangle into eight equal parts
 * shifts every cell, and by the far side of the board the samples land on the wrong square. So the
 * rectangle is treated as a starting guess: the four edges are moved and stretched until the nine
 * internal grid lines sit where the image actually has strong edges.
 */
object GridAligner {

    data class Rect(val x: Float, val y: Float, val w: Float, val h: Float) {
        fun toQuad(): BoardQuad = BoardQuad(x, y, x + w, y, x + w, y + h, x, y + h)
    }

    /** The grid, plus whether it is trustworthy. */
    data class AlignResult(
        val quad: BoardQuad,
        val ok: Boolean,
        val reason: String,
        val gapCv: Float = 0f,
        val squareness: Float = 0f,
    )

    /**
     * Finds the board's grid lines and builds the grid from them.
     *
     * When the lines are not found, or do not form an even, square grid, the result is not
     * trustworthy and [AlignResult.ok] is false: the caller must ask for manual corners instead of
     * reading a grid that is not the board's.
     */
    fun alignDetailed(image: LumaImage, quad: BoardQuad, strict: Boolean = true): AlignResult {
        val found = GridLines.find(image, quad, strict = strict)
        val fit = found.fit ?: return AlignResult(quad, false, found.reason)
        return AlignResult(fit.quad, true, "ok", kotlin.math.max(fit.gapCvX, fit.gapCvY), fit.squareness)
    }

    fun align(image: LumaImage, quad: BoardQuad): BoardQuad = alignDetailed(image, quad).quad

    private fun legacyAlign(image: LumaImage, quad: BoardQuad): BoardQuad {
        var rect = Rect(quad.x0, quad.y0, quad.x1 - quad.x0, quad.y3 - quad.y0)
        var best = lineEnergy(image, rect)

        // Step 1: shift. Step 2: resize. Repeat once, which is enough for the offsets we see.
        repeat(2) {
            val shifted = searchShift(image, rect, best)
            rect = shifted.first
            best = shifted.second
            val resized = searchResize(image, rect, best)
            rect = resized.first
            best = resized.second
        }
        return rect.toQuad()
    }

    private fun searchShift(image: LumaImage, rect: Rect, startScore: Float): Pair<Rect, Float> {
        val step = max(1f, min(rect.w, rect.h) / 8f / 10f)
        var best = rect
        var bestScore = startScore
        for (dy in -8..8) {
            for (dx in -8..8) {
                if (dx == 0 && dy == 0) continue
                val candidate = rect.copy(x = rect.x + dx * step, y = rect.y + dy * step)
                val score = lineEnergy(image, candidate)
                if (score > bestScore) {
                    bestScore = score
                    best = candidate
                }
            }
        }
        return best to bestScore
    }

    private fun searchResize(image: LumaImage, rect: Rect, startScore: Float): Pair<Rect, Float> {
        var best = rect
        var bestScore = startScore
        for (i in -6..6) {
            for (j in -6..6) {
                if (i == 0 && j == 0) continue
                val w = rect.w * (1f + i * 0.01f)
                val h = rect.h * (1f + j * 0.01f)
                val candidate = rect.copy(
                    x = rect.x + (rect.w - w) / 2f,
                    y = rect.y + (rect.h - h) / 2f,
                    w = w,
                    h = h,
                )
                val score = lineEnergy(image, candidate)
                if (score > bestScore) {
                    bestScore = score
                    best = candidate
                }
            }
        }
        return best to bestScore
    }

    /** Mean luma step across the nine vertical and nine horizontal grid lines. */
    fun lineEnergy(image: LumaImage, rect: Rect): Float {
        var total = 0f
        var count = 0
        val delta = max(1.5f, min(rect.w, rect.h) / 8f * 0.16f)
        val samples = 18
        for (k in 0..8) {
            val x = rect.x + rect.w * k / 8f
            for (s in 0 until samples) {
                val y = rect.y + rect.h * (s + 0.5f) / samples
                total += abs(image.atFloat(x + delta, y) - image.atFloat(x - delta, y))
                count++
            }
            val y = rect.y + rect.h * k / 8f
            for (s in 0 until samples) {
                val x = rect.x + rect.w * (s + 0.5f) / samples
                total += abs(image.atFloat(x, y + delta) - image.atFloat(x, y - delta))
                count++
            }
        }
        return if (count > 0) total / count else 0f
    }
}
