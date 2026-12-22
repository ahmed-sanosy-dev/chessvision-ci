package com.chessvision.ai

import android.app.Application
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import kotlin.math.roundToInt
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.chessvision.ai.core.chess.Board
import com.chessvision.ai.core.chess.PositionValidator
import com.chessvision.ai.core.vision.BoardReader
import com.chessvision.ai.core.vision.PieceClassifier
import com.chessvision.ai.core.vision.RecognitionResult
import com.chessvision.ai.core.vision.LumaImage
import com.chessvision.ai.core.vision.TemplateBank
import com.chessvision.ai.core.vision.ThemeSignature
import com.chessvision.ai.data.AnalysisEntity
import com.chessvision.ai.data.GameEntity
import com.chessvision.ai.data.MoveEntity
import com.chessvision.ai.ui.screens.HistoryEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.max

data class ImportedBoard(
    val image: LumaImage,
    val result: RecognitionResult,
)

/**
 * Owns the app-level actions: starting capture, importing a screenshot, saving sessions and
 * learning piece templates from a board the user has confirmed.
 */
/**
 * The share of pieces a freshly learned bank must read back on the frame it was learned from before it is
 * saved. Measured: a bank that passes this reads 64/64 on that board; the one that failed (0.774) could not
 * read its own frame at all.
 */
const val TEMPLATE_SAVE_GATE = 0.98f

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val container = (application as ChessVisionApp).container
    val visionState = container.visionState
    val engineState = container.engine.state
    val training = container.training.training
    val settings = container.settings.settings

    /** Squares the reader could not read, kept so the UI can point at them instead of only saying "no". */
    val unclearSquares = MutableStateFlow<List<Int>>(emptyList())

    private val _imported = MutableStateFlow<ImportedBoard?>(null)
    val imported: StateFlow<ImportedBoard?> = _imported.asStateFlow()

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    /** The board currently being reviewed: an import, or the live recognised board. */
    private val _reviewBoard = MutableStateFlow(Board.startPosition())
    val reviewBoard: StateFlow<Board> = _reviewBoard.asStateFlow()

    val validation = MutableStateFlow(PositionValidator.validate(Board.startPosition()))

    val history: StateFlow<List<HistoryEntry>> = container.database.games().observeAll()
        .map { games -> games.map { HistoryEntry(it.id, it.title, it.currentFen, it.moveCount, it.updatedAt, it.source) } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun clearMessage() {
        _message.value = null
    }

    fun setMessage(text: String) {
        _message.value = text
    }

    // ---- capture -----------------------------------------------------------------

    private val _hasGuideFrame = MutableStateFlow(false)
    val hasGuideFrame = _hasGuideFrame.asStateFlow()

    fun setCaptureForeground(foreground: Boolean) {
        visionState.calibrationFrames.setForeground(foreground, android.os.SystemClock.elapsedRealtime())
        if (foreground) _hasGuideFrame.value = visionState.calibrationFrames.latestBoard() != null
    }

    private val guideFile = android.util.AtomicFile(java.io.File(application.noBackupFilesDir, "setup-board.bin"))
    private val _guideImage = MutableStateFlow<LumaImage?>(null)
    val guideImage = _guideImage.asStateFlow()

    private val _importImage = MutableStateFlow<LumaImage?>(null)
    val importImage = _importImage.asStateFlow()

    fun advanceGuide(step: Int) = container.settings.update {
        it.copy(setupStep = com.chessvision.ai.core.capture.SetupGuide.advance(it.setupStep, step))
    }

    fun skipGuide() {
        container.settings.update { it.copy(setupStep = 5) }
        _guideImage.value = null
        guideFile.delete()
    }

    fun selectGuideFrame() {
        val frame = visionState.calibrationFrames.latestBoard() ?: return
        if (settings.value.setupStep != 1 || _busy.value) return
        _busy.value = true
        viewModelScope.launch {
            val saved = withContext(Dispatchers.IO) {
                runCatching {
                    val output = guideFile.startWrite()
                    try {
                        val stream = java.io.DataOutputStream(java.io.BufferedOutputStream(output))
                        stream.writeInt(frame.image.width)
                        stream.writeInt(frame.image.height)
                        frame.image.data.forEach { stream.writeByte(it) }
                        stream.flush()
                        guideFile.finishWrite(output)
                    } catch (error: Exception) {
                        guideFile.failWrite(output)
                        throw error
                    }
                }.isSuccess
            }
            _busy.value = false
            if (saved && settings.value.setupStep == 1) {
                _guideImage.value = frame.image
                advanceGuide(1)
            } else {
                guideFile.delete()
                if (!saved) _message.value = getApplication<Application>().getString(R.string.msg_setup_frame_not_saved)
            }
        }
    }

    init {
        // One bank per board theme: when a board of a different theme appears, switch to the bank taught
        // for it. When there is none, keep the current bank but say so instead of pretending it fits.
        viewModelScope.launch {
            visionState.recognition.collect { result ->
                if (result == null) return@collect
                val theme = themeKeyOf(result, null)
                if (theme == container.loadedTheme) {
                    bankThemeMismatch = false
                    return@collect
                }
                if (container.loadTemplatesFor(theme)) {
                    bankThemeMismatch = false
                    _message.value = getApplication<Application>().getString(R.string.msg_templates_loaded)
                } else {
                    bankThemeMismatch = true
                }
            }
        }
        if (settings.value.setupStep in 2..3) viewModelScope.launch {
            val image = withContext(Dispatchers.IO) {
                runCatching {
                    java.io.DataInputStream(java.io.BufferedInputStream(guideFile.openRead())).use { stream ->
                        val w = stream.readInt()
                        val h = stream.readInt()
                        require(w in 1..5000 && h in 1..5000 && w.toLong() * h <= 8_000_000L)
                        LumaImage(w, h, IntArray(w * h) { stream.readUnsignedByte() })
                    }
                }.getOrNull()
            }
            _guideImage.value = image
            if (image == null) {
                if (settings.value.setupStep in 2..3) container.settings.update { it.copy(setupStep = 0) }
            } else if (settings.value.setupStep == 3) {
                val quad = container.parseQuad(settings.value.manualQuad)
                if (quad != null) setManualQuad(image, quad, false) {}
            }
        }
    }

    fun onCaptureStarted() {
        visionState.capture.value = visionState.capture.value.copy(active = true, error = null)
    }

    fun onCaptureStopped() {
        visionState.capture.value = visionState.capture.value.copy(active = false, overlayVisible = false)
    }

    fun startEngine() {
        viewModelScope.launch(Dispatchers.IO) {
            val ok = container.engine.ensureStarted()
            if (!ok) _message.value = container.engine.state.value.error ?: getApplication<Application>().getString(R.string.msg_engine_did_not_start)
        }
    }

    /**
     * Analysis is refused unless the position is legal.
     *
     * A recognised board can be impossible - two kings, a pawn on the back rank, the side that just
     * moved left in check. Analysing that produces a confident answer to a question nobody asked, so
     * the app says the position is not legal and asks for a correction instead.
     */
    fun analyze(fen: String) {
        val board = Board.fromFen(fen)
        if (board == null) {
            _message.value = getApplication<Application>().getString(R.string.msg_invalid_fen)
            return
        }
        val check = PositionValidator.validate(board)
        if (!check.isLegal) {
            _message.value = getApplication<Application>().getString(R.string.msg_not_legal_position, check.problems.firstOrNull() ?: "?" )
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            container.engine.analyze(fen)
        }
    }

    fun analyzeReviewBoard() {
        analyze(_reviewBoard.value.fen)
    }

    fun stopAnalysis() = container.engine.stopAnalysis()

    // ---- import ------------------------------------------------------------------

    fun importScreenshot(uri: Uri) {
        viewModelScope.launch {
            _busy.value = true
            val outcome = withContext(Dispatchers.IO) {
                runCatching {
                    val resolver = getApplication<Application>().contentResolver
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
                    val scale = max(1, max(bounds.outWidth, bounds.outHeight) / 1400)
                    val options = BitmapFactory.Options().apply { inSampleSize = scale }
                    val bitmap = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
                        ?: error(getApplication<Application>().getString(R.string.msg_could_not_decode))
                    val argb = IntArray(bitmap.width * bitmap.height)
                    bitmap.getPixels(argb, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
                    val luma = LumaImage.fromArgb(argb, bitmap.width, bitmap.height)
                    val classifier = PieceClassifier(container.templateBank)
                    val unsure = mutableListOf<Int>()
                    val (result, reason) = BoardReader.readOutcomeWithUnsure(luma, classifier, null, unsure = unsure)
                    Triple(luma, result, if (result == null) unsure to reason else emptyList<Int>() to "")

                }
            }
            _busy.value = false
            outcome.onSuccess { (image, recognised, refused) ->
                _importImage.value = image
                if (recognised == null) {
                    _imported.value = null
                    val (unsure, reason) = refused
                    // "Not readable" on its own reads as a broken app. Say which squares are unclear, and let
                    // the review screen point at them: the reason comes from the reader, the squares from the
                    // classifier's own doubts.
                    _message.value = if (unsure.isEmpty()) {
                        getApplication<Application>().getString(R.string.msg_open_corners_mark)
                    } else {
                        "مش قادر أقرا اللوحة — ${unsure.size} خانة مش واضحة. افتح المراجعة عليهم. ($reason)"
                    }
                    unclearSquares.value = unsure
                    return@onSuccess
                }
                unclearSquares.value = emptyList()
                val imported = ImportedBoard(image, recognised)
                _imported.value = imported
                _reviewBoard.value = imported.result.board
                validation.value = PositionValidator.validate(imported.result.board)
                val unsure = imported.result.squaresNeedingReview.size
                // A read whose corners could not be checked against the board's own grid is published, but
                // never as if it were confirmed: the user is told to look at the corners when the numbers
                // are wrong (the parent's rule, measured: such a read can be 54/64).
                val cornersUnconfirmed = !imported.result.gridConfirmed
                _message.value = when {
                    cornersUnconfirmed ->
                        "الأركان مش متأكدة — راجعها لو الأرقام غلط. القراءة اتعملت بـ${(imported.result.confidence * 100).toInt()}% ثقة"
                    unsure == 0 -> getApplication<Application>().getString(R.string.msg_board_recognised_confidence, (imported.result.confidence * 100).toInt())
                    else -> getApplication<Application>().getString(R.string.msg_board_recognised_unsure, unsure)
                }
            }.onFailure { error ->
                _message.value = error.message ?: getApplication<Application>().getString(R.string.msg_import_failed)
            }
        }
    }

    // ---- review / correction -----------------------------------------------------

    fun setReviewBoard(board: Board) {
        _reviewBoard.value = board
        validation.value = PositionValidator.validate(board)
    }

    fun setSquare(square: Int, piece: com.chessvision.ai.core.chess.Piece?) {
        setReviewBoard(_reviewBoard.value.withPiece(square, piece))
    }

    fun setSideToMove(color: com.chessvision.ai.core.chess.Color) {
        setReviewBoard(_reviewBoard.value.copy(sideToMove = color))
    }

    fun resetReviewToStart() {
        setReviewBoard(Board.startPosition())
    }

    fun loadFen(fen: String): Boolean {
        val board = Board.fromFen(fen)
        if (board == null) {
            _message.value = getApplication<Application>().getString(R.string.msg_invalid_fen)
            return false
        }
        setReviewBoard(board)
        return true
    }

    /**
     * Teaches the recogniser the piece design of the board currently loaded, so later captures of
     * the same app classify by template instead of by silhouette guesswork.
     */
    /**
     * The theme of a recognised board, as the key its learned bank is stored under: the two square colours
     * and the cell size, each bucketed, because two boards that differ in any of them need separate banks.
     */
    private fun themeKeyOf(result: RecognitionResult, image: LumaImage?): String {
        val key = image?.let { ThemeSignature.of(it, result.quad, result.lightMean, result.darkMean) }
            ?: ThemeSignature.Key(result.lightMean, result.darkMean, result.quad.sideEstimate / 8f, 0, 0f)
        // A frame captured without colour keeps the brightness-only key, so banks already taught on the
        // capture path stay readable; only the hue-bearing key can split two flat themes apart.
        if (image?.rgb == null) {
            return "L%d-D%d-C%d".format((key.light / 8f).roundToInt(), (key.dark / 8f).roundToInt(), (key.cell / 4f).roundToInt())
        }
        return key.render()
    }

    /**
     * The share of the confirmed board a bank reads back on this frame. Used to compare a bank about to be
     * saved against the one already stored for the same theme: measured with tools/ThemeTransfer, a bank
     * taught on one board can drop another board under the same key from 64/64 to 0/64, so a save must not
     * replace a bank that reads this frame better.
     */
    private fun readAgreement(
        bank: TemplateBank,
        image: LumaImage,
        quad: com.chessvision.ai.core.vision.BoardQuad,
        board: com.chessvision.ai.core.chess.Board,
        rotation: Int,
    ): Float {
        val result = BoardReader.readOutcome(image, PieceClassifier(bank), board, quad, rotation, false).first
            ?: return 0f
        var correct = 0
        for (i in 0 until 64) {
            if (result.board.squares[i] == board.squares[i]) correct++
        }
        return correct / 64f
    }

    /**
     * Why this bank must not be saved, or null when it may be. Two rules, both measured: the templates must
     * read back every square of the confirmed board (100%, not "most"), and they must not replace a bank
     * stored for the same theme key that reads this frame better than they do.
     */
    private fun refuseToSave(themeKey: String, agreement: Float, previousRead: Float?): String? {
        // Nothing was learned at all: the corners do not sit on the board's own grid, so every template
        // would be cut from the wrong cell (measured: a grid a quarter cell off learns 32 templates that
        // verify against themselves and then read 57/64 on the correct grid).
        if (agreement == 0f) {
            container.templateBank.clear()
            android.util.Log.i("CVLEARN", "refused theme=$themeKey new=0 previous=${previousRead ?: "none"} reason=corners")
            return getApplication<Application>().getString(R.string.msg_learn_not_saved_corners)
        }
        if (agreement < 1f) {
            container.templateBank.clear()
            android.util.Log.i("CVLEARN", "refused theme=$themeKey new=$agreement previous=${previousRead ?: "none"} reason=read-back")
            return getApplication<Application>().getString(R.string.msg_learn_not_saved_readback, (agreement * 100).toInt())
        }
        if (previousRead != null && previousRead > agreement) {
            container.templateBank.clear()
            android.util.Log.i("CVLEARN", "refused theme=$themeKey new=$agreement previous=$previousRead reason=worse")
            return getApplication<Application>().getString(R.string.msg_learn_not_saved_worse, (previousRead * 100).toInt(), (agreement * 100).toInt())
        }
        return null
    }

    fun learnFromImportedBoard() {
        val importedBoard = _imported.value
        if (importedBoard == null) {
            _message.value = getApplication<Application>().getString(R.string.msg_import_or_capture_first)
            return
        }
        val themeKey = themeKeyOf(importedBoard.result, importedBoard.image)
        viewModelScope.launch(Dispatchers.Default) {
            val (learned, agreement) = BoardReader.learnTemplates(
                image = importedBoard.image,
                quad = importedBoard.result.quad,
                board = _reviewBoard.value,
                rotation = importedBoard.result.rotation,
                classifier = PieceClassifier(container.templateBank),
                bank = container.templateBank,
            )
            val previousBank = container.storedBankFor(themeKey)
            val previousRead = previousBank?.let {
                readAgreement(it, importedBoard.image, importedBoard.result.quad, _reviewBoard.value, importedBoard.result.rotation)
            }
            val blocked = refuseToSave(themeKey, agreement, previousRead)
            if (blocked != null) {
                _message.value = blocked
                return@launch
            }
            container.persistTemplates(themeKey)
            android.util.Log.i(
                "CVLEARN",
                "saved theme=$themeKey previous=${previousRead ?: "none"} new=$agreement learned=$learned",
            )
            _message.value = getApplication<Application>().getString(R.string.msg_templates_saved_check, learned, (agreement * 100).toInt())
        }
    }

    fun learnFromLiveFrame() {
        val frame = calibratedLive ?: visionState.calibrationFrames.latestBoard()
        val image = frame?.image
        val result = frame?.result
        if (image == null || result == null) {
            _message.value = getApplication<Application>().getString(R.string.msg_start_capture_board_first)
            return
        }
        val themeKey = themeKeyOf(result, image)
        viewModelScope.launch(Dispatchers.Default) {
            val (learned, agreement) = BoardReader.learnTemplates(
                image = image,
                quad = result.quad,
                board = _reviewBoard.value,
                rotation = result.rotation,
                classifier = PieceClassifier(container.templateBank),
                bank = container.templateBank,
            )
            val previousBank = container.storedBankFor(themeKey)
            val previousRead = previousBank?.let {
                readAgreement(it, image, result.quad, _reviewBoard.value, result.rotation)
            }
            val blocked = refuseToSave(themeKey, agreement, previousRead)
            if (blocked != null) {
                _message.value = blocked
                return@launch
            }
            container.persistTemplates(themeKey)
            android.util.Log.i(
                "CVLEARN",
                "saved theme=$themeKey previous=${previousRead ?: "none"} new=$agreement learned=$learned",
            )
            _message.value = getApplication<Application>().getString(R.string.msg_templates_saved, learned, (agreement * 100).toInt()) +
                getApplication<Application>().getString(R.string.msg_templates_check_note)
            if (learned > 0 && image === _guideImage.value) {
                advanceGuide(3)
                _guideImage.value = null
                guideFile.delete()
            }
        }
    }

    fun clearTemplates() {
        container.templateBank.clear()
        container.persistTemplates()
        _message.value = getApplication<Application>().getString(R.string.msg_templates_cleared)
    }

    /**
     * True when the reader has templates for the board it is looking at.
     *
     * Measured on the device and on the JVM: with only the built-in templates the reader returns nothing for
     * a real game frame, so an empty bank means the app cannot read this board at all, and the Live screen
     * says so instead of showing an empty FEN.
     */
    val templatesTaught: Boolean get() = container.templateBank.size > 0

    /** How many piece templates the reader holds for the current theme. */
    fun templateCount(): Int = container.templateBank.size

    /** Teaches the recogniser from the start position of a board already on screen. */
    fun learnFromStartPosition() {
        val frame = calibratedLive ?: visionState.calibrationFrames.latestBoard()
        val image = frame?.image
        val result = frame?.result
        if (image == null || result == null) {
            _message.value = getApplication<Application>().getString(R.string.msg_start_capture_start_first)
            return
        }
        _reviewBoard.value = Board.startPosition()
        learnFromLiveFrame()
    }

    /** True when the bank in the reader was taught on a different board theme. */
    var bankThemeMismatch: Boolean = false
        private set

    /**
     * What the user sees about the learned templates: a count and, when it applies, the theme warning.
     *
     * It used to print the per-piece counts and the theme hash ("BR x3, BN x3 ... theme H-C..."), which is
     * diagnostics on a screen the user reads. The detail goes to logcat instead.
     */
    fun templateSummary(): String {
        val counts = container.templateBank.counts()
        if (counts.isEmpty()) return getApplication<Application>().getString(R.string.templates_none_learned)
        val total = counts.values.sum()
        android.util.Log.i(
            "CVLEARN",
            "templates " + counts.entries.joinToString(", ") { "${it.key} x${it.value}" } +
                " theme=" + container.loadedTheme.ifEmpty { "unset" } +
                " mismatch=" + bankThemeMismatch,
        )
        return getApplication<Application>().getString(
            if (bankThemeMismatch) R.string.templates_other_theme else R.string.templates_count,
            total,
        )
    }

    // ---- persistence -------------------------------------------------------------

    fun saveCurrentBoard(note: String = "") {
        val board = _reviewBoard.value
        val engine = container.engine.state.value
        viewModelScope.launch(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            val gameId = container.database.games().insert(
                GameEntity(
                    title = getApplication<Application>().getString(R.string.history_review_title, java.text.SimpleDateFormat("d MMM HH:mm", java.util.Locale.getDefault()).format(java.util.Date(now))),
                    createdAt = now,
                    updatedAt = now,
                    startFen = board.fen,
                    currentFen = board.fen,
                    moveCount = 0,
                    source = if (_imported.value != null) "screenshot" else "capture",
                    note = note,
                )
            )
            engine.bestMove?.let { move ->
                container.database.moves().insert(
                    MoveEntity(
                        gameId = gameId,
                        ply = 1,
                        uci = move,
                        san = com.chessvision.ai.core.engine.Analysis.parseUci(move, board.fen)?.san ?: move,
                        fenAfter = board.fen,
                        evalCp = engine.score?.centipawns,
                        mateIn = engine.score?.mateIn,
                        createdAt = now,
                    )
                )
            }
            if (engine.score != null || engine.bestMove != null) {
                container.database.analyses().insert(
                    AnalysisEntity(
                        gameId = gameId,
                        fen = board.fen,
                        depth = engine.depth,
                        evalCp = engine.score?.centipawns,
                        mateIn = engine.score?.mateIn,
                        bestMove = engine.bestMove,
                        principalVariation = engine.principalVariation.joinToString(" "),
                        nodes = engine.nodes,
                        createdAt = now,
                    )
                )
            }
            withContext(Dispatchers.Main) { _message.value = getApplication<Application>().getString(R.string.msg_session_saved) }
        }
    }

    fun deleteGame(id: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            container.database.games().byId(id)?.let { container.database.games().delete(it) }
        }
    }

    // ---- calibration ---------------------------------------------------------------

    private var calibratedLive: com.chessvision.ai.core.capture.VisionState.BoardFrame? = null

    /** Retains the exact photo the user tapped. Imported coordinates do not alter live capture. */
    fun setManualQuad(image: LumaImage, quad: com.chessvision.ai.core.vision.BoardQuad, fromImport: Boolean, ready: () -> Unit) {
        viewModelScope.launch {
            val outcome = withContext(Dispatchers.Default) {
                // A finger cannot land within the few pixels a read needs: measured on a real phone frame, 10 px
                // of error on a 60 px cell turns 64/64 into a refusal. So the corners are snapped to the board's
                // own grid lines first, and the snapped quad is what gets saved and read.
                val classifier = PieceClassifier(container.templateBank)
                // Three tries, in order of how much they trust the finger: the corners refined onto the
                // board's own lines, the corners exactly as tapped, and finally the automatic detection.
                // The read is the judge; the first one that returns a board wins. Measured on a real phone
                // frame with taps displaced up to 25 px: the refined grid alone read 8 of 11, and the sweep
                // is what covers the other three.
                val refined = com.chessvision.ai.core.vision.BoardDetector.refineFrom(image, quad)
                val auto = com.chessvision.ai.core.vision.BoardDetector.detect(image)?.quad
                val attempts = listOfNotNull(refined, quad, auto)
                var outcome: Pair<com.chessvision.ai.core.vision.BoardQuad, com.chessvision.ai.core.vision.RecognitionResult>? = null
                for (candidate in attempts) {
                    val read = BoardReader.read(image, classifier, null, forcedQuad = candidate, requireGrid = false)
                    if (read != null) { outcome = candidate to read; break }
                }
                outcome
            }
            if (outcome == null) {
                _message.value = "الأركان مش مظبوطة على الرقعة. جرّب تاني وخلّي كل ركن جوه واحد من مربعات الأطراف الأربعة، مش على الحد الأبيض."
                return@launch
            }
            val (snappedQuad, result) = outcome
            val text = listOf(
                snappedQuad.x0, snappedQuad.y0, snappedQuad.x1, snappedQuad.y1,
                snappedQuad.x2, snappedQuad.y2, snappedQuad.x3, snappedQuad.y3,
            ).joinToString(",") { it.toString() }
            if (fromImport) {
                _imported.value = ImportedBoard(image, result)
            } else {
                _imported.value = null
                calibratedLive = com.chessvision.ai.core.capture.VisionState.BoardFrame(image, result)
                container.settings.update { it.copy(manualQuad = text) }
                if (image === _guideImage.value) advanceGuide(2)
                container.frameProcessor.setReferenceBoard(result.board)
            }
            setReviewBoard(result.board)
            _message.value = if (fromImport) "اللقطة جاهزة للمراجعة" else "أركان الرقعة اتحفظت"
            ready()
        }
    }

    /** The quad the automatic detector suggests for this frame, or null when it finds no board. */
    fun suggestQuad(image: LumaImage): com.chessvision.ai.core.vision.BoardQuad? =
        com.chessvision.ai.core.vision.BoardDetector.detect(image)?.quad

    /**
     * Reads the board with corners the user is still dragging, for the live preview.
     *
     * Same two tries the save path uses (refined grid, then the corners as placed) minus the automatic
     * detection, so the preview tells the user what their own rectangle does rather than silently
     * substituting a detection result.
     */
    fun readForPreview(
        image: LumaImage,
        quad: com.chessvision.ai.core.vision.BoardQuad,
    ): com.chessvision.ai.core.vision.RecognitionResult? {
        val classifier = PieceClassifier(container.templateBank)
        val refined = com.chessvision.ai.core.vision.BoardDetector.refineFrom(image, quad)
        for (candidate in listOf(refined, quad)) {
            val read = BoardReader.read(image, classifier, null, forcedQuad = candidate, requireGrid = false)
            if (read != null) return read
        }
        return null
    }

    fun clearManualQuad() {
        container.settings.update { it.copy(manualQuad = "") }
        _message.value = getApplication<Application>().getString(R.string.msg_corners_cleared)
    }

    /** Teaches the recogniser from the board as it is on screen now. */
    fun learnFromCurrentBoard() = learnFromLiveFrame()

    fun resumeReviewMode() {
        visionState.guard.value = container.guard.resumeReview(System.currentTimeMillis())
    }

    fun acknowledgeReviewMode() {
        container.settings.update { it.copy(reviewModeAcknowledged = true) }
    }

    // ---- settings ----------------------------------------------------------------

    fun setDepth(value: Int) = container.settings.update { it.copy(engineDepth = value.coerceIn(6, 30)) }
    fun setAnalyzeTime(ms: Int) = container.settings.update { it.copy(analyzeTimeMs = ms.coerceIn(100, 5000)) }
    fun setThreads(value: Int) = container.settings.update { it.copy(engineThreads = value.coerceIn(1, 8)) }
    fun setHash(value: Int) = container.settings.update { it.copy(engineHashMb = value.coerceIn(16, 512)) }
    fun setAutoAnalyze(value: Boolean) = container.settings.update { it.copy(autoAnalyze = value) }
    fun setOverlayEnabled(value: Boolean) = container.settings.update { it.copy(overlayEnabled = value) }
    fun setShowBestMove(value: Boolean) = container.settings.update { it.copy(showBestMove = value) }
    fun setCaptureFps(value: Int) = container.settings.update { it.copy(captureFps = value.coerceIn(1, 4)) }
    fun setLiveGuard(value: Boolean) = container.settings.update { it.copy(liveGuardEnabled = value) }
    fun setConfidenceThreshold(value: Float) = container.settings.update { it.copy(confidenceThreshold = value) }

    override fun onCleared() {
        super.onCleared()
        container.engine.shutdown()
    }
}
