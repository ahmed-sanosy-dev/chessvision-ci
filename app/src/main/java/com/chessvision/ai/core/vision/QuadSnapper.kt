package com.chessvision.ai.core.vision

import kotlin.math.abs
import kotlin.math.hypot

/**
 * Moves a hand-placed board rectangle onto the grid the board actually has.
 *
 * The corners a person taps come from a thumbnail, and the report's video shows them landing on the
 * board's white frame rather than on the squares. The existing edge fitter does not fix that: measured
 * on the user's own frames it left a quad 6 px and 12 px out exactly where it was, and on detected
 * frames it moved correct quads onto one-cell-shifted ones (0/214 correct phase). Fitting one edge at
 * a time has no way to tell which of two parallel lines is the board's own.
 *
 * So this scores the whole grid instead. A quad is right when its 64 cells fall into exactly two square
 * colours that alternate like a chessboard: the corner patches of every cell then sit in two tight
 * clusters and each cell agrees with its own parity. A quad that is off, scaled wrong, or over a region
 * that is not a board does not have that property, whatever its edges look like.
 */
object QuadSnapper {

    data class Snap(val quad: BoardQuad, val score: Float, val dx: Float, val dy: Float, val scale: Float)

    private data class Score(val total: Float, val contrast: Float, val consistency: Float)

    /**
     * How much this rectangle looks like a chessboard's grid, from 0 to 1.
     *
     * Cells are sampled near their four corners and the median of the four is used, so a piece over one
     * corner does not move the reading. Contrast says the two square colours are really different;
     * consistency says each cell matches its own parity rather than the other one. Both are needed: a
     * flat region has no contrast, and a shifted grid has contrast but the cells stop agreeing.
     */
    fun score(image: LumaImage, quad: BoardQuad): Float = scoreDetailed(image, quad).total

    private fun scoreDetailed(image: LumaImage, quad: BoardQuad): Score {
        val sampler = QuadSampler(quad)
        val values = FloatArray(64)
        for (rank in 0..7) {
            for (file in 0..7) {
                val corners = FloatArray(4)
                var n = 0
                for (fx in floatArrayOf(0.16f, 0.84f)) {
                    for (fy in floatArrayOf(0.16f, 0.84f)) {
                        val (cx, cy) = sampler.point((file + fx) / 8f, (rank + fy) / 8f)
                        var sum = 0f
                        for (dy in -1..1) for (dx in -1..1) sum += image.atFloat(cx + dx, cy + dy)
                        corners[n++] = sum / 9f
                    }
                }
                corners.sort()
                values[rank * 8 + file] = (corners[1] + corners[2]) / 2f
            }
        }
        var aSum = 0f; var bSum = 0f
        for (rank in 0..7) for (file in 0..7) {
            if ((rank + file) % 2 == 0) aSum += values[rank * 8 + file] else bSum += values[rank * 8 + file]
        }
        val a = aSum / 32f
        val b = bSum / 32f
        val contrast = abs(a - b)
        var agree = 0
        for (rank in 0..7) for (file in 0..7) {
            val v = values[rank * 8 + file]
            val own = if ((rank + file) % 2 == 0) a else b
            val other = if ((rank + file) % 2 == 0) b else a
            if (abs(v - own) <= abs(v - other)) agree++
        }
        val consistency = agree / 64f
        // The corner samples alone cannot see a shift of a few pixels: at 16 % inset a 6 px error on a
        // 71 px cell still lands inside its own square, and the score saturates at 0.98 for a quad that
        // is visibly off. What does move is the energy on the grid lines. Adjacent squares are
        // different colours, so a correct grid has a step exactly on each internal line and a shifted
        // one has the step a few pixels away, inside the cell.
        val lineEnergy = gridLineEnergy(image, quad)
        // Three bounded terms, so no single one can be maximised by drifting off the board:
        // contrast says the region really has two square colours, the ratio says the step sits on the
        // grid lines rather than inside the cells, and consistency says the cells alternate. An
        // unbounded ratio alone was maximised by a flat region where the divisor was tiny.
        val ratio = lineEnergy / contrast.coerceAtLeast(1f)
        val lineTerm = ratio.coerceIn(0f, 1f)
        return Score(lineTerm * consistency, contrast, consistency)
    }

    /**
     * Mean brightness step across the board's internal grid lines, perpendicular to each line.
     *
     * Sampled along every one of the seven internal vertical and seven horizontal lines, a fifth of a
     * cell away from the board's outer edge so the border frame does not dominate.
     */
    private fun gridLineEnergy(image: LumaImage, quad: BoardQuad): Float {
        val sampler = QuadSampler(quad)
        val cell = hypot(quad.x1 - quad.x0, quad.y1 - quad.y0) / 8f
        val d = (cell * 0.06f).coerceIn(1.5f, 4f)
        var sum = 0f
        var count = 0
        for (k in 1..7) {
            val u = k / 8f
            for (i in 1..16) {
                val v = i / 17f
                val (px, py) = sampler.point(u, v)
                val (ax, ay) = sampler.point(u - 0.01f, v)
                val (bx, by) = sampler.point(u + 0.01f, v)
                val len = hypot(bx - ax, by - ay).coerceAtLeast(1e-3f)
                val nx = (bx - ax) / len
                val ny = (by - ay) / len
                sum += abs(image.atFloat(px + nx * d, py + ny * d) - image.atFloat(px - nx * d, py - ny * d))
                count++
            }
            val v = k / 8f
            for (i in 1..16) {
                val u2 = i / 17f
                val (px, py) = sampler.point(u2, v)
                val (ax, ay) = sampler.point(u2, v - 0.01f)
                val (bx, by) = sampler.point(u2, v + 0.01f)
                val len = hypot(bx - ax, by - ay).coerceAtLeast(1e-3f)
                val nx = (bx - ax) / len
                val ny = (by - ay) / len
                sum += abs(image.atFloat(px + nx * d, py + ny * d) - image.atFloat(px - nx * d, py - ny * d))
                count++
            }
        }
        return if (count > 0) sum / count else 0f
    }

    private fun scaled(quad: BoardQuad, factor: Float): BoardQuad {
        val cx = quad.centerX()
        val cy = quad.centerY()
        fun sx(x: Float) = cx + (x - cx) * factor
        fun sy(y: Float) = cy + (y - cy) * factor
        return BoardQuad(sx(quad.x0), sy(quad.y0), sx(quad.x1), sy(quad.y1), sx(quad.x2), sy(quad.y2), sx(quad.x3), sy(quad.y3))
    }

    /**
     * Searches position and scale around [quad] and returns the best-scoring rectangle.
     *
     * Coarse first: a 7x7 grid of shifts up to 3 % of the board's width and five scales from 0.94 to
     * 1.06. Then fine, half a percent around the winner. The board's own size is used for the shift
     * range, so the same search works on a thumbnail and on a 1440 px screen.
     */

    /**
     * Snaps by phase: eight candidate positions per axis, and only a clear winner is accepted.
     *
     * The free search over 845 candidates could not be trusted: several of them tied at the maximum,
     * so the winner was decided by search order, and a variant that also moved the scale slid a
     * correctly placed quad off its own grid. A chessboard's grid has one phase, so the honest question
     * is which of eight offsets puts the grid lines on the squares' boundaries - and whether one of them
     * is clearly better than the rest. Position only; scale is left exactly as the user placed it.
     *
     * The margin is a z-score over the eight candidates, not a raw energy: raw energy is not comparable
     * between boards of different contrast, so a fixed threshold on it was meaningless.
     */
    data class PhaseSnap(val quad: BoardQuad, val du: Float, val dv: Float, val zU: Float, val zV: Float, val ok: Boolean)

    fun snapPhase(image: LumaImage, quad: BoardQuad, minZ: Float = 1.2f): PhaseSnap {
        val width = hypot(quad.x1 - quad.x0, quad.y1 - quad.y0).coerceAtLeast(1f)
        val cell = width / 8f
        val (ax, ay) = run {
            val a = QuadSampler(quad).point(1f, 0f)
            val b = QuadSampler(quad).point(0f, 0f)
            val len = hypot(a.first - b.first, a.second - b.second).coerceAtLeast(1e-3f)
            (a.first - b.first) / len to (a.second - b.second) / len
        }
        val (bx, by) = run {
            val a = QuadSampler(quad).point(0f, 1f)
            val b = QuadSampler(quad).point(0f, 0f)
            val len = hypot(a.first - b.first, a.second - b.second).coerceAtLeast(1e-3f)
            (a.first - b.first) / len to (a.second - b.second) / len
        }
        // A chessboard repeats every cell, so a search of a whole cell finds the same energy one cell
        // away and reports a 63 px move. The search is half a cell in each direction, and among
        // near-equal maxima the smallest move wins: the quad is already close, it just is not exact.
        val shifts = floatArrayOf(-0.375f, -0.25f, -0.125f, 0f, 0.125f, 0.25f, 0.375f, 0.5f)
        fun energies(alongX: Boolean): FloatArray {
            val out = FloatArray(shifts.size)
            for (k in shifts.indices) {
                val shift = shifts[k] * cell
                val dx = (if (alongX) ax else bx) * shift
                val dy = (if (alongX) ay else by) * shift
                out[k] = gridLineEnergy(image, quad.translated(dx, dy))
            }
            return out
        }
        fun best(e: FloatArray): Pair<Float, Float> {
            val mean = e.average().toFloat()
            var varSum = 0f
            for (v in e) varSum += (v - mean) * (v - mean)
            val sd = kotlin.math.sqrt(varSum / e.size).coerceAtLeast(1e-3f)
            val max = e.max()
            var chosen = -1
            for (i in shifts.indices) {
                if (e[i] < max - sd * 0.15f) continue
                if (chosen < 0 || abs(shifts[i]) < abs(shifts[chosen])) chosen = i
            }
            return shifts[chosen] to (e[chosen] - mean) / sd
        }
        val eu = energies(true)
        val ev = energies(false)
        var (su, zu) = best(eu)
        var (sv, zv) = best(ev)
        // One-eighth of a cell is 9 px on this board, and the raw matcher still fails at 3 px, so the
        // coarse phase is only a starting point: refine each axis at 1 px steps around it.
        fun refine(alongX: Boolean, start: Float): Float {
            var bestShift = start
            var bestEnergy = gridLineEnergy(image, quad.translated(
                (if (alongX) ax else bx) * start * cell, (if (alongX) ay else by) * start * cell))
            for (i in -3..3) {
                if (i == 0) continue
                val shift = start + i * (1f / cell)
                val e = gridLineEnergy(image, quad.translated(
                    (if (alongX) ax else bx) * shift * cell, (if (alongX) ay else by) * shift * cell))
                if (e > bestEnergy) { bestEnergy = e; bestShift = shift }
            }
            return bestShift
        }
        su = refine(true, su)
        sv = refine(false, sv)
        // su/sv are the translations that scored best, so they are applied as they are. Negating them
        // sent a quad that was 6 px out further out by the same amount - measured, then fixed.
        val du = su * cell
        val dv = sv * cell
        val ok = (du != 0f || dv != 0f) && (zu >= minZ || zv >= minZ)
        val moved = quad.translated(ax * du + bx * dv, ay * du + by * dv)
        return PhaseSnap(if (ok) moved else quad, du, dv, zu, zv, ok)
    }

    fun snap(image: LumaImage, quad: BoardQuad, coarseSteps: Int = 3): Snap {
        val width = hypot(quad.x1 - quad.x0, quad.y1 - quad.y0).coerceAtLeast(1f)
        val range = width * 0.03f
        var best = Snap(quad, score(image, quad), 0f, 0f, 1f)
        val shifts = FloatArray(coarseSteps * 2 + 1) { (it - coarseSteps) / coarseSteps.toFloat() }
        val scales = floatArrayOf(0.94f, 0.97f, 1.0f, 1.03f, 1.06f)
        for (scale in scales) {
            val base = scaled(quad, scale)
            for (fy in shifts) for (fx in shifts) {
                val dx = fx * range
                val dy = fy * range
                val candidate = base.translated(dx, dy)
                val s = score(image, candidate)
                if (s > best.score) best = Snap(candidate, s, dx, dy, scale)
            }
        }
        // Fine pass around the winner: a quarter of the coarse step, in both directions.
        val fineRange = range / coarseSteps
        val fineStep = fineRange / 3f
        var fineBest = best
        for (si in -1..1) for (fj in -1..1) for (fi in -1..1) {
            if (si == 0 && fj == 0 && fi == 0) continue
            val scale = best.scale + si * 0.01f
            if (scale < 0.90f || scale > 1.10f) continue
            val ndx = best.dx + fi * fineStep
            val ndy = best.dy + fj * fineStep
            val candidate = scaled(quad, scale).translated(ndx, ndy)
            val s = score(image, candidate)
            if (s > fineBest.score + 0.002f) fineBest = Snap(candidate, s, ndx, ndy, scale)
        }
        return fineBest
    }
}
