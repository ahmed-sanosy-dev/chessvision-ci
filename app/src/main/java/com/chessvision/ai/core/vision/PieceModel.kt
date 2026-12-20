package com.chessvision.ai.core.vision

import com.chessvision.ai.core.chess.PieceType
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max

/**
 * The trained piece-type classifier.
 *
 * Hand-built features were measured twice against the user's own pieces and did not separate them: the
 * patch matcher reads a rook as a queen and a queen as a king, and a 44-number shape descriptor made
 * things worse. This is a small network trained on the only material whose contents are known for certain
 * - the three start-position screenshots, 12 pieces per colour per theme, augmented with shifts, scales,
 * brightness and noise - and it is shipped as plain weights (264 KB) with the forward pass here, because
 * the build machine has no TensorFlow.
 *
 * The model predicts the piece *type* only. The colour is decided separately from the eroded ink core,
 * which was measured to be the reliable part.
 */
object PieceModel {

    private const val MAGIC = "CVP1"
    const val DIM = 32
    private const val HIDDEN = 64
    private const val CLASSES = 6

    /** Order must match the training script: K Q R B N P. */
    private val TYPES = arrayOf(
        PieceType.KING, PieceType.QUEEN, PieceType.ROOK,
        PieceType.BISHOP, PieceType.KNIGHT, PieceType.PAWN,
    )

    private var w1: FloatArray? = null
    private var b1: FloatArray? = null
    private var w2: FloatArray? = null
    private var b2: FloatArray? = null

    val loaded: Boolean get() = w1 != null

    fun load(bytes: ByteArray): Boolean {
        if (loaded) return true
        if (bytes.size < 12 || String(bytes, 0, 4, Charsets.US_ASCII) != MAGIC) return false
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        buf.position(4)
        val dim = buf.short.toInt()
        val hidden = buf.short.toInt()
        val classes = buf.short.toInt()
        if (dim != DIM || hidden != HIDDEN || classes != CLASSES) return false
        val f = dim * dim
        w1 = FloatArray(f * hidden) { buf.float }
        b1 = FloatArray(hidden) { buf.float }
        w2 = FloatArray(hidden * classes) { buf.float }
        b2 = FloatArray(classes) { buf.float }
        return true
    }

    /**
     * The same preprocessing the training script used: crop to the piece's ink box, resample to 32x32,
     * subtract the square colour, keep the aspect ratio by padding, and scale by the largest magnitude.
     */
    fun features(patch: CellPatch, squareColour: Float, boardContrast: Float): FloatArray? {
        val size = patch.size
        val threshold = max(6f, boardContrast * 0.25f)
        var minX = size; var maxX = -1; var minY = size; var maxY = -1
        for (y in 0 until size) {
            for (x in 0 until size) {
                if (abs(patch.at(x, y) - squareColour) <= threshold) continue
                if (x < minX) minX = x; if (x > maxX) maxX = x
                if (y < minY) minY = y; if (y > maxY) maxY = y
            }
        }
        if (maxX < minX || maxY < minY) return null
        val bw = maxX - minX + 1
        val bh = maxY - minY + 1
        val out = FloatArray(DIM * DIM)
        // Keep the aspect ratio: the shorter side is padded, exactly as in training.
        val scale = DIM.toFloat() / max(bw, bh)
        val drawW = max(1, (bw * scale).toInt())
        val drawH = max(1, (bh * scale).toInt())
        val offX = (DIM - drawW) / 2
        val offY = (DIM - drawH) / 2
        var maxAbs = 1e-6f
        for (ty in 0 until drawH) {
            for (tx in 0 until drawW) {
                val sx = minX + tx * bw / drawW
                val sy = minY + ty * bh / drawH
                val v = patch.at(sx.coerceIn(0, size - 1), sy.coerceIn(0, size - 1)) - squareColour
                out[(ty + offY) * DIM + tx + offX] = v
                if (abs(v) > maxAbs) maxAbs = abs(v)
            }
        }
        for (i in out.indices) out[i] /= maxAbs
        return out
    }

    /** The predicted type and its softmax confidence, or null when the model is not loaded. */
    fun predict(features: FloatArray): Pair<PieceType, Float>? {
        val a = w1 ?: return null
        val c = b1 ?: return null
        val d = w2 ?: return null
        val e = b2 ?: return null
        val hidden = FloatArray(HIDDEN)
        for (h in 0 until HIDDEN) {
            var sum = c[h]
            var i = h
            for (f in features.indices) {
                sum += features[f] * a[i]
                i += HIDDEN
            }
            hidden[h] = if (sum > 0f) sum else 0f
        }
        val logits = FloatArray(CLASSES)
        for (k in 0 until CLASSES) {
            var sum = e[k]
            for (h in 0 until HIDDEN) sum += hidden[h] * d[h * CLASSES + k]
            logits[k] = sum
        }
        var maxLogit = logits[0]
        for (v in logits) if (v > maxLogit) maxLogit = v
        var total = 0f
        for (k in logits.indices) { logits[k] = exp(logits[k] - maxLogit); total += logits[k] }
        var best = 0
        for (k in logits.indices) if (logits[k] > logits[best]) best = k
        return TYPES[best] to (logits[best] / total)
    }
}
