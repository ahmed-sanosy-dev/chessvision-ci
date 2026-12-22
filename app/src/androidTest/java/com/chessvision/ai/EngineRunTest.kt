package com.chessvision.ai

import android.content.Context
import android.content.Intent
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.chessvision.ai.core.chess.Board
import com.chessvision.ai.core.engine.Analysis
import com.chessvision.ai.core.engine.EngineListener
import com.chessvision.ai.core.engine.EngineScore
import com.chessvision.ai.core.engine.StockfishLocator
import com.chessvision.ai.core.engine.UciEngine
import com.chessvision.ai.core.guard.ReviewGuard
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The engine proof: a real board on a real screen, read by the shipping reader, analysed by the
 * bundled Stockfish binary running on the device.
 *
 * Nothing here is mocked. The board comes from the helper app through the real MediaProjection
 * capture, the FEN is whatever the reader produced, and the move that comes back is checked against
 * the legal moves of that same position. The guard is exercised in the same test because the app's
 * rule - analysis for training and review, never for a game in progress - is part of shipping.
 */
@RunWith(AndroidJUnit4::class)
class EngineRunTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private lateinit var device: UiDevice
    private val context: Context get() = ApplicationProvider.getApplicationContext()

    private val midFen = "r1bqkb1r/pppp1ppp/2n2n2/4p3/2B1P3/5N2/PPPP1PPP/RNBQK2R w KQkq - 4 4"

    @Before
    fun prepare() {
        device = UiDevice.getInstance(instrumentation)
        shell("pm grant com.chessvision.ai.debug android.permission.POST_NOTIFICATIONS")
        shell("appops set com.chessvision.ai.debug SYSTEM_ALERT_WINDOW allow")
        runCatching {
            val app = context as ChessVisionApp
            app.container.settings.update {
                it.copy(overlayEnabled = false, reviewModeAcknowledged = true, setupStep = 5)
            }
        }
        device.pressHome()
    }

    @Test
    fun stockfishAnalysesThePositionTheReaderRead() {
        // The engine itself is proven by EngineSelfTest on a fixed FEN; this test only adds the capture
        // path in front of it, which the emulator cannot deliver. It runs on real hardware.
        CaptureAvailability.skipCaptureOnEmulator("EngineRunTest.stockfishAnalysesThePositionTheReaderRead")
        assertTrue("BoardLab did not put a board on screen", openBoardLab(midFen))
        val rect = boardRect()
        assertNotNull("BoardLab never printed its rect", rect)
        setManualCorners(rect!!)
        assertTrue("capture did not start", startChessVisionAndCapture())

        val readFen = waitForSettledRead(70_000)
        log("screen read: $readFen")
        stopCapture()
        assertNotNull("the reader produced no position to analyse", readFen)
        val position = Board.fromFen(readFen!!)
        assertNotNull("the read FEN does not parse", position)

        val binary = StockfishLocator.locate(context) ?: StockfishLocator.installFromAssets(context)
        assertNotNull("no Stockfish binary in the app", binary)
        log("binary=${binary!!.absolutePath} executable=${binary.canExecute()} size=${binary.length()}")

        var bestMove: String? = null
        var lastScore: EngineScore? = null
        var lastDepth = 0
        var nodes = 0L
        val engine = UciEngine(
            command = listOf(binary.absolutePath),
            listener = object : EngineListener {
                override fun onInfo(depth: Int, score: EngineScore?, pv: List<String>, nodes: Long, nps: Long, timeMs: Long) {
                    lastDepth = depth
                    if (score != null) lastScore = score
                }

                override fun onBestMove(moveUci: String?) {
                    bestMove = moveUci
                }

                override fun onEngineLine(line: String) {
                    if (line.startsWith("info") && line.contains("nodes")) nodes++
                }

                override fun onError(message: String) {
                    log("engine error: $message")
                }
            },
        )
        assertTrue("Stockfish did not answer the UCI handshake", engine.start(30_000))
        try {
            engine.newGame()
            engine.analyze(readFen, movetimeMs = 2_500, maxDepth = 16)
            val deadline = System.currentTimeMillis() + 40_000
            while (bestMove == null && System.currentTimeMillis() < deadline) Thread.sleep(200)
        } finally {
            engine.stop()
        }

        log("bestmove=$bestMove depth=$lastDepth score=$lastScore")
        assertNotNull("Stockfish returned no move for the position on screen", bestMove)
        val move = Analysis.parseUci(bestMove!!, readFen)
        assertNotNull("Stockfish's move $bestMove is not legal in $readFen", move)
        assertTrue("Stockfish searched but reported no depth", lastDepth > 0)
        assertTrue("Stockfish reported no evaluation", lastScore != null)
        log("engine verdict: ${move!!.san} depth=$lastDepth score=${lastScore!!.toText(position!!.sideToMove)}")
    }

    @Test
    fun suggestionsAreOffUntilTheUserAsksForReview() {
        // Fail closed: a fresh controller must not suggest anything, whatever the pace.
        val training = com.chessvision.ai.core.guard.TrainingController()
        val guard = ReviewGuard()
        val calm = guard.onBoardChanged(1_000_000L)
        log("default training=${training.isTraining()} suggestions=${training.suggestionsAllowed(true, calm, true)}")
        assertTrue("a fresh session must not be in review mode", !training.isTraining())
        assertTrue(
            "no suggestions may appear before the user asks for review",
            !training.suggestionsAllowed(isLiveCapture = true, guard = calm, captureActive = true),
        )

        // The user asks for review explicitly, at a review pace: suggestions come back.
        training.setTraining(true)
        val allowed = training.suggestionsAllowed(true, calm, true)
        log("after review request suggestions=$allowed")
        assertTrue("review mode must allow suggestions at a review pace", allowed)

        // Review requested, but the board is changing at a live game's pace: still nothing.
        val live = ReviewGuard()
        live.onBoardChanged(1_000_000L)
        live.onBoardChanged(1_003_000L)
        val busy = live.onBoardChanged(1_006_000L)
        val underLivePace = training.suggestionsAllowed(true, busy, true)
        log("review mode under live pace suggestions=$underLivePace suspended=${busy.suspended}")
        assertTrue("a live game's pace must silence even an explicit review", !underLivePace)

        // No capture running means nothing to suggest about.
        assertTrue(
            "suggestions need a live capture",
            !training.suggestionsAllowed(true, calm, captureActive = false),
        )
    }

    @Test
    fun guardStopsSuggestionsWhenMovesArriveFast() {
        val guard = ReviewGuard()
        val base = 1_000_000L
        guard.onBoardChanged(base)
        guard.onBoardChanged(base + 3_000)
        val afterThird = guard.onBoardChanged(base + 6_000)
        log("guard after three fast moves: suspended=${afterThird.suspended} reason=${afterThird.reason}")
        assertTrue("a live game's pace must suspend suggestions", afterThird.suspended)
        assertTrue("suggestions must be off while suspended", !afterThird.suggestionsAllowed)

        // A deliberate review pace must not trip the guard.
        val review = ReviewGuard()
        review.onBoardChanged(base)
        review.onBoardChanged(base + 40_000)
        val slow = review.onBoardChanged(base + 80_000)
        log("guard at review pace: suspended=${slow.suspended}")
        assertTrue("stepping through a game must not suspend analysis", !slow.suspended)
    }

    // --- harness -----------------------------------------------------------------------------

    private fun log(message: String) = android.util.Log.i("CVENGINE", message)

    private fun shell(command: String) {
        runCatching { instrumentation.uiAutomation.executeShellCommand(command).close() }
    }

    private fun tapAny(vararg labels: String): Boolean {
        for (label in labels) {
            val node = device.findObject(By.text(label))
            if (node != null) {
                node.click()
                device.waitForIdle()
                return true
            }
        }
        return false
    }

    private fun openBoardLab(fen: String): Boolean {
        shell("am force-stop com.chessvision.boardlab")
        Thread.sleep(500)
        val placement = fen.substringBefore(' ')
        val cmd = "am start -n com.chessvision.boardlab/.BoardLabActivity " +
            "--es fen $placement --es set cb --ei cellDp 60 " +
            "--ei light ${Color.rgb(240, 217, 181)} --ei dark ${Color.rgb(181, 136, 99)}"
        repeat(3) { attempt ->
            shell(cmd)
            device.waitForIdle()
            if (device.wait(Until.hasObject(By.textContains("RECT=")), 20_000)) {
                Thread.sleep(500)
                log("BoardLab shown on attempt $attempt")
                return true
            }
        }
        return false
    }

    private fun boardRect(): IntArray? {
        val node = device.findObject(By.textContains("RECT="))
        val text = node?.text ?: return null
        log("boardlab status: $text")
        val part = text.substringAfter("RECT=", "").substringBefore(' ').split(',')
        if (part.size != 4) return null
        return part.mapNotNull { it.trim().toIntOrNull() }.toIntArray().takeIf { it.size == 4 }
    }

    private fun setManualCorners(rect: IntArray) {
        val quad = "${rect[0]},${rect[1]},${rect[2]},${rect[1]},${rect[2]},${rect[3]},${rect[0]},${rect[3]}"
        (context as ChessVisionApp).container.settings.update { it.copy(manualQuad = quad) }
        log("manual corners = $quad")
    }

    private fun startChessVisionAndCapture(): Boolean {
        val intent = context.packageManager.getLaunchIntentForPackage("com.chessvision.ai.debug")
        intent!!.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        context.startActivity(intent)
        device.wait(Until.hasObject(By.text("ChessVision AI")), 30_000)
        tapAny("I understand", "فهمت")
        Thread.sleep(500)
        tapAny("Skip", "تخطّي")
        Thread.sleep(500)
        if (!tapAny("Start capture", "ابدأ الالتقاط")) return false
        var consented = false
        val deadline = System.currentTimeMillis() + 20_000
        while (System.currentTimeMillis() < deadline) {
            if (tapAny("Start now", "Allow", "Entire screen", "Start")) {
                consented = true
                break
            }
            Thread.sleep(500)
        }
        if (!consented) return false
        val container = (context as ChessVisionApp).container
        val captureDeadline = System.currentTimeMillis() + 20_000
        while (System.currentTimeMillis() < captureDeadline) {
            if (container.visionState.capture.value.active) {
                log("capture active")
                // Put the board back in front: ChessVision's own screen must not be what is read.
                openBoardLab(midFen)
                return true
            }
            Thread.sleep(500)
        }
        return false
    }

    /** Waits for a read that two consecutive frames agree on, and returns it. */
    private fun waitForSettledRead(timeoutMs: Long): String? {
        val container = (context as ChessVisionApp).container
        val framesAtStart = container.visionState.capture.value.framesProcessed
        val freshBy = System.currentTimeMillis() + 20_000
        while (container.visionState.capture.value.framesProcessed < framesAtStart + 2 &&
            System.currentTimeMillis() < freshBy
        ) {
            Thread.sleep(250)
        }
        var previous: String? = null
        var stable = 0
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val result = container.visionState.recognition.value
            if (result != null) {
                val fen = result.board.fen
                if (fen == previous) stable++ else stable = 0
                previous = fen
                log("read: $fen stable=$stable")
                if (stable >= 2) return fen
            }
            Thread.sleep(700)
        }
        return previous
    }

    private fun stopCapture() {
        val intent = context.packageManager.getLaunchIntentForPackage("com.chessvision.ai.debug")
        intent?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        if (intent != null) context.startActivity(intent)
        device.waitForIdle()
        Thread.sleep(800)
        val container = (context as ChessVisionApp).container
        val deadline = System.currentTimeMillis() + 15_000
        while (System.currentTimeMillis() < deadline && container.visionState.capture.value.active) {
            tapAny("Stop capture", "إيقاف الالتقاط")
            Thread.sleep(500)
        }
        log("capture stopped")
    }
}
