package com.chessvision.ai.core.vision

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
            var sum = 0f
            var count = 0
            val n = patch.size
            for (y in 1 until n - 1) {
                for (x in 1 until n - 1) {
                    val v = patch.at(x, y)
                    if (abs(v - bg) > 14f) { sum += v; count++ }
                }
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
        return readings.map { reading ->
            val value = ink[reading.square]
            if (!reading.occupied || value.isNaN()) reading
            else reading.copy(color = if (value >= threshold) Color.WHITE else Color.BLACK)
        }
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
            val match = SyntheticTemplates.bank.classifyAny(patchVector(patch), patch.cellSizePx)
            debug(patch.square, "ncc std=%.1f best=%.3f %s" to arrayOf<Any>(std, match?.third ?: -1f, match?.first?.name ?: "-"))
            if (match != null && match.third >= SYNTHETIC_ACCEPT) {
                return SquareReading(
                    square = patch.square,
                    occupied = true,
                    color = match.second,
                    type = match.first,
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
            val vector = patchVector(patch)
            val match = bank.classifyAny(vector, patch.cellSizePx)
            if (match != null && match.third >= TEMPLATE_ACCEPT) {
                return SquareReading(
                    square = patch.square,
                    occupied = true,
                    color = match.second,
                    type = match.first,
                    confidence = match.third.coerceAtMost(0.97f),
                    needsReview = match.third < 0.90f,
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
                bank.learn(type, color, patchVector(patches[square]), patches[square].cellSizePx)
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
