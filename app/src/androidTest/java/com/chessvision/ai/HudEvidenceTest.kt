package com.chessvision.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.chessvision.ai.core.chess.Board
import com.chessvision.ai.core.guard.ReviewGuard
import com.chessvision.ai.core.overlay.OverlayHudView
import com.chessvision.ai.core.overlay.withArabicLocale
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
import java.io.File
import java.io.FileOutputStream

/**
 * Draws the real floating card with a board that was actually read, and saves what it looks like.
 *
 * This is evidence for one question the user asked twice: why the analyze button in the floating card was
 * greyed out. The card is a plain-view window a service adds, so it cannot be photographed through
 * MediaProjection on the emulator, and a live capture over another app is not possible there either. So the
 * card is rendered here, on the device, from the shipping OverlayHudView after the shipping reader read a
 * real board: the image shows exactly what the card draws, and it is labelled as a render, not a capture.
 */
@RunWith(AndroidJUnit4::class)
class HudEvidenceTest {

    private val context: Context get() = InstrumentationRegistry.getInstrumentation().context
    private val appContext: Context get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Before
    fun loadTemplates() {
        runCatching {
            context.assets.open(SyntheticTemplates.ASSET).use { SyntheticTemplates.load(it.readBytes()) }
        }
    }

    @Test
    fun theCardShowsAnalyzeEnabledOnceABoardIsRead() {
        val luma = assetImage("app_start_01.png")
        val classifier = PieceClassifier(TemplateBank())
        val read = BoardReader.read(luma, classifier, null, null, null, false)
        assertNotNull("the reader produced nothing on the evidence frame", read)
        val fen = read!!.board.fen
        assertEquals(
            "the evidence frame must read the initial position",
            Board.START_FEN.substringBefore(' '),
            fen.substringBefore(' '),
        )

        // The same context the card is built from, so the expected label and the drawn label agree.
        val arabicContext = appContext.withArabicLocale()
        lateinit var hud: OverlayHudView
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            // The same context the overlay service builds the card from, so the evidence shows the
            // Arabic card the user actually sees, not the device locale's version.
            hud = OverlayHudView(arabicContext)
            hud.render(
                training = true,
                captureActive = true,
                overlayVisible = true,
                score = null,
                depth = 0,
                thinking = false,
                bestMove = null,
                fen = fen,
                lastMove = null,
                guard = ReviewGuard.State(),
            )
            val width = (appContext.resources.displayMetrics.widthPixels * 0.9f).toInt()
            hud.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
            )
            hud.layout(0, 0, hud.measuredWidth, hud.measuredHeight)
        }

        // The button the user asked about: the one labelled "تحليل". It must be enabled with a read board.
        val analyze = findText(hud, arabicContext.getString(R.string.overlay_analyze))
        assertNotNull("the card has no analyze button", analyze)
        assertTrue("the analyze button is disabled although a board was read", analyze!!.isEnabled)
        assertEquals("the button must be fully opaque when enabled", 1f, analyze.alpha, 0.01f)

        val bitmap = Bitmap.createBitmap(
            hud.measuredWidth.coerceAtLeast(1),
            hud.measuredHeight.coerceAtLeast(1),
            Bitmap.Config.ARGB_8888,
        )
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            hud.draw(Canvas(bitmap))
        }
        // The app's own internal files directory, not the shared one: on API 34 the adb shell user cannot
        // read /sdcard/Android/data/<package>/files, so a file there cannot be pulled out of the emulator
        // ("cat: ... Permission denied", measured). The internal one is reachable with `adb shell run-as`.
        val out = File(appContext.filesDir, "hud-analyze-enabled.png")
        FileOutputStream(out).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        android.util.Log.i("CVHUD", "hud evidence written to ${out.absolutePath} (${bitmap.width}x${bitmap.height}) fen=$fen")
        // Also into the shared Downloads collection. The adb shell user cannot read the app's own
        // directories on API 34, and run-as is not reliable across adb versions; MediaStore is the one
        // route that always ends somewhere adb can pull from.
        val viaMediaStore = runCatching {
            val values = android.content.ContentValues().apply {
                put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, "hud-analyze-enabled.png")
                put(android.provider.MediaStore.MediaColumns.MIME_TYPE, "image/png")
                put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, "Download")
            }
            val uri = appContext.contentResolver.insert(
                android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, values,
            ) ?: return@runCatching null
            appContext.contentResolver.openOutputStream(uri)?.use {
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
            }
            android.util.Log.i("CVHUD", "hud evidence also written to Downloads: $uri")
            uri.toString()
        }.getOrNull()
        android.util.Log.i("CVHUD", "hud evidence media store: $viaMediaStore")
        assertTrue("the hud bitmap is empty", bitmap.width > 100 && bitmap.height > 40)
    }

    private fun findText(view: View, text: String): TextView? {
        if (view is TextView && view.text?.toString() == text) return view
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) findText(view.getChildAt(i), text)?.let { return it }
        }
        return null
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
