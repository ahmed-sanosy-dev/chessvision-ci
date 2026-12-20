package com.chessvision.ai.core.engine

import com.chessvision.ai.core.chess.Board
import com.chessvision.ai.core.chess.Move
import com.chessvision.ai.core.chess.MoveGen
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** One line of engine evaluation. */
data class EngineScore(val centipawns: Int?, val mateIn: Int?) {
    val isMate: Boolean get() = mateIn != null

    /** Centipawns from White's point of view, mate mapped to a large number. */
    fun whiteCentipawns(): Int = when {
        mateIn != null -> if (mateIn > 0) 100000 - mateIn * 100 else -100000 - mateIn * 100
        centipawns != null -> centipawns
        else -> 0
    }

    fun toText(sideToMove: com.chessvision.ai.core.chess.Color): String = when {
        mateIn != null -> {
            val plies = if (mateIn > 0) mateIn else mateIn
            val mover = if (sideToMove == com.chessvision.ai.core.chess.Color.WHITE) "White" else "Black"
            val winner = if ((mateIn > 0) == (sideToMove == com.chessvision.ai.core.chess.Color.WHITE)) "White" else "Black"
            "Mate in ${kotlin.math.abs(plies)} for $winner"
        }
        centipawns != null -> String.format("%+.2f", centipawns / 100.0)
        else -> "-"
    }
}

/** A complete analysis snapshot for one position. */
data class Analysis(
    val fen: String,
    val depth: Int,
    val score: EngineScore?,
    val bestMoveUci: String?,
    val principalVariation: List<String>,
    val nodes: Long,
    val nps: Long,
    val timeMs: Long,
) {
    val bestMove: Move? get() = bestMoveUci?.let { parseUci(it, fen) }

    companion object {
        fun parseUci(uci: String, fen: String): Move? {
            if (uci.length < 4) return null
            val board = Board.fromFen(fen) ?: return null
            return MoveGen.legalMoves(board).firstOrNull { it.uci == uci }
        }
    }
}

/** Progress callbacks; all arrive on the engine's reader thread. */
interface EngineListener {
    fun onInfo(depth: Int, score: EngineScore?, pv: List<String>, nodes: Long, nps: Long, timeMs: Long)
    fun onBestMove(moveUci: String?)
    fun onEngineLine(line: String) {}
    fun onError(message: String)
}

/**
 * A UCI chess engine driven over stdin/stdout.
 *
 * The same class runs the bundled Stockfish binary on Android (launched from the app's native
 * library directory) and a desktop Stockfish in unit tests, so the protocol handling that ships
 * is the protocol handling that was tested.
 */
class UciEngine(
    private val command: List<String>,
    private val workingDir: java.io.File? = null,
    private val threads: Int = 1,
    private val hashMb: Int = 16,
    private val listener: EngineListener,
    /** Optional tap on every line sent to the engine, used by tests and for debugging. */
    private val commandTrace: ((String) -> Unit)? = null,
) {
    private var process: Process? = null
    private var writer: OutputStreamWriter? = null
    private val running = AtomicBoolean(false)
    private var readerThread: Thread? = null
    private val ready = Object()
    private var uciOk = false
    private var currentFen: String = Board.START_FEN
    /** True between a `go` and its `bestmove`; a new search waits for the previous one to finish. */
    @Volatile private var awaitingBestmove = false
    @Volatile private var pending: (() -> Unit)? = null
    @Volatile private var stopSent = false

    val isRunning: Boolean get() = running.get() && process?.isAlive == true

    /** Launches the engine and completes the UCI handshake. Returns true when the engine answered. */
    fun start(timeoutMs: Long = 8000): Boolean {
        if (isRunning) return true
        val pb = ProcessBuilder(command)
        workingDir?.let { pb.directory(it) }
        pb.redirectErrorStream(true)
        val proc = pb.start()
        process = proc
        writer = OutputStreamWriter(proc.outputStream, Charsets.UTF_8)
        running.set(true)
        readerThread = Thread({ readLoop(proc) }, "uci-engine-reader").apply {
            isDaemon = true
            start()
        }
        send("uci")
        val deadline = System.currentTimeMillis() + timeoutMs
        synchronized(ready) {
            while (!uciOk && System.currentTimeMillis() < deadline) {
                ready.wait(120)
            }
        }
        if (!uciOk) {
            listener.onError("Engine did not answer the UCI handshake")
            stop()
            return false
        }
        applyOptions(threads, hashMb)
        return true
    }

    /** Sends the engine's option lines and waits for it to acknowledge them. */
    fun applyOptions(threads: Int, hashMb: Int) {
        for (line in UciCommands.startup(threads, hashMb)) send(line)
    }

    fun send(command: String) {
        commandTrace?.invoke(command)
        val w = writer ?: return
        try {
            w.write(command)
            w.write("\n")
            w.flush()
        } catch (e: Exception) {
            listener.onError("Engine write failed: ${e.message}")
        }
    }

    /**
     * Starts analysis of [fen] with a time budget.
     *
     * The budget is what makes a verdict appear quickly after a move; [maxDepth] only stops the
     * search from running past a sensible ceiling on a fast device.
     */
    fun analyze(fen: String, movetimeMs: Long, maxDepth: Int = UciCommands.DEFAULT_MAX_DEPTH) {
        currentFen = fen
        // Stockfish does not tag its output with a search id, so the only way to be sure a `bestmove`
        // belongs to the position on screen is to not have two searches in flight. If a search is still
        // finishing after `stop`, this one waits for its `bestmove` before it is sent (report R-5): a
        // stale bestmove used to arrive after the new `go` and be reported as the new position's move.
        if (awaitingBestmove) {
            pending = { sendSearch(fen, movetimeMs, maxDepth) }
            return
        }
        sendSearch(fen, movetimeMs, maxDepth)
    }

    private fun sendSearch(fen: String, movetimeMs: Long, maxDepth: Int) {
        awaitingBestmove = true
        send(UciCommands.position(fen))
        send(UciCommands.search(movetimeMs, maxDepth))
    }

    fun stopAnalysis() {
        // Stop only makes sense while a search is in flight, and only once: sending it twice would leave
        // the queue waiting for a second `bestmove` that never comes.
        if (!awaitingBestmove || stopSent) return
        stopSent = true
        send("stop")
    }

    fun newGame() = send("ucinewgame")

    fun stop() {
        running.set(false)
        try { writer?.close() } catch (_: Exception) {}
        process?.let {
            try {
                it.waitFor(300, TimeUnit.MILLISECONDS)
            } catch (_: Exception) {
            }
            it.destroy()
        }
        process = null
        writer = null
    }

    private fun readLoop(proc: Process) {
        try {
            val reader = BufferedReader(InputStreamReader(proc.inputStream))
            while (running.get()) {
                val line = reader.readLine() ?: break
                listener.onEngineLine(line)
                handleLine(line)
            }
        } catch (e: Exception) {
            if (running.get()) listener.onError("Engine read failed: ${e.message}")
        }
    }

    private fun handleLine(line: String) {
        when {
            line == "uciok" -> {
                uciOk = true
                synchronized(ready) { ready.notifyAll() }
            }
            line.startsWith("info ") -> parseInfo(line)
            line.startsWith("bestmove") -> {
                val move = line.split(" ").getOrNull(1)?.takeIf { it != "(none)" }
                val queued = pending
                pending = null
                awaitingBestmove = false
                stopSent = false
                // A search that was superseded must not report its move: the queued search's result is
                // the one that belongs to the board on screen.
                if (queued == null) listener.onBestMove(move)
                queued?.invoke()
            }
            line.startsWith("id name") -> {}
            else -> {}
        }
    }

    private fun parseInfo(line: String) {
        val tokens = line.split(" ")
        var depth = 0
        var cp: Int? = null
        var mate: Int? = null
        var nodes = 0L
        var nps = 0L
        var time = 0L
        val pv = ArrayList<String>()
        var i = 1
        while (i < tokens.size) {
            when (tokens[i]) {
                "depth" -> { depth = tokens.getOrNull(i + 1)?.toIntOrNull() ?: depth; i += 2 }
                "nodes" -> { nodes = tokens.getOrNull(i + 1)?.toLongOrNull() ?: nodes; i += 2 }
                "nps" -> { nps = tokens.getOrNull(i + 1)?.toLongOrNull() ?: nps; i += 2 }
                "time" -> { time = tokens.getOrNull(i + 1)?.toLongOrNull() ?: time; i += 2 }
                "score" -> {
                    when (tokens.getOrNull(i + 1)) {
                        "cp" -> { cp = tokens.getOrNull(i + 2)?.toIntOrNull(); i += 3 }
                        "mate" -> { mate = tokens.getOrNull(i + 2)?.toIntOrNull(); i += 3 }
                        else -> i += 2
                    }
                }
                "pv" -> {
                    var j = i + 1
                    while (j < tokens.size) { pv.add(tokens[j]); j++ }
                    i = tokens.size
                }
                else -> i++
            }
        }
        if (depth > 0) {
            listener.onInfo(depth, EngineScore(cp, mate), pv, nodes, nps, time)
        }
    }
}
