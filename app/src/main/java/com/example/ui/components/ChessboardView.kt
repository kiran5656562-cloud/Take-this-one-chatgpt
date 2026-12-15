package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ChessGameState
import com.example.PendingPromotion
import com.example.chess.ChessPiece
import com.example.chess.GameStatus
import com.example.chess.PieceType
import com.example.chess.Square
import com.example.data.BoardThemeId
import com.example.engine.EngineAnalysis
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

private data class CachedCoordLabel(
    val layout: TextLayoutResult,
    val topLeft: Offset
)

@Composable
fun InteractiveChessboard(
    gameState: ChessGameState,
    theme: BoardThemeId,
    showCoordinates: Boolean,
    showBestMoveArrow: Boolean,
    analysis: EngineAnalysis?,
    canInteractSquare: (Square) -> Boolean,
    onSquareTap: (Square) -> Unit,
    onPieceDrop: (Square, Square) -> Unit,
    onSelectPromotion: (PieceType) -> Unit,
    onCancelPromotion: () -> Unit,
    modifier: Modifier = Modifier
) {
    val latestGame by rememberUpdatedState(gameState)
    val latestCanInteract by rememberUpdatedState(canInteractSquare)
    val latestTap by rememberUpdatedState(onSquareTap)
    val latestDrop by rememberUpdatedState(onPieceDrop)

    var draggedFrom by remember { mutableStateOf<Square?>(null) }
    var dragPosition by remember { mutableStateOf<Offset?>(null) }
    var dragHoverSquare by remember { mutableStateOf<Square?>(null) }

    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current.density
    val touchSlop = LocalViewConfiguration.current.touchSlop

    // Precompute best-move arrow endpoints without calling ChessRules.toFen in draw/composition
    val isMyTurn = gameState.position.turn == gameState.myColor
    val matchingAnalysis = remember(analysis, gameState.fen, isMyTurn) {
        if (!isMyTurn) null else analysis?.takeIf { it.fen == gameState.fen }
    }
    val bestFromSquare = remember(matchingAnalysis, showBestMoveArrow) {
        if (!showBestMoveArrow || matchingAnalysis == null) null
        else Square.fromAlgebraic(matchingAnalysis.bestMoveUci.take(2))
    }
    val bestToSquare = remember(matchingAnalysis, showBestMoveArrow) {
        if (!showBestMoveArrow || matchingAnalysis == null) null
        else if (matchingAnalysis.bestMoveUci.length >= 4) {
            Square.fromAlgebraic(matchingAnalysis.bestMoveUci.substring(2, 4))
        } else null
    }

    BoxWithConstraints(
        modifier = modifier
            .aspectRatio(1f)
            .clip(RoundedCornerShape(12.dp))
            .border(1.dp, Color(0x55A855F7), RoundedCornerShape(12.dp))
            .testTag("chessboard_canvas")
    ) {
        val boardPxInt = constraints.maxWidth.coerceAtLeast(1)
        val boardPx = boardPxInt.toFloat()
        val sqPx = boardPx / 8f
        val isFlipped = gameState.isBoardFlipped

        // Cache all 16 coordinate text layouts outside Canvas.onDraw to avoid per-frame text shaping
        val cachedCoords = remember(boardPxInt, isFlipped, theme, showCoordinates, density) {
            if (!showCoordinates || sqPx < 24f) {
                emptyList()
            } else {
                val fontSizeSp = (sqPx * 0.18f / density).coerceIn(7f, 11f).sp
                val items = ArrayList<CachedCoordLabel>(16)
                for (vc in 0 until 8) {
                    val fileChar = if (isFlipped) ('h' - vc) else ('a' + vc)
                    val isLight = (7 + vc) % 2 == 0
                    val color = if (isLight) theme.darkSquare else theme.lightSquare
                    val layout = textMeasurer.measure(
                        text = fileChar.toString(),
                        style = TextStyle(color = color, fontSize = fontSizeSp, fontWeight = FontWeight.Bold)
                    )
                    items += CachedCoordLabel(
                        layout = layout,
                        topLeft = Offset(
                            vc * sqPx + sqPx - layout.size.width - sqPx * 0.06f,
                            8f * sqPx - layout.size.height - sqPx * 0.04f
                        )
                    )
                }
                for (vr in 0 until 8) {
                    val rankDigit = if (isFlipped) (vr + 1) else (8 - vr)
                    val isLight = (vr + 0) % 2 == 0
                    val color = if (isLight) theme.darkSquare else theme.lightSquare
                    val layout = textMeasurer.measure(
                        text = rankDigit.toString(),
                        style = TextStyle(color = color, fontSize = fontSizeSp, fontWeight = FontWeight.Bold)
                    )
                    items += CachedCoordLabel(
                        layout = layout,
                        topLeft = Offset(sqPx * 0.06f, vr * sqPx + sqPx * 0.04f)
                    )
                }
                items
            }
        }

        fun pointToSquare(offset: Offset): Square? {
            val visualCol = (offset.x / sqPx).toInt()
            val visualRow = (offset.y / sqPx).toInt()
            if (visualCol !in 0..7 || visualRow !in 0..7) return null
            val col = if (latestGame.isBoardFlipped) 7 - visualCol else visualCol
            val row = if (latestGame.isBoardFlipped) 7 - visualRow else visualRow
            return Square(row, col)
        }

        // Layer 1: Static board, highlights, cached coordinates, stationary pieces, best-move arrow
        Canvas(modifier = Modifier.fillMaxSize()) {
            val cell = size.width / 8f
            val pos = gameState.position

            fun squareTopLeft(sq: Square): Offset {
                val vc = if (isFlipped) 7 - sq.col else sq.col
                val vr = if (isFlipped) 7 - sq.row else sq.row
                return Offset(vc * cell, vr * cell)
            }

            // 1. Squares & move highlights
            for (r in 0 until 8) {
                for (c in 0 until 8) {
                    val sq = Square(r, c)
                    val tl = squareTopLeft(sq)
                    val isLight = (r + c) % 2 == 0
                    drawRect(
                        color = if (isLight) theme.lightSquare else theme.darkSquare,
                        topLeft = tl,
                        size = Size(cell, cell)
                    )
                    if (gameState.lastMove?.from == sq || gameState.lastMove?.to == sq) {
                        drawRect(color = theme.lastMoveSquare, topLeft = tl, size = Size(cell, cell))
                    }
                    if (gameState.selectedSquare == sq || draggedFrom == sq) {
                        drawRect(
                            color = theme.selectedSquare.copy(alpha = 0.72f),
                            topLeft = tl,
                            size = Size(cell, cell)
                        )
                    }
                }
            }

            // 2. King check highlight
            if (gameState.gameStatus == GameStatus.CHECK || gameState.gameStatus == GameStatus.CHECKMATE) {
                val kingIdx = pos.board.indexOfFirst { it?.type == PieceType.KING && it.color == pos.turn }
                if (kingIdx >= 0) {
                    val kingTl = squareTopLeft(Square.fromIndex(kingIdx))
                    drawRect(
                        brush = Brush.radialGradient(
                            colors = listOf(Color(0xDDFF3B30), Color(0x00FF3B30)),
                            center = Offset(kingTl.x + cell / 2f, kingTl.y + cell / 2f),
                            radius = cell * 0.65f
                        ),
                        topLeft = kingTl,
                        size = Size(cell, cell)
                    )
                }
            }

            // 3. Cached coordinate labels
            for (coord in cachedCoords) {
                drawText(textLayoutResult = coord.layout, topLeft = coord.topLeft)
            }

            // 4. Stationary pieces
            for (idx in 0 until 64) {
                val piece = pos.board[idx] ?: continue
                val sq = Square.fromIndex(idx)
                if (sq == draggedFrom) continue
                drawChessPiece(
                    piece = piece,
                    topLeft = squareTopLeft(sq),
                    squareSize = cell
                )
            }

            // 5. Legal opponent move dots & capture rings
            for (target in gameState.legalTargetsForSelected) {
                val tl = squareTopLeft(target)
                val center = Offset(tl.x + cell / 2f, tl.y + cell / 2f)
                val isCapture = pos.pieceAt(target) != null || pos.enPassantTarget == target
                if (isCapture) {
                    drawCircle(
                        color = Color(0x660B1117),
                        radius = cell * 0.43f,
                        center = center,
                        style = Stroke(width = (cell * 0.09f).coerceAtLeast(2.5f))
                    )
                } else {
                    drawCircle(
                        color = Color(0x660B1117),
                        radius = cell * 0.16f,
                        center = center
                    )
                }
            }

            // 6. Stockfish best-move recommendation arrow
            if (bestFromSquare != null && bestToSquare != null && bestFromSquare != bestToSquare) {
                val fromTl = squareTopLeft(bestFromSquare)
                val toTl = squareTopLeft(bestToSquare)
                val start = Offset(fromTl.x + cell / 2f, fromTl.y + cell / 2f)
                val end = Offset(toTl.x + cell / 2f, toTl.y + cell / 2f)
                drawBestMoveArrow(start = start, end = end, cellSize = cell, color = theme.bestMoveArrow)
            }
        }

        // Layer 2: Lightweight drag-only Canvas + pointer handling (avoids redrawing full board at 120Hz)
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(boardPxInt, isFlipped) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val startSq = pointToSquare(down.position)
                        var isDragging = false
                        val startPos = down.position

                        if (startSq != null) {
                            val canDrag = latestCanInteract(startSq)

                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id }
                                    ?: event.changes.firstOrNull()
                                    ?: break

                                if (!change.pressed) {
                                    if (isDragging) {
                                        val dropSq = pointToSquare(change.position) ?: startSq
                                        draggedFrom = null
                                        dragPosition = null
                                        dragHoverSquare = null
                                        latestDrop(startSq, dropSq)
                                    } else {
                                        draggedFrom = null
                                        dragPosition = null
                                        dragHoverSquare = null
                                        latestTap(startSq)
                                    }
                                    change.consume()
                                    break
                                }

                                val dist = hypot(
                                    change.position.x - startPos.x,
                                    change.position.y - startPos.y
                                )
                                if (!isDragging && canDrag && dist > touchSlop) {
                                    isDragging = true
                                    draggedFrom = startSq
                                    if (latestGame.selectedSquare != startSq) {
                                        latestTap(startSq)
                                    }
                                }
                                if (isDragging) {
                                    dragPosition = change.position
                                    dragHoverSquare = pointToSquare(change.position)
                                    change.consume()
                                }
                            }
                        }
                    }
                }
        ) {
            val draggingSq = draggedFrom ?: return@Canvas
            val pointer = dragPosition ?: return@Canvas
            val cell = size.width / 8f

            val hover = dragHoverSquare
            if (hover != null && hover in gameState.legalTargetsForSelected) {
                val vc = if (isFlipped) 7 - hover.col else hover.col
                val vr = if (isFlipped) 7 - hover.row else hover.row
                drawRect(
                    color = theme.accentColor.copy(alpha = 0.45f),
                    topLeft = Offset(vc * cell, vr * cell),
                    size = Size(cell, cell),
                    style = Stroke(width = (cell * 0.08f).coerceAtLeast(2f))
                )
            }

            val piece = gameState.position.pieceAt(draggingSq)
            if (piece != null) {
                val enlarged = cell * 1.18f
                drawChessPiece(
                    piece = piece,
                    topLeft = Offset(pointer.x - enlarged / 2f, pointer.y - enlarged / 2f),
                    squareSize = enlarged
                )
            }
        }

        // Promotion chooser overlay (for opponent pawn promotion)
        gameState.pendingPromotion?.let { promo ->
            PromotionPickerOverlay(
                promotion = promo,
                onSelect = onSelectPromotion,
                onDismiss = onCancelPromotion
            )
        }
    }
}

private fun DrawScope.drawBestMoveArrow(
    start: Offset,
    end: Offset,
    cellSize: Float,
    color: Color
) {
    val dx = end.x - start.x
    val dy = end.y - start.y
    val len = hypot(dx, dy).coerceAtLeast(1f)
    val ux = dx / len
    val uy = dy / len
    val headLen = cellSize * 0.34f
    val lineEnd = Offset(end.x - ux * headLen * 0.72f, end.y - uy * headLen * 0.72f)
    val strokeW = (cellSize * 0.15f).coerceAtLeast(4f)

    drawLine(
        color = color.copy(alpha = 0.85f),
        start = start,
        end = lineEnd,
        strokeWidth = strokeW,
        cap = StrokeCap.Round
    )

    val angle = atan2(dy, dx)
    val wingAngle = 0.56f
    val tip = end
    val left = Offset(
        tip.x - headLen * cos(angle - wingAngle),
        tip.y - headLen * sin(angle - wingAngle)
    )
    val right = Offset(
        tip.x - headLen * cos(angle + wingAngle),
        tip.y - headLen * sin(angle + wingAngle)
    )
    val headPath = Path().apply {
        moveTo(tip.x, tip.y)
        lineTo(left.x, left.y)
        lineTo(right.x, right.y)
        close()
    }
    drawPath(headPath, color = color.copy(alpha = 0.92f))
}

@Composable
private fun PromotionPickerOverlay(
    promotion: PendingPromotion,
    onSelect: (PieceType) -> Unit,
    onDismiss: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xAA080B10))
            .clickable(onClick = onDismiss),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
            tonalElevation = 8.dp,
            modifier = Modifier
                .padding(16.dp)
                .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f), RoundedCornerShape(16.dp))
                .clickable(enabled = false) {}
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "${if (promotion.color == com.example.chess.PieceColor.WHITE) "White" else "Black"} Pawn Promotion",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    listOf(PieceType.QUEEN, PieceType.ROOK, PieceType.BISHOP, PieceType.KNIGHT).forEach { type ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            modifier = Modifier
                                .size(54.dp)
                                .testTag("promote_${type.name.lowercase()}")
                                .clickable { onSelect(type) }
                        ) {
                            Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(6.dp)) {
                                ChessPieceIcon(
                                    piece = ChessPiece(type, promotion.color),
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        }
                    }
                }
                TextButton(onClick = onDismiss) {
                    Text("Cancel")
                }
            }
        }
    }
}
