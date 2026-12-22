package com.chessvision.ai.core.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.chessvision.ai.core.engine.EngineScore
import com.chessvision.ai.core.guard.ReviewGuard
import com.chessvision.ai.R

/**
 * The floating analysis card, built from plain views.
 *
 * A window added by a service has no Activity lifecycle behind it, so Compose would need a hand-made
 * lifecycle owner; plain views keep the overlay dependable above other apps.
 */
class OverlayHudView(context: Context) : LinearLayout(context) {

    private val dot = View(context)
    private val statusText = label(context.getString(R.string.overlay_idle), 10f, 0xFF9AA7BC.toInt())
    private val scoreText = label("-", 22f, 0xFFE9EEF6.toInt()).apply { setTypeface(typeface, Typeface.BOLD) }
    private val depthText = label(context.getString(R.string.overlay_no_analysis), 10f, 0xFF9AA7BC.toInt())
    private val bestText = label(context.getString(R.string.overlay_tap_analyze), 12f, 0xFF3DDC97.toInt()).apply {
        typeface = Typeface.MONOSPACE
    }
    private val bannerText = label("", 11f, 0xFFFFB454.toInt())
    private val fenText = label(context.getString(R.string.overlay_no_board), 9f, 0xFF9AA7BC.toInt()).apply {
        typeface = Typeface.MONOSPACE
        maxLines = 2
        // A FEN is Latin and must not be reordered inside an Arabic card, but it still sits on the same
        // edge as every other line: END under the card's RTL direction is the right edge.
        textDirection = TEXT_DIRECTION_LTR
        gravity = Gravity.END or Gravity.CENTER_VERTICAL
    }
    private val moveText = label("", 10f, 0xFF9AA7BC.toInt())
    private val evalBar = EvalBarView(context)
    private val analyzeButton = pill(context.getString(R.string.overlay_analyze), 0xFF3DDC97.toInt())
    private val appButton = pill(context.getString(R.string.overlay_app), 0xFF9AA7BC.toInt())
    private val banner = LinearLayout(context)

    private var bodyView: View? = null
    private var bannerView: View? = null
    private var buttonsView: View? = null
    private val collapseGlyph = label("\u25BE", 13f, 0xFF9AA7BC.toInt())
    private var collapsed = false

    var onAnalyze: (() -> Unit)? = null
    var onOpenApp: (() -> Unit)? = null
    var onClose: (() -> Unit)? = null

    init {
        orientation = VERTICAL
        background = GradientDrawable().apply {
            cornerRadius = dp(20f)
            setColor(0xF2121722.toInt())
            setStroke(dp(1f).toInt(), 0xFF2A3446.toInt())
        }
        setPadding(dp(12f).toInt(), dp(10f).toInt(), dp(12f).toInt(), dp(12f).toInt())
        // The card is Arabic only, so its own layout direction is fixed rather than inherited: a service
        // window does not get the application's forced locale, and without this the text column and the
        // buttons stayed left-to-right while the words were Arabic. Measured on the emulator: "مفيش تحليل"
        // sat on the right and "اضغط تحليل" on the left, in the same column.
        layoutDirection = LAYOUT_DIRECTION_RTL
        layoutParams = LayoutParams(dp(200f).toInt(), LayoutParams.WRAP_CONTENT)

        addView(buildHeader())
        bodyView = buildBody().also {
            addView(it, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6f).toInt() })
        }
        bannerView = buildBanner().also {
            addView(it, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6f).toInt() })
        }
        addView(fenText, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6f).toInt() })
        addView(moveText, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(3f).toInt() })
        buttonsView = buildButtons().also {
            addView(it, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8f).toInt() })
        }
    }

    private fun buildHeader(): View {
        val header = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        dot.setBackgroundColor(0xFF2A3446.toInt())
        header.addView(dot, LayoutParams(dp(7f).toInt(), dp(7f).toInt()))
        header.addView(label("ChessVision", 12f, 0xFFE9EEF6.toInt()).apply { setTypeface(typeface, Typeface.BOLD) },
            LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { leftMargin = dp(6f).toInt() })
        header.addView(statusText, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { leftMargin = dp(6f).toInt() })
        header.addView(View(context), LayoutParams(0, 1, 1f))
        collapseGlyph.setOnClickListener { setCollapsed(!collapsed) }
        header.addView(collapseGlyph, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { rightMargin = dp(10f).toInt() })
        val close = label("\u2715", 13f, 0xFF9AA7BC.toInt())
        close.setOnClickListener { onClose?.invoke() }
        header.addView(close)
        return header
    }

    /**
     * Folds the card down to its header, so it covers one line of the board instead of a third of it.
     * The score stays visible in the header while folded (the score view lives in the body, so folding
     * keeps the status line and the dot, which is the part a player checks at a glance).
     */
    fun setCollapsed(value: Boolean) {
        collapsed = value
        bodyView?.visibility = if (value) GONE else VISIBLE
        bannerView?.visibility = if (value) GONE else VISIBLE
        fenText.visibility = if (value) GONE else VISIBLE
        moveText.visibility = if (value) GONE else VISIBLE
        buttonsView?.visibility = if (value) GONE else VISIBLE
        collapseGlyph.text = if (value) "\u25B8" else "\u25BE"
        requestLayout()
    }

    private fun buildBody(): View {
        val row = LinearLayout(context).apply { orientation = HORIZONTAL }
        row.addView(evalBar, LayoutParams(dp(14f).toInt(), dp(78f).toInt()))
        val column = LinearLayout(context).apply { orientation = VERTICAL }
        column.addView(scoreText)
        column.addView(depthText)
        column.addView(bestText, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(4f).toInt() })
        row.addView(column, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = dp(10f).toInt() })
        return row
    }

    private fun buildBanner(): View {
        banner.orientation = VERTICAL
        banner.setBackgroundColor(0x1FFFB454)
        banner.setPadding(dp(8f).toInt(), dp(6f).toInt(), dp(8f).toInt(), dp(6f).toInt())
        val title = label(context.getString(R.string.overlay_live_play_title), 11f, 0xFFFFB454.toInt()).apply { setTypeface(typeface, Typeface.BOLD) }
        banner.addView(title)
        banner.addView(label(context.getString(R.string.overlay_live_play_body), 10f, 0xFF9AA7BC.toInt()))
        banner.visibility = View.GONE
        return banner
    }

    private fun buildButtons(): View {
        val row = LinearLayout(context).apply { orientation = HORIZONTAL }
        analyzeButton.setOnClickListener { onAnalyze?.invoke() }
        appButton.setOnClickListener { onOpenApp?.invoke() }
        row.addView(analyzeButton)
        row.addView(appButton, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { leftMargin = dp(8f).toInt() })
        return row
    }

    /** Pushes the current app state into the card. */
    fun render(
        training: Boolean,
        captureActive: Boolean,
        overlayVisible: Boolean,
        score: EngineScore?,
        depth: Int,
        thinking: Boolean,
        bestMove: String?,
        fen: String?,
        lastMove: String?,
        guard: ReviewGuard.State,
    ) {
        val suggestions = training && guard.suggestionsAllowed && captureActive
        // With review off there is nothing to show, but the button must still lead somewhere.
        dot.setBackgroundColor(if (captureActive) 0xFF3DDC97.toInt() else 0xFFFF6B6B.toInt())
        statusText.text = context.getString(if (captureActive) R.string.overlay_review else R.string.overlay_idle)
        evalBar.setScore(if (suggestions) score else null)
        scoreText.text = if (!suggestions) "-" else (score?.let { scoreTextOf(it) } ?: "-")
        scoreText.setTextColor(if (score?.isMate == true) 0xFFFFB454.toInt() else 0xFFE9EEF6.toInt())
        depthText.text = when {
            depth > 0 -> context.getString(R.string.overlay_depth, depth)
            thinking -> context.getString(R.string.overlay_thinking)
            else -> context.getString(R.string.overlay_no_analysis)
        }
        bestText.text = when {
            !training -> context.getString(R.string.overlay_tap_to_review)
            !suggestions -> context.getString(R.string.overlay_suggestions_paused)
            bestMove != null -> context.getString(R.string.overlay_best, bestMove)
            else -> context.getString(R.string.overlay_tap_analyze)
        }
        bestText.setTextColor(if (suggestions) 0xFF3DDC97.toInt() else 0xFFFFB454.toInt())
        banner.visibility = if (!guard.suggestionsAllowed) View.VISIBLE else View.GONE
        fenText.text = fen ?: context.getString(R.string.overlay_no_board)
        moveText.text = lastMove?.let { context.getString(R.string.overlay_last_move, it) } ?: ""
        // Review off: the button turns review on. Review on: it asks for analysis.
        analyzeButton.text = context.getString(if (!training) R.string.overlay_review else R.string.overlay_analyze)
        analyzeButton.isEnabled = fen != null && (if (training) suggestions else true)
        analyzeButton.alpha = if (analyzeButton.isEnabled) 1f else 0.4f
    }

    private fun scoreTextOf(score: EngineScore): String {
        score.mateIn?.let { return "M$it" }
        val cp = score.centipawns ?: return "-"
        return String.format("%+.2f", cp / 100.0)
    }

    private fun label(text: String, sizeSp: Float, color: Int): TextView = TextView(context).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
        setTextColor(color)
        includeFontPadding = false
        // One alignment for every line: start of the card, which under the RTL direction above is the right
        // edge. FIRST_STRONG keeps a line that starts with Latin (a move, a score) reading the way it should.
        gravity = Gravity.START or Gravity.CENTER_VERTICAL
        textDirection = TEXT_DIRECTION_FIRST_STRONG
    }

    private fun pill(text: String, accent: Int): TextView = label(text, 11f, accent).apply {
        setPadding(dp(12f).toInt(), dp(6f).toInt(), dp(12f).toInt(), dp(6f).toInt())
        background = GradientDrawable().apply {
            cornerRadius = dp(10f)
            setColor(0x1A3DDC97)
            setStroke(dp(1f).toInt(), 0x803DDC97.toInt())
        }
    }

    private fun dp(value: Float): Float = value * resources.displayMetrics.density
}

/** Vertical evaluation bar, white share grows from the bottom. */
class EvalBarView(context: Context) : View(context) {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var whiteShare = 0.5f
    private val rect = RectF()

    fun setScore(score: EngineScore?) {
        whiteShare = when {
            score == null -> 0.5f
            score.mateIn != null -> if (score.mateIn > 0) 1f else 0f
            score.centipawns != null -> (0.5f + score.centipawns.coerceIn(-800, 800) / 1600f).coerceIn(0.03f, 0.97f)
            else -> 0.5f
        }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val radius = width / 2f
        rect.set(0f, 0f, width.toFloat(), height.toFloat())
        paint.color = 0xFF1B2230.toInt()
        canvas.drawRoundRect(rect, radius, radius, paint)
        val whiteHeight = height * whiteShare
        rect.set(0f, height - whiteHeight, width.toFloat(), height.toFloat())
        paint.color = 0xFFF7FAFF.toInt()
        canvas.save()
        canvas.clipRect(rect)
        canvas.drawRoundRect(RectF(0f, 0f, width.toFloat(), height.toFloat()), radius, radius, paint)
        canvas.restore()
        paint.color = 0xFF2A3446.toInt()
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2f
        rect.set(1f, 1f, width - 1f, height - 1f)
        canvas.drawRoundRect(rect, radius, radius, paint)
        paint.style = Paint.Style.FILL
    }
}
