package com.chessvision.ai.core.vision

/**
 * A single-channel image with luma in 0..255.
 *
 * The vision core works on this instead of android.graphics.Bitmap so the whole pipeline runs
 * unchanged on the JVM in unit tests and on the device inside the capture service.
 */
class LumaImage(
    val width: Int,
    val height: Int,
    val data: IntArray,
    /**
     * Packed 0xRRGGBB colour, when the frame came from a source that had colour. Luma alone cannot tell a
     * grey board from a green one, and telling board themes apart is what the learned banks are filed by.
     */
    val rgb: IntArray? = null,
) {
    init {
        require(data.size == width * height) { "luma buffer is ${data.size} for ${width}x$height" }
    }

    fun at(x: Int, y: Int): Int {
        val cx = x.coerceIn(0, width - 1)
        val cy = y.coerceIn(0, height - 1)
        return data[cy * width + cx]
    }

    fun atFloat(x: Float, y: Float): Float {
        val cx = x.coerceIn(0f, (width - 1).toFloat())
        val cy = y.coerceIn(0f, (height - 1).toFloat())
        val x0 = cx.toInt()
        val y0 = cy.toInt()
        val x1 = (x0 + 1).coerceAtMost(width - 1)
        val y1 = (y0 + 1).coerceAtMost(height - 1)
        val fx = cx - x0
        val fy = cy - y0
        val top = at(x0, y0) * (1 - fx) + at(x1, y0) * fx
        val bottom = at(x0, y1) * (1 - fx) + at(x1, y1) * fx
        return top * (1 - fy) + bottom * fy
    }

    fun boxMean(x0: Int, y0: Int, x1: Int, y1: Int): Float {
        val ax = x0.coerceIn(0, width - 1)
        val ay = y0.coerceIn(0, height - 1)
        val bx = x1.coerceIn(ax + 1, width)
        val by = y1.coerceIn(ay + 1, height)
        var sum = 0L
        for (y in ay until by) {
            val row = y * width
            for (x in ax until bx) sum += data[row + x]
        }
        return sum.toFloat() / ((bx - ax) * (by - ay)).toFloat()
    }

    /** Integral image (summed area table) with one extra row/column, for O(1) box sums. */
    fun integral(): LongArray {
        val w = width + 1
        val sat = LongArray(w * (height + 1))
        for (y in 0 until height) {
            var rowSum = 0L
            val src = y * width
            val dst = (y + 1) * w
            val prev = y * w
            for (x in 0 until width) {
                rowSum += data[src + x]
                sat[dst + x + 1] = sat[prev + x + 1] + rowSum
            }
        }
        return sat
    }

    /** Downscales by an integer factor with box averaging. */
    fun downscale(factor: Int): LumaImage {
        if (factor <= 1) return this
        val nw = (width / factor).coerceAtLeast(1)
        val nh = (height / factor).coerceAtLeast(1)
        val out = IntArray(nw * nh)
        for (y in 0 until nh) {
            for (x in 0 until nw) {
                var sum = 0
                var count = 0
                for (dy in 0 until factor) {
                    val sy = y * factor + dy
                    if (sy >= height) break
                    for (dx in 0 until factor) {
                        val sx = x * factor + dx
                        if (sx >= width) break
                        sum += data[sy * width + sx]
                        count++
                    }
                }
                out[y * nw + x] = if (count > 0) sum / count else 0
            }
        }
        return LumaImage(nw, nh, out)
    }

    companion object {
        /** Builds luma from packed ARGB pixels (as delivered by ImageReader / Bitmap). */
        fun fromArgb(pixels: IntArray, width: Int, height: Int): LumaImage {
            val out = IntArray(width * height)
            for (i in out.indices) {
                val c = pixels[i]
                val r = (c shr 16) and 0xFF
                val g = (c shr 8) and 0xFF
                val b = c and 0xFF
                // Integer Rec.601 luma.
                out[i] = (r * 77 + g * 150 + b * 29) shr 8
            }
            return LumaImage(width, height, out, pixels.copyOf(width * height))
        }

        fun fromRows(rows: Array<IntArray>): LumaImage {
            val h = rows.size
            val w = rows.firstOrNull()?.size ?: 0
            val out = IntArray(w * h)
            for (y in 0 until h) {
                for (x in 0 until w) out[y * w + x] = rows[y][x]
            }
            return LumaImage(w, h, out)
        }
    }
}

/** Fast box-sum helper over an integral image. */
class IntegralImage(private val sat: LongArray, val width: Int, val height: Int) {
    private val stride = width + 1

    fun sum(x0: Int, y0: Int, x1: Int, y1: Int): Long {
        val ax = x0.coerceIn(0, width)
        val ay = y0.coerceIn(0, height)
        val bx = x1.coerceIn(0, width)
        val by = y1.coerceIn(0, height)
        if (bx <= ax || by <= ay) return 0L
        return sat[by * stride + bx] - sat[ay * stride + bx] - sat[by * stride + ax] + sat[ay * stride + ax]
    }

    fun mean(x0: Int, y0: Int, x1: Int, y1: Int): Float {
        val ax = x0.coerceIn(0, width)
        val ay = y0.coerceIn(0, height)
        val bx = x1.coerceIn(ax + 1, width)
        val by = y1.coerceIn(ay + 1, height)
        val area = (bx - ax) * (by - ay)
        if (area <= 0) return 0f
        return sum(ax, ay, bx, by).toFloat() / area
    }

    companion object {
        fun of(image: LumaImage): IntegralImage =
            IntegralImage(image.integral(), image.width, image.height)
    }
}
