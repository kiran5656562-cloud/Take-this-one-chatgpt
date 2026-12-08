package com.example

import com.example.chess.ChessMove
import com.example.chess.ChessPiece
import com.example.chess.ChessPosition
import com.example.chess.ChessRules
import com.example.chess.GameStatus
import com.example.chess.MoveRecord
import com.example.chess.PieceColor
import com.example.chess.PieceType
import com.example.chess.Square
import com.example.data.AssistantSettings
import com.example.data.AssistantSettingsStore
import com.example.data.BoardThemeId
import com.example.engine.ChessEngineClient
import com.example.engine.EngineAnalysis
import com.example.engine.EngineStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PendingPromotion(
    val from: Square,
    val to: Square,
    val color: PieceColor
)

data class ChessGameState(
    val position: ChessPosition = ChessRules.initialPosition(),
    val moveHistory: List<MoveRecord> = emptyList(),
    val selectedSquare: Square? = null,
    val legalTargetsForSelected: Set<Square> = emptySet(),
    val isBoardFlipped: Boolean = false,
    val gameStatus: GameStatus = GameStatus.ONGOING,
    val pendingPromotion: PendingPromotion? = null,
    val lastMove: ChessMove? = null,
    val capturedByWhite: List<ChessPiece> = emptyList(),
    val capturedByBlack: List<ChessPiece> = emptyList(),
    val materialAdvantageWhite: Int = 0
)

data class ShadowChessUiState(
    val game: ChessGameState = ChessGameState(),
    val settings: AssistantSettings = AssistantSettings(),
    val engineStatus: EngineStatus = EngineStatus.Initializing,
    val engineAnalysis: EngineAnalysis? = null,
    val isOverlayActive: Boolean = false,
    val isOverlayMinimized: Boolean = false
)

class ShadowChessController(
    private val engine: ChessEngineClient,
    private val settingsRepository: AssistantSettingsStore,
    private val scope: CoroutineScope
) {
    private val _gameState = MutableStateFlow(ChessGameState())
    private val _overlayActive = MutableStateFlow(false)
    private val _overlayMinimized = MutableStateFlow(false)
    private val positionCounts = mutableMapOf<String, Int>()

    val settingsFlow: StateFlow<AssistantSettings> = settingsRepository.settingsFlow.stateIn(
        scope = scope,
        started = SharingStarted.Eagerly,
        initialValue = AssistantSettings()
    )

    val uiState: StateFlow<ShadowChessUiState> = combine(
        _gameState,
        settingsFlow,
        engine.status,
        engine.analysis,
        combine(_overlayActive, _overlayMinimized) { active, minimized -> active to minimized }
    ) { game, settings, engineStatus, analysis, overlay ->
        ShadowChessUiState(
            game = game,
            settings = settings,
            engineStatus = engineStatus,
            engineAnalysis = analysis,
            isOverlayActive = overlay.first,
            isOverlayMinimized = overlay.second
        )
    }.stateIn(
        scope = scope,
        started = SharingStarted.Eagerly,
        initialValue = ShadowChessUiState()
    )

    init {
        val initialKey = _gameState.value.position.repetitionKey()
        positionCounts[initialKey] = 1
        triggerEngineAnalysis()
    }

    fun onSquareTapped(square: Square) {
        val current = _gameState.value
        if (current.pendingPromotion != null) return
        if (isGameTerminal(current.gameStatus)) return

        val selected = current.selectedSquare
        if (selected != null && square in current.legalTargetsForSelected) {
            attemptMove(selected, square)
            return
        }

        val piece = current.position.pieceAt(square)
        if (piece != null && piece.color == current.position.turn) {
            if (selected == square) {
                _gameState.update { it.copy(selectedSquare = null, legalTargetsForSelected = emptySet()) }
            } else {
                val targets = ChessRules.legalMovesFrom(current.position, square).map { it.to }.toSet()
                _gameState.update { it.copy(selectedSquare = square, legalTargetsForSelected = targets) }
            }
        } else {
            _gameState.update { it.copy(selectedSquare = null, legalTargetsForSelected = emptySet()) }
        }
    }

    fun onPieceDropped(from: Square, to: Square) {
        val current = _gameState.value
        if (current.pendingPromotion != null) return
        if (isGameTerminal(current.gameStatus)) return
        if (from == to) {
            onSquareTapped(from)
            return
        }
        val legalFrom = ChessRules.legalMovesFrom(current.position, from)
        if (legalFrom.any { it.to == to }) {
            attemptMove(from, to)
        } else {
            // Keep source selected if it belongs to current side
            val piece = current.position.pieceAt(from)
            if (piece != null && piece.color == current.position.turn) {
                val targets = legalFrom.map { it.to }.toSet()
                _gameState.update { it.copy(selectedSquare = from, legalTargetsForSelected = targets) }
            }
        }
    }

    fun selectPromotion(pieceType: PieceType) {
        val promo = _gameState.value.pendingPromotion ?: return
        val current = _gameState.value
        val matchingMove = ChessRules.legalMovesFrom(current.position, promo.from)
            .firstOrNull { it.to == promo.to && it.promotion == pieceType }
        _gameState.update { it.copy(pendingPromotion = null) }
        if (matchingMove != null) {
            commitMove(matchingMove)
        }
    }

    fun cancelPromotion() {
        _gameState.update {
            it.copy(pendingPromotion = null, selectedSquare = null, legalTargetsForSelected = emptySet())
        }
    }

    fun playSuggestedBestMove(): Boolean {
        val analysis = engine.analysis.value ?: return false
        val currentPos = _gameState.value.position
        if (ChessRules.toFen(currentPos) != analysis.fen) return false
        val move = ChessRules.parseUciMove(currentPos, analysis.bestMoveUci) ?: return false
        commitMove(move)
        return true
    }

    fun undoMove() {
        val current = _gameState.value
        val last = current.moveHistory.lastOrNull() ?: return
        val currentKey = current.position.repetitionKey()
        val count = positionCounts[currentKey] ?: 0
        if (count <= 1) positionCounts.remove(currentKey) else positionCounts[currentKey] = count - 1

        val prevPosition = ChessRules.fromFen(last.fenBefore)
        val remainingHistory = current.moveHistory.dropLast(1)
        val status = ChessRules.evaluateStatus(prevPosition, positionCounts)
        val (capW, capB, adv) = computeCaptures(remainingHistory)

        _gameState.value = current.copy(
            position = prevPosition,
            moveHistory = remainingHistory,
            selectedSquare = null,
            legalTargetsForSelected = emptySet(),
            gameStatus = status,
            pendingPromotion = null,
            lastMove = remainingHistory.lastOrNull()?.move,
            capturedByWhite = capW,
            capturedByBlack = capB,
            materialAdvantageWhite = adv
        )
        triggerEngineAnalysis()
    }

    fun resetBoard() {
        positionCounts.clear()
        val initial = ChessRules.initialPosition()
        positionCounts[initial.repetitionKey()] = 1
        _gameState.update {
            ChessGameState(
                position = initial,
                isBoardFlipped = it.isBoardFlipped
            )
        }
        engine.newGame()
        triggerEngineAnalysis()
    }

    fun flipBoard() {
        _gameState.update { it.copy(isBoardFlipped = !it.isBoardFlipped) }
    }

    fun updateSearchDepth(depth: Int) {
        val clamped = depth.coerceIn(4, 20)
        scope.launch {
            settingsRepository.setSearchDepth(clamped)
            triggerEngineAnalysis(depthOverride = clamped)
        }
    }

    fun updateBoardTheme(theme: BoardThemeId) {
        scope.launch { settingsRepository.setBoardTheme(theme) }
    }

    fun updateShowCoordinates(show: Boolean) {
        scope.launch { settingsRepository.setShowCoordinates(show) }
    }

    fun updateShowBestMoveArrow(show: Boolean) {
        scope.launch { settingsRepository.setShowBestMoveArrow(show) }
    }

    fun retryEngine() {
        engine.retryInitialization()
        triggerEngineAnalysis()
    }

    fun analyzeNow() {
        triggerEngineAnalysis()
    }

    fun setOverlayState(active: Boolean, minimized: Boolean = _overlayMinimized.value) {
        _overlayActive.value = active
        _overlayMinimized.value = if (active) minimized else false
    }

    fun setOverlayMinimized(minimized: Boolean) {
        if (_overlayActive.value) {
            _overlayMinimized.value = minimized
        }
    }

    private fun attemptMove(from: Square, to: Square) {
        val current = _gameState.value
        val candidates = ChessRules.legalMovesFrom(current.position, from).filter { it.to == to }
        if (candidates.isEmpty()) return

        if (candidates.any { it.promotion != null }) {
            _gameState.update {
                it.copy(
                    pendingPromotion = PendingPromotion(from, to, current.position.turn),
                    selectedSquare = null,
                    legalTargetsForSelected = emptySet()
                )
            }
            return
        }

        commitMove(candidates.first())
    }

    private fun commitMove(move: ChessMove) {
        val current = _gameState.value
        val pos = current.position
        val legal = ChessRules.legalMoves(pos)
        val fenBefore = ChessRules.toFen(pos)
        val nextPos = ChessRules.applyMove(pos, move)
        val fenAfter = ChessRules.toFen(nextPos)
        val san = ChessRules.toSan(pos, move, legal, nextPos)

        val capturedPiece = when {
            move.isEnPassant -> ChessPiece(PieceType.PAWN, pos.turn.opposite())
            move.isCapture -> pos.pieceAt(move.to)
            else -> null
        }

        val nextKey = nextPos.repetitionKey()
        positionCounts[nextKey] = (positionCounts[nextKey] ?: 0) + 1

        val record = MoveRecord(
            move = move,
            san = san,
            fenBefore = fenBefore,
            fenAfter = fenAfter,
            capturedPiece = capturedPiece,
            movedColor = pos.turn
        )
        val newHistory = current.moveHistory + record
        val status = ChessRules.evaluateStatus(nextPos, positionCounts)
        val (capW, capB, adv) = computeCaptures(newHistory)

        _gameState.value = current.copy(
            position = nextPos,
            moveHistory = newHistory,
            selectedSquare = null,
            legalTargetsForSelected = emptySet(),
            gameStatus = status,
            pendingPromotion = null,
            lastMove = move,
            capturedByWhite = capW,
            capturedByBlack = capB,
            materialAdvantageWhite = adv
        )

        if (isGameTerminal(status)) {
            engine.stopAnalysis()
        } else {
            triggerEngineAnalysis()
        }
    }

    private fun triggerEngineAnalysis(depthOverride: Int? = null) {
        val pos = _gameState.value.position
        if (isGameTerminal(_gameState.value.gameStatus)) return
        val depth = depthOverride ?: settingsFlow.value.searchDepth
        engine.analyzePosition(pos, depth)
    }

    private fun computeCaptures(
        history: List<MoveRecord>
    ): Triple<List<ChessPiece>, List<ChessPiece>, Int> {
        val byWhite = mutableListOf<ChessPiece>()
        val byBlack = mutableListOf<ChessPiece>()
        for (rec in history) {
            val cap = rec.capturedPiece ?: continue
            if (rec.movedColor == PieceColor.WHITE) {
                byWhite += cap
            } else {
                byBlack += cap
            }
        }
        val order = mapOf(
            PieceType.QUEEN to 0,
            PieceType.ROOK to 1,
            PieceType.BISHOP to 2,
            PieceType.KNIGHT to 3,
            PieceType.PAWN to 4
        )
        val sortedWhite = byWhite.sortedBy { order[it.type] ?: 9 }
        val sortedBlack = byBlack.sortedBy { order[it.type] ?: 9 }
        val whiteSum = sortedWhite.sumOf { it.type.materialValue }
        val blackSum = sortedBlack.sumOf { it.type.materialValue }
        return Triple(sortedWhite, sortedBlack, whiteSum - blackSum)
    }

    private fun isGameTerminal(status: GameStatus): Boolean =
        status == GameStatus.CHECKMATE ||
            status == GameStatus.STALEMATE ||
            status == GameStatus.DRAW_FIFTY_MOVE ||
            status == GameStatus.DRAW_INSUFFICIENT_MATERIAL ||
            status == GameStatus.DRAW_THREEFOLD
}
