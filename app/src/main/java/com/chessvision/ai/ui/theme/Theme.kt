package com.chessvision.ai.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** Deep-ink surfaces with a single mint accent; deliberately dark, like an analysis board at night. */
object ChessColors {
    val Ink = Color(0xFF0A0D13)
    val Surface = Color(0xFF121722)
    val SurfaceHigh = Color(0xFF1A2130)
    val Outline = Color(0xFF2A3446)
    val Mint = Color(0xFF3DDC97)
    val MintDim = Color(0xFF1F6B4E)
    val Amber = Color(0xFFFFB454)
    val Danger = Color(0xFFFF6B6B)
    val TextPrimary = Color(0xFFE9EEF6)
    val TextSecondary = Color(0xFF9AA7BC)
    val BoardLight = Color(0xFFE8EDF4)
    val BoardDark = Color(0xFF4C7A6B)
    val BoardLightWarm = Color(0xFFEDE0C8)
    val BoardDarkWarm = Color(0xFF8B5E3C)
    val WhitePiece = Color(0xFFF7FAFF)
    val BlackPiece = Color(0xFF1B2230)
    // Outlines for the board glyphs: the piece keeps its colour and the ring carries the contrast.
    val PieceOutlineDark = Color(0xFF0A0D13)
    val PieceOutlineLight = Color(0xFFF7FAFF)
}

private val DarkScheme = darkColorScheme(
    primary = ChessColors.Mint,
    onPrimary = Color(0xFF04120C),
    primaryContainer = ChessColors.MintDim,
    onPrimaryContainer = ChessColors.TextPrimary,
    secondary = ChessColors.Amber,
    onSecondary = Color(0xFF1A1200),
    background = ChessColors.Ink,
    onBackground = ChessColors.TextPrimary,
    surface = ChessColors.Surface,
    onSurface = ChessColors.TextPrimary,
    surfaceVariant = ChessColors.SurfaceHigh,
    onSurfaceVariant = ChessColors.TextSecondary,
    outline = ChessColors.Outline,
    error = ChessColors.Danger,
)

private val ChessTypography = Typography(
    displaySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 30.sp,
        letterSpacing = (-0.5).sp,
    ),
    headlineSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 22.sp,
        letterSpacing = (-0.3).sp,
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 16.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        letterSpacing = 0.6.sp,
    ),
)

@Composable
fun ChessVisionTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = DarkScheme,
        typography = ChessTypography,
        content = content,
    )
}
