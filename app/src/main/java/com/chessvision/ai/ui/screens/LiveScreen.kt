package com.chessvision.ai.ui.screens

import com.chessvision.ai.R
import com.chessvision.ai.ui.validationSummary
import androidx.compose.ui.res.stringResource
import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chessvision.ai.MainViewModel
import com.chessvision.ai.core.capture.FramePreview
import com.chessvision.ai.core.chess.Board
import com.chessvision.ai.core.chess.GameState
import com.chessvision.ai.core.chess.Move
import com.chessvision.ai.core.engine.Analysis
import com.chessvision.ai.core.guide.FirstRunGuide
import com.chessvision.ai.ui.components.Badge
import com.chessvision.ai.ui.components.ChessBoardView
import com.chessvision.ai.ui.components.EvalBar
import com.chessvision.ai.ui.components.Panel
import com.chessvision.ai.ui.components.SectionLabel
import com.chessvision.ai.ui.components.StatRow
import com.chessvision.ai.ui.theme.ChessColors

@Composable
fun LiveScreen(
    vm: MainViewModel,
    onStartCapture: () -> Unit,
    onStopCapture: () -> Unit,
    onOpenReview: () -> Unit,
) {
    val capture by vm.visionState.captureFlow.collectAsState()
    val recognition by vm.visionState.recognitionFlow.collectAsState()
    val board by vm.visionState.boardFlow.collectAsState()
    val guard by vm.visionState.guardFlow.collectAsState()
    val engine by vm.engineState.collectAsState()
    val preview by vm.visionState.previewFlow.collectAsState()
    val lastMove by vm.visionState.moveFlow.collectAsState()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.label_live_recognition), style = androidx.compose.material3.MaterialTheme.typography.headlineSmall, color = ChessColors.TextPrimary)
            Spacer(Modifier.weight(1f))
            if (capture.active) Badge(stringResource(R.string.label_capturing), ChessColors.Mint) else Badge(stringResource(R.string.label_idle), ChessColors.TextSecondary)
        }

        Spacer(Modifier.height(6.dp))
        // Always visible: whether the reader has been taught the pieces of the board it is looking at.
        Text(
            if (vm.templatesTaught) stringResource(R.string.templates_taught, vm.templateCount())
            else stringResource(R.string.templates_not_taught),
            style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
            color = if (vm.templatesTaught) ChessColors.Mint else ChessColors.Amber,
        )

        Spacer(Modifier.height(12.dp))

        // First run on a board theme the app has never been taught. Measured on the device and on the JVM:
        // with only the built-in templates the reader returns nothing for a real game frame ("Black has 0
        // kings"), so the honest thing to show is that it cannot read this board yet and what to do about it,
        // instead of an empty FEN and a "not analysed" line.
        val taught = vm.templatesTaught
        if (capture.active && !taught) {
            Panel(modifier = Modifier.fillMaxWidth()) {
                Column {
                    Text(
                        stringResource(R.string.teach_required_title),
                        style = androidx.compose.material3.MaterialTheme.typography.titleMedium,
                        color = ChessColors.Amber,
                    )
                    Text(
                        stringResource(R.string.teach_required_body),
                        style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
                        color = ChessColors.TextSecondary,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { vm.learnFromStartPosition() }, modifier = Modifier.weight(1f)) {
                            Text(stringResource(R.string.teach_from_start), maxLines = 2)
                        }
                        OutlinedButton(onClick = onOpenReview, modifier = Modifier.weight(1f)) {
                            Text(stringResource(R.string.teach_by_correcting), maxLines = 2)
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
        }

        // Capture running but nothing arriving: say so, and point at the import route that does work. Showing
        // an empty board here would read as "the app read a board and found no pieces".
        if (com.chessvision.ai.core.capture.CaptureHealth.shouldWarnBlank(capture.active, capture.blankFrames)) {
            Panel(modifier = Modifier.fillMaxWidth()) {
                Column {
                    Text(
                        stringResource(R.string.capture_blank_title),
                        style = androidx.compose.material3.MaterialTheme.typography.titleMedium,
                        color = ChessColors.Amber,
                    )
                    Text(
                        stringResource(R.string.capture_blank_body),
                        style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
                        color = ChessColors.TextSecondary,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedButton(onClick = onOpenReview, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.teach_by_correcting), maxLines = 2)
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
        }

        if (!capture.active) {
            Panel(modifier = Modifier.fillMaxWidth()) {
                Column {
                    Text(
                        stringResource(R.string.label_screen_capture_off),
                        style = androidx.compose.material3.MaterialTheme.typography.titleMedium,
                        color = ChessColors.TextPrimary,
                    )
                    Text(
                        stringResource(R.string.label_capture_permission),
                        style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
                        color = ChessColors.TextSecondary,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    Spacer(Modifier.height(12.dp))
                    Button(
                        onClick = onStartCapture,
                        colors = ButtonDefaults.buttonColors(containerColor = ChessColors.Mint, contentColor = ChessColors.Ink),
                    ) { Text(stringResource(R.string.start_screen_capture)) }
                }
            }

            // The order is not obvious from the buttons: teach this board's pieces once, open the game with
            // the whole board visible, then start capture. It is written out because a first run against a
            // real game board reads nothing at all until that theme is taught (measured on the device and on
            // the JVM: "Black has 0 kings"), so an empty board would read as a broken app.
            if (FirstRunGuide.shouldShow(capture.active)) {
                Spacer(Modifier.height(12.dp))
                Panel(modifier = Modifier.fillMaxWidth()) {
                    Column {
                        Text(
                            stringResource(R.string.first_run_title),
                            style = androidx.compose.material3.MaterialTheme.typography.titleMedium,
                            color = ChessColors.TextPrimary,
                        )
                        Spacer(Modifier.height(8.dp))
                        for (step in 1..FirstRunGuide.STEP_COUNT) {
                            Row(modifier = Modifier.padding(vertical = 3.dp)) {
                                Text(
                                    "$step.",
                                    style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
                                    color = ChessColors.Mint,
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    stringResource(firstRunStep(step)),
                                    style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
                                    color = ChessColors.TextSecondary,
                                )
                            }
                        }
                        Text(
                            stringResource(R.string.first_run_teach_warning),
                            style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                            color = ChessColors.Amber,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                        Text(
                            stringResource(R.string.first_run_note),
                            style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                            color = ChessColors.TextSecondary,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                }
            }
            return@Column
        }

        preview?.let {
            PreviewCard(preview = it, boardLeft = recognition?.quad?.x0 ?: 0f, boardTop = recognition?.quad?.y0 ?: 0f, boardSize = recognition?.quad?.sideEstimate ?: 0f)
            Spacer(Modifier.height(12.dp))
        }

        val shownBoard: Board? = board
        if (shownBoard != null) {
            ChessBoardView(
                board = shownBoard,
                modifier = Modifier.fillMaxWidth(),
                lastMove = lastMove,
                reviewSquares = recognition?.squaresNeedingReview?.toSet() ?: emptySet(),
                suggestion = if (guard.suggestionsAllowed) engine.bestMove?.let { Analysis.parseUci(it, shownBoard.fen) } else null,
            )
        } else {
            // Two different problems, two different sentences. A frame that arrived black is a capture
            // problem and no amount of board hunting will fix it; a clean frame with no board in it is a
            // framing problem. The user was shown "no board detected" for both.
            val stats = capture.lastStats
            val black = stats != null && stats.isBlack
            Panel(modifier = Modifier.fillMaxWidth()) {
                Column {
                    Text(
                        stringResource(if (black) R.string.capture_frame_black else R.string.label_no_board_detected),
                        style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
                        color = if (black) ChessColors.Amber else ChessColors.TextSecondary,
                    )
                    if (stats != null) {
                        Text(
                            stringResource(
                                R.string.capture_frame_stats,
                                stats.meanLuma.toInt(),
                                stats.uniqueColours,
                                stats.maxLuma,
                            ),
                            style = androidx.compose.material3.MaterialTheme.typography.labelSmall,
                            color = ChessColors.TextSecondary,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        if (!guard.suggestionsAllowed) {
            Panel(modifier = Modifier.fillMaxWidth()) {
                Column {
                    Text(stringResource(R.string.label_analysis_paused), style = androidx.compose.material3.MaterialTheme.typography.titleMedium, color = ChessColors.Amber)
                    Text(
                        guard.reason.ifBlank { stringResource(R.string.label_moves_game_pace) },
                        style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
                        color = ChessColors.TextSecondary,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    Spacer(Modifier.height(10.dp))
                    Button(
                        onClick = { vm.resumeReviewMode() },
                        colors = ButtonDefaults.buttonColors(containerColor = ChessColors.Amber, contentColor = ChessColors.Ink),
                    ) { Text(stringResource(R.string.reviewing_resume)) }
                }
            }
            Spacer(Modifier.height(12.dp))
        }

        if (shownBoard != null) {
            val check = com.chessvision.ai.core.chess.PositionValidator.validate(shownBoard)
            if (!check.isLegal) {
                Panel(modifier = Modifier.fillMaxWidth()) {
                    Column {
                        Text(
                            stringResource(R.string.label_not_legal_position),
                            style = androidx.compose.material3.MaterialTheme.typography.titleMedium,
                            color = ChessColors.Danger,
                        )
                        Text(
                            validationSummary(check).ifBlank { stringResource(R.string.label_board_unreadable) },
                            style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
                            color = ChessColors.TextSecondary,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                        Text(
                            stringResource(R.string.label_analysis_blocked),
                            style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
                            color = ChessColors.Amber,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                        Spacer(Modifier.height(10.dp))
                        OutlinedButton(onClick = onOpenReview) { Text(stringResource(R.string.correct_the_board)) }
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
        }

        // No FEN and no evaluation before the pieces are taught: the reader has nothing to read with, and an
        // empty position with a "-" score reads like the app works and the board is empty.
        if (vm.templatesTaught) Panel(modifier = Modifier.fillMaxWidth()) {
            Column {
                SectionLabel(stringResource(R.string.label_engine))
                Spacer(Modifier.height(10.dp))
                Row {
                    EvalBar(score = engine.score, modifier = Modifier.height(96.dp))
                    Spacer(Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = engine.score?.toText(shownBoard?.sideToMove ?: com.chessvision.ai.core.chess.Color.WHITE) ?: "-",
                            style = androidx.compose.material3.MaterialTheme.typography.headlineSmall,
                            color = if (engine.score?.isMate == true) ChessColors.Amber else ChessColors.TextPrimary,
                        )
                        StatRow(stringResource(R.string.label_depth), if (engine.depth > 0) "${engine.depth}" else "-")
                        StatRow(stringResource(R.string.label_best_move), engine.bestMove ?: "-", ChessColors.Mint)
                        StatRow(stringResource(R.string.label_nodes), if (engine.nodes > 0) "${engine.nodes / 1000}k" else "-")
                        engine.principalVariation.takeIf { it.isNotEmpty() }?.let { pv ->
                            Text(
                                pv.take(6).joinToString(" "),
                                fontSize = 11.sp,
                                color = ChessColors.TextSecondary,
                                maxLines = 2,
                            )
                        }
                    }
                }
                engine.error?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(it, color = ChessColors.Danger, fontSize = 12.sp)
                }
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = { shownBoard?.let { vm.analyze(it.fen) } },
                        enabled = shownBoard != null && guard.suggestionsAllowed,
                        colors = ButtonDefaults.buttonColors(containerColor = ChessColors.Mint, contentColor = ChessColors.Ink),
                    ) { Text(stringResource(R.string.analyse_position)) }
                    OutlinedButton(onClick = onOpenReview) { Text(stringResource(R.string.correct_board)) }
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        if (vm.templatesTaught) Panel(modifier = Modifier.fillMaxWidth()) {
            Column {
                SectionLabel(stringResource(R.string.label_recognition))
                Spacer(Modifier.height(8.dp))
                StatRow(stringResource(R.string.label_confidence), recognition?.let { "${(it.confidence * 100).toInt()}%" } ?: "-")
                StatRow(stringResource(R.string.label_squares_to_review), "${recognition?.squaresNeedingReview?.size ?: 0}")
                StatRow(
                    stringResource(R.string.label_position_legal),
                    stringResource(if (recognition?.legal == true) R.string.label_yes else R.string.label_no),
                )
                StatRow(stringResource(R.string.label_status), shownBoard?.let { GameState.describe(GameState.status(it)) } ?: "-")
                StatRow("FEN", shownBoard?.fen ?: "-")
                StatRow(stringResource(R.string.label_last_move), lastMove?.san ?: "-")
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = onStopCapture) { Text(stringResource(R.string.stop_capture)) }
                    OutlinedButton(onClick = { vm.saveCurrentBoard() }) { Text(stringResource(R.string.save_session)) }
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun PreviewCard(preview: FramePreview, boardLeft: Float, boardTop: Float, boardSize: Float) {
    val image: ImageBitmap? = androidx.compose.runtime.remember(preview) {
        runCatching {
            val bitmap = Bitmap.createBitmap(preview.width, preview.height, Bitmap.Config.ARGB_8888)
            bitmap.setPixels(preview.argb, 0, preview.width, 0, 0, preview.width, preview.height)
            bitmap.asImageBitmap()
        }.getOrNull()
    }
    Column {
        SectionLabel(stringResource(R.string.label_what_app_sees))
        Spacer(Modifier.height(6.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(0.46f)
                .clip(RoundedCornerShape(14.dp))
                .background(ChessColors.Surface),
        ) {
            if (image != null) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    drawImage(image, dstSize = androidx.compose.ui.unit.IntSize(size.width.toInt(), size.height.toInt()))
                    val scale = size.width / preview.width
                    if (boardSize > 0f) {
                        drawRect(
                            color = ChessColors.Mint,
                            topLeft = Offset(boardLeft * scale, boardTop * scale),
                            size = Size(boardSize * scale, boardSize * scale),
                            style = Stroke(width = 3f),
                        )
                    }
                }
            }
        }
    }
}

/** The numbered steps of the first-run guide, in order; the words are the first_run_step_N strings. */
private fun firstRunStep(step: Int): Int = when (step) {
    1 -> R.string.first_run_step_1
    2 -> R.string.first_run_step_2
    3 -> R.string.first_run_step_3
    4 -> R.string.first_run_step_4
    5 -> R.string.first_run_step_5
    else -> R.string.first_run_step_6
}
