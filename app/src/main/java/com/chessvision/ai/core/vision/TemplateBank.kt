package com.chessvision.ai.core.vision

import com.chessvision.ai.core.chess.Color
import com.chessvision.ai.core.chess.PieceType
import kotlin.math.sqrt

/**
 * Piece templates learned from boards the user has already confirmed.
 *
 * Recognition is theme dependent: the same knight looks different in every chess app. Templates
 * are captured from a confirmed board (the standard start position, or a manually corrected
 * square) and then matched by normalised cross-correlation, which is invariant to brightness and
 * contrast. Learning is additive, so accuracy improves as the user keeps using the app.
 */
class TemplateBank(initial: List<Entry> = emptyList()) {

    data class Entry(
        val type: PieceType,
        val color: Color,
        val vector: FloatArray,
        var samples: Int = 1,
        /** Board-square size in pixels when this template was learned. */
        val cellSizePx: Float = 0f,
    ) {
        override fun equals(other: Any?): Boolean =
            other is Entry && other.type == type && other.color == color && other.vector.contentEquals(vector)

        override fun hashCode(): Int = (type.hashCode() * 31 + color.hashCode()) * 31 + vector.contentHashCode()
    }

    private val entries = ArrayList<Entry>(initial)

    val size: Int get() = entries.size

    fun snapshot(): List<Entry> = entries.map { Entry(it.type, it.color, it.vector.copyOf(), it.samples, it.cellSizePx) }

    fun clear() = entries.clear()

    /**
     * Replaces this bank's contents with another's, keeping this object.
     *
     * The live reader, the review screen, learning, clearing and persistence must all act on one bank.
     * Swapping the *reference* left the frame processor holding the instance it captured at start-up, so
     * a bank loaded from the database never reached the reader and the template count on screen belonged
     * to a different object (report P0-4). Replacing the contents cannot have that problem.
     */
    fun replaceWith(other: TemplateBank) {
        entries.clear()
        entries.addAll(other.snapshot())
    }

    fun remove(type: PieceType, color: Color) {
        entries.removeAll { it.type == type && it.color == color }
    }

    /** Adds a template, replacing near-duplicates so the bank does not grow without bound. */
    fun learn(
        type: PieceType,
        color: Color,
        vector: FloatArray,
        cellSizePx: Float = 0f,
        similarityLimit: Float = 0.985f,
    ) {
        val duplicate = entries.firstOrNull {
            it.type == type && it.color == color &&
                sameScale(it.cellSizePx, cellSizePx) &&
                correlation(it.vector, vector) >= similarityLimit
        }
        if (duplicate != null) {
            duplicate.samples++
            return
        }
        entries.add(Entry(type, color, vector.copyOf(), 1, cellSizePx))
    }

    /**
     * Two templates are the same scale when their square sizes are within 30%. Matching across a
     * bigger jump fails because the piece's line thickness and antialiasing change with size, so
     * templates are kept per scale rather than blended into one.
     */
    private fun sameScale(a: Float, b: Float): Boolean {
        if (a <= 0f || b <= 0f) return true
        val ratio = if (a > b) a / b else b / a
        return ratio <= 1.30f
    }

    /**
     * Best matching piece type for [vector] among templates of [color], with its score.
     * Templates at the same scale as [cellSizePx] are preferred; if none exist at that scale the
     * whole bank is searched so a first look at a new size still gives an answer.
     */
    fun classify(vector: FloatArray, color: Color, cellSizePx: Float = 0f): Pair<PieceType, Float>? {
        var best: PieceType? = null
        var bestScore = -1f
        var bestSameScale: PieceType? = null
        var bestSameScaleScore = -1f
        for (entry in entries) {
            if (entry.color != color) continue
            val score = correlation(entry.vector, vector)
            if (score > bestScore) {
                bestScore = score
                best = entry.type
            }
            if (sameScale(entry.cellSizePx, cellSizePx) && score > bestSameScaleScore) {
                bestSameScaleScore = score
                bestSameScale = entry.type
            }
        }
        return when {
            bestSameScale != null && bestSameScaleScore >= 0.55f -> bestSameScale to bestSameScaleScore
            best != null -> best to bestScore
            else -> null
        }
    }

    /** Best match over the whole bank, colour included: (type, colour, score). */
    fun classifyAny(vector: FloatArray, cellSizePx: Float = 0f): Triple<PieceType, Color, Float>? {
        var best: Entry? = null
        var bestScore = -1f
        var bestSameScale: Entry? = null
        var bestSameScaleScore = -1f
        for (entry in entries) {
            val score = correlation(entry.vector, vector)
            if (score > bestScore) { bestScore = score; best = entry }
            if (sameScale(entry.cellSizePx, cellSizePx) && score > bestSameScaleScore) {
                bestSameScaleScore = score
                bestSameScale = entry
            }
        }
        val pick = when {
            bestSameScale != null && bestSameScaleScore >= 0.55f -> bestSameScale to bestSameScaleScore
            best != null -> best to bestScore
            else -> return null
        }
        return Triple(pick.first.type, pick.first.color, pick.second)
    }

    fun templateFor(type: PieceType, color: Color): FloatArray? =
        entries.firstOrNull { it.type == type && it.color == color }?.vector

    fun counts(): Map<String, Int> = entries.groupingBy { "${it.color.name.first()}${it.type.letter.uppercase()}" }.eachCount()

    /**
     * Correlation weighted towards the top of the piece.
     *
     * A rook and a queen share a body and a base; what separates them is the crown across the top
     * third. On a phone screen at a few dozen pixels a plain whole-cell correlation lets the shared
     * body outvote the crown (measured: an h4 rook read as a queen), so the top of the piece counts
     * double and the rest counts once.
     */
    private fun correlation(a: FloatArray, b: FloatArray): Float {
        if (a.size != b.size) return -1f
        val dim = sqrt(a.size.toFloat()).toInt().coerceAtLeast(1)
        val topRows = (dim * 0.45f).toInt().coerceAtLeast(1)
        var dot = 0f
        var na = 0f
        var nb = 0f
        for (i in a.indices) {
            val weight = if (i / dim < topRows) 2f else 1f
            dot += weight * a[i] * b[i]
            na += weight * a[i] * a[i]
            nb += weight * b[i] * b[i]
        }
        val denom = sqrt(na) * sqrt(nb)
        return if (denom < 1e-6f) -1f else dot / denom
    }

    /** Flattens the bank so it can be persisted without a serialization framework. */
    fun encode(): ByteArray {
        val parts = ArrayList<Float>()
        parts.add(entries.size.toFloat())
        parts.add(PieceClassifier.TEMPLATE_SIZE.toFloat())
        for (entry in entries) {
            parts.add(entry.type.ordinal.toFloat())
            parts.add(if (entry.color == Color.WHITE) 1f else 0f)
            parts.add(entry.samples.toFloat())
            parts.add(entry.cellSizePx)
            for (v in entry.vector) parts.add(v)
        }
        val bytes = ByteArray(parts.size * 4)
        for (i in parts.indices) {
            val bits = java.lang.Float.floatToIntBits(parts[i])
            bytes[i * 4] = (bits shr 24).toByte()
            bytes[i * 4 + 1] = (bits shr 16).toByte()
            bytes[i * 4 + 2] = (bits shr 8).toByte()
            bytes[i * 4 + 3] = bits.toByte()
        }
        return bytes
    }

    companion object {
        fun decode(bytes: ByteArray?): TemplateBank {
            if (bytes == null || bytes.size < 8) return TemplateBank()
            val floats = FloatArray(bytes.size / 4)
            for (i in floats.indices) {
                val b0 = bytes[i * 4].toInt() and 0xFF
                val b1 = bytes[i * 4 + 1].toInt() and 0xFF
                val b2 = bytes[i * 4 + 2].toInt() and 0xFF
                val b3 = bytes[i * 4 + 3].toInt() and 0xFF
                floats[i] = java.lang.Float.intBitsToFloat((b0 shl 24) or (b1 shl 16) or (b2 shl 8) or b3)
            }
            val count = floats[0].toInt()
            val vectorSize = floats[1].toInt()
            if (count <= 0 || vectorSize <= 0 || floats.size < 2 + count * (4 + vectorSize)) return TemplateBank()
            val list = ArrayList<Entry>(count)
            var cursor = 2
            repeat(count) {
                val type = PieceType.entries.getOrNull(floats[cursor].toInt()) ?: return TemplateBank()
                val color = if (floats[cursor + 1] >= 0.5f) Color.WHITE else Color.BLACK
                val samples = floats[cursor + 2].toInt()
                val cellSize = floats[cursor + 3]
                val vector = FloatArray(vectorSize) { floats[cursor + 4 + it] }
                cursor += 4 + vectorSize
                list.add(Entry(type, color, vector, samples, cellSize))
            }
            return TemplateBank(list)
        }
    }
}
