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

    /** Weight of the quad's own border in the refinement score; the cell score is 0..1. */
    private const val BORDER_WEIGHT = 0.6f

    /** A luma step of this size across the border counts as a full border (typical board/background edge). */
    private const val BORDER_REFERENCE = 40f

    /** How much a candidate's share of the frame counts when choosing between refined candidates. */
    private const val SIZE_WEIGHT = 0.25f

    /** How many per-size candidates are refined; the scan keeps one per size, this bounds the work. */
    private const val MAX_CANDIDATES = 10


    /** Weight of the weakest of the nine grid lines when a grid fit is scored; see [lockAxis]. */
    private const val WEAK_LINE_WEIGHT = 0.8f

    private const val WORK_MAX_SIDE = 900

    fun detect(image: LumaImage): BoardDetection? {
        // A board that fills the frame has no page around it, so the coarse pass has no border step to score
        // and it prefers a small window inside the board instead (measured: a 475x474 crop of a real board came
        // back "NO DETECTION" while the same board inside its screenshot read 64/64). A near-square frame whose
        // whole area passes the board check is that board.
        fillFrameBoard(image)?.let { return it }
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
        // The coarse window can be a cell or two short of the board, because pieces sitting on the
        // squares lower a score built from the 64 cell means (measured on a real phone frame: 394 px
        // guessed for a 485 px board). Edge walking cannot repair a 20% size error. So the grid is
        // placed from the grid lines themselves, which pieces do not break.
        quad = gridLock(image, quad) ?: quad
        // A grid line set repeats every cell, so neither the coarse score nor the line fit can tell the
        // board from the same board shifted by whole cells; the fit settles spacing, the phase is left
        // to the border. What does not repeat is what lies just OUTSIDE the board: at the true border
        // that strip is page background, flat; one cell in, the same strip is the board's own
        // alternating squares. The phase is chosen on that flatness.
        quad = disambiguate(image, quad)
        // Fitting the nine line positions together (offset and spacing by least squares) gets the
        // edges to sub-pixel: moving each edge on its own is thrown off by pieces on the outer lines.
        quad = fitGrid(image, quad) ?: quad
        val (light, dark) = cellColours(image, quad)
        if (abs(light - dark) < 12f) return null
        return BoardDetection(quad, coarse.score, light, dark)
    }

    /**
     * The whole image as the board, when the frame is near-square and every cell of it alternates.
     *
     * Guarded hard: the aspect ratio has to be close to square and the parity has to hold on 90% of the cells,
     * so a screenshot with any furniture around the board falls through to the normal search.
     */
    private fun fillFrameBoard(image: LumaImage): BoardDetection? {
        val aspect = image.width.toFloat() / image.height.toFloat()
        if (aspect < 0.88f || aspect > 1.14f) return null
        val inset = 0.5f
        val quad = BoardQuad(
            inset, inset,
            image.width - inset, inset,
            image.width - inset, image.height - inset,
            inset, image.height - inset,
        )
        val check = checkBoard(image, quad)
        if (!check.ok || check.consistency < 0.90f) return null
        val (light, dark) = cellColours(image, quad)
        if (abs(light - dark) < 12f) return null
        return BoardDetection(quad, 1f, light, dark)
    }

    private fun coarseSearch(image: LumaImage): BoardDetection? {
        val minSide = min(image.width, image.height)
        if (minSide < 40) return null
        val integral = IntegralImage.of(image)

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

        // Keep the best candidate at each size, not only the single best overall. Measured on a real phone
        // frame: a 74 px patch of the app's own buttons scored 0.72, while the 485 px board scored lower
        // because its pieces break the cell alternation. Taking only the global best threw the board away
        // before anything refined it.
        val perSize = ArrayList<Cand>()
        for (side in sizes) {
            val step = max(2f, side / 14f)
            var bestHere: Cand? = null
            var y = 0f
            while (y + side <= image.height) {
                var x = 0f
                while (x + side <= image.width) {
                    if (side / 8f >= 3f) {
                        val scored = scoreSquare(integral, x, y, side)
                        if (scored != null && scored.second - scored.third >= 12f &&
                            (bestHere == null || scored.first > bestHere.score)
                        ) {
                            bestHere = Cand(scored.first, BoardQuad.square(x, y, side), scored.second, scored.third)
                        }
                    }
                    x += step
                }
                y += step
            }
            if (bestHere != null) perSize.add(bestHere)
        }
        if (perSize.isEmpty()) return null

        // Each shortlisted candidate is walked to its local best, then judged with the quad's own border and
        // a size prior: a board that fills a large part of the frame beats a small patch that happens to
        // alternate, which is what a screen's own buttons and rows do.
        var best: BoardDetection? = null
        var bestTotal = -1f
        for (c in perSize.sortedByDescending { it.score }.take(MAX_CANDIDATES)) {
            val refined = refine(integral, image, c)
            val border = boundaryStep(integral, refined.quad.x0, refined.quad.y0, refined.quad.sideEstimate)
            val total = refined.score + BORDER_WEIGHT * border + SIZE_WEIGHT * (refined.quad.sideEstimate / minSide)
            if (Tuning.flag("cv.debug")) {
                System.err.println("DBGDET cand side=" + c.quad.sideEstimate + " at " + c.quad.x0 + "," + c.quad.y0 +
                    " -> refined " + refined.quad.x0 + "," + refined.quad.y0 + " side=" + refined.quad.sideEstimate +
                    " cell=" + refined.score + " border=" + border + " total=" + total)
            }
            if (refined.score >= 0.30f && total > bestTotal) {
                bestTotal = total
                best = BoardDetection(refined.quad, total, refined.light, refined.dark)
            }
        }
        return best
    }

    /**
     * Settles a quad the user placed by hand onto the board's own grid.
     *
     * A finger lands wherever it lands: measured on a real phone frame, taps displaced by 10-20 px still read
     * 64/64 with the reader's own alignment, but two of nine displacements did not. The same objective the
     * automatic search uses (cell score plus the quad's own border) walks the hand-placed quad to the board's
     * lines, so the corners that get saved are the board's, not the finger's.
     */
    fun refineFrom(image: LumaImage, quad: BoardQuad): BoardQuad {
        val integral = IntegralImage.of(image)
        val scored = scoreSquare(integral, quad.x0, quad.y0, quad.sideEstimate)
            ?: return quad
        return refine(integral, image, Cand(scored.first, quad, scored.second, scored.third)).quad
    }

    private class Cand(val score: Float, val quad: BoardQuad, val light: Float, val dark: Float)

    private class Refined(val quad: BoardQuad, val score: Float, val light: Float, val dark: Float)

    /**
     * Walks a coarse candidate to its local best, halving the step each pass.
     *
     * The objective is the cell score plus the quad's own border, not the cell score alone: a checkerboard
     * repeats every cell, so the cell score alone is flat across a one-cell shift and the climb stops on
     * whichever phase it started from (measured: the 485 px board on a real phone frame settled at
     * (62.6, 179.3), 0.6 of a cell away from its true (45, 218)).
     */
    private fun refine(integral: IntegralImage, image: LumaImage, start: Cand): Refined {
        var quad = start.quad
        var score = start.score + BORDER_WEIGHT * boundaryStep(integral, start.quad.x0, start.quad.y0, start.quad.sideEstimate)
        var light = start.light
        var dark = start.dark
        var step = max(1f, start.quad.sideEstimate / 16f)
        while (step >= 0.5f) {
            var improved = true
            while (improved) {
                improved = false
                for (dx in floatArrayOf(-step, 0f, step)) {
                    for (dy in floatArrayOf(-step, 0f, step)) {
                        for (ds in floatArrayOf(-step, 0f, step)) {
                            if (dx == 0f && dy == 0f && ds == 0f) continue
                            val nx = quad.x0 + dx
                            val ny = quad.y0 + dy
                            val ns = quad.sideEstimate + ds
                            if (nx < 0f || ny < 0f || nx + ns > image.width || ny + ns > image.height) continue
                            if (ns / 8f < 3f) continue
                            val scored = scoreSquare(integral, nx, ny, ns) ?: continue
                            val objective = scored.first + BORDER_WEIGHT * boundaryStep(integral, nx, ny, ns)
                            if (objective > score + 1e-4f) {
                                score = objective
                                quad = BoardQuad.square(nx, ny, ns)
                                light = scored.second
                                dark = scored.third
                                improved = true
                            }
                        }
                    }
                }
            }
            step /= 2f
        }
        val cellScore = score - BORDER_WEIGHT * boundaryStep(integral, quad.x0, quad.y0, quad.sideEstimate)
        return Refined(quad, cellScore, light, dark)
    }

    /**
     * How strongly the quad's own border separates it from what is around it, 0..1.
     *
     * A board's edge is a real step: its squares on one side, the app's background on the other. A quad
     * shifted by a whole cell has the same 64 cells (the checkerboard repeats) but its border runs through
     * the middle of the board, where the alternating squares average out to the same value on both sides.
     */
    private fun boundaryStep(integral: IntegralImage, x: Float, y: Float, side: Float): Float {
        val band = max(1, (side * 0.02f).toInt())
        val x0 = x.toInt()
        val y0 = y.toInt()
        val x1 = (x + side).toInt()
        val y1 = (y + side).toInt()
        fun bandMean(bx0: Int, by0: Int, bx1: Int, by1: Int): Float =
            if (bx1 <= bx0 || by1 <= by0 || bx0 < 0 || by0 < 0 ||
                bx1 > integral.width || by1 > integral.height
            ) Float.NaN else integral.mean(bx0, by0, bx1, by1)
        val pairs = arrayOf(
            bandMean(x0, y0, x1, y0 + band) to bandMean(x0, y0 - band, x1, y0),
            bandMean(x0, y1 - band, x1, y1) to bandMean(x0, y1, x1, y1 + band),
            bandMean(x0, y0, x0 + band, y1) to bandMean(x0 - band, y0, x0, y1),
            bandMean(x1 - band, y0, x1, y1) to bandMean(x1, y0, x1 + band, y1),
        )
        var sum = 0f
        var count = 0
        for ((inside, outside) in pairs) {
            if (inside.isNaN() || outside.isNaN()) continue
            sum += abs(inside - outside)
            count++
        }
        if (count == 0) return 0f
        return ((sum / count) / BORDER_REFERENCE).coerceIn(0f, 1f)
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
                // Tie-break on the board's own outer border: it is a real edge between board and
                // page, while a line one cell inside is just two squares meeting. Measured with the
                // roughness term alone, 27% of frames still landed a whole cell off.
                val border = borderContrast(image, candidate, cell)
                val score = (inside - outside) + border * 0.6f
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

    /**
     * Fits the nine grid lines of each axis together and rebuilds the quad from the fit.
     *
     * Each line is located by the peak of the gradient profile within +/-0.45 cell of where the
     * current grid says it should be, interpolated parabolically. The nine positions are then fitted
     * as `offset + k * spacing` by least squares, dropping the worst outlier once (a piece or a
     * highlight sitting on a line). The spacing falls out of the fit, so the board's size stops
     * depending on the coarse search's size step.
     */
    private fun fitGrid(image: LumaImage, quad: BoardQuad): BoardQuad? {
        val cell = quad.sideEstimate / 8f
        if (cell < 4f) return null
        val fx = fitAxis(image, quad, vertical = true) ?: return null
        val fy = fitAxis(image, quad, vertical = false) ?: return null
        val (ax, bx) = fx
        val (ay, by) = fy
        if (bx < cell * 0.6f || bx > cell * 1.6f) return null
        if (by < cell * 0.6f || by > cell * 1.6f) return null
        val x0 = ax
        val y0 = ay
        val x1 = ax + 8 * bx
        val y1 = ay + 8 * by
        if (x0 < -1f || y0 < -1f || x1 > image.width + 1f || y1 > image.height + 1f) return null
        return BoardQuad(x0, y0, x1, y0, x1, y1, x0, y1)
    }

    /** (offset, spacing) of the nine lines on one axis, or null when the fit is not sane. */
    private fun fitAxis(image: LumaImage, quad: BoardQuad, vertical: Boolean): Pair<Float, Float>? {
        val cell = quad.sideEstimate / 8f
        val origin = if (vertical) quad.x0 else quad.y0
        val end = if (vertical) quad.x2 else quad.y2
        val bandFrom = if (vertical) (quad.y0 + cell * 0.2f).toInt() else (quad.x0 + cell * 0.2f).toInt()
        val bandTo = if (vertical) (quad.y3 - cell * 0.2f).toInt() else (quad.x1 - cell * 0.2f).toInt()
        if (bandTo - bandFrom < 4) return null

        fun energy(at: Int): Float {
            var acc = 0f
            var n = 0
            for (t in bandFrom..bandTo) {
                val a = if (vertical) image.at(at + 1, t) else image.at(t, at + 1)
                val b = if (vertical) image.at(at - 1, t) else image.at(t, at - 1)
                acc += abs(a - b)
                n++
            }
            return if (n > 0) acc / n else 0f
        }

        val spacing = (end - origin) / 8f
        if (spacing < 2f) return null
        val window = max(2, (spacing * 0.45f).toInt())
        val positions = FloatArray(9)
        for (k in 0..8) {
            val expected = origin + k * spacing
            val from = (expected - window).toInt().coerceAtLeast(1)
            val to = (expected + window).toInt().coerceAtMost((if (vertical) image.width else image.height) - 2)
            var bestIndex = expected.toInt()
            var bestScore = -1f
            for (i in from..to) {
                val e = energy(i)
                if (e > bestScore) { bestScore = e; bestIndex = i }
            }
            if (bestScore <= 0f) return null
            val l = energy(bestIndex - 1)
            val r = energy(bestIndex + 1)
            val denom = l - 2 * bestScore + r
            val delta = if (abs(denom) < 1e-3f) 0f else 0.5f * (l - r) / denom
            positions[k] = bestIndex + delta.coerceIn(-0.5f, 0.5f)
        }

        fun leastSquares(values: FloatArray, indices: List<Int>): Pair<Float, Float> {
            val n = indices.size.toFloat()
            var sumK = 0f; var sumP = 0f; var sumKK = 0f; var sumKP = 0f
            for (i in indices) {
                val k = i.toFloat()
                sumK += k; sumP += values[i]; sumKK += k * k; sumKP += k * values[i]
            }
            val denom = n * sumKK - sumK * sumK
            if (abs(denom) < 1e-4f) return values[0] to ((values[8] - values[0]) / 8f)
            val b = (n * sumKP - sumK * sumP) / denom
            val a = (sumP - b * sumK) / n
            return a to b
        }

        var indices = (0..8).toList()
        var fit = leastSquares(positions, indices)
        var worst = -1
        var worstResidual = 0f
        for (i in 0..8) {
            val predicted = fit.first + fit.second * i
            val residual = abs(positions[i] - predicted)
            if (residual > worstResidual) { worstResidual = residual; worst = i }
        }
        if (worst != -1 && worstResidual > spacing * 0.25f && indices.size > 5) {
            indices = indices.filter { it != worst }
            fit = leastSquares(positions, indices)
        }
        return fit
    }

    /** Mean luma step across the four outer borders, sampled a quarter cell either side. */
    private fun borderContrast(image: LumaImage, quad: BoardQuad, cell: Float): Float {
        val offset = cell * 0.25f
        var total = 0f
        var count = 0
        val samples = 16
        fun edge(ax: Float, ay: Float, bx: Float, by: Float, nx: Float, ny: Float) {
            for (i in 0..samples) {
                val t = i.toFloat() / samples
                val px = ax + (bx - ax) * t
                val py = ay + (by - ay) * t
                total += abs(
                    image.atFloat(px + nx * offset, py + ny * offset) -
                        image.atFloat(px - nx * offset, py - ny * offset)
                )
                count++
            }
        }
        edge(quad.x0, quad.y0, quad.x1, quad.y1, 0f, 1f)
        edge(quad.x3, quad.y3, quad.x2, quad.y2, 0f, 1f)
        edge(quad.x0, quad.y0, quad.x3, quad.y3, 1f, 0f)
        edge(quad.x1, quad.y1, quad.x2, quad.y2, 1f, 0f)
        return if (count > 0) total / count else 0f
    }

    /** Mean luma of the light and dark squares, used later as the "empty cell" reference. */

    /**
     * Whether a region really is a chessboard, checked before anything is published for it.
     *
     * A saved quad is only a rectangle. If the board moves, the app changes, or the capture size
     * changes, that rectangle still gets read and a FEN comes out of whatever is inside it - the
     * report has the app publishing `r1R3R1/7R/p7/...` for its own screen. This check is what makes
     * "board not visible" an honest answer instead of a random position: a board has two alternating
     * square colours across an even grid, and a rectangle that does not has no business being read.
     *
     * Sampled near each cell's corners, not its centre, because a piece covers the middle.
     */
    data class BoardCheck(val ok: Boolean, val contrast: Float, val consistency: Float, val reason: String)

    /**
     * Places the board's own 8x8 grid from the grid lines, and returns null when no fit is plausible.
     *
     * Every internal grid line runs the board's full height or width and is a colour boundary along
     * that whole run, so its edge energy stays high even where pieces cover part of it. Pieces add
     * edges of their own, but at positions that do not line up across the board, and the band average
     * dilutes them. Scoring all nine lines at once over offset and spacing therefore recovers both the
     * phase and the size, which the cell-mean coarse score cannot.
     */
    private fun gridLock(image: LumaImage, quad: BoardQuad): BoardQuad? {
        val guess = quad.sideEstimate / 8f
        if (guess < 5f) return null
        val x = lockAxis(image, quad, vertical = true, guess = guess) ?: return null
        val y = lockAxis(image, quad, vertical = false, guess = guess) ?: return null
        val (x0, cellX) = x
        val (y0, cellY) = y
        if (cellX < guess * 0.78f || cellX > guess * 1.28f) return null
        if (cellY < guess * 0.78f || cellY > guess * 1.28f) return null
        val x1 = x0 + 8 * cellX
        val y1 = y0 + 8 * cellY
        // A board can fill the frame: a screenshot cropped to the board, or a fullscreen chess app whose board
        // runs edge to edge. Rejecting anything within a pixel of the border left those frames with no board at
        // all (measured: a 475x474 crop of a real board, "NO DETECTION"). The samplers clamp at the edge, so a
        // grid that reaches it is readable; what must not happen is a grid that runs off it.
        if (x0 < -1f || y0 < -1f || x1 > image.width + 1f || y1 > image.height + 1f) return null
        return BoardQuad(x0, y0, x1, y0, x1, y1, x0, y1)
    }

    /**
     * (origin, spacing) of the nine lines on one axis, chosen so that every line is an edge.
     *
     * The objective is the mean line energy plus a weight on the weakest line: a fit that nails eight
     * lines and misses one is a fit half a cell off somewhere, and the mean alone would still like it.
     */
    private fun lockAxis(image: LumaImage, quad: BoardQuad, vertical: Boolean, guess: Float): Pair<Float, Float>? {
        val cross0 = if (vertical) quad.y0 else quad.x0
        val cross1 = if (vertical) quad.y3 else quad.x1
        val span = (if (vertical) image.width else image.height)
        val guessOrigin = if (vertical) quad.x0 else quad.y0
        val bandFrom = (cross0 + guess * 0.25f).toInt().coerceAtLeast(1)
        val bandTo = (cross1 - guess * 0.25f).toInt().coerceAtMost((if (vertical) image.height else image.width) - 2)
        if (bandTo - bandFrom < 4) return null

        // Energy profile for one pixel column (or row), computed once for the whole search range.
        val from = (guessOrigin - guess * 1.3f).toInt().coerceAtLeast(1)
        val to = (guessOrigin + 9 * guess + guess * 1.3f).toInt().coerceAtMost(span - 2)
        if (to - from < 9) return null
        val profile = FloatArray(to - from + 1)
        for (at in from..to) {
            var acc = 0f
            var n = 0
            for (t in bandFrom..bandTo) {
                val a = if (vertical) image.at(at + 1, t) else image.at(t, at + 1)
                val b = if (vertical) image.at(at - 1, t) else image.at(t, at - 1)
                acc += abs(a - b)
                n++
            }
            profile[at - from] = if (n > 0) acc / n else 0f
        }

        var bestOrigin = guessOrigin
        var bestCell = guess
        var bestScore = -1f
        var cell = guess * 0.78f
        while (cell <= guess * 1.28f) {
            val reach = cell * 0.7f
            var origin = guessOrigin - reach
            while (origin <= guessOrigin + reach) {
                if (origin - from >= 0 && origin + 8 * cell - from <= to) {
                    var sum = 0f
                    var weakest = Float.MAX_VALUE
                    for (k in 0..8) {
                        val idx = (origin + k * cell).toInt() - from
                        if (idx < 0 || idx >= profile.size) continue
                        val e = profile[idx]
                        sum += e
                        if (e < weakest) weakest = e
                    }
                    val score = sum / 9f + WEAK_LINE_WEIGHT * weakest
                    if (score > bestScore) { bestScore = score; bestOrigin = origin; bestCell = cell }
                }
                origin += 0.5f
            }
            cell += 0.25f
        }
        if (bestScore <= 0f) return null
        return bestOrigin to bestCell
    }

    fun checkBoard(image: LumaImage, quad: BoardQuad): BoardCheck {
        val sampler = QuadSampler(quad)
        val values = FloatArray(64)
        for (rank in 0..7) {
            for (file in 0..7) {
                val samples = ArrayList<Float>(4)
                for (fx in floatArrayOf(0.16f, 0.84f)) {
                    for (fy in floatArrayOf(0.16f, 0.84f)) {
                        val (cx, cy) = sampler.point((file + fx) / 8f, (rank + fy) / 8f)
                        var sum = 0f
                        var count = 0
                        for (dy in -1..1) {
                            for (dx in -1..1) {
                                sum += image.atFloat(cx + dx, cy + dy)
                                count++
                            }
                        }
                        samples.add(sum / count)
                    }
                }
                samples.sort()
                // Median of the four corners: one corner on a piece does not move it.
                values[rank * 8 + file] = (samples[1] + samples[2]) / 2f
            }
        }
        var aSum = 0f; var aCount = 0; var bSum = 0f; var bCount = 0
        for (rank in 0..7) {
            for (file in 0..7) {
                val v = values[rank * 8 + file]
                if ((rank + file) % 2 == 0) { aSum += v; aCount++ } else { bSum += v; bCount++ }
            }
        }
        val a = if (aCount > 0) aSum / aCount else 0f
        val b = if (bCount > 0) bSum / bCount else 0f
        val contrast = abs(a - b)
        // A board's cells agree with their own parity's colour far better than with the other's.
        // Counting that, rather than comparing to a midpoint, is what separates a real board from a
        // flat or unrelated region: a rectangle of UI has one colour and agrees with neither.
        var agree = 0
        for (rank in 0..7) {
            for (file in 0..7) {
                val v = values[rank * 8 + file]
                val own = if ((rank + file) % 2 == 0) a else b
                val other = if ((rank + file) % 2 == 0) b else a
                if (abs(v - own) <= abs(v - other)) agree++
            }
        }
        val consistency = agree.toFloat() / 64f
        val ok = contrast >= 12f && consistency >= 0.70f
        val reason = if (ok) "board"
        else "not a board: square contrast %.1f, alternating cells %.0f%%".format(contrast, consistency * 100)
        return BoardCheck(ok, contrast, consistency, reason)
    }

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
