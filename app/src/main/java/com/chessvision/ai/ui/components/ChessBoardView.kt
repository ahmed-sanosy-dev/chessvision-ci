package com.chessvision.ai.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chessvision.ai.core.chess.Board
import com.chessvision.ai.core.chess.Color as ChessColor
import com.chessvision.ai.core.chess.Move
import com.chessvision.ai.core.chess.Squares
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import com.chessvision.ai.ui.theme.ChessColors

/**
 * The interactive board. Pieces are drawn as chess glyphs over alternating squares, with optional
 * highlights for the last move, squares the recogniser is unsure about, and the engine's suggestion.
 */
@Composable
fun ChessBoardView(
    board: Board,
    modifier: Modifier = Modifier,
    flipped: Boolean = false,
    selectedSquare: Int? = null,
    lastMove: Move? = null,
    reviewSquares: Set<Int> = emptySet(),
    suggestion: Move? = null,
    onSquareTap: ((Int) -> Unit)? = null,
    showCoordinates: Boolean = true,
) {
    // The board is a picture of a physical board, not text: it must not be mirrored when the app runs in
    // Arabic. Measured on the emulator (run 50719974253): with the RTL layout the files came out h..a from the
    // left and rank 1 drew rook-knight-bishop-king-queen, the mirror of the FEN's RNBQKBNR. The board's own
    // layout direction is therefore pinned to LTR, and only the surrounding text stays RTL.
    val lastLoggedRect = androidx.compose.runtime.remember { arrayOfNulls<String>(1) }
    val view = androidx.compose.ui.platform.LocalView.current
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
    Column(
        modifier = modifier
            .onGloballyPositioned { coordinates ->
                // Screen coordinates, not composition coordinates: boundsInRoot starts under the status bar,
                // so a screenshot (which includes it) measured 127 px off and every sampled cell landed on the
                // page background instead of the board.
                val origin = IntArray(2)
                view.getLocationOnScreen(origin)
                val p = coordinates.positionInWindow()
                val l = origin[0] + p.x.toInt()
                val t = origin[1] + p.y.toInt()
                val key = "$l,$t,${l + coordinates.size.width},${t + coordinates.size.height}"
                // Printed once per size: the evidence run reads it out of logcat and measures the pixels inside
                // the board, so a colour that hides a piece is caught by measurement instead of by eye.
                if (key != lastLoggedRect[0]) {
                    lastLoggedRect[0] = key
                    android.util.Log.i("CVBOARD", "rect=$key")
                }
            }
            .aspectRatio(1f)
            .clip(RoundedCornerShape(12.dp))
            .border(1.dp, ChessColors.Outline, RoundedCornerShape(12.dp)),
    ) {
        for (row in 0..7) {
            Row(modifier = Modifier.fillMaxWidth().weight(1f)) {
                for (col in 0..7) {
                    val file = if (flipped) 7 - col else col
                    val rank = if (flipped) row else 7 - row
                    val square = Squares.of(file, rank)
                    val isLight = Squares.isLight(square)
                    var background = if (isLight) ChessColors.BoardLight else ChessColors.BoardDark
                    if (lastMove != null && (square == lastMove.from || square == lastMove.to)) {
                        background = blend(background, ChessColors.Amber, 0.42f)
                    }
                    if (suggestion != null && square == suggestion.from) {
                        background = blend(background, ChessColors.Amber, 0.50f)
                    }
                    if (suggestion != null && square == suggestion.to) {
                        background = blend(background, ChessColors.Mint, 0.50f)
                    }
                    if (square == selectedSquare) {
                        background = blend(background, ChessColors.Mint, 0.55f)
                    }
                    val needsReview = reviewSquares.contains(square)
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .weight(1f)
                            .background(background)
                            .then(if (onSquareTap != null) Modifier.clickable { onSquareTap(square) } else Modifier),
                        contentAlignment = Alignment.Center,
                    ) {
                        val piece = board.pieceAt(square)
                        if (piece != null) {
                            val white = piece.color == ChessColor.WHITE
                            // A white glyph on the light square is 1.12:1 against it - eight of the sixteen
                            // starting pieces were invisible. The glyph keeps its real colour and gets an
                            // outline in the opposite one, so it reads on any square without pretending to be
                            // the other colour.
                            val outline = if (white) ChessColors.PieceOutlineDark else ChessColors.PieceOutlineLight
                            val fill = if (white) ChessColors.WhitePiece else ChessColors.BlackPiece
                            val glyphStyle = androidx.compose.ui.text.TextStyle(
                                fontSize = 30.sp,
                                fontWeight = FontWeight.Normal,
                                textAlign = TextAlign.Center,
                            )
                            Text(
                                text = piece.glyph,
                                style = glyphStyle.copy(
                                    color = outline,
                                    // Double width, drawn behind the fill: half of it lands outside the glyph and the fill stays
                                    // whole. A centred 4f stroke would eat 2px of the piece itself.
                                    drawStyle = androidx.compose.ui.graphics.drawscope.Stroke(width = 8f),
                                ),
                            )
                            Text(text = piece.glyph, style = glyphStyle.copy(color = fill))
                        }
                        if (needsReview) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .border(2.dp, ChessColors.Danger.copy(alpha = 0.85f)),
                            )
                        }
                        if (showCoordinates && col == 0) {
                            Text(
                                text = "${rank + 1}",
                                fontSize = 9.sp,
                                color = if (isLight) ChessColors.BoardDark else ChessColors.BoardLight,
                                modifier = Modifier.align(Alignment.TopStart),
                            )
                        }
                        if (showCoordinates && row == 7) {
                            Text(
                                text = "${('a' + file)}",
                                fontSize = 9.sp,
                                color = if (isLight) ChessColors.BoardDark else ChessColors.BoardLight,
                                modifier = Modifier.align(Alignment.BottomEnd),
                            )
                        }
                    }
                }
            }
        }
    }
    }

}

private fun blend(base: Color, overlay: Color, amount: Float): Color = Color(
    red = base.red * (1 - amount) + overlay.red * amount,
    green = base.green * (1 - amount) + overlay.green * amount,
    blue = base.blue * (1 - amount) + overlay.blue * amount,
    alpha = 1f,
)
