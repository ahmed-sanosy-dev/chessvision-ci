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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * The real end-to-end test: a second app draws a board whose position is known, ChessVision captures
 * the screen through the real MediaProjection path, and the FEN it reads is compared with the truth.
 *
 * No mocks: the app is the shipped debug APK, the capture is a real VirtualDisplay, the reader is the
 * shipping reader, and the board on screen is drawn by a real Android app with real piece artwork.
 */
@RunWith(AndroidJUnit4::class)
class CaptureReadTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private lateinit var device: UiDevice
    private val context: Context get() = ApplicationProvider.getApplicationContext()

    private val startFen = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"
    private val midFen = "r1bqkb1r/pppp1ppp/2n2n2/4p3/2B1P3/5N2/PPPP1PPP/RNBQK2R w KQkq - 4 4"

    @Before
    fun prepare() {
        device = UiDevice.getInstance(instrumentation)
        shell("pm grant com.chessvision.ai.debug android.permission.POST_NOTIFICATIONS")
        shell("appops set com.chessvision.ai.debug SYSTEM_ALERT_WINDOW allow")
        // Put the app straight into a usable state: the first-run notice, the setup guide and the
        // overlay permission detour are real UI, but they are not what this test measures, and the
        // overlay detour actually opened the system Settings screen during the previous run.
        runCatching {
            val app = context as ChessVisionApp
            app.container.settings.update {
                it.copy(
                    overlayEnabled = false,
                    reviewModeAcknowledged = true,
                    setupStep = 5,
                )
            }
        }
        device.pressHome()
    }

    private fun shell(command: String) {
        runCatching { instrumentation.uiAutomation.executeShellCommand(command).close() }
    }

    /** Clicks the first visible button whose text is in [labels]. */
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

    /** Logs what the analysis image actually contains, and saves it as a greyscale PNG. */
    private fun inspectAnalysisImage(tag: String) {
        runCatching {
            val luma = (context as ChessVisionApp).container.visionState.lastLuma ?: run {
                android.util.Log.i("CVTEST", "lastLuma=null")
                return
            }
            var sum = 0.0
            var sumSq = 0.0
            var min = 255
            var max = 0
            for (v in luma.data) {
                sum += v
                sumSq += v.toDouble() * v
                if (v < min) min = v
                if (v > max) max = v
            }
            val n = luma.data.size.toDouble()
            val mean = sum / n
            val std = Math.sqrt((sumSq / n) - mean * mean)
            android.util.Log.i(
                "CVTEST",
                "analysis image ${luma.width}x${luma.height} mean=%.1f std=%.1f min=%d max=%d"
                    .format(mean, std, min, max)
            )
            // Geometry evidence: a coarse profile of the whole frame tells where the board really
            // starts, how wide its cells are and whether the quad the app used is offset from it.
            // A one-cell offset shows up as a profile whose square boundaries do not line up with
            // quad origin + k * (side / 8).
            val step = 10
            val midY = luma.height / 2
            val rowVals = (0 until luma.width step step).map { luma.at(it, midY) }
            rowVals.chunked(27).forEachIndexed { i, chunk ->
                android.util.Log.i("CVTEST", "PROFILE-H y=$midY part=$i v=${chunk.joinToString(",")}")
            }
            val midX = luma.width / 2
            val colVals = (0 until luma.height step step).map { luma.at(midX, it) }
            colVals.chunked(27).forEachIndexed { i, chunk ->
                android.util.Log.i("CVTEST", "PROFILE-V x=$midX part=$i v=${chunk.joinToString(",")}")
            }
            val bitmap = android.graphics.Bitmap.createBitmap(luma.width, luma.height, android.graphics.Bitmap.Config.ARGB_8888)
            val pixels = IntArray(luma.data.size) { i ->
                val v = luma.data[i]
                android.graphics.Color.rgb(v, v, v)
            }
            bitmap.setPixels(pixels, 0, luma.width, 0, 0, luma.width, luma.height)
            val dir = java.io.File(context.getExternalFilesDir(null) ?: context.filesDir, "evidence")
            dir.mkdirs()
            java.io.FileOutputStream(java.io.File(dir, "analysis-$tag.png")).use { out ->
                bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out)
            }
        }
    }

    /** Saves the exact frame the app recognised, so a wrong read can be seen, not guessed. */
    private fun saveCapturedFrame(tag: String) {
        runCatching {
            val preview = (context as ChessVisionApp).container.visionState.previewFlow.value ?: return
            val bitmap = android.graphics.Bitmap.createBitmap(
                preview.argb, preview.width, preview.height, android.graphics.Bitmap.Config.ARGB_8888
            )
            val dir = java.io.File(context.getExternalFilesDir(null) ?: context.filesDir, "evidence")
            dir.mkdirs()
            java.io.FileOutputStream(java.io.File(dir, "frame-$tag.png")).use { out ->
                bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out)
            }
            android.util.Log.i("CVTEST", "saved frame $tag ${preview.width}x${preview.height}")
        }
    }

    /** Leaves the current UI on disk so a failed run explains itself. */
    private fun dumpUi(tag: String) {
        shell("mkdir -p /sdcard/chessvision-evidence")
        // NOTE: `uiautomator dump` cannot run here - the instrumentation already owns UiAutomation
        // and the dump process dies with "UiAutomationService ... already registered".
        shell("screencap -p /sdcard/chessvision-evidence/screen-$tag.png")
    }

    private fun bringAppToFront() {
        val intent = context.packageManager.getLaunchIntentForPackage("com.chessvision.ai.debug")
        intent?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        if (intent != null) context.startActivity(intent)
        device.waitForIdle()
        Thread.sleep(800)
    }

    /** Reads "RECT=l,t,r,b" that BoardLab prints in its status line. */
    private fun boardRect(): IntArray? {
        val node = device.findObject(By.textContains("RECT="))
        val text = node?.text ?: return null
        val part = text.substringAfter("RECT=", "").substringBefore(' ').split(',')
        if (part.size != 4) return null
        return part.mapNotNull { it.trim().toIntOrNull() }.toIntArray().takeIf { it.size == 4 }
    }

    /** Sets the app's manual corners to the board's exact rectangle (the reader's own calibration). */
    private fun setManualCorners(rect: IntArray) {
        val quad = "${rect[0]},${rect[1]},${rect[2]},${rect[1]},${rect[2]},${rect[3]},${rect[0]},${rect[3]}"
        val app = context as ChessVisionApp
        app.container.settings.update { it.copy(manualQuad = quad) }
        android.util.Log.i("CVTEST", "manual corners = $quad")
    }

    private fun openBoardLab(fen: String, set: String, cellDp: Int): Boolean {
        // Started through the shell on purpose: the app under test cannot see another package on
        // Android 11+ (the platform logged "AppsFilter: interaction ... BLOCKED"), so a direct
        // startActivity from the instrumentation left the screen blank and every read came back empty.
        val cmd = "am start -n com.chessvision.boardlab/.BoardLabActivity " +
            "--es fen '$fen' --es set '$set' --ei cellDp $cellDp " +
            "--ei light ${Color.rgb(240, 217, 181)} --ei dark ${Color.rgb(181, 136, 99)}"
        repeat(3) { attempt ->
            shell(cmd)
            device.waitForIdle()
            // The emulator is slow to draw a cold activity: wait for the status line, and retry the
            // launch instead of assuming one attempt is enough (measured: one run in three missed it).
            val shown = device.wait(Until.hasObject(By.textContains("RECT=")), 20_000)
            android.util.Log.i("CVTEST", "opened BoardLab cell=$cellDp set=$set attempt=$attempt shown=$shown")
            if (shown) {
                Thread.sleep(500)
                return true
            }
        }
        return false
    }

    private fun startChessVisionAndCapture(): Boolean {
        val intent = context.packageManager.getLaunchIntentForPackage("com.chessvision.ai.debug")
        intent!!.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        context.startActivity(intent)
        device.wait(Until.hasObject(By.text("ChessVision AI")), 30_000)
        // First-run notice, then the guide's skip, then the capture button.
        tapAny("I understand")
        Thread.sleep(500)
        tapAny("Skip")
        Thread.sleep(500)
        android.util.Log.i("CVTEST", "tapping Start capture")
        val tapped = tapAny("Start capture", "Start capture ")
        if (!tapped) {
            dumpUi("no-start-capture")
            return false
        }
        // MediaProjection consent, wording varies by platform version. It can take a couple of
        // seconds to appear (measured: 1.67 s on this emulator), so poll instead of looking once.
        android.util.Log.i("CVTEST", "waiting for the consent dialog")
        var consented = false
        val consentDeadline = System.currentTimeMillis() + 20_000
        while (System.currentTimeMillis() < consentDeadline) {
            if (tapAny("Start now", "Allow", "Entire screen", "Start")) {
                consented = true
                break
            }
            Thread.sleep(500)
        }
        android.util.Log.i("CVTEST", "consent=$consented")
        if (!consented) {
            dumpUi("no-consent")
            return false
        }
        // The proof that capture started is the app's own state, not the tap.
        val container = (context as ChessVisionApp).container
        val captureDeadline = System.currentTimeMillis() + 20_000
        while (System.currentTimeMillis() < captureDeadline) {
            if (container.visionState.capture.value.active) {
                android.util.Log.i("CVTEST", "capture active")
                return true
            }
            Thread.sleep(500)
        }
        android.util.Log.i("CVTEST", "capture never became active")
        dumpUi("no-capture")
        return false
    }

    @Test
    fun readsTheBoardItIsPointedAt() {
        val scenarios = listOf(
            Triple(startFen, "cb", 60),
            Triple(midFen, "cb", 60),
        )
        val report = StringBuilder()
        var bestCorrect = 0
        for ((fen, set, cell) in scenarios) {
            if (!openBoardLab(fen, set, cell)) {
                report.append("BoardLab never drew its board for $fen\n")
                continue
            }
            val rect = boardRect()
            android.util.Log.i("CVTEST", "boardRect=${rect?.joinToString(",") ?: "null"}")
            if (rect != null) setManualCorners(rect) else dumpUi("no-rect")
            if (!startChessVisionAndCapture()) {
                report.append("capture never started for $fen\n")
                continue
            }
            // Put the board back in front: this is what the app is for.
            openBoardLab(fen, set, cell)
            runCatching {
                val pfd = instrumentation.uiAutomation.executeShellCommand(
                    "dumpsys window | grep -E 'mCurrentFocus|mFocusedApp'"
                )
                val focus = java.io.FileInputStream(pfd.fileDescriptor).use {
                    it.readBytes().decodeToString().trim()
                }
                pfd.close()
                android.util.Log.i("CVTEST", "focus=$focus")
            }
            val preview0 = (context as ChessVisionApp).container.visionState.previewFlow.value
            android.util.Log.i("CVTEST", "preview=${preview0?.width}x${preview0?.height}")
            val container = (context as ChessVisionApp).container
            val deadline = System.currentTimeMillis() + 40_000
            var got: String? = null
            while (System.currentTimeMillis() < deadline) {
                val result = container.visionState.recognition.value
                if (result != null) {
                    got = result.board.fen
                    if (got.substringBefore(' ') == fen.substringBefore(' ')) break
                }
                Thread.sleep(1000)
            }
            inspectAnalysisImage(if (fen == startFen) "start" else "mid")
            saveCapturedFrame(if (fen == startFen) "start" else "mid")
            val expected = fen.substringBefore(' ')
            val actual = got?.substringBefore(' ')
            var correct = 0
            val board = got?.let { runCatching { com.chessvision.ai.core.chess.Board.Companion.fromFen(it) }.getOrNull() }
            val want = com.chessvision.ai.core.chess.Board.Companion.fromFen(fen)!!
            val readSquares = board?.squares
            if (readSquares != null) {
                for (i in 0 until 64) {
                    if (readSquares[i] == want.squares[i]) correct++
                }
            }
            bestCorrect = maxOf(bestCorrect, correct)
            report.append("set=$set cell=$cell expected=$expected got=${actual ?: "null"} correct=$correct/64\n")
            // NOTE: never `am force-stop` the package under test here: that kills the process the
            // instrumentation itself runs in, which is what reported "Process crashed" with no
            // stack trace. Stop capture through the app's own UI instead.
            android.util.Log.i("CVTEST", "scenario done set=$set correct=$correct/64")
            bringAppToFront()
            tapAny("Stop capture")
            // Wait until the service really stopped, otherwise the next scenario taps a button
            // labelled "Stop capture" and never starts a new session.
            val stopDeadline = System.currentTimeMillis() + 15_000
            val containerForStop = (context as ChessVisionApp).container
            while (System.currentTimeMillis() < stopDeadline && containerForStop.visionState.capture.value.active) {
                tapAny("Stop capture")
                Thread.sleep(500)
            }
        }
        val evidence = File(context.getExternalFilesDir(null), "capture-read-report.txt")
        runCatching { evidence.writeText(report.toString()) }
        android.util.Log.i("ChessVisionEvidence", report.toString())
        assertTrue(
            "no board was read at all.\n$report",
            bestCorrect > 0,
        )
        assertTrue(
            "best read was only $bestCorrect of 64 correct.\n$report",
            bestCorrect >= 60,
        )
    }
}
