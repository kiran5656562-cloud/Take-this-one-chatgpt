package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import com.example.chess.GameStatus
import com.example.chess.MoveRecord
import com.example.chess.PieceColor
import com.example.engine.EngineAnalysis
import com.example.engine.EngineStatus
import com.example.ui.theme.CharcoalElevated
import com.example.ui.theme.MonoFontFamily

@Composable
fun TurnAndStatusBar(
    turn: PieceColor,
    gameStatus: GameStatus,
    capturedByWhite: List<ChessPiece>,
    capturedByBlack: List<ChessPiece>,
    materialAdvantageWhite: Int,
    compact: Boolean = false,
    modifier: Modifier = Modifier
) {
    val turnText = when (gameStatus) {
        GameStatus.CHECKMATE -> if (turn == PieceColor.WHITE) "Black wins (Mate)" else "White wins (Mate)"
        GameStatus.STALEMATE -> "Draw (Stalemate)"
        GameStatus.DRAW_FIFTY_MOVE -> "Draw (50-move)"
        GameStatus.DRAW_INSUFFICIENT_MATERIAL -> "Draw (Insufficient)"
        GameStatus.DRAW_THREEFOLD -> "Draw (Threefold)"
        GameStatus.CHECK -> if (turn == PieceColor.WHITE) "White in Check" else "Black in Check"
        GameStatus.ONGOING -> if (turn == PieceColor.WHITE) "White to move" else "Black to move"
    }

    val badgeColor by animateColorAsState(
        targetValue = when (gameStatus) {
            GameStatus.CHECK, GameStatus.CHECKMATE -> MaterialTheme.colorScheme.error
            GameStatus.STALEMATE,
            GameStatus.DRAW_FIFTY_MOVE,
            GameStatus.DRAW_INSUFFICIENT_MATERIAL,
            GameStatus.DRAW_THREEFOLD -> MaterialTheme.colorScheme.secondary
            GameStatus.ONGOING -> MaterialTheme.colorScheme.primary
        },
        label = "turn_badge_color"
    )

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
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

            if (materialAdvantageWhite != 0) {
                val advText = if (materialAdvantageWhite > 0) "+$materialAdvantageWhite W" else "+${-materialAdvantageWhite} B"
                Surface(
                    color = CharcoalElevated,
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(
                        text = advText,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
        }

        if (capturedByWhite.isNotEmpty() || capturedByBlack.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                CapturedRow(pieces = capturedByWhite, iconSize = if (compact) 14.dp else 18.dp)
                CapturedRow(pieces = capturedByBlack, iconSize = if (compact) 14.dp else 18.dp)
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
        pieces.take(10).forEach { piece ->
            ChessPieceIcon(piece = piece, size = iconSize)
        }
        if (pieces.size > 10) {
            Text(
                text = "+${pieces.size - 10}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun EngineAnalysisCard(
    engineStatus: EngineStatus,
    analysis: EngineAnalysis?,
    currentFen: String,
    searchDepth: Int,
    canPlayBestMove: Boolean,
    compact: Boolean = false,
    onPlayBestMove: () -> Unit,
    onRetryEngine: () -> Unit,
    modifier: Modifier = Modifier
) {
    val activeAnalysis = analysis?.takeIf { it.fen == currentFen }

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
                    MaterialTheme.colorScheme.outline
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
                        text = "Starting local Stockfish 19 WASM...",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            is EngineStatus.Ready,
            is EngineStatus.Analyzing -> {
                val isAnalyzing = engineStatus is EngineStatus.Analyzing
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = if (compact) 10.dp else 12.dp, vertical = if (compact) 8.dp else 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f)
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
                                            "Best: ${activeAnalysis.bestMoveSan}"
                                        } else {
                                            "Analyzing position..."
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
                                    } else {
                                        "Depth ${activeAnalysis?.depth ?: searchDepth} • Stockfish 19"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1
                                )
                            }
                        }

                        Button(
                            onClick = onPlayBestMove,
                            enabled = canPlayBestMove && activeAnalysis != null,
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            ),
                            contentPadding = if (compact) {
                                androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                            } else {
                                androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                            },
                            modifier = Modifier.testTag("play_best_move_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.PlayArrow,
                                contentDescription = stringResource(R.string.cd_play_best_move),
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = if (compact) "Play" else "Play Best",
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }

                    if (activeAnalysis != null && activeAnalysis.pvSan.isNotEmpty()) {
                        Text(
                            text = "PV: ${activeAnalysis.pvSan.joinToString(" ")}",
                            fontFamily = MonoFontFamily,
                            fontSize = if (compact) 11.sp else 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("engine_pv_text")
                        )
                    }
                }
            }
        }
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
                    text = "No moves yet — tap or drag pieces to begin",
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
    canUndo: Boolean,
    onFlip: () -> Unit,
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
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalIconButton(
                onClick = onFlip,
                colors = IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = CharcoalElevated,
                    contentColor = MaterialTheme.colorScheme.onSurface
                ),
                modifier = Modifier
                    .size(btnSize)
                    .testTag("flip_board_button")
            ) {
                Icon(
                    imageVector = Icons.Default.SwapVert,
                    contentDescription = stringResource(R.string.cd_flip_board)
                )
            }

            FilledTonalIconButton(
                onClick = onUndo,
                enabled = canUndo,
                colors = IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = CharcoalElevated,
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
                    containerColor = CharcoalElevated,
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
        }

        trailingContent()
    }
}
