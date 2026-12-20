package com.chessvision.boardlab

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Test-only board viewer. Draws a chess board from a FEN using real open-source piece artwork
 * (cburnett / merida / alpha from the Lichess piece sets), at a size and colour theme chosen by
 * the caller, and counts the touches it receives.
 *
 * Used by ChessVision's instrumented tests: ChessVision captures this screen through the real
 * MediaProjection path and has to read back exactly [fen]. The tap counter is how the tests prove
 * that a running capture/overlay does not swallow touches meant for another app.
 */
class BoardLabActivity : Activity() {

    private lateinit var status: TextView
    private lateinit var board: BoardView
    private var taps = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val fen = intent.getStringExtra("fen") ?: START
        val set = intent.getStringExtra("set") ?: "cb"
        val light = intent.getIntExtra("light", Color.rgb(240, 217, 181))
        val dark = intent.getIntExtra("dark", Color.rgb(181, 136, 99))
        val flip = intent.getBooleanExtra("flip", false)
        val cellDp = intent.getIntExtra("cellDp", 0)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.WHITE)
            setPadding(dp(8), dp(24), dp(8), dp(8))
        }
        status = TextView(this).apply {
            textSize = 11f
            setTextColor(Color.BLACK)
        }
        root.addView(status, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        board = BoardView(this).apply {
            this.fen = fen
            this.setPrefix = set
            this.lightColor = light
            this.darkColor = dark
            this.flipped = flip
            this.fixedCellPx = if (cellDp > 0) dp(cellDp) else 0
        }
        root.addView(board, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply { gravity = Gravity.CENTER })

        root.setOnTouchListener { _, _ -> countTap(); false }
        board.setOnTouchListener { _, event ->
            if (event.actionMasked == MotionEvent.ACTION_DOWN) countTap()
            false
        }
        setContentView(root)
        root.post { updateStatus() }
        board.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> updateStatus() }
        // A screen grab can catch a view that has only partly redrawn: the rows drawn before a
        // layout change keep their old position while the rest is already at the new one, and the
        // result reads as a board whose top rank is one cell to the right. Repainting the whole
        // board a few times after launch leaves nothing half-drawn to capture.
        repeat(8) { step ->
            board.postDelayed({ board.invalidate(); updateStatus() }, 150L * (step + 1))
        }
    }

    /**
     * A second `am start` with a different FEN lands on this running instance.
     *
     * Without this the activity kept the first position for ever: the mid-game scenario was reading
     * the start position and being scored against a mid-game FEN.
     */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        recreate()
    }

    private fun countTap() {
        taps++
        updateStatus()
    }

    private fun updateStatus() {
        val loc = IntArray(2)
        board.getLocationOnScreen(loc)
        status.text = "FEN=${board.fen} SET=${board.setPrefix} TAPS=$taps " +
            "RECT=${loc[0]},${loc[1]},${loc[0] + board.width},${loc[1] + board.height}"
    }

    private fun dp(v: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()

    companion object {
        const val START = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"
        const val PACKAGE = "com.chessvision.boardlab"

        fun intent(
            context: Context,
            fen: String,
            set: String = "cb",
            light: Int = Color.rgb(240, 217, 181),
            dark: Int = Color.rgb(181, 136, 99),
            flip: Boolean = false,
            cellDp: Int = 0,
        ): Intent = Intent(context, BoardLabActivity::class.java).apply {
            putExtra("fen", fen)
            putExtra("set", set)
            putExtra("light", light)
            putExtra("dark", dark)
            putExtra("flip", flip)
            putExtra("cellDp", cellDp)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }
}

/** Minimal FEN board renderer: squares, then piece bitmaps scaled to the cell. */
class BoardView(context: Context) : View(context) {

    var fen: String = BoardLabActivity.START
    var setPrefix: String = "cb"
    var lightColor: Int = Color.rgb(240, 217, 181)
    var darkColor: Int = Color.rgb(181, 136, 99)
    var flipped: Boolean = false
    var fixedCellPx: Int = 0

    private val squarePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val cache = HashMap<String, Bitmap?>()
    private val dst = Rect()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        val side = if (fixedCellPx > 0) minOf(fixedCellPx * 8, w, h) else minOf(w, h)
        setMeasuredDimension(side, side)
    }

    private fun pieceAt(file: Int, rank: Int): Char {
        val rows = fen.substringBefore(' ').split('/')
        if (rows.size != 8) return ' '
        val row = rows[rank]
        var f = 0
        for (c in row) {
            if (c.isDigit()) {
                f += c.digitToInt()
            } else {
                if (f == file) return c
                f++
            }
        }
        return ' '
    }

    override fun onDraw(canvas: Canvas) {
        val side = minOf(width, height)
        val cell = side / 8f
        for (r in 0 until 8) {
            for (f in 0 until 8) {
                val file = if (flipped) 7 - f else f
                val rank = if (flipped) 7 - r else r
                squarePaint.color = if ((file + rank) % 2 == 0) darkColor else lightColor
                canvas.drawRect(f * cell, r * cell, (f + 1) * cell, (r + 1) * cell, squarePaint)
                val piece = pieceAt(file, rank)
                if (piece != ' ') {
                    val bmp = bitmapFor(piece) ?: continue
                    dst.set(
                        (f * cell).toInt(), (r * cell).toInt(),
                        ((f + 1) * cell).toInt(), ((r + 1) * cell).toInt()
                    )
                    canvas.drawBitmap(bmp, null, dst, bitmapPaint)
                }
            }
        }
    }

    private fun bitmapFor(piece: Char): Bitmap? {
        val colour = if (piece.isUpperCase()) "w" else "b"
        val name = "${setPrefix}_$colour${piece.lowercaseChar()}"
        return cache.getOrPut(name) {
            val id = resources.getIdentifier(name, "drawable", context.packageName)
            if (id == 0) null else BitmapFactory.decodeResource(resources, id)
        }
    }
}
