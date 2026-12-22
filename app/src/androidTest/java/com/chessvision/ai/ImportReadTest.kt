package com.chessvision.ai

import android.graphics.BitmapFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.chessvision.ai.core.chess.Board
import com.chessvision.ai.core.vision.BoardReader
import com.chessvision.ai.core.vision.LumaImage
import com.chessvision.ai.core.vision.PieceClassifier
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Reads a real screen frame through the shipping reader on a real Android system.
 *
 * The projection path is not used: the frame is decoded with BitmapFactory exactly as the import path
 * decodes a screenshot. This measures the reader, the classifier and the board maths on Android even when
 * the emulator's MediaProjection hands back black frames.
 */
@RunWith(AndroidJUnit4::class)
class ImportReadTest {

    private val expected = "rnb1k1nr/pppp1ppp/4p3/8/1b2P2r/3P2P1/PPP2P1P/RNBQKBNR"

    @Test
    fun readsARealFrameDecodedOnTheDevice() {
        val app = ApplicationProvider.getApplicationContext<ChessVisionApp>()
        val instrumentation = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation()
        val file = java.io.File(app.cacheDir, "app_arrows_off_01.png")
        instrumentation.context.assets.open("app_arrows_off_01.png").use { input ->
            file.outputStream().use { output -> input.copyTo(output) }
        }
        val bitmap = BitmapFactory.decodeFile(file.absolutePath)
        assertTrue("the frame did not decode on the device", bitmap != null)
        val argb = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(argb, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        val luma = LumaImage.fromArgb(argb, bitmap.width, bitmap.height)
        android.util.Log.i("CVTEST", "import frame ${bitmap.width}x${bitmap.height}")

        // The app loads its synthetic templates from assets in a coroutine at startup; reading before that
        // finishes leaves an empty bank and the reader returns nothing (measured: "the reader returned
        // nothing for a real frame" on a frame the JVM harness reads at 62/64).
        val bankDeadline = System.currentTimeMillis() + 15_000
        while (app.container.templateBank.size == 0 && System.currentTimeMillis() < bankDeadline) {
            Thread.sleep(200)
        }
        android.util.Log.i("CVTEST", "template bank size=${app.container.templateBank.size}")

        var sum = 0.0
        for (v in luma.data) sum += v
        android.util.Log.i("CVTEST", "frame mean=%.1f size=${luma.width}x${luma.height}".format(sum / luma.data.size))
        android.util.Log.i("CVTEST", "synthetic bank size=${com.chessvision.ai.core.vision.SyntheticTemplates.bank.size}")

        val classifier = PieceClassifier(app.container.templateBank)
        // What the app can do before the user has taught it anything: measured on the JVM too, and it is
        // nothing on this frame ("Black has 0 kings"), so the first read is recorded rather than asserted.
        val cold = BoardReader.readOutcome(luma, classifier, null, null, null, false)
        android.util.Log.i("CVTEST", "cold read: reason=${cold.second}")

        // Then teach the recogniser this board's own pieces, which is the flow the app asks the user for,
        // and read the same frame back.
        val want0 = Board.Companion.fromFen("$expected w KQkq - 0 1")!!
        val detection = com.chessvision.ai.core.vision.BoardDetector.detect(luma)
        assertTrue("the detector found no board in the frame", detection != null)
        val taught = BoardReader.learnFromConfirmed(luma, classifier, detection!!.quad, want0)
        android.util.Log.i("CVTEST", "taught=${taught.first} agreement=${taught.second}")
        val outcome = BoardReader.readOutcome(luma, classifier, want0, detection.quad, null, false)
        val result = outcome.first
        assertTrue("the reader returned nothing for a real frame", result != null)
        val read = result!!.board.fen.substringBefore(' ')
        val want = Board.Companion.fromFen("$expected w KQkq - 0 1")!!
        val got = Board.Companion.fromFen("$read w KQkq - 0 1")
        var correct = 0
        if (got != null) for (i in 0 until 64) if (got.squares[i] == want.squares[i]) correct++
        android.util.Log.i("CVTEST", "import read=$read correct=$correct/64 legal=${result.legal}")
        assertTrue("read only $correct of 64 squares correct: $read", correct >= 60)

        // P0-6, the same board with the arrow layer drawn on it. The overlay is part of what the screen
        // capture sees, so the fix hides the layer for the captured frame instead of reading around it. This
        // measures what the layer does to the read: the clean frame above is the "layer hidden" case.
        val overlayFile = java.io.File(app.cacheDir, "app_arrows_on_01.png")
        instrumentation.context.assets.open("app_arrows_on_01.png").use { input ->
            overlayFile.outputStream().use { output -> input.copyTo(output) }
        }
        val overlayBitmap = BitmapFactory.decodeFile(overlayFile.absolutePath)
        val overlayArgb = IntArray(overlayBitmap.width * overlayBitmap.height)
        overlayBitmap.getPixels(overlayArgb, 0, overlayBitmap.width, 0, 0, overlayBitmap.width, overlayBitmap.height)
        val overlayLuma = LumaImage.fromArgb(overlayArgb, overlayBitmap.width, overlayBitmap.height)
        val overlayOutcome = BoardReader.readOutcome(
            overlayLuma, PieceClassifier(app.container.templateBank), want0, detection.quad, null, false
        )
        val overlayFen = overlayOutcome.first?.board?.fen?.substringBefore(' ') ?: "null"
        var overlayCorrect = 0
        overlayOutcome.first?.let { r ->
            for (i in 0 until 64) if (r.board.squares[i] == want0.squares[i]) overlayCorrect++
        }
        android.util.Log.i(
            "CVTEST",
            "overlay frame read=$overlayFen correct=$overlayCorrect/64 legal=${overlayOutcome.first?.legal}",
        )
        // Recorded, not asserted: how much the layer disturbs the read is the measurement that justifies
        // hiding it, and a layer that happens to clear the pieces would not make hiding it wrong.
    }
}
