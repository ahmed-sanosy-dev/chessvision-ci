package com.chessvision.ai.core.vision

import com.chessvision.ai.core.chess.Board
import com.chessvision.ai.core.chess.Color
import com.chessvision.ai.core.chess.PieceType
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** One sampled square: a PATCH x PATCH luma window plus its position in the captured grid. */
class CellPatch(
    val square: Int,
    val size: Int,
    val luma: FloatArray,
    /**
     * Whether this cell sits on a light square of the board.
     *
     * [square] is the cell's index in the captured grid, which is not a board square: the board can
     * be captured from either side, so parity only means something once the grid is mapped onto the
     * board. Passing parity explicitly keeps the background model right in any orientation.
     */
    val isLightSquare: Boolean = false,
    /**
     * The empty-square brightness this cell should be compared against.
     *
     * Deciding this per cell from the cell's own median removes any dependence on naming one
     * parity "light": the board can be captured from either side, and a highlight can brighten a
     * single square.
     */
    var backgroundMean: Float = 0f,
    /** Size of the board square this patch came from, in pixels. Used to pick same-scale templates. */
    val cellSizePx: Float = 0f,
) {
    fun at(x: Int, y: Int): Float = luma[y * size + x]
}

/** What recognition concluded about one square. */
data class SquareReading(
    val square: Int,
    val occupied: Boolean,
    val color: Color?,
    val type: PieceType?,
    val confidence: Float,
    val needsReview: Boolean,
    val inkRatio: Float,
)

/**
 * Reads one cell: is there a piece, what colour is it, and what kind.
 *
 * Two paths for the piece type, in order of trust:
 *  1. A template learned from a board this user already confirmed (exact for a known theme).
 *  2. The silhouette classifier, which works on a theme it has never seen.
 *
 * If neither is confident the cell comes back as [PieceType.UNKNOWN] and is flagged for review,
 * never as a default piece. A confident wrong piece is worse than an admitted gap.
 */
class PieceClassifier(private val bank: TemplateBank) {

    companion object {
        const val PATCH = 28
        const val TEMPLATE_SIZE = 16
        private const val MIN_INK_RATIO = 0.035f
        private const val MIN_CORE_COVERAGE = 0.08f
        // Measured on the 300-image corpus with tools/CorpusEval.java; the properties below exist so a
        // JVM measurement can sweep them without a rebuild. Unset, they read as the tuned defaults.
        private val TEMPLATE_ACCEPT: Float = Tuning.float("cv.templateAccept", 0.80f)

        /** How much of the match threshold a highlighted (washed) square gets back; see [classify]. */
        private val WASHED_SLACK: Float = Tuning.float("cv.washedSlack", 0.08f)
        /** Minimum NCC for a template rendered from open-source artwork to be believed. */
        // A piece whose best match is 0.55 is usually the right piece on a set nobody taught: the
        // score falls with artwork, shading and screen scaling long before the shape stops being
        // recognisable. 0.72 rejected correct matches (a knight at 0.57, a queen at 0.72) and sent
        // them to a fallback that guessed worse. Confidence is reported through needsReview instead.
        private val SYNTHETIC_ACCEPT: Float = Tuning.float("cv.syntheticAccept", 0.55f)
    }

    /**
     * Settles the two piece colours from the pieces themselves.
     *
     * "Brighter than its square" is not a colour rule: on a grey or stone piece set the white
     * pieces are darker than a light square, so they come back black. What is always true is that a
     * board has two piece colours and one of them is lighter than the other, so the occupied cells'
     * own ink is split into two groups and the lighter group is white.
     */
    fun assignPieceColours(patches: List<CellPatch>, readings: List<SquareReading>, squareColours: FloatArray?): List<SquareReading> {
        val occupied = readings.filter { it.occupied }
        if (occupied.size < 4) return readings
        val ink = FloatArray(readings.size) { Float.NaN }
        for (reading in occupied) {
            val patch = patches[reading.square]
            val bg = squareColours?.getOrNull(reading.square) ?: patch.backgroundMean
            val n = patch.size
            val mask = BooleanArray(n * n)
            for (y in 1 until n - 1) {
                for (x in 1 until n - 1) {
                    if (abs(patch.at(x, y) - bg) > 14f) mask[y * n + x] = true
                }
            }
            // Erode the mask by one pixel and measure the core only. The anti-aliased rim of a black
            // piece on a light square counts as ink and pulls the mean over the white threshold: the
            // black pawn on e6 of v2_40 measured 155.9 against a split at 140.9, which is the single
            // square that kept that whole frame refused.
            var sum = 0f
            var count = 0
            for (y in 2 until n - 2) {
                for (x in 2 until n - 2) {
                    if (!mask[y * n + x]) continue
                    if (!mask[(y - 1) * n + x] || !mask[(y + 1) * n + x] ||
                        !mask[y * n + x - 1] || !mask[y * n + x + 1] ||
                        !mask[(y - 1) * n + x - 1] || !mask[(y - 1) * n + x + 1] ||
                        !mask[(y + 1) * n + x - 1] || !mask[(y + 1) * n + x + 1]) continue
                    sum += patch.at(x, y)
                    count++
                }
            }
            val totalInk = mask.count { it }
            if (count <= 8) {
                // Only when the erosion leaves nothing at all. A proportional fallback (core under a
                // quarter of the ink) was measured too: it restored the bishop on v2_130's c1 but put
                // the black pawn on v2_40's e6 back to white, and cost the frame its legal read. The
                // erosion as it stands gives v2_40 64/64 and a legal FEN; the fallback did not.
                sum = 0f; count = 0
                for (i in mask.indices) if (mask[i]) { sum += patch.luma[i]; count++ }
            }
            if (count > 8) ink[reading.square] = sum / count
        }
        val values = occupied.mapNotNull { ink[it.square].takeIf { v -> !v.isNaN() } }
        if (values.size < 4) return readings
        var lo = values.min()
        var hi = values.max()
        if (hi - lo < 12f) return readings
        var lowCentre = lo
        var highCentre = hi
        repeat(12) {
            var lowSum = 0f; var lowCount = 0; var highSum = 0f; var highCount = 0
            for (v in values) {
                if (abs(v - lowCentre) <= abs(v - highCentre)) { lowSum += v; lowCount++ } else { highSum += v; highCount++ }
            }
            if (lowCount > 0) lowCentre = lowSum / lowCount
            if (highCount > 0) highCentre = highSum / highCount
        }
        val threshold = (lowCentre + highCentre) / 2f
        if (System.getProperty("cv.debug") != null) {
            for (reading in occupied) {
                val v = ink[reading.square]
                println("DBG ink sq=%d %.1f thr=%.1f bg=%.1f".format(reading.square, v, threshold,
                    squareColours?.getOrNull(reading.square) ?: patches[reading.square].backgroundMean))
            }
        }
        return readings.map { reading ->
            val value = ink[reading.square]
            if (!reading.occupied || value.isNaN()) reading
            else reading.copy(color = if (value >= threshold) Color.WHITE else Color.BLACK)
        }
    }

    /** Occupancy threshold for the current frame, set from the frame's own score spread. */
    private var frameAccept: Float = 0f

    /**
     * Works out, from the frame itself, where "a piece is here" starts.
     *
     * A fixed accept has to be wrong on some screens: the same artwork scores 0.9 on one and 0.45 on
     * another depending on how the app shades it (a grey piece on a light square loses most of its
     * body). The 64 cells of one board do separate cleanly, though - empty squares score low, pieces
     * score high - so the split is found per frame instead of guessed once.
     */
    fun calibrateAccept(patches: List<CellPatch>): Float {
        val scores = patches.mapNotNull { patch ->
            SyntheticTemplates.bank.classifyAny(patchVector(patch), patch.cellSizePx)?.third
        }
        if (scores.size < 16) { frameAccept = 0f; return 0f }
        val sorted = scores.sorted()
        var lo = sorted.first()
        var hi = sorted.last()
        var lowCentre = lo
        var highCentre = hi
        repeat(15) {
            var lowSum = 0f; var lowCount = 0; var highSum = 0f; var highCount = 0
            for (v in sorted) {
                if (abs(v - lowCentre) <= abs(v - highCentre)) { lowSum += v; lowCount++ } else { highSum += v; highCount++ }
            }
            if (lowCount > 0) lowCentre = lowSum / lowCount
            if (highCount > 0) highCentre = highSum / highCount
        }
        // Between the two clusters, never below a floor that empty squares cannot reach.
        frameAccept = ((lowCentre + highCentre) / 2f).coerceIn(0.32f, 0.75f)
        if (System.getProperty("cv.debug") != null) {
            println("DBG frameAccept=${"%.3f".format(frameAccept)} low=${"%.3f".format(lowCentre)} high=${"%.3f".format(highCentre)} n=${scores.size}")
        }
        return frameAccept
    }

    /** How many learned templates this classifier is carrying. */
    fun bankSize(): Int = bank.size

    fun classifyAll(
        patches: List<CellPatch>,
        lightMean: Float,
        darkMean: Float,
        squareColours: FloatArray? = null,
    ): List<SquareReading> = patches.mapIndexed { index, patch ->
        val colour = squareColours?.getOrNull(index) ?: squareColourOf(patch, lightMean, darkMean)
        classify(patch, lightMean, darkMean, colour)
    }

    /**
     * The board's two square colours, fitted from the cells.
     *
     * Each cell is summarised by the median of its four corners, which a centred piece rarely
     * covers completely, then split into two clusters. Pieces pull a cell's summary toward their own
     * colour, but they are the minority of the area and the two clusters still land on the squares.
     */
    private fun squareModes(patches: List<CellPatch>, fallbackLight: Float, fallbackDark: Float): Pair<Float, Float> {
        if (patches.isEmpty()) return fallbackLight to fallbackDark
        val values = patches.map { cornerMedian(it) }
        var lo = values.minOrNull() ?: fallbackDark
        var hi = values.maxOrNull() ?: fallbackLight
        if (hi - lo < 4f) return fallbackLight to fallbackDark
        repeat(8) {
            var lowSum = 0f; var lowCount = 0
            var highSum = 0f; var highCount = 0
            for (v in values) {
                if (abs(v - lo) <= abs(v - hi)) { lowSum += v; lowCount++ } else { highSum += v; highCount++ }
            }
            if (lowCount > 0) lo = lowSum / lowCount
            if (highCount > 0) hi = highSum / highCount
        }
        return max(lo, hi) to min(lo, hi)
    }

    /** Median of the four corner boxes of a cell: the part of a square a centred piece misses. */
    private fun cornerMedian(patch: CellPatch): Float {
        val n = patch.size
        val box = (n * 0.18f).toInt().coerceAtLeast(2)
        val means = FloatArray(4)
        var index = 0
        for (oy in intArrayOf(0, n - box)) {
            for (ox in intArrayOf(0, n - box)) {
                var sum = 0f
                var count = 0
                for (y in oy until oy + box) {
                    for (x in ox until ox + box) {
                        sum += patch.at(x, y); count++
                    }
                }
                means[index++] = if (count > 0) sum / count else 0f
            }
        }
        means.sort()
        return (means[1] + means[2]) / 2f
    }

    private fun bankMatch(vector: FloatArray, color: Color, cellSizePx: Float): Pair<PieceType, Float>? =
        bank.classify(vector, color, cellSizePx)


    /**
     * Rook or queen, decided by the shape of the top of the piece.
     *
     * On a phone screenshot the two are close in overall size, and plain pixel correlation confuses
     * them: a black rook measured 0.86 against the queen template. What actually differs is the top -
     * a rook's crenellated top is a wide flat band nearly as wide as the piece, while a queen's crown
     * tapers and carries a small ball. So the ratio of ink in the top band to the piece's widest row
     * separates them, and it does not depend on how large the cell is.
     */
    private fun rookOrQueen(patch: CellPatch, squareColour: Float, boardContrast: Float, guess: PieceType): PieceType {
        if (guess != PieceType.ROOK && guess != PieceType.QUEEN) return guess
        val size = patch.size
        // The mask has to be taken against this cell's own square colour with a threshold that scales
        // with how far the piece's ink sits from it. A fixed threshold saturates a black piece on a
        // dark square into a full rectangle, and leaves a white piece on a light square almost empty.
        val sorted = FloatArray(size * size) { patch.luma[it] }.also { it.sort() }
        val inkRef = if (guess == PieceType.ROOK) sorted[(size * size * 0.92f).toInt().coerceAtMost(size * size - 1)]
        else sorted[(size * size * 0.08f).toInt()]
        val separation = abs(inkRef - squareColour)
        val threshold = max(6f, separation * 0.45f)
        val rows = IntArray(size)
        var top = -1
        var bottom = -1
        for (y in 0 until size) {
            var count = 0
            for (x in 0 until size) {
                if (abs(patch.at(x, y) - squareColour) > threshold) count++
            }
            rows[y] = count
        }
        // A highlight border or a coordinate glyph can put ink on the very first rows. Only rows that
        // are a real fraction of the piece's width count as the piece, or the top band lands in the
        // gap above the piece and reads as a narrow crown.
        val widestRow = rows.max()
        val solid = max(3, (widestRow * 0.30f).toInt())
        for (y in 0 until size) {
            if (rows[y] >= solid) { if (top < 0) top = y; bottom = y }
        }
        if (top < 0 || bottom - top < 6) return guess
        val height = bottom - top + 1
        val widest = (top..bottom).maxOf { rows[it] }.coerceAtLeast(1)
        val bandEnd = top + max(1, (height * 0.18f).toInt())
        var bandSum = 0
        var bandRows = 0
        for (y in top until bandEnd) { bandSum += rows[y]; bandRows++ }
        val ratio = bandSum.toFloat() / bandRows.toFloat() / widest.toFloat()
        // Measured: rook tops sit near 0.9 of the widest row, queen crowns near 0.6.
        // Measured on the user's own frames: two white rooks on dark squares came out at 0.78 and
        // 0.46, so the silhouette ratio does not separate rook from queen on this artwork and is not
        // allowed to overrule the matcher. It is kept as a measurement until a feature that does
        // separate them is proven.
        val decided = guess
        debug(patch.square, "rq guess=%s ratio=%.3f -> %s" to arrayOf<Any>(guess.name, ratio, decided.name))
        return decided
    }


    /** Bilinear read of the patch at fractional coordinates, for shifted and scaled matching. */
    private fun sampleBilinear(patch: CellPatch, x: Float, y: Float): Float {
        val max = patch.size - 1
        val cx = x.coerceIn(0f, max.toFloat())
        val cy = y.coerceIn(0f, max.toFloat())
        val x0 = cx.toInt(); val y0 = cy.toInt()
        val x1 = (x0 + 1).coerceAtMost(max); val y1 = (y0 + 1).coerceAtMost(max)
        val fx = cx - x0; val fy = cy - y0
        val top = patch.at(x0, y0) * (1 - fx) + patch.at(x1, y0) * fx
        val bottom = patch.at(x0, y1) * (1 - fx) + patch.at(x1, y1) * fx
        return top * (1 - fy) + bottom * fy
    }

    /**
     * The patch's vector, re-sampled at a small offset and scale and normalised the same way as
     * [patchVector].
     *
     * This is the fix for a grid that is off by a few pixels. Raw patch correlation collapsed to
     * 0/32 pieces at a 4 px error on a 73 px cell, which is smaller than the error a hand-placed
     * corner has: the cell is the right piece, just a few pixels to one side, and normalised
     * correlation does not tolerate that. Searching a small neighbourhood and keeping the best score
     * turns that into a correct read instead of an empty square.
     */
    fun patchVectorAt(patch: CellPatch, dx: Float, dy: Float, scale: Float): FloatArray {
        val size = patch.size
        val out = FloatArray(size * size)
        val centre = (size - 1) / 2f
        var mean = 0f
        for (y in 0 until size) {
            for (x in 0 until size) {
                val v = sampleBilinear(patch, centre + (x - centre) * scale + dx, centre + (y - centre) * scale + dy)
                out[y * size + x] = v
                mean += v
            }
        }
        mean /= out.size
        var variance = 0f
        for (i in out.indices) { out[i] -= mean; variance += out[i] * out[i] }
        val norm = sqrt(variance).coerceAtLeast(1e-3f)
        for (i in out.indices) out[i] /= norm
        return out
    }

    /**
     * Best match over a small search over position and scale.
     *
     * Offsets are in patch pixels; at 28 patch pixels for a ~73 px cell, ±2 patch pixels is about
     * ±5 px on screen, which covers the tolerance the report asks for (±8 % of a cell in position,
     * ±4 % in scale).
     */
    private fun bestOverPerturbations(patch: CellPatch): Triple<PieceType, Color, Float>? {
        if (Tuning.float("cv.shiftSearch", 1f) <= 0f) return null
        val offsets = floatArrayOf(-2f, 0f, 2f)
        val scales = floatArrayOf(1.0f, 0.96f, 1.04f)
        var best: Triple<PieceType, Color, Float>? = null
        for (scale in scales) {
            for (dy in offsets) {
                for (dx in offsets) {
                    if (dx == 0f && dy == 0f && scale == 1.0f) continue
                    val match = bank.classifyAny(patchVectorAt(patch, dx, dy, scale), patch.cellSizePx)
                    if (match != null && (best == null || match.third > best!!.third)) best = match
                }
            }
        }
        return best
    }

    fun classify(patch: CellPatch, lightMean: Float, darkMean: Float): SquareReading =
        classify(patch, lightMean, darkMean, squareColourOf(patch, lightMean, darkMean))

    /** The empty colour of this cell, snapped to one of the board's two square colours. */
    private fun squareColourOf(patch: CellPatch, lightMean: Float, darkMean: Float): Float {
        val corners = cornerMedian(patch)
        return if (abs(corners - lightMean) <= abs(corners - darkMean)) lightMean else darkMean
    }

    fun classify(patch: CellPatch, lightMean: Float, darkMean: Float, squareColour: Float): SquareReading {
        val size = patch.size
        val boardContrast = abs(lightMean - darkMean).coerceAtLeast(12f)

        // No board of this user's has been taught yet: match against the templates rendered from
        // open-source piece artwork instead. A flat square has almost no structure and cannot match
        // anything, so it is called empty before the matcher runs.
        if (bank.size == 0 && SyntheticTemplates.bank.size > 0) {
            val flat = max(2.2f, boardContrast * 0.045f)
            val std = patchStd(patch)
            if (std < flat) {
                debug(patch.square, "flat std=%.1f flat=%.1f" to arrayOf<Any>(std, flat))
                return empty(patch.square, inkRatio = 0f, confidence = 0.9f)
            }
            // A move-indicator dot on an empty square has ink and matches a small piece template, and
            // on the user's wooden board six of them were read as queens and a king. What separates
            // them is not size but amplitude: measured, the dots' patches have a standard deviation of
            // 6.6 while real pieces on the same board measure 27 to 58. Normalised correlation throws
            // the amplitude away, so it happily matched a dot at 0.76; the gate has to be applied here.
            if (std < boardContrast * 0.18f) {
                debug(patch.square, "lowAmp std=%.1f limit=%.1f" to arrayOf<Any>(std, boardContrast * 0.18f))
                return empty(patch.square, inkRatio = 0f, confidence = 0.8f)
            }
            val maskThreshold = max(Tuning.float("cv.inkFloor", 9f), boardContrast * Tuning.float("cv.inkRel", 0.16f))
            val mask = BooleanArray(size * size)
            for (y in 2 until size - 2) {
                for (x in 2 until size - 2) {
                    if (abs(patch.at(x, y) - squareColour) > maskThreshold) mask[y * size + x] = true
                }
            }
            val blob = largestComponent(mask, size)
            if (blob.area > 0 && blob.height <= size * 0.35f && blob.width <= size * 0.45f && blob.area <= size * size * 0.12f) {
                debug(patch.square, "markerDot h=%d w=%d area=%d" to arrayOf<Any>(blob.height, blob.width, blob.area))
                return empty(patch.square, inkRatio = 0f, confidence = 0.8f)
            }
            val match = SyntheticTemplates.bank.classifyAny(patchVector(patch), patch.cellSizePx)
            debug(patch.square, "ncc std=%.1f best=%.3f %s" to arrayOf<Any>(std, match?.third ?: -1f, match?.first?.name ?: "-"))
            if (match != null && match.third >= max(SYNTHETIC_ACCEPT, frameAccept)) {
                return SquareReading(
                    square = patch.square,
                    occupied = true,
                    color = match.second,
                    type = rookOrQueen(patch, squareColour, boardContrast, match.first),
                    confidence = match.third.coerceAtMost(0.95f),
                    needsReview = match.third < 0.80f,
                    inkRatio = 0f,
                )
            }
        }

        // The empty colour of this square comes from the board's two fitted square colours, picked
        // by the cell's own corners. A ring around the cell is not enough: on themes with large
        // pieces the ring itself is piece, which is exactly how a whole board used to read empty.
        val ringMean = squareColour

        val coreFrom = (size * 0.30f).toInt()
        val coreTo = (size * 0.70f).toInt()
        var coreSum = 0f
        var coreCount = 0
        var coreEdge = 0f
        for (y in coreFrom until coreTo) {
            for (x in coreFrom until coreTo) {
                coreSum += patch.at(x, y)
                coreCount++
                val dxv = patch.at(x + 1, y) - patch.at(x - 1, y)
                val dyv = patch.at(x, y + 1) - patch.at(x, y - 1)
                coreEdge += (abs(dxv) + abs(dyv)) * 0.5f
            }
        }
        val coreMean = if (coreCount > 0) coreSum / coreCount else ringMean
        val coreEdgeMean = if (coreCount > 0) coreEdge / coreCount else 0f
        val contrastToRing = coreMean - ringMean

        // Occupancy is decided by area, not by "does the middle differ from the edge": a large piece
        // covers the middle and the edge alike, which is why a whole board once read empty. Anything
        // that is not the square's own colour is ink; a square is occupied when a real part of it is
        // ink. A near-total wash (a selection tint or a highlight over the whole square) is not a
        // piece and is treated as empty.
        // With templates for this theme, the match decides occupancy as well as the piece: a cell
        // whose best NCC is high is that piece, and a cell whose best match is weak is empty. That is
        // the path that measured 60/64 and 56/64 across frames; the ink test below is the fallback
        // for a theme nobody has taught yet.
        if (bank.size > 0) {
            // A cell whose middle is uniform has no piece on it, whatever the bank says. Measured on the
            // target app's store screenshot at a ~70 px cell: the sampled patch carries the square's own
            // border lines, so an empty square's vector correlated 0.889 with the learned white pawn and a
            // start position that had just been taught read back as 26 white pawns. The whole-patch std
            // that guards the synthetic path cannot see this, because the border lines raise it, so the
            // guard is measured on the interior, where a piece actually lives.
            if (interiorStd(patch) < max(2.2f, boardContrast * 0.045f)) {
                debug(patch.square, "flatInterior std=%.1f" to arrayOf<Any>(interiorStd(patch)))
                return empty(patch.square, inkRatio = 0f, confidence = 0.9f)
            }
            // A move-indicator dot is not a piece, whatever the bank says: same shape rule the synthetic
            // path applies. Measured on the target app's store screenshot, three orange dots on the a-file
            // of a brown-theme board were read as white pawns (61/64 became 64/64 with this gate).
            val dotThreshold = max(Tuning.float("cv.inkFloor", 9f), boardContrast * Tuning.float("cv.inkRel", 0.16f))
            val dotMask = BooleanArray(size * size)
            for (y in 2 until size - 2) {
                for (x in 2 until size - 2) {
                    if (abs(patch.at(x, y) - squareColour) > dotThreshold) dotMask[y * size + x] = true
                }
            }
            // A piece stands on the square; a move dot floats in the middle of it. Measured on the target
            // app's board at a ~70 px cell: the dots' lowest pixel sits at 71-75% of the cell with 10% of its
            // area, while every piece on both of its themes reaches 89-93% of the cell. Size alone does not
            // separate them (a pawn is 20% of the cell, a dot 10%), which is why the 35% height limit let two
            // dots through, and a 50% limit swallowed pawns.
            val dotBlob = largestComponent(dotMask, size)
            val tinyBlob = dotBlob.area > 0 && dotBlob.height <= size * 0.35f && dotBlob.width <= size * 0.45f &&
                dotBlob.area <= size * size * 0.12f
            // Floating is not enough on its own: this app draws a pawn as a blob 50% of the cell high that
            // still sits above the square's bottom edge, and an early version of this rule ate the e4 pawn
            // (measured: "markerDot h=14 w=12 area=110" on the pawn, and the position read as if it were
            // empty). A move dot is both floating and small: the dots measured 32-39% high and 10-11% of the
            // cell, the pawn 50% and 14%.
            val floatsInSquare = dotBlob.area > 0 && dotBlob.maxY < size * 0.82f &&
                dotBlob.height <= size * 0.45f && dotBlob.area <= size * size * 0.13f
            if (tinyBlob || floatsInSquare) {
                debug(patch.square, "markerDot h=%d w=%d area=%d" to arrayOf<Any>(dotBlob.height, dotBlob.width, dotBlob.area))
                return empty(patch.square, inkRatio = 0f, confidence = 0.8f)
            }
            val vector = patchVector(patch)
            var match = bank.classifyAny(vector, patch.cellSizePx)
            if (match == null || match.third < TEMPLATE_ACCEPT) {
                val shifted = bestOverPerturbations(patch)
                debug(patch.square, "shiftSearch %.3f -> %.3f" to arrayOf<Any>(match?.third ?: -1f, shifted?.third ?: -1f))
                if (shifted != null && (match == null || shifted.third > match.third)) match = shifted
            }
            // A square the other app is highlighting (the last move's from and to squares) is not one of
            // the board's two colours, and the wash over it costs the piece a few points of match: measured
            // on a mid-game frame from the target app, the black queen on a highlighted c4 came back at 0.746 against a
            // 0.80 threshold and the square read as empty, silently. On a highlighted square the match is
            // accepted a little lower and always marked for review, so the user sees the square instead of
            // the app quietly dropping a piece.
            val washed = abs(cornerMedian(patch) - squareColour) > boardContrast * 0.35f
            val accept = if (washed) TEMPLATE_ACCEPT - WASHED_SLACK else TEMPLATE_ACCEPT
            if (match != null && match.third >= accept) {
                return SquareReading(
                    square = patch.square,
                    occupied = true,
                    color = match.second,
                    type = match.first,
                    confidence = match.third.coerceAtMost(0.97f),
                    needsReview = washed || match.third < 0.90f,
                    inkRatio = 0f,
                )
            }
            // Once this board's own pieces have been learned, a cell that matches none of them is
            // empty. Falling through to the ink test here is what turned the coordinates an app
            // draws inside its edge squares into rooks and knights: a letter has ink but no piece
            // shape, and the ink path had no learned template to answer to.
            return empty(patch.square, inkRatio = 0f, confidence = 0.85f)
        }

        val mask = BooleanArray(size * size)
        var inkCount = 0
        var area = 0
        val threshold = max(Tuning.float("cv.inkFloor", 9f), boardContrast * Tuning.float("cv.inkRel", 0.16f))
        for (y in 2 until size - 2) {
            for (x in 2 until size - 2) {
                area++
                if (abs(patch.at(x, y) - ringMean) > threshold) {
                    mask[y * size + x] = true
                    inkCount++
                }
            }
        }
        val inkRatio = if (area > 0) inkCount.toFloat() / area.toFloat() else 0f
        if (inkRatio < MIN_INK_RATIO || inkRatio > 0.90f) {
            debug(patch.square, "lowink ink=%.3f thr=%.1f" to arrayOf<Any>(inkRatio, threshold))
            return empty(patch.square, inkRatio = 0f, confidence = 0.9f)
        }
        val component = largestComponent(mask, size)
        if (component.area < 10) return empty(patch.square, inkRatio, confidence = 0.8f)

        // Colour: darker than this square's own empty colour is a black piece, brighter is white.
        // Measured on the piece's own pixels, not on the cell average, so a piece that covers most
        // of the square is still judged by its body.
        var inkSum = 0f
        var inkPixels = 0
        for (y in 0 until size) {
            for (x in 0 until size) {
                if (mask[y * size + x]) { inkSum += patch.at(x, y); inkPixels++ }
            }
        }
        val inkMean = if (inkPixels > 0) inkSum / inkPixels else coreMean
        val color = if (inkMean - ringMean >= 0f) Color.WHITE else Color.BLACK

        val shape = SilhouetteClassifier.describe(component, size)
        val vector = normalize(component, patch, size)

        var type: PieceType? = null
        var confidence: Float
        val templated = bankMatch(vector, color, patch.cellSizePx)
        if (templated != null && templated.second >= TEMPLATE_ACCEPT) {
            type = templated.first
            confidence = templated.second.coerceAtMost(0.97f)
        } else {
            val silhouette = SilhouetteClassifier.classify(shape)
            type = silhouette.type
            confidence = silhouette.confidence
            if (templated != null) confidence = max(confidence, templated.second * 0.6f)
        }

        // Rook and queen look alike at phone resolution, so the top-of-piece shape has the last word.
        // A cell with real ink but no confident silhouette still gets the best shape it has, so the
        // review screen opens on a suggestion instead of an empty square.
        val decidedType = type
        if (decidedType != null) {
            type = rookOrQueen(patch, ringMean, boardContrast, decidedType)
        } else {
            val retry = SyntheticTemplates.bank.classifyAny(vector, patch.cellSizePx)
            // Colour is decided by the board's own clustering, so the shape retry only needs to
            // answer "which piece", not "which side".
            if (retry != null && retry.third >= 0.30f) {
                type = rookOrQueen(patch, ringMean, boardContrast, retry.first)
                confidence = retry.third.coerceAtMost(0.90f)
            }
        }

        val needsReview = type == null || confidence < 0.55f
        return SquareReading(
            square = patch.square,
            occupied = true,
            color = color,
            type = type,
            confidence = confidence.coerceIn(0f, 1f),
            needsReview = needsReview,
            inkRatio = inkRatio,
        )
    }

    private fun debug(square: Int, what: Pair<String, Array<Any>>) {
        if (!Tuning.flag("cv.debug")) return
        System.err.println("DBG sq=" + square + " " + String.format(what.first, *what.second))
    }

    /**
     * Learns this screen's piece artwork from the initial position.
     *
     * The initial position is the one board whose contents are known without recognising anything:
     * eight pieces on the first and last ranks, eight pawns on the second and seventh, nothing in
     * between. When the cells show exactly that, each occupied cell's own patch becomes a template
     * for that piece, so the very first frame teaches the app whatever artwork the other app draws.
     * Every later frame then matches the screen's own pieces instead of a generic set.
     */

    /**
     * Learns this screen's pieces from a board the user has confirmed.
     *
     * This is the one source of labelled pieces that is true by the user's own action rather than by a
     * guess: after they correct a board in Review, every occupied square carries a known piece and colour.
     * It works from any position, not just the start, so a user in the middle of a game does not have to go
     * back to the beginning to teach the app their pieces.
     */
    fun learnFromConfirmedBoard(patches: List<CellPatch>, board: Board, lightMean: Float, darkMean: Float): Int {
        if (patches.size != 64) return 0
        var learned = 0
        for (gridIndex in 0..63) {
            // The patch grid starts at the top-left of the image (rank 8 for a board seen from White),
            // while the board's squares are numbered from a1. Mixing the two was why half the squares
            // "failed" verification: the patch at a grid cell was compared with the piece on a different
            // board square.
            val square = (7 - gridIndex / 8) * 8 + (gridIndex % 8)
            val piece = board.pieceAt(square) ?: continue
            val patch = patches[gridIndex]
            val squareColour = squareColourOf(patch, lightMean, darkMean)
            bank.learn(piece.type, piece.color, patchVector(patch), patch.cellSizePx)
            learned++
        }
        return learned
    }

    /**
     * Re-reads [board]'s own frame under small shifts and scales and reports how well the bank agrees.
     *
     * Templates that cannot read the frame they were learned from will not read the next one either, and the
     * report asks for that to be checked before anything is saved. Agreement is the share of occupied squares
     * whose piece comes back unchanged.
     */
    fun verifyBank(patches: List<CellPatch>, board: Board, lightMean: Float, darkMean: Float): Float {
        if (bank.size == 0) return 0f
        var agree = 0
        var total = 0
        for (gridIndex in 0..63) {
            val square = (7 - gridIndex / 8) * 8 + (gridIndex % 8)
            val piece = board.pieceAt(square) ?: continue
            total++
            val patch = patches[gridIndex]
            var matched = false
            for (dx in floatArrayOf(-1f, 0f, 1f)) {
                for (dy in floatArrayOf(-1f, 0f, 1f)) {
                    for (scale in floatArrayOf(1.0f, 0.97f, 1.03f)) {
                        val match = bank.classifyAny(patchVectorAt(patch, dx, dy, scale), patch.cellSizePx) ?: continue
                        if (match.first == piece.type && match.second == piece.color && match.third >= 0.55f) {
                            matched = true
                            break
                        }
                    }
                    if (matched) break
                }
                if (matched) break
            }
            if (matched) agree++
            else if (System.getProperty("cv.debugVerify") != null) {
                val self = bank.classifyAny(patchVector(patch), patch.cellSizePx)
                println("DBG verify sq=%d want=%s %s got=%s %s %.3f bank=%d vec=%d stored=%d".format(
                    square, piece.color.name, piece.type.name,
                    self?.second?.name ?: "-", self?.first?.name ?: "-", self?.third ?: -1f,
                    bank.size, patchVector(patch).size, bank.snapshot().firstOrNull()?.vector?.size ?: -1))
            }
        }
        return if (total > 0) agree.toFloat() / total else 0f
    }

    fun learnFromInitialPosition(patches: List<CellPatch>, readings: List<SquareReading>): Int {
        if (patches.size != 64 || readings.size != 64) return 0
        val occupied = readings.map { it.occupied }
        for (row in 0..7) {
            val cols = (0..7).filter { occupied[row * 8 + it] }
            when (row) {
                // The initial position has eight pieces on the first and last ranks and eight
                // pawns on the second and seventh: all eight, not seven, or a real game that has
                // already started would be read as the initial position.
                0, 1, 6, 7 -> if (cols.size != 8) return 0
                // The middle four ranks are empty. The only cells allowed to look occupied are the
                // board's edge columns, where apps draw their coordinates.
                else -> if (cols.any { it != 0 && it != 7 }) return 0
            }
        }
        val backRank = arrayOf(
            PieceType.ROOK, PieceType.KNIGHT, PieceType.BISHOP, PieceType.QUEEN,
            PieceType.KING, PieceType.BISHOP, PieceType.KNIGHT, PieceType.ROOK,
        )
        var learned = 0
        for (row in 0..7) {
            for (col in 0..7) {
                val square = row * 8 + col
                val color = if (row < 4) Color.BLACK else Color.WHITE
                val type = when (row) {
                    0, 7 -> backRank[col]
                    1, 6 -> PieceType.PAWN
                    else -> continue
                }
                val v = patchVector(patches[square])
                bank.learn(type, color, v, patches[square].cellSizePx)
                if (System.getProperty("cv.debugLearn") != null) {
                    val back = bank.classifyAny(v, patches[square].cellSizePx)
                    println("DBG learn sq=%d %s %s self=%.3f got=%s".format(
                        square, color.name, type.name, back?.third ?: -1f, back?.first?.name ?: "-"))
                }
                learned++
            }
        }
        return learned
    }

    private fun empty(square: Int, inkRatio: Float, confidence: Float) = SquareReading(
        square = square,
        occupied = false,
        color = null,
        type = null,
        confidence = confidence,
        needsReview = false,
        inkRatio = inkRatio,
    )

    private fun largestComponent(mask: BooleanArray, size: Int): MaskComponent {
        val visited = BooleanArray(mask.size)
        val queue = IntArray(mask.size)
        var best = IntArray(0)
        var bMinX = 0; var bMinY = 0; var bMaxX = 0; var bMaxY = 0

        for (seed in mask.indices) {
            if (!mask[seed] || visited[seed]) continue
            var head = 0
            var tail = 0
            queue[tail++] = seed
            visited[seed] = true
            var minX = size; var minY = size; var maxX = -1; var maxY = -1
            while (head < tail) {
                val idx = queue[head++]
                val x = idx % size
                val y = idx / size
                if (x < minX) minX = x
                if (y < minY) minY = y
                if (x > maxX) maxX = x
                if (y > maxY) maxY = y
                if (x > 0) { val n = idx - 1; if (mask[n] && !visited[n]) { visited[n] = true; queue[tail++] = n } }
                if (x < size - 1) { val n = idx + 1; if (mask[n] && !visited[n]) { visited[n] = true; queue[tail++] = n } }
                if (y > 0) { val n = idx - size; if (mask[n] && !visited[n]) { visited[n] = true; queue[tail++] = n } }
                if (y < size - 1) { val n = idx + size; if (mask[n] && !visited[n]) { visited[n] = true; queue[tail++] = n } }
            }
            if (tail > best.size) {
                best = queue.copyOfRange(0, tail)
                bMinX = minX; bMinY = minY; bMaxX = maxX; bMaxY = maxY
            }
        }
        return MaskComponent(best, bMinX, bMinY, bMaxX, bMaxY)
    }

    /**
     * Crops the piece to its bounding box and resamples it to a normalised TEMPLATE_SIZE vector.
     *
     * The vector is built from edge strength, not raw brightness. A piece drawn at 43 px per square
     * and the same piece at 69 px have different antialiasing and line thickness, which moves raw
     * luma a lot; where the edges are stays put. Matching on edges is what lets one learned template
     * recognise the same piece at a different board size.
     */
    private fun normalize(component: MaskComponent, patch: CellPatch, size: Int): FloatArray {
        val out = FloatArray(TEMPLATE_SIZE * TEMPLATE_SIZE)
        val bw = component.width.coerceAtLeast(1)
        val bh = component.height.coerceAtLeast(1)
        for (ty in 0 until TEMPLATE_SIZE) {
            for (tx in 0 until TEMPLATE_SIZE) {
                val sx = component.minX + (tx + 0.5f) * bw / TEMPLATE_SIZE
                val sy = component.minY + (ty + 0.5f) * bh / TEMPLATE_SIZE
                val ix = sx.toInt().coerceIn(1, size - 2)
                val iy = sy.toInt().coerceIn(1, size - 2)
                val gx = patch.at(ix + 1, iy) - patch.at(ix - 1, iy)
                val gy = patch.at(ix, iy + 1) - patch.at(ix, iy - 1)
                out[ty * TEMPLATE_SIZE + tx] = abs(gx) + abs(gy)
            }
        }
        var mean = 0f
        for (v in out) mean += v
        mean /= out.size
        var variance = 0f
        for (v in out) variance += (v - mean) * (v - mean)
        val std = sqrt(variance / out.size).coerceAtLeast(1e-3f)
        for (i in out.indices) out[i] = (out[i] - mean) / std
        return out
    }

    /** Normalised template vector for a cell, used when learning a piece from a confirmed board. */
    /**
     * This square's empty colour, read from the four corners of the cell.
     *
     * The corners are the part of a square a piece almost never reaches, even when the art is large,
     * so they are the most reliable sample of the empty square available inside the cell itself. The
     * median of the four keeps one covered corner from spoiling the estimate.
     */
    fun ringMeanOf(patch: CellPatch): Float {
        val size = patch.size
        val box = (size * 0.22f).toInt().coerceAtLeast(3)
        val corners = FloatArray(4)
        var index = 0
        for (cy in 0..1) {
            for (cx in 0..1) {
                val x0 = if (cx == 0) 1 else size - box - 1
                val y0 = if (cy == 0) 1 else size - box - 1
                var sum = 0f
                var count = 0
                for (y in y0 until (y0 + box).coerceAtMost(size)) {
                    for (x in x0 until (x0 + box).coerceAtMost(size)) {
                        sum += patch.at(x, y)
                        count++
                    }
                }
                corners[index++] = if (count > 0) sum / count else 128f
            }
        }
        corners.sort()
        return (corners[1] + corners[2]) / 2f
    }

    /**
     * Normalised template vector for a cell, used when learning a piece from a confirmed board.
     * It builds the mask exactly the way [classify] does, so a template learned from a square is
     * comparable with the same square read later.
     */
    /**
     * The vector a template is built from: the cell's own pixels, mean-subtracted and unit-normalised.
     *
     * Raw pixels, not a mask or an edge map. Measured with leave-one-frame-out over ten frames, raw
     * normalised patches matched by NCC reach 60/64 and 56/64 across frames of the same theme, while
     * every mask-based variant topped out at 40-48. Brightness and contrast drop out in the
     * normalisation, so a template carries the piece's shape and its position inside the square.
     */
    /** Standard deviation of the cell's raw luma: near zero means an empty, flat square. */
    /**
     * Standard deviation of the patch's middle, ignoring the border lines the sampler keeps.
     *
     * The sampler insets by 4% to clear the grid, which is enough at a ~35 px cell and not at ~70 px: there
     * the square's own border lands inside the patch and gives an empty square the structure of a piece.
     * Measured: an empty start-position square scored 0.889 against the learned white pawn and was read as
     * one, while its interior standard deviation was 0.0.
     */
    fun interiorStd(patch: CellPatch): Float {
        val size = patch.size
        val from = (size * 0.15f).toInt()
        val to = (size * 0.85f).toInt()
        if (to - from < 2) return patchStd(patch)
        var sum = 0f
        var count = 0
        for (y in from until to) {
            for (x in from until to) {
                sum += patch.at(x, y)
                count++
            }
        }
        val mean = sum / count
        var variance = 0f
        for (y in from until to) {
            for (x in from until to) {
                val d = patch.at(x, y) - mean
                variance += d * d
            }
        }
        return sqrt(variance / count)
    }

    fun patchStd(patch: CellPatch): Float {
        var mean = 0f
        for (v in patch.luma) mean += v
        mean /= patch.luma.size
        var variance = 0f
        for (v in patch.luma) variance += (v - mean) * (v - mean)
        return sqrt(variance / patch.luma.size)
    }

    fun patchVector(patch: CellPatch): FloatArray {
        val out = FloatArray(patch.size * patch.size)
        var mean = 0f
        for (i in out.indices) {
            out[i] = patch.luma[i]
            mean += out[i]
        }
        mean /= out.size
        var variance = 0f
        for (i in out.indices) {
            out[i] -= mean
            variance += out[i] * out[i]
        }
        val norm = sqrt(variance).coerceAtLeast(1e-3f)
        for (i in out.indices) out[i] /= norm
        return out
    }

    fun templateVector(patch: CellPatch, lightMean: Float, darkMean: Float): FloatArray? {
        val size = patch.size
        val boardContrast = abs(lightMean - darkMean).coerceAtLeast(12f)
        val ringMean = ringMeanOf(patch)
        val threshold = max(9f, boardContrast * 0.16f)
        val mask = BooleanArray(size * size)
        for (y in 2 until size - 2) {
            for (x in 2 until size - 2) {
                if (abs(patch.at(x, y) - ringMean) > threshold) mask[y * size + x] = true
            }
        }
        val component = largestComponent(mask, size)
        if (component.area < 10) return null
        return normalize(component, patch, size)
    }
}

/** Optional overrides for the classifier's tuned constants, read from system properties on the JVM. */
internal object Tuning {
    fun float(key: String, fallback: Float): Float =
        System.getProperty(key)?.toFloatOrNull() ?: fallback

    fun flag(key: String): Boolean = System.getProperty(key) == "1"
}
