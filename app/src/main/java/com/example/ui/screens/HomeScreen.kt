package com.example.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.FenImportOutcome
import com.example.R
import com.example.ShadowChessUiState
import com.example.chess.PieceColor
import com.example.data.BlunderSensitivity
import com.example.data.BoardThemeId
import com.example.engine.EngineStatus
import com.example.ui.components.FenAndSaveToolbar
import com.example.ui.components.FenImportDialog
import com.example.ui.components.SavedGamesDialog
import com.example.ui.theme.CharcoalCard
import com.example.ui.theme.CharcoalDeep
import com.example.ui.theme.CharcoalElevated
import com.example.ui.theme.MonoFontFamily
import kotlin.math.roundToInt

@Composable
fun HomeScreen(
    uiState: ShadowChessUiState,
    hasOverlayPermission: Boolean,
    onStartOrStopOverlay: () -> Unit,
    onMinimizeOrRestoreOverlay: () -> Unit,
    onRequestOverlayPermission: () -> Unit,
    onOpenPracticeBoard: () -> Unit,
    onSelectMyColor: (PieceColor) -> Unit,
    onDepthChanged: (Int) -> Unit,
    onThemeSelected: (BoardThemeId) -> Unit,
    onShowCoordinatesChanged: (Boolean) -> Unit,
    onShowBestMoveArrowChanged: (Boolean) -> Unit,
    onToggleTop3Moves: (Boolean) -> Unit,
    onToggleOpeningDetector: (Boolean) -> Unit,
    onToggleThreatDetection: (Boolean) -> Unit,
    onToggleBlunderDetection: (Boolean) -> Unit,
    onSelectBlunderSensitivity: (BlunderSensitivity) -> Unit,
    onToggleMoveExplanations: (Boolean) -> Unit,
    onToggleCapturedAdvantagePanel: (Boolean) -> Unit,
    onToggleAccuracyComparison: (Boolean) -> Unit,
    onToggleFenImportExport: (Boolean) -> Unit,
    onToggleGameSaveSlots: (Boolean) -> Unit,
    onImportFen: (String) -> FenImportOutcome,
    onSaveGame: (String) -> Boolean,
    onLoadGame: (String) -> Boolean,
    onRenameGame: (String, String) -> Unit,
    onDeleteGame: (String) -> Unit,
    onRetryEngine: () -> Unit,
    onAnalyzeNow: () -> Unit,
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
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 640.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                HeroBannerCard(
                    uiState = uiState,
                    hasOverlayPermission = hasOverlayPermission,
                    onStartOrStopOverlay = onStartOrStopOverlay,
                    onMinimizeOrRestoreOverlay = onMinimizeOrRestoreOverlay,
                    onOpenPracticeBoard = onOpenPracticeBoard
                )
            }

            item {
                ColorSelectionCard(
                    myColor = uiState.game.myColor,
                    accentColor = uiState.settings.boardTheme.accentColor,
                    onSelectMyColor = onSelectMyColor
                )
            }

            item {
                EngineStatusCard(
                    uiState = uiState,
                    onRetryEngine = onRetryEngine,
                    onAnalyzeNow = onAnalyzeNow
                )
            }

            item {
                OverlayPermissionCard(
                    hasOverlayPermission = hasOverlayPermission,
                    onRequestPermission = onRequestOverlayPermission
                )
            }

            item {
                SearchDepthCard(
                    searchDepth = uiState.settings.searchDepth,
                    accentColor = uiState.settings.boardTheme.accentColor,
                    onDepthChanged = onDepthChanged
                )
            }

            item {
                BoardThemeCard(
                    selectedTheme = uiState.settings.boardTheme,
                    showCoordinates = uiState.settings.showCoordinates,
                    showBestMoveArrow = uiState.settings.showBestMoveArrow,
                    onThemeSelected = onThemeSelected,
                    onShowCoordinatesChanged = onShowCoordinatesChanged,
                    onShowBestMoveArrowChanged = onShowBestMoveArrowChanged
                )
            }

            item {
                AnalysisFeaturesSettingsCard(
                    uiState = uiState,
                    onToggleTop3Moves = onToggleTop3Moves,
                    onToggleOpeningDetector = onToggleOpeningDetector,
                    onToggleThreatDetection = onToggleThreatDetection,
                    onToggleBlunderDetection = onToggleBlunderDetection,
                    onSelectBlunderSensitivity = onSelectBlunderSensitivity,
                    onToggleMoveExplanations = onToggleMoveExplanations,
                    onToggleCapturedAdvantagePanel = onToggleCapturedAdvantagePanel,
                    onToggleAccuracyComparison = onToggleAccuracyComparison,
                    onToggleFenImportExport = onToggleFenImportExport,
                    onToggleGameSaveSlots = onToggleGameSaveSlots
                )
            }

            if (uiState.settings.enableFenImportExport || uiState.settings.enableGameSaveSlots) {
                item {
                    FenAndSaveToolbar(
                        currentFen = uiState.game.fen,
                        enableFenTools = uiState.settings.enableFenImportExport,
                        enableSaveSlots = uiState.settings.enableGameSaveSlots,
                        savedCount = uiState.savedGames.size,
                        onOpenFenImport = { showFenDialog = true },
                        onOpenSavedGames = { showSavedDialog = true }
                    )
                }
            }

            item {
                Spacer(modifier = Modifier.height(8.dp))
            }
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

@Composable
private fun ColorSelectionCard(
    myColor: PieceColor,
    accentColor: Color,
    onSelectMyColor: (PieceColor) -> Unit
) {
    val oppLabel = if (myColor == PieceColor.WHITE) "Black" else "White"
    val myLabel = if (myColor == PieceColor.WHITE) "White" else "Black"

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = CharcoalCard,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(18.dp))
            .testTag("color_selection_card")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Select Your Color",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "My color: $myLabel (bottom) • Opponent: $oppLabel (top)",
                    style = MaterialTheme.typography.bodyMedium,
                    color = accentColor,
                    modifier = Modifier.testTag("color_summary_text")
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                listOf(
                    Triple(PieceColor.WHITE, "Play as White", "Opponent is Black"),
                    Triple(PieceColor.BLACK, "Play as Black", "Opponent is White")
                ).forEach { (color, title, sub) ->
                    val selected = myColor == color
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = if (selected) accentColor.copy(alpha = 0.16f) else CharcoalElevated,
                        modifier = Modifier
                            .weight(1f)
                            .border(
                                width = if (selected) 1.5.dp else 1.dp,
                                color = if (selected) accentColor else MaterialTheme.colorScheme.outline,
                                shape = RoundedCornerShape(14.dp)
                            )
                            .clickable { onSelectMyColor(color) }
                            .testTag("select_color_${color.name.lowercase()}")
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(22.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (color == PieceColor.WHITE) Color(0xFFFAF6EC) else Color(0xFF1A1F26)
                                    )
                                    .border(
                                        1.5.dp,
                                        if (color == PieceColor.WHITE) Color(0xFF1A1F26) else Color(0xFFD6DCE5),
                                        CircleShape
                                    )
                            )
                            Column {
                                Text(
                                    text = title,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = sub,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            Text(
                text = "Enter only opponent moves on the overlay. Stockfish computes your best reply automatically; changing color resets the board.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun HeroBannerCard(
    uiState: ShadowChessUiState,
    hasOverlayPermission: Boolean,
    onStartOrStopOverlay: () -> Unit,
    onMinimizeOrRestoreOverlay: () -> Unit,
    onOpenPracticeBoard: () -> Unit
) {
    val accent = uiState.settings.boardTheme.accentColor
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = CharcoalCard,
        tonalElevation = 4.dp,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(22.dp))
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(164.dp)
            ) {
                Image(
                    painter = painterResource(id = R.drawable.img_chess_hero_banner_1796757525526),
                    contentDescription = stringResource(R.string.cd_hero_banner),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.horizontalGradient(
                                colors = listOf(
                                    Color(0xF00B0E14),
                                    Color(0xC00B0E14),
                                    Color(0x400B0E14)
                                )
                            )
                        )
                )

                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.ic_shadow_chess_logo_1796757528116),
                        contentDescription = stringResource(R.string.cd_app_logo),
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(64.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .border(1.5.dp, accent.copy(alpha = 0.7f), RoundedCornerShape(16.dp))
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "Shadow Chess",
                            style = MaterialTheme.typography.displaySmall,
                            color = Color.White
                        )
                        Text(
                            text = "Assistant • Offline Stockfish 19",
                            style = MaterialTheme.typography.bodyMedium,
                            color = accent
                        )
                        Text(
                            text = "Float over any chess app, enter opponent moves, and see your best reply instantly.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = onStartOrStopOverlay,
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (uiState.isOverlayActive) MaterialTheme.colorScheme.error else accent,
                        contentColor = CharcoalDeep
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("start_floating_board_button")
                ) {
                    Icon(
                        imageVector = if (uiState.isOverlayActive) Icons.Default.Close else Icons.Default.Layers,
                        contentDescription = null
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = when {
                            uiState.isOverlayActive -> "Stop Floating Board"
                            hasOverlayPermission -> "Start Floating Board"
                            else -> "Grant Permission & Start Floating Board"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (uiState.isOverlayActive) {
                        FilledTonalButton(
                            onClick = onMinimizeOrRestoreOverlay,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("toggle_minimize_overlay_button")
                        ) {
                            Text(
                                text = if (uiState.isOverlayMinimized) "Restore Overlay" else "Minimize Overlay",
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }
                    OutlinedButton(
                        onClick = onOpenPracticeBoard,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("open_practice_board_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Open Board",
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EngineStatusCard(
    uiState: ShadowChessUiState,
    onRetryEngine: () -> Unit,
    onAnalyzeNow: () -> Unit
) {
    val status = uiState.engineStatus
    val analysis = uiState.engineAnalysis?.takeIf { it.fen == uiState.game.fen }
    val accent = uiState.settings.boardTheme.accentColor

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = CharcoalCard,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(18.dp))
            .testTag("home_engine_status_card")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(CharcoalElevated),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Memory,
                            contentDescription = null,
                            tint = accent
                        )
                    }
                    Column {
                        Text(
                            text = "Engine Status",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = when (status) {
                                is EngineStatus.Initializing -> "Loading local Stockfish 19 WASM..."
                                is EngineStatus.Ready -> "${status.engineName} • Ready (Offline)"
                                is EngineStatus.Analyzing -> "${status.engineName} • Searching depth ${status.depth}"
                                is EngineStatus.Error -> status.message
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (status is EngineStatus.Error) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }
                }

                when (status) {
                    is EngineStatus.Initializing -> CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp
                    )
                    is EngineStatus.Error -> TextButton(onClick = onRetryEngine) {
                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Retry")
                    }
                    is EngineStatus.Ready,
                    is EngineStatus.Analyzing -> IconButtonBadge(
                        text = if (status is EngineStatus.Analyzing) "LIVE" else "OK",
                        color = accent
                    )
                }
            }

            if (analysis != null) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = CharcoalElevated,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Bolt,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "Current Best: ${analysis.bestMoveSan} (${analysis.scoreText})",
                                fontFamily = MonoFontFamily,
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        TextButton(onClick = onAnalyzeNow) {
                            Text("Re-eval")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OverlayPermissionCard(
    hasOverlayPermission: Boolean,
    onRequestPermission: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = CharcoalCard,
        modifier = Modifier
            .fillMaxWidth()
            .border(
                width = 1.dp,
                color = if (hasOverlayPermission) {
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                } else {
                    MaterialTheme.colorScheme.secondary.copy(alpha = 0.55f)
                },
                shape = RoundedCornerShape(18.dp)
            )
            .testTag("overlay_permission_card")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = if (hasOverlayPermission) Icons.Default.CheckCircle else Icons.Default.WarningAmber,
                        contentDescription = null,
                        tint = if (hasOverlayPermission) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary
                    )
                    Column {
                        Text(
                            text = "Floating Overlay Permission",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = if (hasOverlayPermission) {
                                "Granted — ready to float over other apps"
                            } else {
                                "Required to show the chessboard over other apps"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            if (!hasOverlayPermission) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = CharcoalElevated,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "How to enable on Android:",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "1. Tap Grant Overlay Permission below.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "2. Find Shadow Chess Assistant in the system list.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "3. Toggle \"Allow display over other apps\" ON and press Back.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                OutlinedButton(
                    onClick = onRequestPermission,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("grant_overlay_permission_button")
                ) {
                    Icon(Icons.Default.Security, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Grant Overlay Permission")
                }
            }
        }
    }
}

@Composable
private fun SearchDepthCard(
    searchDepth: Int,
    accentColor: Color,
    onDepthChanged: (Int) -> Unit
) {
    var sliderDepth by remember { mutableIntStateOf(searchDepth) }
    LaunchedEffect(searchDepth) {
        sliderDepth = searchDepth
    }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = CharcoalCard,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(18.dp))
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(Icons.Default.Tune, contentDescription = null, tint = accentColor)
                    Column {
                        Text(
                            text = "Search Depth",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Higher depth gives stronger lines with slightly longer search time",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = CharcoalElevated
                ) {
                    Text(
                        text = "d$sliderDepth",
                        fontFamily = MonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        color = accentColor,
                        modifier = Modifier
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                            .testTag("search_depth_value")
                    )
                }
            }

            Slider(
                value = sliderDepth.toFloat(),
                onValueChange = { sliderDepth = it.roundToInt() },
                onValueChangeFinished = {
                    if (sliderDepth != searchDepth) {
                        onDepthChanged(sliderDepth)
                    }
                },
                valueRange = 4f..20f,
                steps = 15,
                colors = SliderDefaults.colors(
                    thumbColor = accentColor,
                    activeTrackColor = accentColor
                ),
                modifier = Modifier.testTag("search_depth_slider")
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf("Fast (8)" to 8, "Balanced (12)" to 12, "Deep (16)" to 16, "Max (20)" to 20).forEach { (label, depth) ->
                    val selected = sliderDepth == depth
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (selected) accentColor.copy(alpha = 0.2f) else CharcoalElevated,
                        modifier = Modifier
                            .weight(1f)
                            .border(
                                width = 1.dp,
                                color = if (selected) accentColor else Color.Transparent,
                                shape = RoundedCornerShape(10.dp)
                            )
                            .clickable {
                                sliderDepth = depth
                                onDepthChanged(depth)
                            }
                            .testTag("depth_preset_$depth")
                    ) {
                        Box(
                            modifier = Modifier.padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (selected) accentColor else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BoardThemeCard(
    selectedTheme: BoardThemeId,
    showCoordinates: Boolean,
    showBestMoveArrow: Boolean,
    onThemeSelected: (BoardThemeId) -> Unit,
    onShowCoordinatesChanged: (Boolean) -> Unit,
    onShowBestMoveArrowChanged: (Boolean) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = CharcoalCard,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(18.dp))
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(Icons.Default.Palette, contentDescription = null, tint = selectedTheme.accentColor)
                Text(
                    text = "Board Theme & Display",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                BoardThemeId.entries.chunked(2).forEach { rowThemes ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        rowThemes.forEach { theme ->
                            val isSelected = theme == selectedTheme
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = if (isSelected) CharcoalElevated else MaterialTheme.colorScheme.surface,
                                modifier = Modifier
                                    .weight(1f)
                                    .border(
                                        width = if (isSelected) 1.5.dp else 1.dp,
                                        color = if (isSelected) theme.accentColor else MaterialTheme.colorScheme.outline,
                                        shape = RoundedCornerShape(14.dp)
                                    )
                                    .clickable { onThemeSelected(theme) }
                                    .testTag("theme_option_${theme.name.lowercase()}")
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    // Mini 2x2 board swatch
                                    Column(
                                        modifier = Modifier
                                            .size(30.dp)
                                            .clip(RoundedCornerShape(6.dp))
                                    ) {
                                        Row(modifier = Modifier.weight(1f)) {
                                            Box(Modifier.weight(1f).fillMaxSize().background(theme.lightSquare))
                                            Box(Modifier.weight(1f).fillMaxSize().background(theme.darkSquare))
                                        }
                                        Row(modifier = Modifier.weight(1f)) {
                                            Box(Modifier.weight(1f).fillMaxSize().background(theme.darkSquare))
                                            Box(Modifier.weight(1f).fillMaxSize().background(theme.lightSquare))
                                        }
                                    }

                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = theme.title,
                                            style = MaterialTheme.typography.labelLarge,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1
                                        )
                                        Text(
                                            text = theme.subtitle,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Board coordinates (a-h, 1-8)", style = MaterialTheme.typography.bodyMedium)
                Switch(
                    checked = showCoordinates,
                    onCheckedChange = onShowCoordinatesChanged,
                    modifier = Modifier.testTag("toggle_coordinates")
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Best-move arrow overlay", style = MaterialTheme.typography.bodyMedium)
                Switch(
                    checked = showBestMoveArrow,
                    onCheckedChange = onShowBestMoveArrowChanged,
                    modifier = Modifier.testTag("toggle_best_move_arrow")
                )
            }
        }
    }
}

@Composable
private fun AnalysisFeaturesSettingsCard(
    uiState: ShadowChessUiState,
    onToggleTop3Moves: (Boolean) -> Unit,
    onToggleOpeningDetector: (Boolean) -> Unit,
    onToggleThreatDetection: (Boolean) -> Unit,
    onToggleBlunderDetection: (Boolean) -> Unit,
    onSelectBlunderSensitivity: (BlunderSensitivity) -> Unit,
    onToggleMoveExplanations: (Boolean) -> Unit,
    onToggleCapturedAdvantagePanel: (Boolean) -> Unit,
    onToggleAccuracyComparison: (Boolean) -> Unit,
    onToggleFenImportExport: (Boolean) -> Unit,
    onToggleGameSaveSlots: (Boolean) -> Unit
) {
    val s = uiState.settings
    val accent = s.boardTheme.accentColor

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = CharcoalCard,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(18.dp))
            .testTag("analysis_features_settings_card")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(Icons.Default.Analytics, contentDescription = null, tint = accent)
                Column {
                    Text(
                        text = "Analysis & Assistant Features",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Enable or disable individual tools; disabled features use zero background work",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            FeatureToggleRow(
                title = "Top 3 Candidate Moves",
                subtitle = "Show Stockfish's top 3 moves with individual scores",
                checked = s.enableTop3Moves,
                onCheckedChange = onToggleTop3Moves,
                testTag = "switch_top3_moves"
            )
            FeatureToggleRow(
                title = "Opening Name Detector",
                subtitle = "Identify ECO opening name and variation automatically",
                checked = s.enableOpeningDetector,
                onCheckedChange = onToggleOpeningDetector,
                testTag = "switch_opening_detector"
            )
            FeatureToggleRow(
                title = "Threat Detection",
                subtitle = "Flag checks, mate threats, undefended pieces, and pins",
                checked = s.enableThreatDetection,
                onCheckedChange = onToggleThreatDetection,
                testTag = "switch_threat_detection"
            )
            FeatureToggleRow(
                title = "Blunder Detection",
                subtitle = "Alert on large evaluation drops and missed opportunities",
                checked = s.enableBlunderDetection,
                onCheckedChange = onToggleBlunderDetection,
                testTag = "switch_blunder_detection"
            )

            if (s.enableBlunderDetection) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(CharcoalElevated)
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "Blunder sensitivity: ${s.blunderSensitivity.label}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        BlunderSensitivity.entries.forEach { level ->
                            val selected = s.blunderSensitivity == level
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = if (selected) accent.copy(alpha = 0.2f) else CharcoalCard,
                                modifier = Modifier
                                    .weight(1f)
                                    .border(
                                        width = 1.dp,
                                        color = if (selected) accent else MaterialTheme.colorScheme.outline.copy(alpha = 0.5f),
                                        shape = RoundedCornerShape(8.dp)
                                    )
                                    .clickable { onSelectBlunderSensitivity(level) }
                                    .testTag("blunder_sensitivity_${level.name.lowercase()}")
                            ) {
                                Box(
                                    modifier = Modifier.padding(vertical = 8.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = level.shortLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (selected) accent else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }

            FeatureToggleRow(
                title = "Move Explanations",
                subtitle = "Explain Stockfish's top move using board-verified concepts",
                checked = s.enableMoveExplanations,
                onCheckedChange = onToggleMoveExplanations,
                testTag = "switch_move_explanations"
            )
            FeatureToggleRow(
                title = "Captured-Piece Advantage Panel",
                subtitle = "Show captured pieces and net material score",
                checked = s.enableCapturedAdvantagePanel,
                onCheckedChange = onToggleCapturedAdvantagePanel,
                testTag = "switch_captured_panel"
            )
            FeatureToggleRow(
                title = "Analysis Accuracy Comparison",
                subtitle = "Rate opponent moves (Best to Blunder) vs Stockfish",
                checked = s.enableAccuracyComparison,
                onCheckedChange = onToggleAccuracyComparison,
                testTag = "switch_accuracy_comparison"
            )
            FeatureToggleRow(
                title = "FEN Position Import / Export",
                subtitle = "Copy current FEN and validate/load custom positions",
                checked = s.enableFenImportExport,
                onCheckedChange = onToggleFenImportExport,
                testTag = "switch_fen_tools"
            )
            FeatureToggleRow(
                title = "Game Save Slots",
                subtitle = "Save, reopen, rename, and delete games locally",
                checked = s.enableGameSaveSlots,
                onCheckedChange = onToggleGameSaveSlots,
                testTag = "switch_save_slots"
            )
        }
    }
}

@Composable
private fun FeatureToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag)
        )
    }
}

@Composable
private fun IconButtonBadge(text: String, color: Color) {
    Surface(
        shape = CircleShape,
        color = color.copy(alpha = 0.16f),
        modifier = Modifier.border(1.dp, color.copy(alpha = 0.5f), CircleShape)
    ) {
        Text(
            text = text,
            fontFamily = MonoFontFamily,
            style = MaterialTheme.typography.labelSmall,
            color = color,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}
