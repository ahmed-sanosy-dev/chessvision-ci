package com.chessvision.ai.ui.screens

import com.chessvision.ai.R
import androidx.compose.ui.res.stringResource
import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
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
    var corners by remember(image) { mutableStateOf(listOf<Offset>()) }
    var saved by remember(image) { mutableStateOf(false) }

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
            style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
            color = ChessColors.TextSecondary,
            modifier = Modifier.padding(top = 4.dp),
        )
        Spacer(Modifier.height(12.dp))

        OutlinedButton(onClick = onImport) { Text(stringResource(R.string.import_screenshot)) }
        if (captured != null && imported != null) {
            OutlinedButton(onClick = { useImport = !useImport }) {
                Text(if (useImport) stringResource(R.string.label_use_captured_board) else stringResource(R.string.label_use_imported))
            }
        }
        if (image == null) {
            Panel(modifier = Modifier.fillMaxWidth()) {
                Text(
                    stringResource(R.string.label_start_capture_first),
                    style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
                    color = ChessColors.TextSecondary,
                )
            }
            return@Column
        }

        val bitmap = remember(image) { toBitmap(image.width, image.height, image.data) }
        val imageBitmap = remember(bitmap) { bitmap.asImageBitmap() }

        Panel(modifier = Modifier.fillMaxWidth()) {
            Column {
                SectionLabel(stringResource(R.string.label_tap_four_corners))
                Spacer(Modifier.height(8.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(bitmap.width.toFloat() / bitmap.height.toFloat())
                        .pointerInput(bitmap) {
                            detectTapGestures { offset ->
                                if (corners.size >= 4) return@detectTapGestures
                                val scaleX = image.width.toFloat() / size.width.toFloat()
                                val scaleY = image.height.toFloat() / size.height.toFloat()
                                corners = corners + Offset(offset.x * scaleX, offset.y * scaleY)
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
                        val sx = size.width / image.width.toFloat()
                        val sy = size.height / image.height.toFloat()
                        if (corners.size >= 2) {
                            for (i in 0 until corners.size - 1) {
                                drawLine(
                                    color = Color(0xFF3DDC97),
                                    start = Offset(corners[i].x * sx, corners[i].y * sy),
                                    end = Offset(corners[i + 1].x * sx, corners[i + 1].y * sy),
                                    strokeWidth = 3f,
                                )
                            }
                        }
                        if (corners.size == 4) {
                            drawLine(
                                color = Color(0xFF3DDC97),
                                start = Offset(corners[3].x * sx, corners[3].y * sy),
                                end = Offset(corners[0].x * sx, corners[0].y * sy),
                                strokeWidth = 3f,
                            )
                        }
                        corners.forEachIndexed { index, point ->
                            drawCircle(color = Color(0xFFFFB454), radius = 10f, center = Offset(point.x * sx, point.y * sy))
                            drawCircle(color = Color(0xFF10151F), radius = 4f, center = Offset(point.x * sx, point.y * sy))
                            if (index == corners.lastIndex) Unit
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "${corners.size} of 4 corners set",
                    style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
                    color = if (corners.size == 4) ChessColors.Mint else ChessColors.TextSecondary,
                )
            }
        }

        Spacer(Modifier.height(12.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                enabled = corners.size == 4,
                onClick = {
                    val quad = BoardQuad(
                        corners[0].x, corners[0].y,
                        corners[1].x, corners[1].y,
                        corners[2].x, corners[2].y,
                        corners[3].x, corners[3].y,
                    )
                    vm.setManualQuad(image, quad, useImport) { saved = true }
                },
                colors = ButtonDefaults.buttonColors(containerColor = ChessColors.Mint, contentColor = ChessColors.Ink),
            ) { Text(stringResource(R.string.save_corners)) }
            OutlinedButton(onClick = { corners = emptyList(); saved = false }) { Text(stringResource(R.string.clear_taps)) }
        }

        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(onClick = { vm.clearManualQuad() }) { Text(stringResource(R.string.forget_saved_corners)) }
            OutlinedButton(onClick = onOpenReview, enabled = saved) { Text(stringResource(R.string.check_the_board)) }
        }

        Spacer(Modifier.height(10.dp))
        Text(
            if (saved) stringResource(R.string.label_board_ready)
            else stringResource(R.string.label_corners_order),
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
