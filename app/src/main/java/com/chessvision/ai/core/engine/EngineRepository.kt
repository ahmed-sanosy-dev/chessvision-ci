package com.chessvision.ai.core.engine

import android.content.Context
import android.util.Log
import com.chessvision.ai.data.SettingsRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicReference

data class EngineState(
    val running: Boolean = false,
    val ready: Boolean = false,
    val fen: String? = null,
    val depth: Int = 0,
    val score: EngineScore? = null,
    val principalVariation: List<String> = emptyList(),
    val nodes: Long = 0,
    val nps: Long = 0,
    val bestMove: String? = null,
    val thinking: Boolean = false,
    val error: String? = null,
    val binaryPath: String? = null,
)

/**
 * Owns the single Stockfish process and turns its UCI chatter into UI state.
 *
 * Analysis is requested per position and is cancellable: when the board changes, the previous
 * search is stopped so the overlay never shows a verdict for a position that is no longer on
 * screen.
 */
class EngineRepository(
    private val context: Context,
    private val settings: SettingsRepository,
) {
    private val _state = MutableStateFlow(EngineState())
    val state: StateFlow<EngineState> = _state.asStateFlow()

    private val engineRef = AtomicReference<UciEngine?>(null)
    private var appliedThreads = -1
    private var appliedHash = -1

    @Synchronized
    fun ensureStarted(): Boolean {
        engineRef.get()?.let { if (it.isRunning) return true }
        val binary = StockfishLocator.locate(context) ?: StockfishLocator.installFromAssets(context)
        if (binary == null) {
            _state.value = _state.value.copy(error = "Stockfish binary missing from the APK")
            return false
        }
        val engine = UciEngine(
            command = listOf(binary.absolutePath),
            workingDir = binary.parentFile,
            threads = settings.settings.value.engineThreads,
            hashMb = settings.settings.value.engineHashMb,
            listener = object : EngineListener {
                override fun onInfo(depth: Int, score: EngineScore?, pv: List<String>, nodes: Long, nps: Long, timeMs: Long) {
                    _state.value = _state.value.copy(
                        depth = depth,
                        score = score,
                        principalVariation = pv,
                        nodes = nodes,
                        nps = nps,
                        thinking = true,
                        error = null,
                    )
                }

                override fun onBestMove(moveUci: String?) {
                    _state.value = _state.value.copy(bestMove = moveUci, thinking = false)
                }

                override fun onError(message: String) {
                    Log.w("ChessVision", "engine: $message")
                    _state.value = _state.value.copy(error = message)
                }
            },
        )
        val started = engine.start()
        engineRef.set(engine)
        appliedThreads = settings.settings.value.engineThreads
        appliedHash = settings.settings.value.engineHashMb
        _state.value = _state.value.copy(
            running = started,
            ready = started,
            binaryPath = binary.absolutePath,
            error = if (started) null else "Engine failed to start",
        )
        return started
    }

    /**
     * Analyses [fen] with a time budget.
     *
     * The budget (500 ms by default) is what makes a verdict appear a moment after a move; the
     * depth ceiling only stops a fast device from over-thinking. Threads and hash are re-sent
     * whenever the user changes them, so the settings screen actually reaches the engine.
     */
    fun analyze(
        fen: String,
        movetimeMs: Long = settings.settings.value.analyzeTimeMs.toLong(),
        maxDepth: Int = settings.settings.value.engineDepth,
    ) {
        val engine = engineRef.get()
        if (engine == null || !engine.isRunning) {
            if (!ensureStarted()) return
        }
        val active = engineRef.get() ?: return
        val wantedThreads = settings.settings.value.engineThreads
        val wantedHash = settings.settings.value.engineHashMb
        if (wantedThreads != appliedThreads || wantedHash != appliedHash) {
            active.applyOptions(wantedThreads, wantedHash)
            appliedThreads = wantedThreads
            appliedHash = wantedHash
        }
        active.stopAnalysis()
        _state.value = _state.value.copy(
            fen = fen,
            depth = 0,
            score = null,
            principalVariation = emptyList(),
            bestMove = null,
            thinking = true,
            error = null,
        )
        active.analyze(fen, movetimeMs = movetimeMs, maxDepth = maxDepth)
    }

    fun stopAnalysis() {
        engineRef.get()?.stopAnalysis()
        _state.value = _state.value.copy(thinking = false)
    }

    fun shutdown() {
        engineRef.getAndSet(null)?.stop()
        _state.value = EngineState()
    }
}
