package com.chessvision.ai.ui.screens

import com.chessvision.ai.R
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
            Text("Live recognition", style = androidx.compose.material3.MaterialTheme.typography.headlineSmall, color = ChessColors.TextPrimary)
            Spacer(Modifier.weight(1f))
            if (capture.active) Badge("CAPTURING", ChessColors.Mint) else Badge("IDLE", ChessColors.TextSecondary)
        }

        Spacer(Modifier.height(12.dp))

        if (!capture.active) {
            Panel(modifier = Modifier.fillMaxWidth()) {
                Column {
                    Text(
                        "Screen capture is off",
                        style = androidx.compose.material3.MaterialTheme.typography.titleMedium,
                        color = ChessColors.TextPrimary,
                    )
                    Text(
                        "Android will ask for permission to capture the screen. Nothing leaves the device.",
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
            Panel(modifier = Modifier.fillMaxWidth()) {
                Text(
                    "No board detected yet. Open a chess app, keep the board fully visible, and make sure the screen is not in a dark overlay.",
                    style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
                    color = ChessColors.TextSecondary,
                )
            }
        }

        Spacer(Modifier.height(12.dp))

        if (!guard.suggestionsAllowed) {
            Panel(modifier = Modifier.fillMaxWidth()) {
                Column {
                    Text("Analysis paused", style = androidx.compose.material3.MaterialTheme.typography.titleMedium, color = ChessColors.Amber)
                    Text(
                        guard.reason.ifBlank { "Moves are arriving at game pace." },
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
                            "Not a legal position",
                            style = androidx.compose.material3.MaterialTheme.typography.titleMedium,
                            color = ChessColors.Danger,
                        )
                        Text(
                            check.problems.joinToString("; ").ifBlank { "The board cannot be read as a real position." },
                            style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
                            color = ChessColors.TextSecondary,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                        Text(
                            "Analysis is blocked until the board is corrected.",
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

        Panel(modifier = Modifier.fillMaxWidth()) {
            Column {
                SectionLabel("Engine")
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
                        StatRow("Depth", if (engine.depth > 0) "${engine.depth}" else "-")
                        StatRow("Best move", engine.bestMove ?: "-", ChessColors.Mint)
                        StatRow("Nodes", if (engine.nodes > 0) "${engine.nodes / 1000}k" else "-")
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

        Panel(modifier = Modifier.fillMaxWidth()) {
            Column {
                SectionLabel("Recognition")
                Spacer(Modifier.height(8.dp))
                StatRow("Confidence", recognition?.let { "${(it.confidence * 100).toInt()}%" } ?: "-")
                StatRow("Squares to review", "${recognition?.squaresNeedingReview?.size ?: 0}")
                StatRow("Position legal", if (recognition?.legal == true) "yes" else "no")
                StatRow("Status", shownBoard?.let { GameState.describe(GameState.status(it)) } ?: "-")
                StatRow("FEN", shownBoard?.fen ?: "-")
                StatRow("Last move", lastMove?.san ?: "-")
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
        SectionLabel("What the app sees")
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
