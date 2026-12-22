package com.chessvision.ai.core.overlay

import android.app.Service
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Build
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import com.chessvision.ai.AppContainer
import com.chessvision.ai.MainActivity
import com.chessvision.ai.core.capture.CaptureService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * The floating analysis card shown above other apps.
 *
 * It is an application-overlay window so it stays visible while the user looks at a board in
 * another app. The card is dragged as a whole; its content is refreshed from the shared vision
 * state a few times a second, which is far cheaper than a per-frame recomposition.
 */
class OverlayController(
    private val service: Service,
    private val container: AppContainer,
) {
    private val windowManager: WindowManager =
        service.getSystemService(Service.WINDOW_SERVICE) as WindowManager

    private var view: OverlayHudView? = null
    private var params: WindowManager.LayoutParams? = null
    private var boardLayer: OverlayBoardLayer? = null
    private var scope: CoroutineScope? = null
    private var renderJob: Job? = null

    val isShowing: Boolean get() = view != null

    fun canDrawOverlays(): Boolean = Settings.canDrawOverlays(service)

    fun show() {
        if (view != null) return
        if (!canDrawOverlays()) return

        // Built from an Arabic context: a service context does not inherit the application's forced
        // locale, so without this the card came out in the device's language.
        val hud = OverlayHudView(service.withArabicLocale())
        hud.onAnalyze = {
            val training = container.training
            if (!training.isTraining()) {
                // Fail-closed default: the first tap means "review this board", not "suggest moves".
                service.startService(
                    CaptureService.trainingIntent(service, enabled = true)
                )
            } else {
                service.startService(CaptureService.commandIntent(service, CaptureService.ACTION_ANALYZE_NOW))
            }
        }
        hud.onOpenApp = {
            service.startActivity(
                Intent(service, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            )
        }
        hud.onClose = {
            service.startService(CaptureService.commandIntent(service, CaptureService.ACTION_STOP))
        }

        val layoutParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            if (Build.VERSION.SDK_INT >= 26) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_PHONE
            },
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 24
            y = 220
        }

        var lastX = 0
        var lastY = 0
        hud.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    lastX = event.rawX.toInt()
                    lastY = event.rawY.toInt()
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    layoutParams.x += event.rawX.toInt() - lastX
                    layoutParams.y += event.rawY.toInt() - lastY
                    lastX = event.rawX.toInt()
                    lastY = event.rawY.toInt()
                    runCatching { windowManager.updateViewLayout(hud, layoutParams) }
                    true
                }
                else -> false
            }
        }

        try {
            windowManager.addView(hud, layoutParams)
            view = hud
            params = layoutParams
            startRendering()
        } catch (t: Throwable) {
            view = null
            params = null
        }
    }

    private fun showDrawingLayer(): OverlayBoardLayer? {
        boardLayer?.let { return it }
        val layer = OverlayBoardLayer(service)
        val full = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            // On Android 12+, transparent Canvas pixels alone do not make an overlay
            // touch-through. The window opacity must also be below the system threshold.
            alpha = 0.65f
        }
        if (Build.VERSION.SDK_INT >= 31) {
            val input = service.getSystemService(android.hardware.input.InputManager::class.java)
            full.alpha = minOf(full.alpha, input?.maximumObscuringOpacityForTouch ?: 0f)
            if (full.alpha <= 0f) return null
        }
        return runCatching {
            windowManager.addView(layer, full)
            boardLayer = layer
            layer
        }.getOrNull()
    }

    /**
     * Hides the arrow and highlight layer for the instant a frame is captured, and shows it again after.
     *
     * The overlay is drawn on top of the board, so it is part of what the screen capture sees: measured in
     * the harness, drawing the arrow and two highlights on `v2_100` turned a legal 62/64 read into
     * "BLACK has 9 pawns". Hiding it at the source is the fix; reading around it was tried and did not
     * work. The HUD is a separate view and stays visible - the user still needs to see the state.
     */
    fun setHiddenForCapture(hidden: Boolean) {
        val layer = boardLayer ?: return
        layer.post { layer.alpha = if (hidden) 0f else 1f }
    }

    /** True when the drawing layer is currently hidden for a capture. */
    fun drawingLayerHidden(): Boolean = (boardLayer?.alpha ?: 1f) == 0f

    private fun hideDrawingLayer() {
        boardLayer?.let { runCatching { windowManager.removeViewImmediate(it) } }
        boardLayer = null
    }

    private fun startRendering() {
        val coroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        scope = coroutineScope
        renderJob = coroutineScope.launch {
            while (isActive) {
                val hud = view ?: break
                // The in-app buttons must never sit underneath our floating card.
                val foreground = container.visionState.calibrationFrames.isForeground()
                hud.visibility = if (foreground) android.view.View.GONE else android.view.View.VISIBLE
                if (foreground) {
                    hideDrawingLayer()
                    delay(100)
                    continue
                }
                val capture = container.visionState.capture.value
                val engine = container.engine.state.value
                val board = container.visionState.trackedBoard.value
                val guard = container.guard.state()
                val training = capture.active && container.training.isTraining()
                val match = training && board != null && engine.fen == board.fen
                hud.render(
                    training = training,
                    captureActive = capture.active,
                    overlayVisible = capture.overlayVisible,
                    score = if (match) engine.score else null,
                    depth = if (match) engine.depth else 0,
                    thinking = match && engine.thinking,
                    bestMove = if (match) engine.bestMove else null,
                    fen = board?.fen,
                    lastMove = container.visionState.lastMove.value?.san,
                    guard = guard,
                )
                val suggestion = if (match && guard.suggestionsAllowed) {
                    engine.bestMove?.let { com.chessvision.ai.core.engine.Analysis.parseUci(it, board?.fen ?: "") }
                } else null
                val recognition = container.visionState.recognition.value
                if (suggestion != null && recognition != null &&
                    !container.visionState.calibrationFrames.isForeground()
                ) {
                    // The quad is in analysis-image pixels; the layer draws in screen pixels.
                    val analysisWidth = container.visionState.lastLuma?.width ?: 0
                    val screenWidth = service.resources.displayMetrics.widthPixels
                    val layerScale = if (analysisWidth > 0) screenWidth.toFloat() / analysisWidth else 1f
                    showDrawingLayer()?.update(
                        quad = recognition.quad,
                        move = suggestion,
                        doubts = recognition.squaresNeedingReview.toSet(),
                        flipped = recognition.rotation != 0,
                        scale = layerScale,
                    )
                } else {
                    hideDrawingLayer()
                }
                delay(400)
            }
        }
    }

    fun hide() {
        renderJob?.cancel()
        renderJob = null
        scope?.cancel()
        scope = null
        view?.let { runCatching { windowManager.removeView(it) } }
        view = null
        params = null
        hideDrawingLayer()
    }
}
