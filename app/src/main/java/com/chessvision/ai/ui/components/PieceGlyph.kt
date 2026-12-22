package com.chessvision.ai.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.TextUnit
import com.chessvision.ai.core.chess.Color
import com.chessvision.ai.core.chess.Piece
import com.chessvision.ai.ui.theme.ChessColors

/**
 * One way to draw a piece, used by the board and by the piece palette.
 *
 * They used to differ: the board drew a glyph with an outline in the opposite colour, while the palette drew the
 * bare glyph, which is line art and read as an empty frame next to the board's solid-looking pieces. Someone
 * picking a piece compares it with what they saw on the board, so both now go through this.
 */
@Composable
fun PieceGlyph(piece: Piece, fontSize: TextUnit, modifier: Modifier = Modifier) {
    val white = piece.color == Color.WHITE
    val outline = if (white) ChessColors.PieceOutlineDark else ChessColors.PieceOutlineLight
    val fill = if (white) ChessColors.WhitePiece else ChessColors.BlackPiece
    val style = TextStyle(fontSize = fontSize, fontWeight = FontWeight.Normal, textAlign = TextAlign.Center)
    Box(modifier) {
        // Double width drawn behind the fill: half of it lands outside the glyph, so the ring never eats the piece.
        Text(
            text = piece.glyph,
            style = style.copy(color = outline, drawStyle = Stroke(width = fontSize.value * 0.27f)),
        )
        Text(text = piece.glyph, style = style.copy(color = fill))
    }
}
