package com.chessvision.ai.core.vision

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Four corners of the board in image coordinates, ordered TL, TR, BR, BL. */
data class BoardQuad(
    val x0: Float, val y0: Float,
    val x1: Float, val y1: Float,
    val x2: Float, val y2: Float,
    val x3: Float, val y3: Float,
) {
    val sideEstimate: Float
        get() = ((distance(x0, y0, x1, y1) + distance(x1, y1, x2, y2)) / 2f)

    fun centerX(): Float = (x0 + x1 + x2 + x3) / 4f
    fun centerY(): Float = (y0 + y1 + y2 + y3) / 4f

    fun toIntArray(): IntArray = intArrayOf(
        x0.toInt(), y0.toInt(), x1.toInt(), y1.toInt(),
        x2.toInt(), y2.toInt(), x3.toInt(), y3.toInt(),
    )

    fun translated(dx: Float, dy: Float): BoardQuad =
        BoardQuad(x0 + dx, y0 + dy, x1 + dx, y1 + dy, x2 + dx, y2 + dy, x3 + dx, y3 + dy)

    companion object {
        fun square(x: Float, y: Float, side: Float): BoardQuad =
            BoardQuad(x, y, x + side, y, x + side, y + side, x, y + side)

        fun distance(ax: Float, ay: Float, bx: Float, by: Float): Float {
            val dx = ax - bx
            val dy = ay - by
            return kotlin.math.sqrt(dx * dx + dy * dy)
        }
    }
}

/** Result of a board search. */
data class BoardDetection(
    val quad: BoardQuad,
    val score: Float,
    val lightCellMean: Float,
    val darkCellMean: Float,
) {
    val cellSizePx: Float get() = quad.sideEstimate / 8f
    val contrast: Float get() = abs(lightCellMean - darkCellMean)
}

/**
 * Finds an 8x8 chessboard in a screen frame.
 *
 * The board is never assumed to be at a fixed position or size: the detector sweeps candidate
 * squares across the frame, scores each one by how well its 64 cells form a two-colour
 * checkerboard, then refines the winning square edge by edge so small perspective skew and
 * off-by-a-few-pixel edges do not corrupt the cell sampling.
 */
object BoardDetector {

    private const val WORK_MAX_SIDE = 900

    fun detect(image: LumaImage): BoardDetection? {
        val factor = max(1, max(image.width, image.height) / WORK_MAX_SIDE)
        val work = image.downscale(factor)
        val coarse = coarseSearch(work) ?: return null

        // Scale the coarse hit back to full resolution.
        var quad = BoardQuad.square(
            coarse.quad.x0 * factor,
            coarse.quad.y0 * factor,
            coarse.quad.sideEstimate * factor,
        )
        quad = refine(image, quad)
        // A checkerboard repeats every cell, so the coarse score cannot tell the board from the same
        // board shifted by whole cells. What does not repeat is what lies just OUTSIDE the board: at
        // the true border that strip is page background, flat; one cell in, the same strip is the
        // board's own alternating squares. The phase is chosen on that flatness.
        quad = disambiguate(image, quad)
        // Sub-cell edge refinement after the phase is settled: the phase search moves in whole
        // cells, so the edges still need snapping onto the board's own lines.
        quad = refine(image, quad)
        val (light, dark) = cellColours(image, quad)
        if (abs(light - dark) < 12f) return null
        return BoardDetection(quad, coarse.score, light, dark)
    }

    private fun coarseSearch(image: LumaImage): BoardDetection? {
        val minSide = min(image.width, image.height)
        if (minSide < 40) return null
        val integral = IntegralImage.of(image)

        var bestScore = 0f
        var bestQuad: BoardQuad? = null
        var bestLight = 0f
        var bestDark = 0f

        val sizes = ArrayList<Float>()
        // Small boards are common: a 272 px board on a 1080 px wide screen is 25% of the short
        // edge, and a board drawn inside a chat bubble can be smaller still.
        var candidate = minSide * 0.12f
        while (candidate < minSide) {
            sizes.add(candidate)
            candidate *= 1.08f
        }
        // The board is often exactly as wide as the shortest screen edge, so the full size is a
        // candidate in its own right rather than something the geometric ramp might skip past.
        sizes.add(minSide.toFloat())

        for (side in sizes) {
            val step = max(2f, side / 14f)
            var y = 0f
            while (y + side <= image.height) {
                var x = 0f
                while (x + side <= image.width) {
                    val cell = side / 8f
                    if (cell >= 3f) {
                        val scored = scoreSquare(integral, x, y, side)
                        if (scored != null && scored.first > bestScore) {
                            bestScore = scored.first
                            bestQuad = BoardQuad.square(x, y, side)
                            bestLight = scored.second
                            bestDark = scored.third
                        }
                    }
                    x += step
                }
                y += step
            }
        }
        val quad = bestQuad ?: return null
        if (bestScore < 0.30f) return null
        return BoardDetection(quad, bestScore, bestLight, bestDark)
    }

    /**
     * Scores a candidate square: two-colour separation of the 64 cell means, how cleanly the
     * cells split into those two colours, and whether neighbouring cells actually alternate.
     * Returns (score, lightMean, darkMean).
     */
    private fun scoreSquare(
        integral: IntegralImage,
        x: Float,
        y: Float,
        side: Float,
    ): Triple<Float, Float, Float>? {
        val cell = side / 8f
        val means = FloatArray(64)
        var minMean = Float.MAX_VALUE
        var maxMean = -Float.MAX_VALUE
        val inset = cell * 0.22f
        for (rank in 0..7) {
            for (file in 0..7) {
                val cx0 = (x + file * cell + inset).toInt()
                val cy0 = (y + rank * cell + inset).toInt()
                val cx1 = (x + (file + 1) * cell - inset).toInt()
                val cy1 = (y + (rank + 1) * cell - inset).toInt()
                val m = integral.mean(cx0, cy0, max(cx1, cx0 + 1), max(cy1, cy0 + 1))
                means[rank * 8 + file] = m
                if (m < minMean) minMean = m
                if (m > maxMean) maxMean = m
            }
        }
        val contrast = maxMean - minMean
        if (contrast < 10f) return null

        // Split at the midpoint, then refine each class to its own mean (two 1-D k-means steps).
        var lightSum = 0f; var lightCount = 0
        var darkSum = 0f; var darkCount = 0
        var threshold = (minMean + maxMean) / 2f
        repeat(3) {
            lightSum = 0f; lightCount = 0; darkSum = 0f; darkCount = 0
            for (m in means) {
                if (m >= threshold) { lightSum += m; lightCount++ } else { darkSum += m; darkCount++ }
            }
            if (lightCount == 0 || darkCount == 0) return null
            val lightMean = lightSum / lightCount
            val darkMean = darkSum / darkCount
            threshold = (lightMean + darkMean) / 2f
        }
        val lightMean = lightSum / lightCount
        val darkMean = darkSum / darkCount
        val separation = lightMean - darkMean
        if (separation < 10f) return null

        // Tightness: how close each cell is to its class mean.
        var spread = 0f
        for (m in means) {
            val d = if (m >= threshold) m - lightMean else m - darkMean
            spread += abs(d)
        }
        spread /= 64f
        val tightness = (1f - (spread / (separation + 1e-3f))).coerceIn(0f, 1f)

        // Alternation: neighbours must be in different classes, diagonal neighbours in the same.
        var alternateHits = 0
        var alternateTotal = 0
        for (rank in 0..7) {
            for (file in 0..7) {
                val m = means[rank * 8 + file] >= threshold
                if (file < 7) {
                    val n = means[rank * 8 + file + 1] >= threshold
                    alternateTotal++
                    if (n != m) alternateHits++
                }
                if (rank < 7) {
                    val n = means[(rank + 1) * 8 + file] >= threshold
                    alternateTotal++
                    if (n != m) alternateHits++
                }
            }
        }
        val alternation = if (alternateTotal > 0) alternateHits.toFloat() / alternateTotal else 0f

        val contrastScore = (separation / 90f).coerceAtMost(1f)
        val score = 0.40f * alternation + 0.30f * tightness + 0.30f * contrastScore
        return Triple(score, lightMean, darkMean)
    }

    /**
     * Refines each of the four edges independently by looking for the strongest luma gradient
     * along that line, which tolerates a board that is not perfectly square on screen.
     */
    private fun refine(image: LumaImage, quad: BoardQuad): BoardQuad {
        val cell = quad.sideEstimate / 8f
        val search = max(2, (cell * 0.45f).toInt())

        fun bestOffset(points: FloatArray, dirX: Float, dirY: Float): Float {
            // points = x0,y0,x1,y1 endpoints of the edge
            var best = 0f
            var bestScore = -1f
            for (offset in -search..search) {
                var acc = 0f
                var count = 0
                val steps = 24
                for (i in 0..steps) {
                    val t = i.toFloat() / steps
                    val px = points[0] + (points[2] - points[0]) * t + dirX * offset
                    val py = points[1] + (points[3] - points[1]) * t + dirY * offset
                    val inner = image.atFloat(px + dirX * 1.5f, py + dirY * 1.5f)
                    val outer = image.atFloat(px - dirX * 1.5f, py - dirY * 1.5f)
                    acc += abs(inner - outer)
                    count++
                }
                val score = if (count > 0) acc / count else 0f
                if (score > bestScore) { bestScore = score; best = offset.toFloat() }
            }
            return best
        }

        val top = bestOffset(floatArrayOf(quad.x0, quad.y0, quad.x1, quad.y1), 0f, 1f)
        val bottom = bestOffset(floatArrayOf(quad.x3, quad.y3, quad.x2, quad.y2), 0f, 1f)
        val left = bestOffset(floatArrayOf(quad.x0, quad.y0, quad.x3, quad.y3), 1f, 0f)
        val right = bestOffset(floatArrayOf(quad.x1, quad.y1, quad.x2, quad.y2), 1f, 0f)

        // Guard against a runaway refinement (e.g. snapping onto a nearby UI edge).
        val limit = cell * 0.5f
        val dt = top.coerceIn(-limit, limit)
        val db = bottom.coerceIn(-limit, limit)
        val dl = left.coerceIn(-limit, limit)
        val dr = right.coerceIn(-limit, limit)

        return BoardQuad(
            quad.x0 + dl, quad.y0 + dt,
            quad.x1 + dr, quad.y1 + dt,
            quad.x2 + dr, quad.y2 + db,
            quad.x3 + dl, quad.y3 + db,
        )
    }

    /**
     * Chooses the cell phase: which of the equally valid shifted squares is the board.
     *
     * Scored by how flat the strip just outside each border is. A strip of page background is flat;
     * a strip one cell inside the board alternates between two square colours and is not.
     */
    private fun disambiguate(image: LumaImage, quad: BoardQuad): BoardQuad {
        val cell = quad.sideEstimate / 8f
        if (cell < 4f) return quad
        var best = quad
        var bestScore = -Float.MAX_VALUE
        // The coarse score ties across whole cells, so the hit can be several cells off; the window
        // has to cover that or the true phase is never even considered.
        for (iy in -4..4) {
            for (ix in -4..4) {
                if (ix == 0 && iy == 0) continue
                val candidate = quad.translated(ix * cell, iy * cell)
                if (candidate.x0 - cell < 1f || candidate.y0 - cell < 1f ||
                    candidate.x2 + cell >= image.width - 1 || candidate.y2 + cell >= image.height - 1
                ) continue
                // The board's own cells are two alternating colours just inside the border, and
                // page background is flat just outside it. A candidate that sits outside the board
                // is flat on both sides, so flatness alone would drift away from the board; the
                // inside term pulls it back onto the board's own squares.
                val inside = edgeRoughness(image, candidate, cell, inward = true)
                val outside = edgeRoughness(image, candidate, cell, inward = false)
                val score = inside - outside
                if (score > bestScore) {
                    bestScore = score
                    best = candidate
                }
            }
        }
        return best
    }

    /** Mean absolute deviation of the strip just outside the four borders. */
    private fun edgeRoughness(image: LumaImage, quad: BoardQuad, cell: Float, inward: Boolean): Float {
        val sign = if (inward) 1f else -1f
        val offset = cell * 0.45f
        var total = 0f
        var count = 0
        val samples = 20
        fun edge(ax: Float, ay: Float, bx: Float, by: Float, nx: Float, ny: Float) {
            val values = FloatArray(samples + 1)
            for (i in 0..samples) {
                val t = i.toFloat() / samples
                values[i] = image.atFloat(
                    ax + (bx - ax) * t - nx * offset * sign,
                    ay + (by - ay) * t - ny * offset * sign,
                )
            }
            var mean = 0f
            for (v in values) mean += v
            mean /= values.size
            for (v in values) {
                total += abs(v - mean)
                count++
            }
        }
        edge(quad.x0, quad.y0, quad.x1, quad.y1, 0f, -1f)
        edge(quad.x3, quad.y3, quad.x2, quad.y2, 0f, 1f)
        edge(quad.x0, quad.y0, quad.x3, quad.y3, -1f, 0f)
        edge(quad.x1, quad.y1, quad.x2, quad.y2, 1f, 0f)
        return if (count > 0) total / count else Float.MAX_VALUE
    }

    /** Mean luma of the light and dark squares, used later as the "empty cell" reference. */
    fun cellColours(image: LumaImage, quad: BoardQuad): Pair<Float, Float> {
        val sampler = QuadSampler(quad)
        var lightSum = 0f; var lightCount = 0
        var darkSum = 0f; var darkCount = 0
        for (rank in 0..7) {
            for (file in 0..7) {
                val (cx, cy) = sampler.point((file + 0.5f) / 8f, (rank + 0.5f) / 8f)
                val m = image.atFloat(cx, cy)
                if ((file + rank) % 2 == 0) { darkSum += m; darkCount++ } else { lightSum += m; lightCount++ }
            }
        }
        val light = if (lightCount > 0) lightSum / lightCount else 0f
        val dark = if (darkCount > 0) darkSum / darkCount else 0f
        return if (light >= dark) light to dark else dark to light
    }
}

/**
 * Maps board-normalised coordinates (u,v in 0..1, u to the right, v downward from the top-left
 * corner of the board) onto image pixels through a projective transform.
 */
class QuadSampler(private val quad: BoardQuad) {
    private val h = homography(quad)

    fun point(u: Float, v: Float): Pair<Float, Float> {
        val w = h[6] * u + h[7] * v + 1f
        val x = (h[0] * u + h[1] * v + h[2]) / w
        val y = (h[3] * u + h[4] * v + h[5]) / w
        return x to y
    }

    companion object {
        /** Homography from the unit square to the quad. */
        private fun homography(q: BoardQuad): FloatArray {
            val x0 = q.x0; val y0 = q.y0
            val x1 = q.x1; val y1 = q.y1
            val x2 = q.x2; val y2 = q.y2
            val x3 = q.x3; val y3 = q.y3
            val dx1 = x1 - x2
            val dx2 = x3 - x2
            val dx3 = x0 - x1 + x2 - x3
            val dy1 = y1 - y2
            val dy2 = y3 - y2
            val dy3 = y0 - y1 + y2 - y3
            val den = dx1 * dy2 - dx2 * dy1
            val g = if (abs(den) < 1e-6f) 0f else (dx3 * dy2 - dx2 * dy3) / den
            val hh = if (abs(den) < 1e-6f) 0f else (dx1 * dy3 - dx3 * dy1) / den
            return floatArrayOf(
                x1 - x0 + g * x1, x3 - x0 + hh * x3, x0,
                y1 - y0 + g * y1, y3 - y0 + hh * y3, y0,
                g, hh,
            )
        }
    }
}
