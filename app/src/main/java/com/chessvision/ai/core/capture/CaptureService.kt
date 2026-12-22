package com.chessvision.ai.core.capture

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import com.chessvision.ai.core.vision.Tuning
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.util.Log
import com.chessvision.ai.AppContainer
import com.chessvision.ai.ChessVisionApp
import com.chessvision.ai.MainActivity
import com.chessvision.ai.R
import com.chessvision.ai.core.overlay.OverlayController
import com.chessvision.ai.core.vision.LumaImage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.min

/**
 * Foreground service that owns the MediaProjection session.
 *
 * It captures frames on a timer, converts them to luma, and hands them to the vision pipeline. The
 * projection is created only after the user grants it through the system dialog, and the service is
 * started as a mediaProjection foreground service first, which is what Android 14+ requires.
 */
class CaptureService : Service() {

    companion object {
        private const val TAG = "CaptureService"
        private const val CHANNEL_ID = "chessvision_capture"
        private const val NOTIFICATION_ID = 4201
        private const val PREVIEW_MAX_WIDTH = 180
        private const val ANALYSIS_MAX_WIDTH = 640

        const val ACTION_START = "com.chessvision.ai.START_CAPTURE"
        const val ACTION_STOP = "com.chessvision.ai.STOP_CAPTURE"
        const val ACTION_TOGGLE_OVERLAY = "com.chessvision.ai.TOGGLE_OVERLAY"
        const val ACTION_TOGGLE_PAUSE = "com.chessvision.ai.TOGGLE_PAUSE"
        const val ACTION_ANALYZE_NOW = "com.chessvision.ai.ANALYZE_NOW"
        private const val ACTION_SET_TRAINING = "com.chessvision.ai.SET_TRAINING"
        private const val EXTRA_TRAINING_ENABLED = "training_enabled"

        fun trainingIntent(context: Context, enabled: Boolean): Intent =
            commandIntent(context, ACTION_SET_TRAINING).putExtra(EXTRA_TRAINING_ENABLED, enabled)

        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_RESULT_DATA = "result_data"

        fun startIntent(context: Context, resultCode: Int, data: Intent): Intent =
            Intent(context, CaptureService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_RESULT_CODE, resultCode)
                putExtra(EXTRA_RESULT_DATA, data)
            }

        fun commandIntent(context: Context, action: String): Intent =
            Intent(context, CaptureService::class.java).setAction(action)
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var captureJob: Job? = null
    private var overlay: OverlayController? = null
    private var projectionThread: HandlerThread? = null
    private var frameWidth = 0
    private var frameHeight = 0

    private lateinit var container: AppContainer
    private val vision get() = container.visionState

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            Log.i(TAG, "MediaProjection stopped by the system")
            stopCapture("Screen capture stopped")
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        container = (application as ChessVisionApp).container
        container.training.reset()
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                startForegroundSafely()
                val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, 0)
                val data: Intent? = if (Build.VERSION.SDK_INT >= 33) {
                    intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(EXTRA_RESULT_DATA)
                }
                if (data == null) {
                    vision.capture.value = vision.capture.value.copy(active = false, error = "Missing screen-capture permission result")
                } else {
                    beginProjection(resultCode, data)
                }
            }
            ACTION_STOP -> stopCapture(null)
            ACTION_TOGGLE_OVERLAY -> toggleOverlay()
            ACTION_TOGGLE_PAUSE -> {
                val paused = !vision.capture.value.paused
                vision.capture.value = vision.capture.value.copy(paused = paused)
                if (paused) captureJob?.cancel() else if (vision.capture.value.active) startLoop()
            }
            ACTION_SET_TRAINING -> {
                val requested = intent.getBooleanExtra(EXTRA_TRAINING_ENABLED, false)
                val training = container.training
                synchronized(training) {
                    val changed = training.setTraining(requested && projection != null)
                    if (changed && !training.shouldAnalyze(isLiveCapture = true)) container.engine.stopAnalysis()
                }
                if (projection == null) stopSelf(startId)
            }
            ACTION_ANALYZE_NOW -> {
                // Live capture is diagnosis only: the engine is never asked about a board that is on
                // screen while a game may be running. Analysis happens in review mode, on the board
                // the app shows, after the user has confirmed it.
                if (projection == null || !container.training.shouldAnalyze(isLiveCapture = true)) {
                    vision.capture.value = vision.capture.value.copy(
                        error = "Analysis is off during live play. Turn on training mode if this is your own training game.",
                    )
                } else {
                    vision.trackedBoard.value?.let {
                        analyzeTrainingBoard(it)
                    }
                }
            }
            else -> startForegroundSafely()
        }
        return START_NOT_STICKY
    }

    private fun startForegroundSafely() {
        val notification = buildNotification("Screen capture running", "ChessVision AI is reading the board on screen")
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun beginProjection(resultCode: Int, data: Intent) {
        if (resultCode == 0) {
            vision.capture.value = vision.capture.value.copy(active = false, error = "Screen capture permission was not granted")
            stopSelf()
            return
        }
        try {
            val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            val mediaProjection = manager.getMediaProjection(resultCode, data)
            if (mediaProjection == null) {
                vision.capture.value = vision.capture.value.copy(active = false, error = "MediaProjection could not be created")
                stopSelf()
                return
            }
            projection = mediaProjection
            projectionThread = HandlerThread("chessvision-projection").also { it.start() }
            mediaProjection.registerCallback(projectionCallback, Handler(projectionThread!!.looper))

            // The REAL display size, not the app window's: resources.displayMetrics excludes the
            // status and navigation bars, so a VirtualDisplay built from it mirrors the screen
            // squashed into a shorter buffer. That is not a cosmetic issue - it stretches every
            // square into a rectangle, which is exactly what a square-grid reader cannot cope with.
            // Measured on the emulator: displayMetrics 1080x2209 against a 1080x2400 screen.
            val realMetrics = android.util.DisplayMetrics()
            @Suppress("DEPRECATION")
            (getSystemService(Context.WINDOW_SERVICE) as android.view.WindowManager)
                .defaultDisplay.getRealMetrics(realMetrics)
            val metrics = realMetrics
            frameWidth = metrics.widthPixels
            frameHeight = metrics.heightPixels
            val density = metrics.densityDpi

            val reader = ImageReader.newInstance(frameWidth, frameHeight, PixelFormat.RGBA_8888, 3)
            imageReader = reader
            virtualDisplay = mediaProjection.createVirtualDisplay(
                "ChessVisionCapture",
                frameWidth,
                frameHeight,
                density,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                reader.surface,
                null,
                null,
            )
            vision.capture.value = vision.capture.value.copy(active = true, error = null, paused = false)
            if (container.settings.settings.value.overlayEnabled) showOverlay()
            startLoop()
        } catch (t: Throwable) {
            Log.e(TAG, "projection failed", t)
            vision.capture.value = vision.capture.value.copy(active = false, error = "Screen capture failed: ${t.message}")
            stopSelf()
        }
    }

    private fun startLoop() {
        captureJob?.cancel()
        captureJob = scope.launch {
            val fps = container.settings.settings.value.captureFps.coerceIn(1, 5)
            val interval = 1000L / fps
            while (isActive) {
                if (!vision.capture.value.paused) {
                    val started = System.currentTimeMillis()
                    grabFrame()
                    val spent = System.currentTimeMillis() - started
                    delay(max(50L, interval - spent))
                } else {
                    delay(250)
                }
            }
        }
    }

    /**
     * A frame captured with the arrow layer hidden.
     *
     * Frames already queued in the reader were captured while the layer was still drawn, so they are
     * discarded and the call waits - bounded - for one that arrives after the layer is hidden. The layer
     * is shown again as soon as that frame is in hand, not after a fixed delay.
     */
    private fun acquireCleanFrame(reader: ImageReader): Image? {
        val overlay = overlay
        if (overlay == null || Tuning.float("cv.overlayHide", 1f) <= 0f) return reader.acquireLatestImage()
        // The contract is CleanFrameGate's, and it is asserted in tools/CleanFrameGateTest: hidden before
        // anything is acquired, the queued frame thrown away, the frame that is read is one captured while the
        // layer was hidden, the layer always restored, and an empty budget ends as a reported miss rather than
        // silence. Measured: a frame captured with the layer drawn reads 0/64 where the clean one reads 64/64.
        var frame: Image? = null
        val gate = CleanFrameGate(
            hideLayer = { overlay.setHiddenForCapture(true) },
            showLayer = { overlay.setHiddenForCapture(false) },
            discardQueued = { reader.acquireLatestImage()?.close() },
            takeFrame = {
                frame = reader.acquireLatestImage()
                frame != null
            },
            elapsedMs = { android.os.SystemClock.elapsedRealtime() },
            pause = { Thread.sleep(it) },
        )
        val outcome = gate.acquire()
        if (!outcome.taken) {
            android.util.Log.w(
                "CVCAPTURE",
                "no clean frame within ${outcome.waitedMs} ms (${outcome.polls} polls); reading whatever is there",
            )
        }
        return frame ?: reader.acquireLatestImage()
    }

    /** Counts frames that carry no picture, so the UI can say so instead of showing an empty board. */
    private fun noteFrameQuality(image: com.chessvision.ai.core.vision.LumaImage) {
        val stats = com.chessvision.ai.core.capture.CaptureHealth.statsOf(
            image.width, image.height, image.data, image.rgb,
        )
        val state = vision.capture.value
        val next = if (stats.isBlack) state.blankFrames + 1 else 0
        vision.capture.value = state.copy(blankFrames = next, lastStats = stats)
    }

    private fun grabFrame() {
        val reader = imageReader ?: return
        var image: Image? = null
        try {
            image = acquireCleanFrame(reader) ?: return
            val ticket = vision.calibrationFrames.beginFrame(android.os.SystemClock.elapsedRealtime()) ?: return
            val luma = toLuma(image, ANALYSIS_MAX_WIDTH)
            // A frame with no picture in it is not a board with no pieces: count it so the screen can say the
            // device is not handing over its content, instead of showing an empty board as if it read one.
            noteFrameQuality(luma)
            val preview = toPreview(image, PREVIEW_MAX_WIDTH)
            val result = container.frameProcessor.process(luma, ticket) ?: return
            val quad = result?.quad
            vision.lastFramePreview.value = FramePreview(
                width = preview.first,
                height = preview.second,
                argb = preview.third,
                boardLeft = quad?.x0 ?: 0f,
                boardTop = quad?.y0 ?: 0f,
                boardSize = quad?.sideEstimate ?: 0f,
            )
            val board = vision.trackedBoard.value
            if (board != null) {
                vision.guard.value = container.guard.tick(System.currentTimeMillis())
                val settings = container.settings.settings.value
                val guardState = container.guard.state()
                val engineState = container.engine.state.value
                // Live analysis only while the training switch is on for this session, and only for a
                // position that is actually legal: an illegal read used to kill the engine process.
                if (container.training.shouldAnalyze(isLiveCapture = true) &&
                    settings.autoAnalyze &&
                    com.chessvision.ai.core.chess.PositionValidator.validate(board).isLegal &&
                    engineState.fen != board.fen &&
                    !engineState.thinking
                ) {
                    analyzeTrainingBoard(board)
                }
            }
        } catch (t: Throwable) {
            Log.w(TAG, "frame dropped: ${t.message}")
            vision.capture.value = vision.capture.value.copy(error = "Frame read failed: ${t.message}")
        } finally {
            image?.close()
        }
    }

    private fun analyzeTrainingBoard(board: com.chessvision.ai.core.chess.Board) {
        synchronized(container.training) {
            if (container.training.shouldAnalyze(isLiveCapture = true) && com.chessvision.ai.core.chess.PositionValidator.validate(board).isLegal) {
                container.engine.analyze(board.fen)
            }
        }
    }

    /** Converts an RGBA_8888 frame into a downscaled luma image for the vision pipeline. */
    private fun toLuma(image: Image, maxWidth: Int): LumaImage {
        val plane = image.planes[0]
        val buffer = plane.buffer
        val rowStride = plane.rowStride
        val pixelStride = plane.pixelStride
        val width = image.width
        val height = image.height
        // Integer division gave step = 1 for a 1080 px frame and a 640 px target, so nothing was
        // downscaled and every frame stayed 1080x2400 (report R-3). Round up instead.
        val step = max(1, kotlin.math.ceil(width.toDouble() / maxWidth.toDouble()).toInt())
        val outW = max(1, width / step)
        val outH = max(1, height / step)
        val data = IntArray(outW * outH)
        val row = ByteArray(rowStride)
        for (y in 0 until outH) {
            val srcY = y * step
            buffer.position(min(buffer.limit(), srcY * rowStride))
            val toRead = min(rowStride, buffer.remaining())
            buffer.get(row, 0, toRead)
            for (x in 0 until outW) {
                val off = (x * step) * pixelStride
                if (off + 2 < toRead) {
                    val r = row[off].toInt() and 0xFF
                    val g = row[off + 1].toInt() and 0xFF
                    val b = row[off + 2].toInt() and 0xFF
                    data[y * outW + x] = (r * 77 + g * 150 + b * 29) shr 8
                }
            }
        }
        return LumaImage(outW, outH, data)
    }

    /** Small ARGB copy used by the in-app preview. */
    private fun toPreview(image: Image, maxWidth: Int): Triple<Int, Int, IntArray> {
        val plane = image.planes[0]
        val buffer = plane.buffer
        val rowStride = plane.rowStride
        val pixelStride = plane.pixelStride
        val width = image.width
        val height = image.height
        // Integer division gave step = 1 for a 1080 px frame and a 640 px target, so nothing was
        // downscaled and every frame stayed 1080x2400 (report R-3). Round up instead.
        val step = max(1, kotlin.math.ceil(width.toDouble() / maxWidth.toDouble()).toInt())
        val outW = max(1, width / step)
        val outH = max(1, height / step)
        val pixels = IntArray(outW * outH)
        val row = ByteArray(rowStride)
        for (y in 0 until outH) {
            val srcY = y * step
            buffer.position(min(buffer.limit(), srcY * rowStride))
            val toRead = min(rowStride, buffer.remaining())
            buffer.get(row, 0, toRead)
            for (x in 0 until outW) {
                val off = (x * step) * pixelStride
                if (off + 2 < toRead) {
                    val r = row[off].toInt() and 0xFF
                    val g = row[off + 1].toInt() and 0xFF
                    val b = row[off + 2].toInt() and 0xFF
                    pixels[y * outW + x] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                }
            }
        }
        return Triple(outW, outH, pixels)
    }

    private fun showOverlay() {
        if (overlay == null) overlay = OverlayController(this, container)
        overlay?.show()
        vision.capture.value = vision.capture.value.copy(overlayVisible = true)
    }

    private fun hideOverlay() {
        overlay?.hide()
        vision.capture.value = vision.capture.value.copy(overlayVisible = false)
    }

    private fun toggleOverlay() {
        if (vision.capture.value.overlayVisible) hideOverlay() else showOverlay()
    }

    private fun stopCapture(message: String?) {
        container.training.reset()
        captureJob?.cancel()
        captureJob = null
        overlay?.hide()
        overlay = null
        try { virtualDisplay?.release() } catch (_: Throwable) {}
        virtualDisplay = null
        try { imageReader?.close() } catch (_: Throwable) {}
        imageReader = null
        try { projection?.unregisterCallback(projectionCallback) } catch (_: Throwable) {}
        try { projection?.stop() } catch (_: Throwable) {}
        projection = null
        projectionThread?.quitSafely()
        projectionThread = null
        vision.capture.value = vision.capture.value.copy(
            active = false,
            overlayVisible = false,
            paused = false,
            error = message,
        )
        container.engine.stopAnalysis()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        stopCapture(null)
        scope.cancel()
        super.onDestroy()
    }

    private fun createChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Screen capture",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Shows while ChessVision AI is reading the board on screen"
                setShowBadge(false)
            }
            manager.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(title: String, text: String): Notification {
        val openApp = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stop = PendingIntent.getService(
            this,
            1,
            commandIntent(this, ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val builder = if (Build.VERSION.SDK_INT >= 26) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        return builder
            .setContentTitle(title)
            .setContentText(text)
            .setSmallIcon(R.drawable.ic_stat_capture)
            .setOngoing(true)
            .setContentIntent(openApp)
            .addAction(Notification.Action.Builder(null, "Stop", stop).build())
            .build()
    }
}
