package com.chessvision.ai.ui.screens

import com.chessvision.ai.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chessvision.ai.MainViewModel
import com.chessvision.ai.core.chess.Color as ChessColor
import com.chessvision.ai.core.chess.Piece
import com.chessvision.ai.ui.scoreText
import com.chessvision.ai.ui.validationSummary
import com.chessvision.ai.core.chess.PieceType
import com.chessvision.ai.ui.components.ChessBoardView
import com.chessvision.ai.ui.components.PieceGlyph
import com.chessvision.ai.ui.components.Panel
import com.chessvision.ai.ui.components.SectionLabel
import com.chessvision.ai.ui.theme.ChessColors

/**
 * Manual board editor. Screen recognition is good but not perfect, so every reading can be
 * corrected here: tap a square, pick a piece, set the side to move, and load any FEN.
 */
@Composable
fun ReviewScreen(vm: MainViewModel, onBack: () -> Unit) {
    val board by vm.reviewBoard.collectAsState()
    val validation by vm.validation.collectAsState()
    val engine by vm.engineState.collectAsState()
    var selected by remember { mutableStateOf<Int?>(null) }
    var brush by remember { mutableStateOf<Piece?>(null) }
    var fenText by remember { mutableStateOf(board.fen) }
    var eraseMode by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
    ) {
        Text(stringResource(R.string.label_board_review), style = androidx.compose.material3.MaterialTheme.typography.headlineSmall, color = ChessColors.TextPrimary)
        Spacer(Modifier.height(4.dp))
        // A FEN is one string: wrapped onto a second line it not only looks wrong, the first line stops being
        // a valid position if someone copies it. One line, always left-to-right, scrolled sideways if needed.
        // The scroll container has to be LTR too: inside the Arabic layout it starts scrolled to the right,
        // which showed the END of the FEN (measured: the line began "kbnr/…" instead of "rnbqkbnr/…").
        androidx.compose.runtime.CompositionLocalProvider(
            androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr,
        ) {
            val fenScroll = rememberScrollState()
            Box {
                Text(
                    text = stringResource(R.string.label_fen_prefix) + board.fen,
                    style = androidx.compose.material3.MaterialTheme.typography.bodyMedium.copy(
                        textDirection = androidx.compose.ui.text.style.TextDirection.Ltr,
                    ),
                    color = ChessColors.Mint,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.horizontalScroll(fenScroll),
                )
                // A cut-off FEN with no sign that it scrolls reads as a broken string, and the part that is
                // missing is the castling and en passant fields. Fade the edge and point at it while there is
                // more to the right.
                if (fenScroll.maxValue > 0 && fenScroll.value < fenScroll.maxValue) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .fillMaxHeight()
                            .width(34.dp)
                            .background(
                                androidx.compose.ui.graphics.Brush.horizontalGradient(
                                    listOf(androidx.compose.ui.graphics.Color.Transparent, ChessColors.Ink),
                                )
                            ),
                    )
                    Text(
                        text = "›",
                        color = ChessColors.Mint,
                        fontSize = 14.sp,
                        modifier = Modifier.align(Alignment.CenterEnd),
                    )
                }
            }
        }
        Text(
            stringResource(
                R.string.label_position_summary,
                stringResource(if (board.sideToMove == ChessColor.WHITE) R.string.color_white else R.string.color_black),
                board.castling.fen.ifBlank { stringResource(R.string.label_none) },
                board.enPassant?.let { com.chessvision.ai.core.chess.Squares.name(it) } ?: stringResource(R.string.label_none),
            ),
            style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
            color = ChessColors.TextSecondary,
        )
        Text(
            stringResource(R.string.label_tap_square_piece),
            style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
            color = ChessColors.TextSecondary,
            modifier = Modifier.padding(top = 4.dp),
        )

        Spacer(Modifier.height(12.dp))

        val engineNow by vm.engineState.collectAsState()
        val suggestion = engineNow.bestMove?.let {
            com.chessvision.ai.core.engine.Analysis.parseUci(it, board.fen)
        }
        ChessBoardView(
            board = board,
            modifier = Modifier.fillMaxWidth(),
            selectedSquare = selected,
            reviewSquares = emptySet(),
            suggestion = suggestion,
            onSquareTap = { square ->
                selected = square
                val piece = brush
                if (eraseMode) {
                    vm.setSquare(square, null)
                } else if (piece != null) {
                    vm.setSquare(square, piece)
                }
            },
        )

        Spacer(Modifier.height(10.dp))

        Panel(modifier = Modifier.fillMaxWidth()) {
            Column {
                SectionLabel(stringResource(R.string.label_piece_palette))
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    for (type in listOf(PieceType.KING, PieceType.QUEEN, PieceType.ROOK, PieceType.BISHOP, PieceType.KNIGHT, PieceType.PAWN)) {
                        PaletteChip(piece = Piece(type, ChessColor.WHITE), selected = brush == Piece(type, ChessColor.WHITE)) {
                            brush = Piece(type, ChessColor.WHITE); eraseMode = false
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    for (type in listOf(PieceType.KING, PieceType.QUEEN, PieceType.ROOK, PieceType.BISHOP, PieceType.KNIGHT, PieceType.PAWN)) {
                        PaletteChip(piece = Piece(type, ChessColor.BLACK), selected = brush == Piece(type, ChessColor.BLACK)) {
                            brush = Piece(type, ChessColor.BLACK); eraseMode = false
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { eraseMode = true; brush = null }) {
                        Text(if (eraseMode) stringResource(R.string.label_erasing) else stringResource(R.string.label_erase))
                    }
                    OutlinedButton(onClick = { brush = null; eraseMode = false }) { Text(stringResource(R.string.clear_brush)) }
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        Panel(modifier = Modifier.fillMaxWidth()) {
            Column {
                SectionLabel(stringResource(R.string.label_position))
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SideChip(stringResource(R.string.label_white_to_move), board.sideToMove == ChessColor.WHITE) { vm.setSideToMove(ChessColor.WHITE) }
                    SideChip(stringResource(R.string.label_black_to_move), board.sideToMove == ChessColor.BLACK) { vm.setSideToMove(ChessColor.BLACK) }
                }
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = fenText,
                    onValueChange = { fenText = it },
                    label = { Text(stringResource(R.string.fen)) },
                    modifier = Modifier.fillMaxWidth(),
                    // Same rule as the read-only line: a FEN is one string, left to right, never wrapped.
                    singleLine = true,
                    textStyle = androidx.compose.ui.text.TextStyle(
                        fontSize = 12.sp,
                        fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                        textDirection = androidx.compose.ui.text.style.TextDirection.Ltr,
                    ),
                )
                Spacer(Modifier.height(8.dp))
                val fenLoadedLabel = stringResource(R.string.label_fen_loaded)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    // Equal widths and no forced single line: the Arabic labels are longer than the English
                    // ones and were being clipped to "Reset"/"Save" letter by letter (report U-6).
                    OutlinedButton(
                        onClick = { if (vm.loadFen(fenText)) vm.setMessage(fenLoadedLabel) },
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp),
                    ) { Text(stringResource(R.string.load_fen), maxLines = 1, softWrap = false) }
                    OutlinedButton(
                        onClick = { fenText = board.fen },
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp),
                    ) { Text(stringResource(R.string.use_current), maxLines = 1, softWrap = false) }
                    OutlinedButton(
                        onClick = { vm.resetReviewToStart(); fenText = vm.reviewBoard.value.fen },
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp),
                    ) { Text(stringResource(R.string.reset), maxLines = 1, softWrap = false) }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = validationSummary(validation),
                    color = if (validation.isLegal) ChessColors.Mint else ChessColors.Danger,
                    fontSize = 12.sp,
                )
            }
        }

        Spacer(Modifier.height(12.dp))

        Panel(modifier = Modifier.fillMaxWidth()) {
            Column {
                SectionLabel(stringResource(R.string.label_analysis))
                Spacer(Modifier.height(8.dp))
                Text(
                    scoreText(engine.score, board.sideToMove),
                    style = androidx.compose.material3.MaterialTheme.typography.headlineSmall,
                    color = ChessColors.TextPrimary,
                )
                Text(
                    stringResource(R.string.label_best_depth, engine.bestMove ?: "-", engine.depth.toString()),
                    fontSize = 12.sp,
                    color = ChessColors.Mint,
                )
                engine.principalVariation.takeIf { it.isNotEmpty() }?.let {
                    Text(it.take(8).joinToString(" "), fontSize = 11.sp, color = ChessColors.TextSecondary)
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    // The button says what it is doing: while the engine runs it is disabled and reads
                    // "جاري التحليل…"; when the engine could not start the reason sits next to it instead of
                    // a button that looks live and does nothing.
                    Button(
                        onClick = { vm.analyzeReviewBoard() },
                        enabled = !engine.thinking && engine.error == null,
                        colors = ButtonDefaults.buttonColors(containerColor = ChessColors.Mint, contentColor = ChessColors.Ink),
                    ) {
                        Text(stringResource(if (engine.thinking) R.string.label_analysing else R.string.analyse))
                    }
                    engine.error?.let {
                        Text(
                            stringResource(R.string.label_engine_not_ready, it),
                            fontSize = 11.sp,
                            color = ChessColors.Danger,
                        )
                    }
                    val guided by vm.guideImage.collectAsState()
                    if (guided != null) {
                        val settings by vm.settings.collectAsState()
                        OutlinedButton(onClick = { vm.learnFromLiveFrame() }, enabled = settings.setupStep == 3 && validation.isLegal) {
                            Text(stringResource(R.string.learn_from_live_board))
                        }
                    } else {
                        OutlinedButton(onClick = { vm.learnFromImportedBoard() }) { Text(stringResource(R.string.learn_pieces)) }
                    }
                    OutlinedButton(onClick = { vm.saveCurrentBoard() }) { Text(stringResource(R.string.save)) }
                }
                Spacer(Modifier.height(6.dp))
                Text(vm.templateSummary(), fontSize = 11.sp, color = ChessColors.TextSecondary)
            }
        }

        Spacer(Modifier.height(16.dp))
        OutlinedButton(onClick = onBack) { Text(stringResource(R.string.back)) }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun PaletteChip(piece: Piece, selected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(RoundedCornerShape(12.dp))
            // A black glyph on the dark chip is invisible (measured on the emulator: the second palette row
            // came out as six empty boxes), so the black pieces sit on a light square the way they do on a board.
            .background(
                when {
                    selected -> ChessColors.Mint.copy(alpha = 0.22f)
                    piece.color == ChessColor.BLACK -> ChessColors.BoardLight
                    else -> ChessColors.SurfaceHigh
                }
            )
            .border(
                1.dp,
                if (selected) ChessColors.Mint else ChessColors.Outline,
                RoundedCornerShape(12.dp),
            )
            .clickable { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        // The same renderer the board uses: the bare glyph is line art and looked like an empty frame next to
        // the board's pieces.
        PieceGlyph(piece = piece, fontSize = 24.sp)
    }
}

@Composable
private fun SideChip(text: String, active: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (active) ChessColors.Mint.copy(alpha = 0.18f) else ChessColors.SurfaceHigh)
            .border(1.dp, if (active) ChessColors.Mint else ChessColors.Outline, RoundedCornerShape(50))
            .clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Text(text, fontSize = 12.sp, color = if (active) ChessColors.Mint else ChessColors.TextSecondary)
    }
}
