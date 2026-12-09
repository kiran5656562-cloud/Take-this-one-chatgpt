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
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PendingPromotion(
    val from: Square,
    val to: Square,
    val color: PieceColor
)

data class ChessGameState(
    val myColor: PieceColor = PieceColor.WHITE,
    val position: ChessPosition = ChessRules.initialPosition(),
    val fen: String = ChessRules.INITIAL_FEN,
    val moveHistory: List<MoveRecord> = emptyList(),
    val selectedSquare: Square? = null,
    val legalTargetsForSelected: Set<Square> = emptySet(),
    val gameStatus: GameStatus = GameStatus.ONGOING,
    val pendingPromotion: PendingPromotion? = null,
    val lastMove: ChessMove? = null,
    val capturedByWhite: List<ChessPiece> = emptyList(),
    val capturedByBlack: List<ChessPiece> = emptyList(),
    val materialAdvantageWhite: Int = 0
) {
    val opponentColor: PieceColor get() = myColor.opposite()

    /**
     * Orientation is permanently locked to the user's selected side:
     * White at bottom when playing White (isBoardFlipped = false),
     * Black at bottom when playing Black (isBoardFlipped = true).
     */
    val isBoardFlipped: Boolean get() = (myColor == PieceColor.BLACK)
}

data class ShadowChessUiState(
    val game: ChessGameState = ChessGameState(),
    val settings: AssistantSettings = AssistantSettings(),
    val engineStatus: EngineStatus = EngineStatus.Initializing,
    val engineAnalysis: EngineAnalysis? = null,
    val isOverlayActive: Boolean = false,
    val isOverlayMinimized: Boolean = false,
    val assistantHintMessage: String? = null
)

class ShadowChessController(
    private val engine: ChessEngineClient,
    private val settingsRepository: AssistantSettingsStore,
    private val scope: CoroutineScope
) {
    private val _gameState = MutableStateFlow(ChessGameState())
    private val _overlayActive = MutableStateFlow(false)
    private val _overlayMinimized = MutableStateFlow(false)
    private val _hintMessage = MutableStateFlow<String?>(null)
    private val positionCounts = mutableMapOf<String, Int>()
    private var hasExplicitColorChoice = false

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
        combine(_overlayActive, _overlayMinimized, _hintMessage) { active, minimized, hint ->
            Triple(active, minimized, hint)
        }
    ) { game, settings, engineStatus, analysis, overlayAndHint ->
        ShadowChessUiState(
            game = game,
            settings = settings,
            engineStatus = engineStatus,
            engineAnalysis = analysis,
            isOverlayActive = overlayAndHint.first,
            isOverlayMinimized = overlayAndHint.second,
            assistantHintMessage = overlayAndHint.third
        )
    }.stateIn(
        scope = scope,
        started = SharingStarted.Eagerly,
        initialValue = ShadowChessUiState()
    )

    init {
        val initialKey = _gameState.value.position.repetitionKey()
        positionCounts[initialKey] = 1
        triggerAnalysisIfMyTurn()

        // Sync initial persisted color from DataStore on startup when game hasn't started yet
        scope.launch {
            settingsRepository.settingsFlow
                .map { it.myColor }
                .distinctUntilChanged()
                .collect { persistedColor ->
                    val current = _gameState.value
                    if (!hasExplicitColorChoice && current.moveHistory.isEmpty() && current.myColor != persistedColor) {
                        applyColorReset(persistedColor)
                    }
                }
        }
    }

    fun selectMyColor(color: PieceColor) {
        hasExplicitColorChoice = true
        scope.launch {
            settingsRepository.setMyColor(color)
        }
        applyColorReset(color)
    }

    private fun applyColorReset(color: PieceColor) {
        positionCounts.clear()
        val initial = ChessRules.initialPosition()
        positionCounts[initial.repetitionKey()] = 1
        _hintMessage.value = null
        _gameState.value = ChessGameState(
            myColor = color,
            position = initial,
            fen = ChessRules.INITIAL_FEN
        )
        engine.newGame()
        triggerAnalysisIfMyTurn()
    }

    /**
     * Resolves the board position from which the opponent's next move can be legally entered:
     * - If it is currently opponentColor's turn, returns the current position directly.
     * - If it is currently myColor's turn, waits for Stockfish's recommended move for this FEN
     *   and projects the board after that recommended move (without auto-executing it on screen).
     */
    private fun resolveOpponentMoveContext(state: ChessGameState): Pair<ChessPosition, ChessMove?>? {
        if (state.position.turn == state.opponentColor) {
            return state.position to null
        }
        val matchingAnalysis = engine.analysis.value?.takeIf { it.fen == state.fen } ?: return null
        val suggestedMove = ChessRules.parseUciMove(state.position, matchingAnalysis.bestMoveUci)
            ?: return null
        val projectedPos = ChessRules.applyMove(state.position, suggestedMove)
        return projectedPos to suggestedMove
    }

    fun canInteractPieceAt(square: Square): Boolean {
        val current = _gameState.value
        if (current.pendingPromotion != null || isGameTerminal(current.gameStatus)) return false
        val context = resolveOpponentMoveContext(current) ?: return false
        val (effectivePos, _) = context
        if (ChessRules.legalMoves(effectivePos).isEmpty()) return false
        val piece = effectivePos.pieceAt(square) ?: return false
        return piece.color == current.opponentColor
    }

    fun onSquareTapped(square: Square) {
        val current = _gameState.value
        if (current.pendingPromotion != null) return
        if (isGameTerminal(current.gameStatus)) return

        val context = resolveOpponentMoveContext(current)
        if (context == null) {
            // Still waiting for Stockfish recommendation on myColor's turn
            val tappedPiece = current.position.pieceAt(square)
            if (tappedPiece?.color == current.opponentColor) {
                _hintMessage.value = when (engine.status.value) {
                    is EngineStatus.Error -> "Engine error — tap Retry before entering opponent move"
                    else -> "Calculating your best move first..."
                }
            }
            return
        }

        val (effectivePos, pendingMyMove) = context
        if (ChessRules.legalMoves(effectivePos).isEmpty()) {
            _hintMessage.value = "Game over after your recommended move"
            return
        }

        val selected = current.selectedSquare
        if (selected != null && square in current.legalTargetsForSelected) {
            attemptOpponentMove(effectivePos, pendingMyMove, selected, square)
            return
        }

        // Strict opponent-only entry: ignore any piece belonging to myColor
        val piece = effectivePos.pieceAt(square)
        if (piece != null && piece.color == current.opponentColor) {
            _hintMessage.value = null
            if (selected == square) {
                _gameState.update { it.copy(selectedSquare = null, legalTargetsForSelected = emptySet()) }
            } else {
                val targets = ChessRules.legalMovesFrom(effectivePos, square).map { it.to }.toSet()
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

        val context = resolveOpponentMoveContext(current)
        if (context == null) {
            val piece = current.position.pieceAt(from)
            if (piece?.color == current.opponentColor) {
                _hintMessage.value = when (engine.status.value) {
                    is EngineStatus.Error -> "Engine error — tap Retry before entering opponent move"
                    else -> "Calculating your best move first..."
                }
            }
            return
        }

        val (effectivePos, pendingMyMove) = context
        val pieceAtFrom = effectivePos.pieceAt(from)
        if (pieceAtFrom == null || pieceAtFrom.color != current.opponentColor) {
            // Never allow moving myColor's own pieces
            return
        }

        val legalFrom = ChessRules.legalMovesFrom(effectivePos, from)
        if (legalFrom.any { it.to == to }) {
            _hintMessage.value = null
            attemptOpponentMove(effectivePos, pendingMyMove, from, to)
        } else {
            val targets = legalFrom.map { it.to }.toSet()
            _gameState.update { it.copy(selectedSquare = from, legalTargetsForSelected = targets) }
        }
    }

    fun selectPromotion(pieceType: PieceType) {
        val promo = _gameState.value.pendingPromotion ?: return
        val current = _gameState.value
        val context = resolveOpponentMoveContext(current) ?: run {
            cancelPromotion()
            return
        }
        val (effectivePos, pendingMyMove) = context
        val matchingMove = ChessRules.legalMovesFrom(effectivePos, promo.from)
            .firstOrNull { it.to == promo.to && it.promotion == pieceType }
        _gameState.update { it.copy(pendingPromotion = null) }
        if (matchingMove != null) {
            commitAssistantAndOpponentMove(pendingMyMove, matchingMove)
        }
    }

    fun cancelPromotion() {
        _gameState.update {
            it.copy(pendingPromotion = null, selectedSquare = null, legalTargetsForSelected = emptySet())
        }
    }

    fun undoMove() {
        val current = _gameState.value
        if (current.moveHistory.isEmpty()) return

        var remaining = current.moveHistory
        val last = remaining.last()
        decrementRepetition(current.position)
        remaining = remaining.dropLast(1)

        // If the undone opponent move was paired with an assistant-suggested move, revert that pair together
        var restoredPos = ChessRules.fromFen(last.fenBefore)
        if (remaining.isNotEmpty() && remaining.last().isAssistantSuggested && !last.isAssistantSuggested) {
            val paired = remaining.last()
            decrementRepetition(restoredPos)
            restoredPos = ChessRules.fromFen(paired.fenBefore)
            remaining = remaining.dropLast(1)
        }

        val status = ChessRules.evaluateStatus(restoredPos, positionCounts)
        val (capW, capB, adv) = computeCaptures(remaining)

        _hintMessage.value = null
        _gameState.value = current.copy(
            position = restoredPos,
            fen = ChessRules.toFen(restoredPos),
            moveHistory = remaining,
            selectedSquare = null,
            legalTargetsForSelected = emptySet(),
            gameStatus = status,
            pendingPromotion = null,
            lastMove = remaining.lastOrNull()?.move,
            capturedByWhite = capW,
            capturedByBlack = capB,
            materialAdvantageWhite = adv
        )

        if (restoredPos.turn == current.myColor && !isGameTerminal(status)) {
            triggerAnalysisIfMyTurn()
        } else {
            engine.stopAnalysis()
        }
    }

    fun resetBoard() {
        applyColorReset(_gameState.value.myColor)
    }

    fun updateSearchDepth(depth: Int) {
        val clamped = depth.coerceIn(4, 20)
        scope.launch {
            settingsRepository.setSearchDepth(clamped)
            triggerAnalysisIfMyTurn(depthOverride = clamped)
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
        _hintMessage.value = null
        engine.retryInitialization()
        triggerAnalysisIfMyTurn()
    }

    fun analyzeNow() {
        _hintMessage.value = null
        triggerAnalysisIfMyTurn()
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

    private fun attemptOpponentMove(
        effectivePos: ChessPosition,
        pendingMyMove: ChessMove?,
        from: Square,
        to: Square
    ) {
        val candidates = ChessRules.legalMovesFrom(effectivePos, from).filter { it.to == to }
        if (candidates.isEmpty()) return

        if (candidates.any { it.promotion != null }) {
            _gameState.update {
                it.copy(
                    pendingPromotion = PendingPromotion(from, to, _gameState.value.opponentColor),
                    selectedSquare = null,
                    legalTargetsForSelected = emptySet()
                )
            }
            return
        }

        commitAssistantAndOpponentMove(pendingMyMove, candidates.first())
    }

    private fun commitAssistantAndOpponentMove(
        pendingMyMove: ChessMove?,
        opponentMove: ChessMove
    ) {
        val current = _gameState.value
        var pos = current.position
        var history = current.moveHistory

        if (pendingMyMove != null) {
            val legalMy = ChessRules.legalMoves(pos)
            val fenBeforeMy = ChessRules.toFen(pos)
            val nextAfterMy = ChessRules.applyMove(pos, pendingMyMove)
            val fenAfterMy = ChessRules.toFen(nextAfterMy)
            val sanMy = ChessRules.toSan(pos, pendingMyMove, legalMy, nextAfterMy)
            val capMy = extractCapturedPiece(pos, pendingMyMove)
            incrementRepetition(nextAfterMy)

            history = history + MoveRecord(
                move = pendingMyMove,
                san = sanMy,
                fenBefore = fenBeforeMy,
                fenAfter = fenAfterMy,
                capturedPiece = capMy,
                movedColor = pos.turn,
                isAssistantSuggested = true
            )
            pos = nextAfterMy
        }

        val legalOpp = ChessRules.legalMoves(pos)
        val fenBeforeOpp = ChessRules.toFen(pos)
        val nextAfterOpp = ChessRules.applyMove(pos, opponentMove)
        val fenAfterOpp = ChessRules.toFen(nextAfterOpp)
        val sanOpp = ChessRules.toSan(pos, opponentMove, legalOpp, nextAfterOpp)
        val capOpp = extractCapturedPiece(pos, opponentMove)
        incrementRepetition(nextAfterOpp)

        val newHistory = history + MoveRecord(
            move = opponentMove,
            san = sanOpp,
            fenBefore = fenBeforeOpp,
            fenAfter = fenAfterOpp,
            capturedPiece = capOpp,
            movedColor = pos.turn,
            isAssistantSuggested = false
        )

        val status = ChessRules.evaluateStatus(nextAfterOpp, positionCounts)
        val (capW, capB, adv) = computeCaptures(newHistory)

        _hintMessage.value = null
        _gameState.value = current.copy(
            position = nextAfterOpp,
            fen = fenAfterOpp,
            moveHistory = newHistory,
            selectedSquare = null,
            legalTargetsForSelected = emptySet(),
            gameStatus = status,
            pendingPromotion = null,
            lastMove = opponentMove,
            capturedByWhite = capW,
            capturedByBlack = capB,
            materialAdvantageWhite = adv
        )

        if (isGameTerminal(status)) {
            engine.stopAnalysis()
        } else {
            triggerAnalysisIfMyTurn()
        }
    }

    private fun triggerAnalysisIfMyTurn(depthOverride: Int? = null) {
        val state = _gameState.value
        if (isGameTerminal(state.gameStatus)) {
            engine.stopAnalysis()
            return
        }
        if (state.position.turn != state.myColor) {
            engine.stopAnalysis()
            return
        }
        val depth = depthOverride ?: settingsFlow.value.searchDepth
        engine.analyzePosition(state.position, depth)
    }

    private fun extractCapturedPiece(pos: ChessPosition, move: ChessMove): ChessPiece? = when {
        move.isEnPassant -> ChessPiece(PieceType.PAWN, pos.turn.opposite())
        move.isCapture -> pos.pieceAt(move.to)
        else -> null
    }

    private fun incrementRepetition(pos: ChessPosition) {
        val key = pos.repetitionKey()
        positionCounts[key] = (positionCounts[key] ?: 0) + 1
    }

    private fun decrementRepetition(pos: ChessPosition) {
        val key = pos.repetitionKey()
        val count = positionCounts[key] ?: 0
        if (count <= 1) positionCounts.remove(key) else positionCounts[key] = count - 1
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
