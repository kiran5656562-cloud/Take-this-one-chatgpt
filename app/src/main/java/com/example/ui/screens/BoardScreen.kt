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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.FenImportOutcome
import com.example.ShadowChessUiState
import com.example.chess.PieceColor
import com.example.chess.PieceType
import com.example.chess.Square
import com.example.ui.components.BoardControlsRow
import com.example.ui.components.CapturedAdvantagePanel
import com.example.ui.components.EngineAnalysisCard
import com.example.ui.components.FenAndSaveToolbar
import com.example.ui.components.FenImportDialog
import com.example.ui.components.InteractiveChessboard
import com.example.ui.components.MoveHistoryStrip
import com.example.ui.components.OpeningBadge
import com.example.ui.components.SavedGamesDialog
import com.example.ui.components.TurnAndStatusBar
import com.example.ui.theme.CharcoalDeep

@Composable
fun BoardScreen(
    uiState: ShadowChessUiState,
    canInteractSquare: (Square) -> Boolean,
    onSquareTap: (Square) -> Unit,
    onPieceDrop: (Square, Square) -> Unit,
    onSelectPromotion: (PieceType) -> Unit,
    onCancelPromotion: () -> Unit,
    onSelectMyColor: (PieceColor) -> Unit,
    onUndo: () -> Unit,
    onReset: () -> Unit,
    onRetryEngine: () -> Unit,
    onLaunchOverlay: () -> Unit,
    onImportFen: (String) -> FenImportOutcome,
    onSaveGame: (String) -> Boolean,
    onLoadGame: (String) -> Boolean,
    onRenameGame: (String, String) -> Unit,
    onDeleteGame: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var showFenDialog by remember { mutableStateOf(false) }
    var showSavedDialog by remember { mutableStateOf(false) }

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
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            TurnAndStatusBar(
                myColor = uiState.game.myColor,
                turn = uiState.game.position.turn,
                gameStatus = uiState.game.gameStatus
            )

            if (uiState.settings.enableOpeningDetector) {
                OpeningBadge(opening = uiState.detectedOpening)
            }

            InteractiveChessboard(
                gameState = uiState.game,
                theme = uiState.settings.boardTheme,
                showCoordinates = uiState.settings.showCoordinates,
                showBestMoveArrow = uiState.settings.showBestMoveArrow,
                analysis = uiState.engineAnalysis,
                canInteractSquare = canInteractSquare,
                onSquareTap = onSquareTap,
                onPieceDrop = onPieceDrop,
                onSelectPromotion = onSelectPromotion,
                onCancelPromotion = onCancelPromotion,
                modifier = Modifier.fillMaxWidth()
            )

            if (uiState.settings.enableCapturedAdvantagePanel) {
                CapturedAdvantagePanel(
                    capturedByWhite = uiState.game.capturedByWhite,
                    capturedByBlack = uiState.game.capturedByBlack,
                    materialAdvantageWhite = uiState.game.materialAdvantageWhite
                )
            }

            EngineAnalysisCard(
                myColor = uiState.game.myColor,
                turn = uiState.game.position.turn,
                engineStatus = uiState.engineStatus,
                analysis = uiState.engineAnalysis,
                currentFen = uiState.game.fen,
                searchDepth = uiState.settings.searchDepth,
                hintMessage = uiState.assistantHintMessage,
                showTop3Moves = uiState.settings.enableTop3Moves,
                showMoveExplanation = uiState.settings.enableMoveExplanations,
                moveExplanation = uiState.recommendedMoveExplanation,
                showThreatDetection = uiState.settings.enableThreatDetection,
                threats = uiState.detectedThreats,
                showBlunderDetection = uiState.settings.enableBlunderDetection,
                showAccuracyComparison = uiState.settings.enableAccuracyComparison,
                lastMoveAssessment = uiState.lastMoveAssessment,
                onRetryEngine = onRetryEngine
            )

            MoveHistoryStrip(history = uiState.game.moveHistory)

            BoardControlsRow(
                myColor = uiState.game.myColor,
                canUndo = uiState.game.moveHistory.isNotEmpty(),
                onSelectMyColor = onSelectMyColor,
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

            FenAndSaveToolbar(
                currentFen = uiState.game.fen,
                enableFenTools = uiState.settings.enableFenImportExport,
                enableSaveSlots = uiState.settings.enableGameSaveSlots,
                savedCount = uiState.savedGames.size,
                onOpenFenImport = { showFenDialog = true },
                onOpenSavedGames = { showSavedDialog = true }
            )

            Spacer(modifier = Modifier.height(8.dp))
        }
    }

    if (showFenDialog && uiState.settings.enableFenImportExport) {
        FenImportDialog(
            currentFen = uiState.game.fen,
            onImportFen = onImportFen,
            onDismiss = { showFenDialog = false }
        )
    }

    if (showSavedDialog && uiState.settings.enableGameSaveSlots) {
        val suggestedName = uiState.detectedOpening?.fullTitle
            ?: if (uiState.game.moveHistory.isNotEmpty()) {
                "Game (${uiState.game.moveHistory.size} ply)"
            } else {
                "Saved Position"
            }
        SavedGamesDialog(
            savedGames = uiState.savedGames,
            suggestedName = suggestedName,
            onSaveCurrent = onSaveGame,
            onLoadGame = onLoadGame,
            onRenameGame = onRenameGame,
            onDeleteGame = onDeleteGame,
            onDismiss = { showSavedDialog = false }
        )
    }
}
