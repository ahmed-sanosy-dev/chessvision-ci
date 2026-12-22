package com.chessvision.ai.core.capture

import com.chessvision.ai.core.chess.Board
import com.chessvision.ai.core.chess.Move
import com.chessvision.ai.core.guard.ReviewGuard
import com.chessvision.ai.core.vision.RecognitionResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Live state of the screen-capture pipeline, shared by the service, the overlay and the UI. */
class VisionState {

    data class Capture(
        val active: Boolean = false,
        val overlayVisible: Boolean = false,
        val framesProcessed: Int = 0,
        val lastFrameAt: Long = 0,
        val lastFrameMillis: Long = 0,
        val error: String? = null,
        val paused: Boolean = false,
        /**
         * Frames in a row that came back empty or black. A device or an Android build that will not hand over
         * screen content looks exactly like this, and the user has to be told rather than shown an empty board.
         */
        val blankFrames: Int = 0,
        /** What the last captured frame actually held, so a black frame is never reported as "no board". */
        val lastStats: FrameStats? = null,
    )

    val capture = MutableStateFlow(Capture())
    val recognition = MutableStateFlow<RecognitionResult?>(null)
    val trackedBoard = MutableStateFlow<Board?>(null)
    val lastMove = MutableStateFlow<Move?>(null)
    val guard = MutableStateFlow(ReviewGuard.State())
    data class BoardFrame(val image: com.chessvision.ai.core.vision.LumaImage, val result: RecognitionResult)
    val calibrationFrames = CalibrationFrames<BoardFrame>()
    val lastFramePreview = MutableStateFlow<FramePreview?>(null)

    /** Newest analysed frame, kept outside the flows so template learning can reuse it. */
    @Volatile
    var lastLuma: com.chessvision.ai.core.vision.LumaImage? = null

    val captureFlow: StateFlow<Capture> = capture.asStateFlow()
    val recognitionFlow: StateFlow<RecognitionResult?> = recognition.asStateFlow()
    val boardFlow: StateFlow<Board?> = trackedBoard.asStateFlow()
    val guardFlow: StateFlow<ReviewGuard.State> = guard.asStateFlow()
    val moveFlow: StateFlow<Move?> = lastMove.asStateFlow()
    val previewFlow: StateFlow<FramePreview?> = lastFramePreview.asStateFlow()

    fun reset() {
        recognition.value = null
        trackedBoard.value = null
        lastMove.value = null
        guard.value = ReviewGuard.State()
        lastFramePreview.value = null
    }
}

/** Small preview of the captured frame so the user can see what the app is looking at. */
data class FramePreview(
    val width: Int,
    val height: Int,
    val argb: IntArray,
    val boardLeft: Float = 0f,
    val boardTop: Float = 0f,
    val boardSize: Float = 0f,
)
