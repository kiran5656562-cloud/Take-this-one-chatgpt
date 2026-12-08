package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.ShadowChessUiState
import com.example.chess.ChessRules
import com.example.chess.GameStatus
import com.example.chess.PieceType
import com.example.chess.Square
import com.example.ui.components.BoardControlsRow
import com.example.ui.components.EngineAnalysisCard
import com.example.ui.components.InteractiveChessboard
import com.example.ui.components.MoveHistoryStrip
import com.example.ui.components.TurnAndStatusBar
import com.example.ui.theme.CharcoalDeep

@Composable
fun BoardScreen(
    uiState: ShadowChessUiState,
    onSquareTap: (Square) -> Unit,
    onPieceDrop: (Square, Square) -> Unit,
    onSelectPromotion: (PieceType) -> Unit,
    onCancelPromotion: () -> Unit,
    onPlayBestMove: () -> Unit,
    onFlip: () -> Unit,
    onUndo: () -> Unit,
    onReset: () -> Unit,
    onRetryEngine: () -> Unit,
    onLaunchOverlay: () -> Unit,
    modifier: Modifier = Modifier
) {
    val currentFen = ChessRules.toFen(uiState.game.position)
    val isTerminal = uiState.game.gameStatus == GameStatus.CHECKMATE ||
        uiState.game.gameStatus == GameStatus.STALEMATE ||
        uiState.game.gameStatus == GameStatus.DRAW_FIFTY_MOVE ||
        uiState.game.gameStatus == GameStatus.DRAW_INSUFFICIENT_MATERIAL ||
        uiState.game.gameStatus == GameStatus.DRAW_THREEFOLD

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(CharcoalDeep, Color(0xFF10151D), CharcoalDeep)
                )
            ),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 580.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            TurnAndStatusBar(
                turn = uiState.game.position.turn,
                gameStatus = uiState.game.gameStatus,
                capturedByWhite = uiState.game.capturedByWhite,
                capturedByBlack = uiState.game.capturedByBlack,
                materialAdvantageWhite = uiState.game.materialAdvantageWhite
            )

            InteractiveChessboard(
                gameState = uiState.game,
                theme = uiState.settings.boardTheme,
                showCoordinates = uiState.settings.showCoordinates,
                showBestMoveArrow = uiState.settings.showBestMoveArrow,
                analysis = uiState.engineAnalysis,
                onSquareTap = onSquareTap,
                onPieceDrop = onPieceDrop,
                onSelectPromotion = onSelectPromotion,
                onCancelPromotion = onCancelPromotion,
                modifier = Modifier.fillMaxWidth()
            )

            EngineAnalysisCard(
                engineStatus = uiState.engineStatus,
                analysis = uiState.engineAnalysis,
                currentFen = currentFen,
                searchDepth = uiState.settings.searchDepth,
                canPlayBestMove = !isTerminal,
                onPlayBestMove = onPlayBestMove,
                onRetryEngine = onRetryEngine
            )

            MoveHistoryStrip(history = uiState.game.moveHistory)

            BoardControlsRow(
                canUndo = uiState.game.moveHistory.isNotEmpty(),
                onFlip = onFlip,
                onUndo = onUndo,
                onReset = onReset
            ) {
                FilledTonalButton(
                    onClick = onLaunchOverlay,
                    modifier = Modifier.testTag("board_tab_float_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Layers,
                        contentDescription = null
                    )
                    Spacer(modifier = Modifier.padding(horizontal = 3.dp))
                    Text(
                        text = if (uiState.isOverlayActive) "Floating On" else "Float Board",
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}
