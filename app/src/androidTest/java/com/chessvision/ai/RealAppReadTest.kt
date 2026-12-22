package com.chessvision.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.chessvision.ai.core.chess.Board
import com.chessvision.ai.core.vision.BoardDetector
import com.chessvision.ai.core.vision.BoardReader
import com.chessvision.ai.core.vision.LumaImage
import com.chessvision.ai.core.vision.PieceClassifier
import com.chessvision.ai.core.vision.SyntheticTemplates
import com.chessvision.ai.core.vision.TemplateBank
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Reads a real chess app's screen, not a board this project drew.
 *
 * The image is a screenshot of an actual chess app on a phone, complete with its own piece artwork,
 * its own colours and the coordinates it draws inside the edge squares. That is the case that failed
 * on a device: the template bank matched the other app's pieces at only 0.56-0.80, and the
 * coordinates came back as white rooks. Nothing here is drawn by this project.
 *
 * The top 64 rows of every asset here are replaced with a flat colour. They held the phone's status bar:
 * the clock, the battery, the signal and the notification icons of the device's owner. The repository is
 * public, so those rows are not shipped and never were meant to be. The board, the app's own UI and the
 * geometry the tests assert are untouched.
 */
@RunWith(AndroidJUnit4::class)
class RealAppReadTest {

    // Assets bundled with the test APK live on the instrumentation's context, not the app's.
    private val context: Context get() = InstrumentationRegistry.getInstrumentation().context
    private val startFen = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"

    @Before
    fun loadTemplates() {
        runCatching {
            context.assets.open(SyntheticTemplates.ASSET).use {
                SyntheticTemplates.load(it.readBytes())
            }
        }
    }

    @Test
    fun readsARealChessAppsBoardWithoutTeaching() {
        val luma = assetImage("app_start_01.png")
        android.util.Log.i("CVREAL", "image ${luma.width}x${luma.height}")

        // The board is found by the shipping detector, not by a hand-written rectangle.
        val detection = BoardDetector.detect(luma)
        assertNotNull("the detector found no board on a real chess app", detection)
        val quad = detection!!.quad
        android.util.Log.i(
            "CVREAL",
            "detected quad ${quad.x0},${quad.y0} side ${quad.sideEstimate} score ${detection.score}",
        )

        val classifier = PieceClassifier(TemplateBank())
        val first = BoardReader.read(luma, classifier, null, quad, null, false)
        assertNotNull("the reader produced nothing on a real chess app", first)
        android.util.Log.i("CVREAL", "first read ${first!!.board.fen} legal=${first.legal} bank=${classifier.bankSize()}")
        // The placement is what the picture shows. Castling rights and move counters cannot be seen
        // in a board image, so they are not part of the comparison.
        assertEquals(
            "a real app's initial position must read exactly",
            startFen.substringBefore(' '),
            first.board.fen.substringBefore(' '),
        )
        assertTrue("the first frame must teach the classifier this app's pieces", classifier.bankSize() >= 24)

        // Second frame: the same screen with e2-e4 played, as a user would.
        val moved = assetImage("app_e4_01.png")
        val after = BoardReader.read(moved, classifier, null, quad, null, false)
        assertNotNull("no read on the second frame", after)
        assertEquals(
            "the learned pieces must read the next position",
            "rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR",
            after!!.board.fen.substringBefore(' '),
        )
        assertTrue("the second read must be legal", after.legal)
    }

    /**
     * A captured frame that reported "no board detected" in a device install.
     *
     * It is the same screen as [readsARealChessAppsBoardWithoutTeaching], with the app's own overlay around
     * the board, and it failed while that one passed. The coarse
     * pass scored the board at 394 px for a 485 px board because the pieces break the cell alternation,
     * and the phase step then moved the quad 51 px further out. Measured here, not in a harness: the quad
     * must land on the board's own corners, and the read must be legal.
     */
    @Test
    fun findsTheBoardOnTheFrameThatFailedInTheField() {
        val luma = assetImage("field_start_01.jpg")
        val detection = BoardDetector.detect(luma)
        assertNotNull("the detector found no board on the frame that failed on a device", detection)
        val quad = detection!!.quad
        android.util.Log.i(
            "CVREAL",
            "field frame quad ${quad.x0},${quad.y0} side ${quad.sideEstimate} score ${detection.score}",
        )
        // Measured on this crop: the board's corners are (29.6, 30.1) and (501.2, 501.4), side 471.8.
        assertEquals("board left edge", 29.6f, quad.x0, 6f)
        assertEquals("board top edge", 30.1f, quad.y0, 6f)
        assertEquals("board side", 471.8f, quad.sideEstimate, 8f)

        val read = BoardReader.read(luma, PieceClassifier(TemplateBank()), null, quad, null, false)
        assertNotNull("no read on the field frame", read)
        android.util.Log.i("CVREAL", "field frame read ${read!!.board.fen} legal=${read.legal}")
        assertTrue("the field frame's read must be legal", read.legal)
        assertEquals(
            "the field frame shows the initial position",
            startFen.substringBefore(' '),
            read.board.fen.substringBefore(' '),
        )
    }

    /**
     * A board that fills the frame, with no page around it.
     *
     * A screenshot cropped to the board, or a fullscreen chess app whose board runs edge to edge, has no border
     * step for the coarse pass to score, and the search used to settle on a small window inside the board and
     * then report no board at all (measured: a 475x474 crop of a real board, "NO DETECTION"). The frame is now
     * accepted as the board itself when it is near-square and every cell alternates.
     *
     * The fixture is the start position on purpose. A mid-game crop of the same board reads as "White has 0
     * kings" with no learned template bank, because that piece set needs learning first; the point of this test
     * is the crop, not the piece set, so it uses the frame that reads cold. Measured on this crop: quad
     * 0.5,0.5 side 476, FEN equals the start position, legal.
     */
    @Test
    fun findsABoardThatFillsTheFrame() {
        val luma = assetImage("board_only_01.png")
        val detection = BoardDetector.detect(luma)
        assertNotNull("the detector found no board in a frame that is all board", detection)
        val quad = detection!!.quad
        android.util.Log.i("CVREAL", "fill-frame quad ${quad.x0},${quad.y0} side ${quad.sideEstimate}")
        // It must be the frame, not a window inside it: the board fills this image.
        assertTrue(
            "the detected board covers only ${(quad.sideEstimate / luma.width * 100).toInt()}% of the frame",
            quad.sideEstimate > luma.width * 0.97f,
        )
        val outcome = BoardReader.readOutcome(
            luma, PieceClassifier(TemplateBank()), null, quad, null, false, null,
        )
        val read = outcome.first
        assertNotNull("no read on a frame that is all board: ${outcome.second}", read)
        android.util.Log.i("CVREAL", "fill-frame read ${read!!.board.fen} legal=${read.legal}")
        assertTrue("the read of a frame that is all board must be legal", read.legal)
        assertEquals(
            "a board cropped out of its page still shows the position on it",
            startFen.substringBefore(' '),
            read.board.fen.substringBefore(' '),
        )
    }

    /**
     * The user's real first two minutes: show the app a starting position, let it learn that theme's pieces,
     * then hand it a mid-game frame it has never seen and read the position off it.
     *
     * Before this test the suite only ever learned and read the same frame (ImportReadTest), so the step that
     * carries the whole product - learn once, track the game after - was measured by hand and pinned nowhere.
     * Both frames are board-only crops: the start position and a mid-game position from the same app.
     *
     * Measured on the JVM with the shipping detector, reader and learnFromConfirmed before this was written:
     * learned 32 templates at agreement 1.00, then read the mid-game frame to the FEN pinned below, legal,
     * 14 white and 14 black pieces, and the same FEN whether or not the start position was passed as the
     * previous position.
     */
    @Test
    fun learnsTheStartPositionThenReadsADifferentMidgameFrame() {
        val start = assetImage("board_only_01.png")
        val mid = assetImage("learn_mid_01.png")
        val startBoard = com.chessvision.ai.core.chess.Board.fromFen(startFen)!!
        val classifier = PieceClassifier(TemplateBank())

        val startDetection = BoardDetector.detect(start)
        assertNotNull("the detector found no board on the start crop", startDetection)
        val taught = BoardReader.learnFromConfirmed(start, classifier, startDetection!!.quad, startBoard)
        android.util.Log.i("CVREAL", "learned from the start crop: ok=${taught.first} agreement=${taught.second} bank=${classifier.bankSize()}")
        assertTrue("learning from the start crop learned only ${taught.first} pieces", taught.first >= 30)
        assertTrue("learning from the start crop agreed on only ${taught.second}", taught.second >= 0.99f)
        assertTrue("only ${classifier.bankSize()} templates were learned", classifier.bankSize() >= 30)

        val midDetection = BoardDetector.detect(mid)
        assertNotNull("the detector found no board on the mid-game crop", midDetection)
        val outcome = BoardReader.readOutcome(
            mid, classifier, null, midDetection!!.quad, null, false, null,
        )
        val read = outcome.first
        assertNotNull("no read on the mid-game crop after learning the start position: ${outcome.second}", read)
        android.util.Log.i("CVREAL", "mid-game read ${read!!.board.fen} legal=${read.legal}")
        assertTrue("the mid-game read after learning is not legal", read.legal)

        val got = read.board.fen.substringBefore(' ')
        val want = "r1b1kbnr/ppp2ppp/8/3Np3/2q1P3/P4N2/1P1P1PPP/R1BQK2R"
        var correct = 0
        val wantBoard = com.chessvision.ai.core.chess.Board.fromFen("$want w - - 0 1")
        val gotBoard = com.chessvision.ai.core.chess.Board.fromFen("$got w - - 0 1")
        if (wantBoard != null && gotBoard != null) {
            for (i in 0 until 64) if (gotBoard.squares[i] == wantBoard.squares[i]) correct++
        }
        android.util.Log.i("CVREAL", "mid-game read correct=$correct/64 got=$got want=$want")
        assertEquals("the mid-game read drifted from the pinned position ($correct of 64 correct)", want, got)
    }

    private fun assetImage(name: String): LumaImage {
        val bitmap: Bitmap = context.assets.open(name).use { BitmapFactory.decodeStream(it) }
        val w = bitmap.width
        val h = bitmap.height
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        return LumaImage.fromArgb(pixels, w, h)
    }
}
