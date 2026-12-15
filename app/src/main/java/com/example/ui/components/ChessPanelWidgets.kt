package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.AutoStories
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.chess.ChessPiece
import com.example.chess.ChessThreat
import com.example.chess.DetectedOpening
import com.example.chess.GameStatus
import com.example.chess.MoveAssessment
import com.example.chess.MoveQuality
import com.example.chess.MoveRecord
import com.example.chess.PieceColor
import com.example.chess.ThreatSeverity
import com.example.engine.CandidateMove
import com.example.engine.EngineAnalysis
import com.example.engine.EngineStatus
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.RegaliaElevated
import com.example.ui.theme.RegaliaPurpleBorder

@Composable
fun TurnAndStatusBar(
    myColor: PieceColor,
    turn: PieceColor,
    gameStatus: GameStatus,
    compact: Boolean = false,
    modifier: Modifier = Modifier
) {
    val isMyTurn = turn == myColor
    val sideLabel = if (turn == PieceColor.WHITE) "White" else "Black"
    val mySideName = if (myColor == PieceColor.WHITE) "White" else "Black"
    val oppSideName = if (myColor == PieceColor.WHITE) "Black" else "White"

    val turnText = when (gameStatus) {
        GameStatus.CHECKMATE -> if (turn == myColor) "Checkmate — $oppSideName wins" else "Checkmate — $mySideName wins"
        GameStatus.STALEMATE -> "Draw (Stalemate)"
        GameStatus.DRAW_FIFTY_MOVE -> "Draw (50-move)"
        GameStatus.DRAW_INSUFFICIENT_MATERIAL -> "Draw (Insufficient)"
        GameStatus.DRAW_THREEFOLD -> "Draw (Threefold)"
        GameStatus.CHECK -> if (isMyTurn) "You ($sideLabel) in Check" else "Opponent ($sideLabel) in Check"
        GameStatus.ONGOING -> if (isMyTurn) "Your turn ($sideLabel)" else "Opponent's turn ($sideLabel)"
    }

    val badgeColor = when (gameStatus) {
        GameStatus.CHECK, GameStatus.CHECKMATE -> MaterialTheme.colorScheme.error
        GameStatus.STALEMATE,
        GameStatus.DRAW_FIFTY_MOVE,
        GameStatus.DRAW_INSUFFICIENT_MATERIAL,
        GameStatus.DRAW_THREEFOLD -> MaterialTheme.colorScheme.secondary
        GameStatus.ONGOING -> if (isMyTurn) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary
    }

    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.weight(1f)
        ) {
            Box(
                modifier = Modifier
                    .size(if (compact) 11.dp else 14.dp)
                    .clip(CircleShape)
                    .background(if (turn == PieceColor.WHITE) Color(0xFFFAF6EC) else Color(0xFF1D222B))
                    .border(1.5.dp, badgeColor, CircleShape)
            )
            Text(
                text = turnText,
                style = if (compact) MaterialTheme.typography.labelLarge else MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag("turn_status_text")
            )
        }

        Surface(
            color = RegaliaElevated,
            shape = RoundedCornerShape(8.dp)
        ) {
            Text(
                text = "You: $mySideName",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
            )
        }
    }
}

@Composable
fun OpeningBadge(
    opening: DetectedOpening?,
    compact: Boolean = false,
    modifier: Modifier = Modifier
) {
    if (opening == null) return
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = RegaliaElevated,
        modifier = modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
            .testTag("opening_detector_badge")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = if (compact) 8.dp else 10.dp, vertical = if (compact) 4.dp else 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = Icons.Default.AutoStories,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.secondary,
                modifier = Modifier.size(if (compact) 13.dp else 15.dp)
            )
            Text(
                text = "${opening.eco} • ${opening.fullTitle}",
                style = if (compact) MaterialTheme.typography.labelSmall else MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun CapturedAdvantagePanel(
    capturedByWhite: List<ChessPiece>,
    capturedByBlack: List<ChessPiece>,
    materialAdvantageWhite: Int,
    compact: Boolean = false,
    modifier: Modifier = Modifier
) {
    val advText = when {
        materialAdvantageWhite > 0 -> "+$materialAdvantageWhite White"
        materialAdvantageWhite < 0 -> "+${-materialAdvantageWhite} Black"
        else -> "Even"
    }
    val advColor = when {
        materialAdvantageWhite > 0 -> MaterialTheme.colorScheme.primary
        materialAdvantageWhite < 0 -> MaterialTheme.colorScheme.secondary
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
            .testTag("captured_advantage_panel")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = if (compact) 8.dp else 10.dp, vertical = if (compact) 4.dp else 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.weight(1f)
            ) {
                if (capturedByWhite.isEmpty() && capturedByBlack.isEmpty()) {
                    Text(
                        text = "No captures yet",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    if (capturedByWhite.isNotEmpty()) {
                        CapturedRow(pieces = capturedByWhite, iconSize = if (compact) 13.dp else 16.dp)
                    }
                    if (capturedByWhite.isNotEmpty() && capturedByBlack.isNotEmpty()) {
                        Text(
                            text = "|",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.outline
                        )
                    }
                    if (capturedByBlack.isNotEmpty()) {
                        CapturedRow(pieces = capturedByBlack, iconSize = if (compact) 13.dp else 16.dp)
                    }
                }
            }

            Surface(
                shape = RoundedCornerShape(6.dp),
                color = RegaliaElevated
            ) {
                Text(
                    text = advText,
                    fontFamily = MonoFontFamily,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = advColor,
                    modifier = Modifier
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                        .testTag("material_advantage_badge")
                )
            }
        }
    }
}

@Composable
private fun CapturedRow(
    pieces: List<ChessPiece>,
    iconSize: Dp
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy((-2).dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        pieces.take(8).forEach { piece ->
            ChessPieceIcon(piece = piece, size = iconSize)
        }
        if (pieces.size > 8) {
            Text(
                text = "+${pieces.size - 8}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun EngineAnalysisCard(
    myColor: PieceColor,
    turn: PieceColor,
    engineStatus: EngineStatus,
    analysis: EngineAnalysis?,
    currentFen: String,
    searchDepth: Int,
    hintMessage: String? = null,
    showTop3Moves: Boolean = true,
    showMoveExplanation: Boolean = true,
    moveExplanation: String? = null,
    showThreatDetection: Boolean = true,
    threats: List<ChessThreat> = emptyList(),
    showBlunderDetection: Boolean = true,
    showAccuracyComparison: Boolean = true,
    lastMoveAssessment: MoveAssessment? = null,
    compact: Boolean = false,
    onPlayBestMove: () -> Unit = {},
    onRetryEngine: () -> Unit,
    modifier: Modifier = Modifier
) {
    val activeAnalysis = analysis?.takeIf { it.fen == currentFen }
    val waitingForOpponentFirstMove = turn != myColor

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = modifier
            .fillMaxWidth()
            .border(
                width = 1.dp,
                color = if (engineStatus is EngineStatus.Error) {
                    MaterialTheme.colorScheme.error.copy(alpha = 0.6f)
                } else {
                    RegaliaPurpleBorder
                },
                shape = RoundedCornerShape(14.dp)
            )
            .testTag("engine_analysis_card")
    ) {
        when (engineStatus) {
            is EngineStatus.Error -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(if (compact) 10.dp else 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.ErrorOutline,
                            contentDescription = "Engine error",
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = engineStatus.message,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    TextButton(
                        onClick = onRetryEngine,
                        modifier = Modifier.testTag("retry_engine_button")
                    ) {
                        Text("Retry")
                    }
                }
            }

            is EngineStatus.Initializing -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(if (compact) 10.dp else 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = "Starting REGALIA tactical engine...",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            is EngineStatus.Ready,
            is EngineStatus.Analyzing -> {
                val isAnalyzing = engineStatus is EngineStatus.Analyzing
                val oppLabel = if (myColor == PieceColor.WHITE) "Black" else "White"
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            horizontal = if (compact) 10.dp else 12.dp,
                            vertical = if (compact) 8.dp else 10.dp
                        ),
                    verticalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 6.dp)
                ) {
                    if (waitingForOpponentFirstMove) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Text(
                                text = "Enter opponent's ($oppLabel) move",
                                style = if (compact) MaterialTheme.typography.labelLarge else MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.testTag("engine_best_move_text")
                            )
                            Text(
                                text = "REGALIA ready • tap or drag an opponent piece",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.primaryContainer
                            ) {
                                Text(
                                    text = activeAnalysis?.scoreText ?: "—",
                                    fontFamily = MonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = if (compact) 13.sp else 15.sp,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier
                                        .padding(horizontal = 8.dp, vertical = 4.dp)
                                        .testTag("engine_eval_text")
                                )
                            }

                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Bolt,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.secondary,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        text = if (activeAnalysis != null) {
                                            "Play: ${activeAnalysis.bestMoveSan}"
                                        } else {
                                            "Calculating best move..."
                                        },
                                        style = if (compact) MaterialTheme.typography.labelLarge else MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.testTag("engine_best_move_text")
                                    )
                                }
                                Text(
                                    text = if (isAnalyzing) {
                                        "Depth ${activeAnalysis?.depth ?: 0}/$searchDepth • calculating"
                                    } else if (activeAnalysis != null) {
                                        "Depth ${activeAnalysis.depth} • then enter $oppLabel's reply"
                                    } else {
                                        "Depth $searchDepth • REGALIA Engine"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            if (activeAnalysis != null) {
                                FilledTonalButton(
                                    onClick = onPlayBestMove,
                                    shape = RoundedCornerShape(10.dp),
                                    colors = ButtonDefaults.filledTonalButtonColors(
                                        containerColor = MaterialTheme.colorScheme.primary,
                                        contentColor = MaterialTheme.colorScheme.onPrimary
                                    ),
                                    contentPadding = androidx.compose.foundation.layout.PaddingValues(
                                        horizontal = if (compact) 10.dp else 12.dp,
                                        vertical = if (compact) 4.dp else 6.dp
                                    ),
                                    modifier = Modifier.testTag("play_best_move_button")
                                ) {
                                    Text(
                                        text = "Play Best",
                                        style = if (compact) MaterialTheme.typography.labelSmall else MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1
                                    )
                                }
                            }
                        }

                        if (showTop3Moves && activeAnalysis != null && activeAnalysis.candidateMoves.size > 1) {
                            CandidateMovesRow(
                                candidates = activeAnalysis.candidateMoves,
                                compact = compact
                            )
                        }

                        if (activeAnalysis != null && activeAnalysis.pvSan.isNotEmpty()) {
                            Text(
                                text = "PV: ${activeAnalysis.pvSan.joinToString(" ")}",
                                fontFamily = MonoFontFamily,
                                fontSize = if (compact) 10.sp else 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.testTag("engine_pv_text")
                            )
                        }

                        if (showMoveExplanation && !moveExplanation.isNullOrBlank()) {
                            Row(
                                verticalAlignment = Alignment.Top,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(RegaliaElevated)
                                    .padding(horizontal = 8.dp, vertical = if (compact) 4.dp else 6.dp)
                                    .testTag("move_explanation_banner")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Lightbulb,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.secondary,
                                    modifier = Modifier.size(if (compact) 13.dp else 15.dp)
                                )
                                Text(
                                    text = moveExplanation,
                                    style = if (compact) MaterialTheme.typography.labelSmall else MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = if (compact) 2 else 3,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    // Accuracy Comparison / Blunder Alert
                    if (lastMoveAssessment != null &&
                        (showAccuracyComparison ||
                            (showBlunderDetection && (lastMoveAssessment.quality == MoveQuality.BLUNDER ||
                                lastMoveAssessment.quality == MoveQuality.MISTAKE ||
                                lastMoveAssessment.isMissedOpportunity)))
                    ) {
                        MoveAssessmentStrip(
                            assessment = lastMoveAssessment,
                            showFullComparison = showAccuracyComparison,
                            compact = compact
                        )
                    }

                    // Threat Detection Banner
                    if (showThreatDetection && threats.isNotEmpty()) {
                        val visibleThreats = if (compact) threats.take(1) else threats
                        Column(
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                            modifier = Modifier.testTag("threat_detection_section")
                        ) {
                            visibleThreats.forEach { threat ->
                                val tint = when (threat.severity) {
                                    ThreatSeverity.CRITICAL -> MaterialTheme.colorScheme.error
                                    ThreatSeverity.HIGH -> MaterialTheme.colorScheme.secondary
                                    ThreatSeverity.MEDIUM -> MaterialTheme.colorScheme.primary
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(tint.copy(alpha = 0.12f))
                                        .padding(horizontal = 8.dp, vertical = if (compact) 3.dp else 5.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.WarningAmber,
                                        contentDescription = null,
                                        tint = tint,
                                        modifier = Modifier.size(if (compact) 13.dp else 15.dp)
                                    )
                                    Text(
                                        text = if (compact) threat.title else "${threat.title}: ${threat.detail}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = if (compact) 1 else 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }

                    if (!hintMessage.isNullOrBlank()) {
                        Text(
                            text = hintMessage,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.secondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CandidateMovesRow(
    candidates: List<CandidateMove>,
    compact: Boolean
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("top3_candidates_row"),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        candidates.take(3).forEach { cand ->
            val isBest = cand.rank == 1
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = if (isBest) {
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
                } else {
                    RegaliaElevated
                },
                modifier = Modifier
                    .weight(1f)
                    .border(
                        width = if (isBest) 1.dp else 0.5.dp,
                        color = if (isBest) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.6f),
                        shape = RoundedCornerShape(8.dp)
                    )
                    .testTag("candidate_move_${cand.rank}")
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = if (compact) 3.dp else 5.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "#${cand.rank} ${cand.moveSan}",
                        fontFamily = MonoFontFamily,
                        fontWeight = if (isBest) FontWeight.Bold else FontWeight.Medium,
                        fontSize = if (compact) 10.sp else 12.sp,
                        color = if (isBest) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = cand.scoreText,
                        fontFamily = MonoFontFamily,
                        fontSize = if (compact) 9.sp else 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun MoveAssessmentStrip(
    assessment: MoveAssessment,
    showFullComparison: Boolean,
    compact: Boolean
) {
    val badgeColor = when (assessment.quality) {
        MoveQuality.BEST, MoveQuality.EXCELLENT -> MaterialTheme.colorScheme.primary
        MoveQuality.GOOD -> MaterialTheme.colorScheme.tertiary
        MoveQuality.INACCURACY -> MaterialTheme.colorScheme.secondary
        MoveQuality.MISTAKE, MoveQuality.BLUNDER -> MaterialTheme.colorScheme.error
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(badgeColor.copy(alpha = 0.14f))
            .padding(horizontal = 8.dp, vertical = if (compact) 3.dp else 5.dp)
            .testTag("move_assessment_strip")
    ) {
        Surface(
            shape = RoundedCornerShape(6.dp),
            color = badgeColor
        ) {
            Text(
                text = assessment.quality.label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
            )
        }
        Text(
            text = if (showFullComparison) {
                assessment.summary
            } else {
                val miss = if (assessment.isMissedOpportunity) " • Missed opportunity" else ""
                "${assessment.playedSan}: ${assessment.quality.label}$miss"
            },
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun MoveHistoryStrip(
    history: List<MoveRecord>,
    modifier: Modifier = Modifier
) {
    val scrollState = rememberScrollState()
    LaunchedEffect(history.size) {
        if (history.isNotEmpty()) {
            scrollState.animateScrollTo(scrollState.maxValue)
        }
    }

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f), RoundedCornerShape(10.dp))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(scrollState)
                .padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (history.isEmpty()) {
                Text(
                    text = "Move pieces on the board or tap Play Best on your turn",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                history.chunked(2).forEachIndexed { idx, pair ->
                    val moveNum = idx + 1
                    val whiteSan = pair[0].san
                    val blackSan = pair.getOrNull(1)?.san
                    Text(
                        text = if (blackSan != null) "$moveNum. $whiteSan $blackSan" else "$moveNum. $whiteSan",
                        fontFamily = MonoFontFamily,
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
    }
}

@Composable
fun BoardControlsRow(
    myColor: PieceColor,
    canUndo: Boolean,
    onSelectMyColor: (PieceColor) -> Unit,
    onUndo: () -> Unit,
    onReset: () -> Unit,
    compact: Boolean = false,
    trailingContent: @Composable () -> Unit = {}
) {
    val btnSize = if (compact) 38.dp else 48.dp
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FilledTonalIconButton(
                onClick = onUndo,
                enabled = canUndo,
                colors = IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = RegaliaElevated,
                    contentColor = MaterialTheme.colorScheme.onSurface
                ),
                modifier = Modifier
                    .size(btnSize)
                    .testTag("undo_move_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.Undo,
                    contentDescription = stringResource(R.string.cd_undo_move)
                )
            }

            FilledTonalIconButton(
                onClick = onReset,
                colors = IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = RegaliaElevated,
                    contentColor = MaterialTheme.colorScheme.onSurface
                ),
                modifier = Modifier
                    .size(btnSize)
                    .testTag("reset_board_button")
            ) {
                Icon(
                    imageVector = Icons.Default.Refresh,
                    contentDescription = stringResource(R.string.cd_reset_board)
                )
            }

            // Locked side selector pill (W / B) — resets game and pins chosen side at bottom
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(RegaliaElevated)
                    .padding(2.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                listOf(PieceColor.WHITE to "W", PieceColor.BLACK to "B").forEach { (color, short) ->
                    val selected = myColor == color
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (selected) MaterialTheme.colorScheme.primary else Color.Transparent)
                            .clickable { if (!selected) onSelectMyColor(color) }
                            .padding(horizontal = if (compact) 8.dp else 12.dp, vertical = if (compact) 6.dp else 10.dp)
                            .testTag("overlay_color_${color.name.lowercase()}"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = short,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        trailingContent()
    }
}
