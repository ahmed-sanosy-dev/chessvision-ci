package com.chessvision.ai.core.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.view.View
import com.chessvision.ai.core.chess.Move
import com.chessvision.ai.core.vision.BoardQuad

/**
 * Draws on the game's own board, over the running app.
 *
 * Only ever used while the user has turned training mode on for this session. It draws the engine's
 * suggestion as an arrow plus the two squares it touches, and marks squares the recogniser is unsure
 * about, using the board rectangle the reader found, so the drawing follows the board rather than a
 * guessed screen position.
 */
class OverlayBoardLayer(context: Context) : View(context) {

    private val arrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#3DDC97")
        style = Paint.Style.FILL
    }
    private val arrowOutline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#0B1220")
        style = Paint.Style.STROKE
        strokeWidth = 5f
    }
    private val shaftPaint = Paint(arrowPaint).apply { strokeWidth = 2f }
    private val fromPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#66FFB454") }
    private val toPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#663DDC97") }
    private val doubtPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#40FF6B6B")
        style = Paint.Style.FILL
    }
    private val path = Path()

    private var quad: BoardQuad? = null
    private var move: Move? = null
    private var doubts: Set<Int> = emptySet()
    private var flipped = false

    /**
     * Screen pixels per analysis pixel.
     *
     * The quad arrives in analysis-image coordinates, and that image is downscaled from the screen
     * (report R-3/R-4): drawing those numbers straight onto a full-screen view puts the arrow in the
     * wrong place on any screen wider than the analysis width. 1 means no downscale.
     */
    private var scale = 1f

    fun update(quad: BoardQuad?, move: Move?, doubts: Set<Int>, flipped: Boolean, scale: Float = 1f) {
        this.quad = quad
        this.move = move
        this.doubts = doubts
        this.flipped = flipped
        this.scale = if (scale > 0f) scale else 1f
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val source = quad ?: return
        val board = OverlayMapping.scaledQuad(source, scale)
        val stepX = (board.x1 - board.x0) / 8f
        val stepY = (board.y2 - board.y0) / 8f
        if (stepX <= 1f || stepY <= 1f) return

        fun centre(square: Int): Pair<Float, Float> {
            val file = square % 8
            val rank = square / 8
            val col = if (flipped) 7 - file else file
            val row = if (flipped) rank else 7 - rank
            return (board.x0 + (col + 0.5f) * stepX) to (board.y0 + (row + 0.5f) * stepY)
        }

        for (square in doubts) {
            val (cx, cy) = centre(square)
            canvas.drawRect(cx - stepX / 2f, cy - stepY / 2f, cx + stepX / 2f, cy + stepY / 2f, doubtPaint)
        }

        val suggestion = move ?: return
        val (fx, fy) = centre(suggestion.from)
        val (tx, ty) = centre(suggestion.to)
        canvas.drawRect(fx - stepX / 2f, fy - stepY / 2f, fx + stepX / 2f, fy + stepY / 2f, fromPaint)
        canvas.drawRect(tx - stepX / 2f, ty - stepY / 2f, tx + stepX / 2f, ty + stepY / 2f, toPaint)

        val dx = tx - fx
        val dy = ty - fy
        val length = kotlin.math.sqrt(dx * dx + dy * dy)
        if (length < 1f) return
        val ux = dx / length
        val uy = dy / length
        val head = (stepX * 0.42f).coerceAtLeast(12f)
        val baseX = tx - ux * head
        val baseY = ty - uy * head
        // Apex at the destination square, base behind it: the arrow has to point at where the piece
        // is going, not away from it.
        path.reset()
        path.moveTo(tx, ty)
        path.lineTo(baseX - uy * head * 0.45f, baseY + ux * head * 0.45f)
        path.lineTo(baseX + uy * head * 0.45f, baseY - ux * head * 0.45f)
        path.close()
        canvas.drawLine(fx, fy, baseX, baseY, arrowOutline)
        canvas.drawPath(path, arrowOutline)
        canvas.drawLine(fx, fy, baseX, baseY, shaftPaint)
        canvas.drawPath(path, arrowPaint)
    }
}

/**
 * The arrow layer's geometry, kept out of the View so it can be measured without a screen.
 *
 * The quad arrives in analysis-image pixels and the layer draws in screen pixels; everything the arrow
 * places (square centres, cell rectangles) goes through this one conversion.
 */
object OverlayMapping {

    fun scaledQuad(quad: BoardQuad, scale: Float): BoardQuad {
        val s = if (scale > 0f) scale else 1f
        return BoardQuad(
            quad.x0 * s, quad.y0 * s,
            quad.x1 * s, quad.y1 * s,
            quad.x2 * s, quad.y2 * s,
            quad.x3 * s, quad.y3 * s,
        )
    }

    /** The centre of [square] in screen pixels, with the same row/column convention the layer draws with. */
    fun centre(quad: BoardQuad, square: Int, flipped: Boolean): Pair<Float, Float> {
        val stepX = (quad.x1 - quad.x0) / 8f
        val stepY = (quad.y2 - quad.y0) / 8f
        val file = square % 8
        val rank = square / 8
        val col = if (flipped) 7 - file else file
        val row = if (flipped) rank else 7 - rank
        return (quad.x0 + (col + 0.5f) * stepX) to (quad.y0 + (row + 0.5f) * stepY)
    }
}
