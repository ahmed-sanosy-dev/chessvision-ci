package com.chessvision.ai.core.vision

import com.chessvision.ai.core.chess.PieceType
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Classifies a piece from the *shape* of its silhouette rather than from pixel values.
 *
 * Piece art changes completely between chess apps and themes, but the outline of a rook stays a
 * blocky tower and the outline of a knight stays a horse's head. Measuring the silhouette therefore
 * survives a theme the app has never seen, which pixel matching does not.
 *
 * When no shape fits well enough the answer is [PieceType.UNKNOWN] rather than a guess: a wrong
 * piece that looks confident is worse than a hole the user is asked to fill.
 */
object SilhouetteClassifier {

    const val BANDS = 8

    data class Shape(
        val widthRatio: Float,
        val heightRatio: Float,
        val fill: Float,
        val symmetry: Float,
        val centroidX: Float,
        val centroidY: Float,
        val bandWidths: FloatArray,
        val topPeaks: Int,
        val topWidth: Float,
        val bottomWidth: Float,
    )

    data class Result(val type: PieceType?, val confidence: Float, val runnerUp: PieceType?)

    // Typical silhouette of each piece, as the fraction of the piece's own width that is filled in
    // each horizontal band from top to bottom. Values are deliberately loose: they describe a
    // family of designs, not one drawing.
    private val IDEAL: Map<PieceType, FloatArray> = mapOf(
        PieceType.PAWN to floatArrayOf(0.34f, 0.46f, 0.42f, 0.46f, 0.56f, 0.72f, 0.88f, 0.98f),
        PieceType.ROOK to floatArrayOf(0.86f, 0.88f, 0.76f, 0.72f, 0.70f, 0.76f, 0.88f, 0.98f),
        PieceType.KNIGHT to floatArrayOf(0.48f, 0.72f, 0.82f, 0.76f, 0.66f, 0.72f, 0.88f, 0.98f),
        PieceType.BISHOP to floatArrayOf(0.18f, 0.32f, 0.46f, 0.42f, 0.46f, 0.62f, 0.84f, 0.98f),
        PieceType.QUEEN to floatArrayOf(0.58f, 0.84f, 0.66f, 0.56f, 0.56f, 0.66f, 0.86f, 0.98f),
        PieceType.KING to floatArrayOf(0.22f, 0.38f, 0.62f, 0.52f, 0.56f, 0.66f, 0.86f, 0.98f),
    )

    /** Symmetry expectation: only the knight is strongly asymmetric. */
    private val SYMMETRY_TARGET = mapOf(
        PieceType.PAWN to 0.88f,
        PieceType.ROOK to 0.92f,
        PieceType.KNIGHT to 0.55f,
        PieceType.BISHOP to 0.90f,
        PieceType.QUEEN to 0.86f,
        PieceType.KING to 0.84f,
    )

    /** Expected number of separated points along the top edge (crowns, crenellations, crosses). */
    private val PEAK_TARGET = mapOf(
        PieceType.PAWN to 1,
        PieceType.ROOK to 3,
        PieceType.KNIGHT to 1,
        PieceType.BISHOP to 1,
        PieceType.QUEEN to 3,
        PieceType.KING to 2,
    )

    fun describe(component: MaskComponent, size: Int): Shape {
        val w = component.width.coerceAtLeast(1)
        val h = component.height.coerceAtLeast(1)
        val inComponent = HashSet<Int>(component.pixels.size * 2)
        for (idx in component.pixels) inComponent.add(idx)

        var symmetric = 0
        var sumX = 0f
        var sumY = 0f
        for (idx in component.pixels) {
            val x = idx % size
            val y = idx / size
            sumX += x
            sumY += y
            val mirrored = component.minX + component.maxX - x
            if (inComponent.contains(y * size + mirrored)) symmetric++
        }
        val area = component.pixels.size.coerceAtLeast(1)
        val centroidX = (sumX / area - component.minX) / w
        val centroidY = (sumY / area - component.minY) / h

        // Width profile: how wide the piece is at each height. Width, not ink density, is what
        // separates a flat-topped rook from a pointed bishop from a crowned queen.
        val bandMinX = IntArray(BANDS) { Int.MAX_VALUE }
        val bandMaxX = IntArray(BANDS) { -1 }
        for (idx in component.pixels) {
            val x = idx % size
            val y = idx / size
            val band = (((y - component.minY) * BANDS) / h).coerceIn(0, BANDS - 1)
            if (x < bandMinX[band]) bandMinX[band] = x
            if (x > bandMaxX[band]) bandMaxX[band] = x
        }
        val bands = FloatArray(BANDS)
        for (k in 0 until BANDS) {
            bands[k] = if (bandMaxX[k] >= bandMinX[k]) {
                (bandMaxX[k] - bandMinX[k] + 1).toFloat() / w.toFloat()
            } else {
                0f
            }
        }

        val topRow = component.minY + max(0, (h * 0.06f).toInt())
        val peaks = countRuns(component, inComponent, size, topRow)
        val topWidth = widthAtRow(component, inComponent, size, component.minY + max(1, h / 8)) / w.toFloat()
        val bottomWidth = widthAtRow(component, inComponent, size, component.maxY - max(1, h / 8)) / w.toFloat()

        return Shape(
            widthRatio = w.toFloat() / size,
            heightRatio = h.toFloat() / size,
            fill = area.toFloat() / (w * h).toFloat(),
            symmetry = symmetric.toFloat() / area,
            centroidX = centroidX,
            centroidY = centroidY,
            bandWidths = bands,
            topPeaks = peaks,
            topWidth = topWidth,
            bottomWidth = bottomWidth,
        )
    }

    private fun countRuns(component: MaskComponent, inComponent: Set<Int>, size: Int, row: Int): Int {
        var runs = 0
        var inRun = false
        for (x in component.minX..component.maxX) {
            val present = inComponent.contains(row * size + x)
            if (present && !inRun) runs++
            if (!present) inRun = false else inRun = true
        }
        return runs
    }

    private fun widthAtRow(component: MaskComponent, inComponent: Set<Int>, size: Int, row: Int): Float {
        var count = 0
        for (x in component.minX..component.maxX) if (inComponent.contains(row * size + x)) count++
        return count.toFloat()
    }

    fun classify(shape: Shape): Result {
        var bestType: PieceType? = null
        var bestScore = 0f
        var secondScore = 0f
        var secondType: PieceType? = null

        for ((type, ideal) in IDEAL) {
            var profileError = 0f
            for (k in 0 until BANDS) {
                profileError += abs(shape.bandWidths[k] - ideal[k])
            }
            profileError /= BANDS
            val profileScore = (1f - profileError * 1.9f).coerceIn(0f, 1f)

            val symmetryTarget = SYMMETRY_TARGET[type] ?: 0.85f
            val symmetryScore = (1f - abs(shape.symmetry - symmetryTarget) * 1.4f).coerceIn(0f, 1f)

            val peakTarget = PEAK_TARGET[type] ?: 1
            val peakScore = when {
                shape.topPeaks == peakTarget -> 1f
                abs(shape.topPeaks - peakTarget) == 1 -> 0.65f
                else -> 0.3f
            }

            val score = 0.62f * profileScore + 0.22f * symmetryScore + 0.16f * peakScore
            if (score > bestScore) {
                secondScore = bestScore
                secondType = bestType
                bestScore = score
                bestType = type
            } else if (score > secondScore) {
                secondScore = score
                secondType = type
            }
        }

        val margin = bestScore - secondScore
        val confident = bestScore >= 0.60f && margin >= 0.06f
        val confidence = if (confident) {
            (0.55f + 0.45f * bestScore * min(1f, margin * 4f)).coerceIn(0f, 0.97f)
        } else {
            (bestScore * 0.5f).coerceIn(0f, 0.5f)
        }
        return Result(if (confident) bestType else null, confidence, secondType)
    }
}

/** Largest connected ink blob inside a cell, with its bounding box. */
class MaskComponent(
    val pixels: IntArray,
    val minX: Int,
    val minY: Int,
    val maxX: Int,
    val maxY: Int,
) {
    val area: Int get() = pixels.size
    val width: Int get() = maxX - minX + 1
    val height: Int get() = maxY - minY + 1
}
