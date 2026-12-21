package com.chessvision.ai.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.chessvision.ai.R
import com.chessvision.ai.core.chess.Color
import com.chessvision.ai.core.chess.PositionValidator
import com.chessvision.ai.core.engine.EngineScore
import kotlin.math.abs

/**
 * The legality line and the engine's score, said in Arabic.
 *
 * Both used to come out of the core as English prose ("Position is legal", "Mate in 3 for White"), which is
 * the one thing an Arabic-first app must not show. The core keeps its English text for the harnesses; the UI
 * renders from the structured data instead.
 */
@Composable
fun validationSummary(result: PositionValidator.Result): String {
    if (result.isLegal && result.warnings.isEmpty()) return stringResource(R.string.position_legal)
    val issues = if (result.isLegal) result.warnIssues else result.issues
    if (issues.isEmpty()) return (if (result.isLegal) result.warnings else result.problems).joinToString("; ")
    val parts = ArrayList<String>(issues.size)
    for (issue in issues) parts.add(issueText(issue))
    return parts.joinToString("; ")
}

@Composable
private fun issueText(issue: PositionValidator.Issue): String {
    val name = colorName(issue.color)
    return when (issue.kind) {
        PositionValidator.IssueKind.WHITE_KINGS -> stringResource(R.string.issue_white_kings, issue.count)
        PositionValidator.IssueKind.BLACK_KINGS -> stringResource(R.string.issue_black_kings, issue.count)
        PositionValidator.IssueKind.PAWNS_OVER -> stringResource(R.string.issue_pawns_over, name, issue.count)
        PositionValidator.IssueKind.PIECES_OVER -> stringResource(R.string.issue_pieces_over, name, issue.count)
        PositionValidator.IssueKind.PROMOTED_OVER -> stringResource(R.string.issue_promoted_over, name)
        PositionValidator.IssueKind.PAWN_ON_BACK_RANK ->
            stringResource(R.string.issue_pawn_on_back_rank, name, issue.square ?: "?")
        PositionValidator.IssueKind.KINGS_ADJACENT -> stringResource(R.string.issue_kings_adjacent)
        // The mover's name rides in `square` for this one: the message needs both sides.
        PositionValidator.IssueKind.WRONG_SIDE_IN_CHECK ->
            stringResource(R.string.issue_wrong_side_in_check, name, sideName(issue.square))
        PositionValidator.IssueKind.EN_PASSANT_UNUSUAL ->
            stringResource(R.string.issue_en_passant_unusual, issue.square ?: "?")
        PositionValidator.IssueKind.INSUFFICIENT_MATERIAL -> stringResource(R.string.issue_insufficient_material)
    }
}

@Composable
private fun colorName(color: Color?): String = when (color) {
    Color.WHITE -> stringResource(R.string.color_white)
    Color.BLACK -> stringResource(R.string.color_black)
    null -> stringResource(R.string.color_white)
}

@Composable
private fun sideName(name: String?): String = when (name) {
    "BLACK" -> stringResource(R.string.color_black)
    else -> stringResource(R.string.color_white)
}

/** Isolates a signed number so the plus or minus stays on the left inside Arabic text. */
private fun ltr(value: String): String = "\u2066$value\u2069"

@Composable
fun scoreText(score: EngineScore?, sideToMove: Color): String {
    if (score == null) return stringResource(R.string.label_not_analysed)
    score.mateIn?.let { mate ->
        val winner = if ((mate > 0) == (sideToMove == Color.WHITE)) Color.WHITE else Color.BLACK
        return stringResource(R.string.score_mate, abs(mate).toString(), colorName(winner))
    }
    score.centipawns?.let { return ltr(String.format(java.util.Locale.ROOT, "%+.2f", it / 100.0)) }
    return stringResource(R.string.score_none)
}
