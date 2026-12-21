package com.chessvision.ai.ui.screens

import com.chessvision.ai.R
import androidx.compose.ui.res.stringResource
import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chessvision.ai.MainViewModel
import com.chessvision.ai.core.vision.BoardQuad
import com.chessvision.ai.ui.components.Panel
import com.chessvision.ai.ui.components.SectionLabel
import com.chessvision.ai.ui.theme.ChessColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * Lets the user put the board's four corners where they belong.
 *
 * This is the reliable path: detection has to guess, the user does not. Once four corners are set
 * they are stored and every later read uses them, so a theme the detector has never seen still
 * reads correctly. Tap order is top-left, top-right, bottom-right, bottom-left.
 */
@Composable
fun CalibrateScreen(vm: MainViewModel, onImport: () -> Unit, onOpenReview: () -> Unit) {
    val imported by vm.importImage.collectAsState()
    val guided by vm.guideImage.collectAsState()
    val lastCaptured = remember { vm.visionState.calibrationFrames.latestBoard()?.image }
    val captured = guided ?: lastCaptured
    var useImport by remember(imported, guided) { mutableStateOf(imported != null && guided == null) }
    val image = if (useImport) imported else captured
    val frame = image
    if (frame == null) {
        Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
            Text(stringResource(R.string.label_set_board_corners), style = androidx.compose.material3.MaterialTheme.typography.headlineSmall, color = ChessColors.TextPrimary)
            Spacer(Modifier.height(8.dp))
            Text(stringResource(R.string.label_start_capture_first), color = ChessColors.TextSecondary)
        }
        return
    }

    // The rectangle the user drags, in image pixels. It starts on the detector's own suggestion when there is
    // one, so the common case is "confirm" rather than "aim".
    var rect by remember(frame) {
        val suggested = vm.suggestQuad(frame)
        mutableStateOf(
            if (suggested != null) {
                androidx.compose.ui.geometry.Rect(
                    suggested.x0, suggested.y0, suggested.x0 + suggested.sideEstimate, suggested.y0 + suggested.sideEstimate,
                )
            } else {
                val side = minOf(frame.width, frame.height) * 0.6f
                androidx.compose.ui.geometry.Rect(
                    (frame.width - side) / 2f, (frame.height - side) / 2f,
                    (frame.width + side) / 2f, (frame.height + side) / 2f,
                )
            }
        )
    }
    var saved by remember(frame) { mutableStateOf(false) }
    var liveRead by remember(frame) { mutableStateOf<com.chessvision.ai.core.vision.RecognitionResult?>(null) }
    var liveChecked by remember(frame) { mutableStateOf(false) }

    // Live read: every move of the rectangle is read, and the result shown, so the user aims at a green
    // "64/64" instead of saving and finding out afterwards.
    LaunchedEffect(rect, frame) {
        delay(220)
        liveChecked = false
        val quad = BoardQuad(
            rect.left, rect.top,
            rect.right, rect.top,
            rect.right, rect.bottom,
            rect.left, rect.bottom,
        )
        val result = withContext(Dispatchers.Default) { vm.readForPreview(frame, quad) }
        liveRead = result
        liveChecked = true
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
    ) {
        Text(stringResource(R.string.label_set_board_corners), style = androidx.compose.material3.MaterialTheme.typography.headlineSmall, color = ChessColors.TextPrimary)
        Text(
            stringResource(R.string.label_tap_four_corners_hint) +
                stringResource(R.string.label_set_corners_hint),
            style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
            color = ChessColors.TextSecondary,
            modifier = Modifier.padding(top = 4.dp),
        )
        Spacer(Modifier.height(8.dp))

        OutlinedButton(onClick = onImport) { Text(stringResource(R.string.import_screenshot)) }

        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(onClick = { useImport = !useImport }) {
                Text(if (useImport) stringResource(R.string.label_use_captured_board) else stringResource(R.string.label_use_imported))
            }
        }

        Spacer(Modifier.height(8.dp))

        val bitmap = remember(frame) { toBitmap(frame.width, frame.height, image.data) }
        val imageBitmap = remember(bitmap) { bitmap.asImageBitmap() }

        Panel(modifier = Modifier.fillMaxWidth()) {
            Column {
                SectionLabel(stringResource(R.string.label_drag_board_frame))
                Spacer(Modifier.height(8.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(bitmap.width.toFloat() / bitmap.height.toFloat())
                        .pointerInput(bitmap) {
                            val handleTouch = 48f
                            var mode = 0 // 0 move, 1..4 corners, 5..8 edges
                            var last = Offset.Zero
                            detectDragGestures(
                                onDragStart = { offset ->
                                    val sx = size.width / frame.width.toFloat()
                                    val sy = size.height / frame.height.toFloat()
                                    val p = Offset(offset.x / sx, offset.y / sy)
                                    val left = rect.left
                                    val top = rect.top
                                    val right = rect.right
                                    val bottom = rect.bottom
                                    val corners = listOf(
                                        Offset(left, top), Offset(right, top), Offset(right, bottom), Offset(left, bottom),
                                    )
                                    val nearest = corners.indexOfFirst { (it - p).getDistance() < handleTouch }
                                    mode = when {
                                        nearest >= 0 -> nearest + 1
                                        (p.x - left).let { kotlin.math.abs(it) } < handleTouch -> 5
                                        (right - p.x).let { kotlin.math.abs(it) } < handleTouch -> 6
                                        (p.y - top).let { kotlin.math.abs(it) } < handleTouch -> 7
                                        (bottom - p.y).let { kotlin.math.abs(it) } < handleTouch -> 8
                                        else -> 0
                                    }
                                    last = p
                                },
                            ) { change, _ ->
                                change.consume()
                                val sx = size.width / frame.width.toFloat()
                                val sy = size.height / frame.height.toFloat()
                                val p = Offset(change.position.x / sx, change.position.y / sy)
                                val dx = p.x - last.x
                                val dy = p.y - last.y
                                last = p
                                val minSide = 80f
                                rect = when (mode) {
                                    1 -> androidx.compose.ui.geometry.Rect(
                                        (rect.left + dx).coerceIn(0f, rect.right - minSide), (rect.top + dy).coerceIn(0f, rect.bottom - minSide),
                                        rect.right, rect.bottom,
                                    )
                                    2 -> androidx.compose.ui.geometry.Rect(
                                        rect.left, (rect.top + dy).coerceIn(0f, rect.bottom - minSide),
                                        (rect.right + dx).coerceIn(rect.left + minSide, frame.width.toFloat()), rect.bottom,
                                    )
                                    3 -> androidx.compose.ui.geometry.Rect(
                                        rect.left, rect.top,
                                        (rect.right + dx).coerceIn(rect.left + minSide, frame.width.toFloat()),
                                        (rect.bottom + dy).coerceIn(rect.top + minSide, frame.height.toFloat()),
                                    )
                                    4 -> androidx.compose.ui.geometry.Rect(
                                        (rect.left + dx).coerceIn(0f, rect.right - minSide), rect.top,
                                        rect.right, (rect.bottom + dy).coerceIn(rect.top + minSide, frame.height.toFloat()),
                                    )
                                    5 -> androidx.compose.ui.geometry.Rect(
                                        (rect.left + dx).coerceIn(0f, rect.right - minSide), rect.top, rect.right, rect.bottom,
                                    )
                                    6 -> androidx.compose.ui.geometry.Rect(
                                        rect.left, rect.top, (rect.right + dx).coerceIn(rect.left + minSide, frame.width.toFloat()), rect.bottom,
                                    )
                                    7 -> androidx.compose.ui.geometry.Rect(
                                        rect.left, (rect.top + dy).coerceIn(0f, rect.bottom - minSide), rect.right, rect.bottom,
                                    )
                                    8 -> androidx.compose.ui.geometry.Rect(
                                        rect.left, rect.top, rect.right, (rect.bottom + dy).coerceIn(rect.top + minSide, frame.height.toFloat()),
                                    )
                                    else -> androidx.compose.ui.geometry.Rect(
                                        (rect.left + dx).coerceIn(0f, frame.width - rect.width),
                                        (rect.top + dy).coerceIn(0f, frame.height - rect.height),
                                        (rect.right + dx).coerceIn(rect.width, frame.width.toFloat()),
                                        (rect.bottom + dy).coerceIn(rect.height, frame.height.toFloat()),
                                    )
                                }
                                saved = false
                            }
                        },
                ) {
                    Image(
                        bitmap = imageBitmap,
                        contentDescription = stringResource(R.string.label_last_captured_frame),
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize(),
                    )
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val sx = size.width / frame.width.toFloat()
                        val sy = size.height / frame.height.toFloat()
                        val left = rect.left * sx
                        val top = rect.top * sy
                        val right = rect.right * sx
                        val bottom = rect.bottom * sy
                        val line = if (liveRead != null) Color(0xFF3DDC97) else Color(0xFFFFB454)
                        // The 8x8 grid moves with the frame: it is what tells the user the squares line up.
                        for (i in 0..8) {
                            val fx = left + (right - left) * i / 8f
                            val fy = top + (bottom - top) * i / 8f
                            drawLine(line, Offset(fx, top), Offset(fx, bottom), strokeWidth = 1.5f)
                            drawLine(line, Offset(left, fy), Offset(right, fy), strokeWidth = 1.5f)
                        }
                        drawRect(line, topLeft = Offset(left, top), size = Size(right - left, bottom - top), style = androidx.compose.ui.graphics.drawscope.Stroke(width = 4f))
                        val handles = listOf(
                            Offset(left, top), Offset(right, top), Offset(right, bottom), Offset(left, bottom),
                            Offset((left + right) / 2f, top), Offset(right, (top + bottom) / 2f),
                            Offset((left + right) / 2f, bottom), Offset(left, (top + bottom) / 2f),
                        )
                        handles.forEach { drawCircle(Color(0xFFFFB454), radius = 11f, center = it) }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    when {
                        !liveChecked -> stringResource(R.string.label_reading_board)
                        liveRead != null -> stringResource(R.string.label_board_reads_ok)
                        else -> stringResource(R.string.label_board_not_readable)
                    },
                    style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
                    color = if (liveRead != null) ChessColors.Mint else ChessColors.Amber,
                )
            }
        }

        Spacer(Modifier.height(12.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                enabled = liveRead != null,
                onClick = {
                    val quad = BoardQuad(
                        rect.left, rect.top,
                        rect.right, rect.top,
                        rect.right, rect.bottom,
                        rect.left, rect.bottom,
                    )
                    vm.setManualQuad(frame, quad, useImport) { saved = true }
                },
                colors = ButtonDefaults.buttonColors(containerColor = ChessColors.Mint, contentColor = ChessColors.Ink),
            ) { Text(stringResource(R.string.save_corners)) }
            OutlinedButton(onClick = {
                val side = minOf(frame.width, frame.height) * 0.6f
                rect = androidx.compose.ui.geometry.Rect(
                    (frame.width - side) / 2f, (frame.height - side) / 2f,
                    (frame.width + side) / 2f, (frame.height + side) / 2f,
                )
                saved = false
            }) { Text(stringResource(R.string.clear_taps)) }
        }

        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(onClick = { vm.clearManualQuad() }) { Text(stringResource(R.string.forget_saved_corners)) }
            OutlinedButton(onClick = onOpenReview, enabled = saved) { Text(stringResource(R.string.check_the_board)) }
        }

        Spacer(Modifier.height(10.dp))
        Text(
            if (saved) stringResource(R.string.label_board_ready) else stringResource(R.string.label_corners_order),
            style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
            color = ChessColors.TextSecondary,
            fontSize = 12.sp,
        )
    }
}

private fun toBitmap(width: Int, height: Int, data: IntArray): Bitmap {
    val pixels = IntArray(width * height)
    for (i in pixels.indices) {
        val v = data[i] and 0xFF
        pixels[i] = (0xFF shl 24) or (v shl 16) or (v shl 8) or v
    }
    return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
}
