package com.chessvision.ai.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chessvision.ai.core.engine.EngineScore
import com.chessvision.ai.ui.theme.ChessColors

/** A rounded panel used across the app. */
@Composable
fun Panel(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .background(ChessColors.Surface)
            .border(1.dp, ChessColors.Outline, RoundedCornerShape(18.dp))
            .padding(16.dp),
    ) { content() }
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text.uppercase(),
        style = androidx.compose.material3.MaterialTheme.typography.labelSmall,
        color = ChessColors.TextSecondary,
        modifier = modifier,
    )
}

@Composable
fun StatRow(label: String, value: String, valueColor: Color = ChessColors.TextPrimary) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = androidx.compose.material3.MaterialTheme.typography.bodyMedium, color = ChessColors.TextSecondary)
        Text(
            value,
            style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
            color = valueColor,
            fontWeight = FontWeight.Medium,
        )
    }
}

/**
 * Vertical evaluation bar: white advantage grows from the bottom, mate fills the bar.
 * The number shown is always from White's point of view so a glance is enough.
 */
@Composable
fun EvalBar(
    score: EngineScore?,
    modifier: Modifier = Modifier,
) {
    val whiteShare = when {
        score == null -> 0.5f
        score.mateIn != null -> if (score.mateIn > 0) 1f else 0f
        score.centipawns != null -> {
            val cp = score.centipawns.coerceIn(-800, 800)
            (0.5f + cp / 1600f).coerceIn(0.03f, 0.97f)
        }
        else -> 0.5f
    }
    Box(
        modifier = modifier
            .width(14.dp)
            .clip(RoundedCornerShape(7.dp))
            .background(ChessColors.BlackPiece)
            .border(1.dp, ChessColors.Outline, RoundedCornerShape(7.dp)),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(whiteShare)
                .align(Alignment.BottomCenter)
                .background(ChessColors.WhitePiece),
        )
    }
}

@Composable
fun Badge(
    text: String,
    color: Color = ChessColors.Mint,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(color.copy(alpha = 0.14f))
            .border(1.dp, color.copy(alpha = 0.45f), RoundedCornerShape(50))
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Text(text, color = color, fontSize = 11.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
fun DividerLine(modifier: Modifier = Modifier) {
    Box(modifier = modifier.fillMaxWidth().height(1.dp).background(ChessColors.Outline))
}

@Composable
fun EmptyState(title: String, subtitle: String) {
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, style = androidx.compose.material3.MaterialTheme.typography.titleMedium, color = ChessColors.TextPrimary)
        Text(
            subtitle,
            style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
            color = ChessColors.TextSecondary,
            modifier = Modifier.padding(top = 6.dp),
        )
    }
}
