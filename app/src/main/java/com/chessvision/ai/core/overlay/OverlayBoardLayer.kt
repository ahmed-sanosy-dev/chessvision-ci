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

    fun update(quad: BoardQuad?, move: Move?, doubts: Set<Int>, flipped: Boolean) {
        this.quad = quad
        this.move = move
        this.doubts = doubts
        this.flipped = flipped
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val board = quad ?: return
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
