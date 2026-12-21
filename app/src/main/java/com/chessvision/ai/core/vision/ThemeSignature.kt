package com.chessvision.ai.core.vision

import kotlin.math.roundToInt

/**
 * The identity a learned template bank is filed under.
 *
 * Brightness alone was not enough: a flat grey board and a flat green board both bucketed to L22-D16-C15,
 * and teaching one of them dropped the other's read from 64/64 to 0/64 (measured with tools/ThemeTransfer).
 * Luma throws colour away, so the key carries hue too. Hue is only meaningful when the squares actually have
 * colour: under the saturation gate it is noise, and the key records 0 instead of a random angle.
 */
object ThemeSignature {

    /** Below this saturation the hue of a board square is not a property of the theme. */
    private const val SATURATION_GATE = 0.12f

    /** Samples the inner part of each cell, so a piece standing on it cannot colour the reading. */
    private const val INSET = 0.32f

    data class Key(
        val light: Float,
        val dark: Float,
        val cell: Float,
        val hue: Int,
        val saturation: Float,
    ) {
        fun render(): String = "L%d-D%d-C%d-H%d".format(
            (light / 8f).roundToInt(),
            (dark / 8f).roundToInt(),
            (cell / 4f).roundToInt(),
            hue,
        )
    }

    fun of(image: LumaImage, quad: BoardQuad, lightMean: Float, darkMean: Float): Key {
        val cell = quad.sideEstimate / 8f
        val rgb = image.rgb
        val midpoint = (lightMean + darkMean) / 2f
        var lightR = 0.0
        var lightG = 0.0
        var lightB = 0.0
        var lightN = 0
        var darkR = 0.0
        var darkG = 0.0
        var darkB = 0.0
        var darkN = 0
        if (rgb != null) {
            for (row in 0 until 8) {
                for (col in 0 until 8) {
                    var sumLuma = 0.0
                    var n = 0
                    var r = 0.0
                    var g = 0.0
                    var b = 0.0
                    val x0 = quad.x0 + (col + INSET) * cell
                    val x1 = quad.x0 + (col + 1 - INSET) * cell
                    val y0 = quad.y0 + (row + INSET) * cell
                    val y1 = quad.y0 + (row + 1 - INSET) * cell
                    var y = y0
                    while (y <= y1) {
                        var x = x0
                        while (x <= x1) {
                            val px = x.toInt().coerceIn(0, image.width - 1)
                            val py = y.toInt().coerceIn(0, image.height - 1)
                            val i = py * image.width + px
                            sumLuma += image.data[i]
                            val c = rgb[i]
                            r += (c shr 16) and 0xFF
                            g += (c shr 8) and 0xFF
                            b += c and 0xFF
                            n++
                            x += 2f
                        }
                        y += 2f
                    }
                    if (n == 0) continue
                    if (sumLuma / n >= midpoint) {
                        lightR += r / n; lightG += g / n; lightB += b / n; lightN++
                    } else {
                        darkR += r / n; darkG += g / n; darkB += b / n; darkN++
                    }
                }
            }
        }
        val light = if (lightN > 0) hsv(lightR / lightN, lightG / lightN, lightB / lightN) else Hsv(0f, 0f)
        val dark = if (darkN > 0) hsv(darkR / darkN, darkG / darkN, darkB / darkN) else Hsv(0f, 0f)
        // The more colourful of the two square colours names the theme's hue; the flatter one has none.
        val hueSource = if (light.s > dark.s) light else dark
        val saturation = maxOf(light.s, dark.s)
        val hue = if (saturation < SATURATION_GATE) 0 else ((hueSource.h / 10f).roundToInt() % 36)
        return Key(lightMean, darkMean, cell, hue, saturation)
    }

    private data class Hsv(val h: Float, val s: Float)

    private fun hsv(r: Double, g: Double, b: Double): Hsv {
        val rf = (r / 255.0).toFloat()
        val gf = (g / 255.0).toFloat()
        val bf = (b / 255.0).toFloat()
        val max = maxOf(rf, gf, bf)
        val min = minOf(rf, gf, bf)
        val delta = max - min
        val saturation = if (max <= 0f) 0f else delta / max
        if (delta <= 0f) return Hsv(0f, saturation)
        val hue = when (max) {
            rf -> 60f * (((gf - bf) / delta) % 6f)
            gf -> 60f * (((bf - rf) / delta) + 2f)
            else -> 60f * (((rf - gf) / delta) + 4f)
        }
        return Hsv(if (hue < 0f) hue + 360f else hue, saturation)
    }
}
