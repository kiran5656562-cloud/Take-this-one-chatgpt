package com.example.ui.overlay

import android.view.MotionEvent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DragIndicator
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ShadowChessUiState
import com.example.chess.ChessRules
import com.example.chess.GameStatus
import com.example.chess.PieceType
import com.example.chess.Square
import com.example.engine.EngineStatus
import com.example.ui.components.BoardControlsRow
import com.example.ui.components.EngineAnalysisCard
import com.example.ui.components.InteractiveChessboard
import com.example.ui.components.MoveHistoryStrip
import com.example.ui.components.TurnAndStatusBar
import com.example.ui.theme.CharcoalCard
import com.example.ui.theme.CharcoalDeep
import com.example.ui.theme.CharcoalElevated
import com.example.ui.theme.CharcoalSurface
import com.example.ui.theme.MonoFontFamily
import kotlin.math.hypot
import kotlin.math.roundToInt

@Composable
fun FloatingOverlayContent(
    uiState: ShadowChessUiState,
    isMinimized: Boolean,
    panelWidthDp: Int,
    onSquareTap: (Square) -> Unit,
    onPieceDrop: (Square, Square) -> Unit,
    onSelectPromotion: (PieceType) -> Unit,
    onCancelPromotion: () -> Unit,
    onPlayBestMove: () -> Unit,
    onFlip: () -> Unit,
    onUndo: () -> Unit,
    onReset: () -> Unit,
    onRetryEngine: () -> Unit,
    onMinimize: () -> Unit,
    onRestore: () -> Unit,
    onClose: () -> Unit,
    onWindowDragStart: () -> Pair<Int, Int>,
    onWindowDragMove: (startX: Int, startY: Int, dx: Int, dy: Int) -> Unit,
    onResizeDragStart: () -> Int,
    onResizeDragMove: (startWidthPx: Int, dx: Int) -> Unit,
    onSetPresetSize: (Float) -> Unit
) {
    AnimatedContent(
        targetState = isMinimized,
        transitionSpec = {
            (fadeIn(spring(stiffness = Spring.StiffnessMediumLow)) +
                scaleIn(initialScale = 0.84f, animationSpec = spring(stiffness = Spring.StiffnessMediumLow)))
                .togetherWith(
                    fadeOut(spring(stiffness = Spring.StiffnessMedium)) +
                        scaleOut(targetScale = 0.84f, animationSpec = spring(stiffness = Spring.StiffnessMedium))
                )
        },
        label = "overlay_minimize_transition"
    ) { minimized ->
        if (minimized) {
            MinimizedFloatingPill(
                uiState = uiState,
                onRestore = onRestore,
                onClose = onClose,
                onDragStart = onWindowDragStart,
                onDragMove = onWindowDragMove
            )
        } else {
            ExpandedFloatingPanel(
                uiState = uiState,
                panelWidthDp = panelWidthDp,
                onSquareTap = onSquareTap,
                onPieceDrop = onPieceDrop,
                onSelectPromotion = onSelectPromotion,
                onCancelPromotion = onCancelPromotion,
                onPlayBestMove = onPlayBestMove,
                onFlip = onFlip,
                onUndo = onUndo,
                onReset = onReset,
                onRetryEngine = onRetryEngine,
                onMinimize = onMinimize,
                onClose = onClose,
                onWindowDragStart = onWindowDragStart,
                onWindowDragMove = onWindowDragMove,
                onResizeDragStart = onResizeDragStart,
                onResizeDragMove = onResizeDragMove,
                onSetPresetSize = onSetPresetSize
            )
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun MinimizedFloatingPill(
    uiState: ShadowChessUiState,
    onRestore: () -> Unit,
    onClose: () -> Unit,
    onDragStart: () -> Pair<Int, Int>,
    onDragMove: (Int, Int, Int, Int) -> Unit
) {
    val touchSlop = LocalViewConfiguration.current.touchSlop
    var startRawX by remember { mutableFloatStateOf(0f) }
    var startRawY by remember { mutableFloatStateOf(0f) }
    var startWinX by remember { mutableIntStateOf(0) }
    var startWinY by remember { mutableIntStateOf(0) }
    var moved by remember { mutableStateOf(false) }

    val bestSan = uiState.engineAnalysis?.takeIf {
        it.fen == ChessRules.toFen(uiState.game.position)
    }?.bestMoveSan

    Surface(
        shape = CircleShape,
        color = CharcoalCard.copy(alpha = 0.96f),
        shadowElevation = 12.dp,
        modifier = Modifier
            .border(1.5.dp, uiState.settings.boardTheme.accentColor, CircleShape)
            .testTag("minimized_floating_pill")
    ) {
        Row(
            modifier = Modifier.padding(start = 6.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .clip(CircleShape)
                    .pointerInteropFilter { event ->
                        when (event.actionMasked) {
                            MotionEvent.ACTION_DOWN -> {
                                startRawX = event.rawX
                                startRawY = event.rawY
                                val (wx, wy) = onDragStart()
                                startWinX = wx
                                startWinY = wy
                                moved = false
                                true
                            }
                            MotionEvent.ACTION_MOVE -> {
                                val dx = event.rawX - startRawX
                                val dy = event.rawY - startRawY
                                if (!moved && hypot(dx, dy) > touchSlop) {
                                    moved = true
                                }
                                if (moved) {
                                    onDragMove(startWinX, startWinY, dx.roundToInt(), dy.roundToInt())
                                }
                                true
                            }
                            MotionEvent.ACTION_UP -> {
                                if (!moved) onRestore()
                                true
                            }
                            else -> false
                        }
                    }
                    .padding(end = 4.dp)
            ) {
                Image(
                    painter = painterResource(id = R.drawable.ic_shadow_chess_logo_1796757528116),
                    contentDescription = stringResource(R.string.cd_restore_overlay),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                )
                Column {
                    Text(
                        text = bestSan ?: "Shadow",
                        fontFamily = MonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = uiState.engineAnalysis?.scoreText ?: "Tap to open",
                        style = MaterialTheme.typography.labelSmall,
                        color = uiState.settings.boardTheme.accentColor
                    )
                }
            }

            IconButton(
                onClick = onClose,
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(CharcoalElevated)
                    .testTag("minimized_close_button")
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = stringResource(R.string.cd_close_overlay),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun ExpandedFloatingPanel(
    uiState: ShadowChessUiState,
    panelWidthDp: Int,
    onSquareTap: (Square) -> Unit,
    onPieceDrop: (Square, Square) -> Unit,
    onSelectPromotion: (PieceType) -> Unit,
    onCancelPromotion: () -> Unit,
    onPlayBestMove: () -> Unit,
    onFlip: () -> Unit,
    onUndo: () -> Unit,
    onReset: () -> Unit,
    onRetryEngine: () -> Unit,
    onMinimize: () -> Unit,
    onClose: () -> Unit,
    onWindowDragStart: () -> Pair<Int, Int>,
    onWindowDragMove: (Int, Int, Int, Int) -> Unit,
    onResizeDragStart: () -> Int,
    onResizeDragMove: (Int, Int) -> Unit,
    onSetPresetSize: (Float) -> Unit
) {
    val currentFen = ChessRules.toFen(uiState.game.position)
    val isTerminal = uiState.game.gameStatus == GameStatus.CHECKMATE ||
        uiState.game.gameStatus == GameStatus.STALEMATE ||
        uiState.game.gameStatus == GameStatus.DRAW_FIFTY_MOVE ||
        uiState.game.gameStatus == GameStatus.DRAW_INSUFFICIENT_MATERIAL ||
        uiState.game.gameStatus == GameStatus.DRAW_THREEFOLD

    var dragRawX by remember { mutableFloatStateOf(0f) }
    var dragRawY by remember { mutableFloatStateOf(0f) }
    var dragWinX by remember { mutableIntStateOf(0) }
    var dragWinY by remember { mutableIntStateOf(0) }

    var resizeRawX by remember { mutableFloatStateOf(0f) }
    var resizeStartW by remember { mutableIntStateOf(0) }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = Color.Transparent,
        shadowElevation = 16.dp,
        modifier = Modifier
            .width(panelWidthDp.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(
                Brush.verticalGradient(
                    colors = listOf(CharcoalSurface, CharcoalDeep)
                )
            )
            .border(1.2.dp, uiState.settings.boardTheme.accentColor.copy(alpha = 0.45f), RoundedCornerShape(18.dp))
            .testTag("expanded_floating_panel")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Draggable Title Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(CharcoalCard)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .weight(1f)
                        .pointerInteropFilter { event ->
                            when (event.actionMasked) {
                                MotionEvent.ACTION_DOWN -> {
                                    dragRawX = event.rawX
                                    dragRawY = event.rawY
                                    val (wx, wy) = onWindowDragStart()
                                    dragWinX = wx
                                    dragWinY = wy
                                    true
                                }
                                MotionEvent.ACTION_MOVE -> {
                                    val dx = (event.rawX - dragRawX).roundToInt()
                                    val dy = (event.rawY - dragRawY).roundToInt()
                                    onWindowDragMove(dragWinX, dragWinY, dx, dy)
                                    true
                                }
                                else -> false
                            }
                        }
                        .padding(vertical = 4.dp)
                        .testTag("overlay_drag_handle")
                ) {
                    Icon(
                        imageVector = Icons.Default.DragIndicator,
                        contentDescription = stringResource(R.string.cd_drag_overlay),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                    Image(
                        painter = painterResource(id = R.drawable.ic_shadow_chess_logo_1796757528116),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(20.dp)
                            .clip(CircleShape)
                    )
                    Text(
                        text = "Shadow Chess",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1
                    )
                    if (uiState.engineStatus is EngineStatus.Analyzing) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(uiState.settings.boardTheme.accentColor)
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    IconButton(
                        onClick = onMinimize,
                        modifier = Modifier
                            .size(34.dp)
                            .testTag("overlay_minimize_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Remove,
                            contentDescription = stringResource(R.string.cd_minimize_overlay),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    IconButton(
                        onClick = onClose,
                        modifier = Modifier
                            .size(34.dp)
                            .testTag("overlay_close_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = stringResource(R.string.cd_close_overlay),
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            TurnAndStatusBar(
                turn = uiState.game.position.turn,
                gameStatus = uiState.game.gameStatus,
                capturedByWhite = uiState.game.capturedByWhite,
                capturedByBlack = uiState.game.capturedByBlack,
                materialAdvantageWhite = uiState.game.materialAdvantageWhite,
                compact = true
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
                compact = true,
                onPlayBestMove = onPlayBestMove,
                onRetryEngine = onRetryEngine
            )

            MoveHistoryStrip(history = uiState.game.moveHistory)

            BoardControlsRow(
                canUndo = uiState.game.moveHistory.isNotEmpty(),
                onFlip = onFlip,
                onUndo = onUndo,
                onReset = onReset,
                compact = true
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    listOf("S" to 0.62f, "M" to 0.78f, "L" to 0.92f).forEach { (label, fraction) ->
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = CharcoalElevated,
                            modifier = Modifier
                                .clickable { onSetPresetSize(fraction) }
                                .testTag("overlay_size_$label")
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.width(2.dp))

                    // Interactive Corner Resize Drag Handle
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(CharcoalElevated)
                            .pointerInteropFilter { event ->
                                when (event.actionMasked) {
                                    MotionEvent.ACTION_DOWN -> {
                                        resizeRawX = event.rawX
                                        resizeStartW = onResizeDragStart()
                                        true
                                    }
                                    MotionEvent.ACTION_MOVE -> {
                                        val dx = (event.rawX - resizeRawX).roundToInt()
                                        onResizeDragMove(resizeStartW, dx)
                                        true
                                    }
                                    else -> false
                                }
                            }
                            .testTag("overlay_resize_handle"),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.OpenInFull,
                            contentDescription = stringResource(R.string.cd_resize_overlay),
                            tint = uiState.settings.boardTheme.accentColor,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }
    }
}
