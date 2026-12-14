package com.example

import com.example.chess.ChessAnalysisInsights
import com.example.chess.ChessMove
import com.example.chess.ChessPiece
import com.example.chess.ChessPosition
import com.example.chess.ChessRules
import com.example.chess.ChessThreat
import com.example.chess.DetectedOpening
import com.example.chess.GameStatus
import com.example.chess.MoveAssessment
import com.example.chess.MoveRecord
import com.example.chess.OpeningDetector
import com.example.chess.PieceColor
import com.example.chess.PieceType
import com.example.chess.Square
import com.example.data.AssistantSettings
import com.example.data.AssistantSettingsStore
import com.example.data.BlunderSensitivity
import com.example.data.BoardThemeId
import com.example.data.SavedGameSlot
import com.example.data.SavedGamesStore
import com.example.engine.ChessEngineClient
import com.example.engine.EngineAnalysis
import com.example.engine.EngineStatus
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

data class PendingPromotion(
    val from: Square,
    val to: Square,
    val color: PieceColor
)

data class ChessGameState(
    val myColor: PieceColor = PieceColor.WHITE,
    val initialFen: String = ChessRules.INITIAL_FEN,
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
    val assistantHintMessage: String? = null,
    val detectedOpening: DetectedOpening? = null,
    val detectedThreats: List<ChessThreat> = emptyList(),
    val recommendedMoveExplanation: String? = null,
    val lastMoveAssessment: MoveAssessment? = null,
    val savedGames: List<SavedGameSlot> = emptyList()
)

sealed interface FenImportOutcome {
    data object Success : FenImportOutcome
    data class Invalid(val reason: String) : FenImportOutcome
}

private data class StoredPositionEval(
    val cpScoreWhite: Int?,
    val mateInMovesWhite: Int?,
    val bestMoveUci: String,
    val bestMoveSan: String,
    val expectedReplyUci: String?,
    val expectedReplySan: String?
)

private data class PendingAssessmentTarget(
    val fenBeforeLookup: String,
    val fenAfterTarget: String,
    val moveIndex: Int,
    val playedUci: String,
    val playedSan: String,
    val movedColor: PieceColor
)

private data class ComputedInsights(
    val opening: DetectedOpening? = null,
    val threats: List<ChessThreat> = emptyList(),
    val moveExplanation: String? = null
)

class ShadowChessController(
    private val engine: ChessEngineClient,
    private val settingsRepository: AssistantSettingsStore,
    private val scope: CoroutineScope,
    private val savedGamesStore: SavedGamesStore? = null,
    private val computeDispatcher: CoroutineDispatcher = Dispatchers.Default
) {
    private val _gameState = MutableStateFlow(ChessGameState())
    private val _overlayActive = MutableStateFlow(false)
    private val _overlayMinimized = MutableStateFlow(false)
    private val _hintMessage = MutableStateFlow<String?>(null)
    private val positionCounts = mutableMapOf<String, Int>()
    private val positionEvaluations = LinkedHashMap<String, StoredPositionEval>(64)
    private var pendingAssessmentTarget: PendingAssessmentTarget? = null
    private var hasExplicitColorChoice = false

    val settingsFlow: StateFlow<AssistantSettings> = settingsRepository.settingsFlow.stateIn(
        scope = scope,
        started = SharingStarted.Eagerly,
        initialValue = AssistantSettings()
    )

    private val emptySavedGames = MutableStateFlow<List<SavedGameSlot>>(emptyList())
    private val savedGamesFlow: StateFlow<List<SavedGameSlot>> =
        savedGamesStore?.savedGamesFlow ?: emptySavedGames

    private val insightsFlow: StateFlow<ComputedInsights> = combine(
        _gameState,
        settingsFlow,
        engine.analysis
    ) { game, settings, analysis ->
        val opening = if (settings.enableOpeningDetector) {
            OpeningDetector.detect(game.initialFen, game.moveHistory, game.position)
        } else {
            null
        }
        val threats = if (settings.enableThreatDetection) {
            ChessAnalysisInsights.detectThreats(game.position)
        } else {
            emptyList()
        }
        val matchingAnalysis = analysis?.takeIf { it.fen == game.fen }
        val explanation = if (settings.enableMoveExplanations &&
            matchingAnalysis != null &&
            game.position.turn == game.myColor
        ) {
            ChessAnalysisInsights.explainRecommendedMove(game.position, matchingAnalysis)
        } else {
            null
        }
        ComputedInsights(opening = opening, threats = threats, moveExplanation = explanation)
    }
        .flowOn(computeDispatcher)
        .stateIn(
            scope = scope,
            started = SharingStarted.Eagerly,
            initialValue = ComputedInsights()
        )

    val uiState: StateFlow<ShadowChessUiState> = combine(
        combine(_gameState, settingsFlow, engine.status, engine.analysis) { game, settings, status, analysis ->
            Quad(game, settings, status, analysis)
        },
        combine(_overlayActive, _overlayMinimized, _hintMessage) { active, minimized, hint ->
            Triple(active, minimized, hint)
        },
        insightsFlow,
        savedGamesFlow
    ) { core, overlayAndHint, insights, savedGames ->
        val (game, settings, engineStatus, analysis) = core
        val showAssessments = settings.enableBlunderDetection || settings.enableAccuracyComparison
        val latestAssessment = if (showAssessments) {
            game.moveHistory.lastOrNull { it.assessment != null }?.assessment
        } else {
            null
        }
        ShadowChessUiState(
            game = game,
            settings = settings,
            engineStatus = engineStatus,
            engineAnalysis = analysis,
            isOverlayActive = overlayAndHint.first,
            isOverlayMinimized = overlayAndHint.second,
            assistantHintMessage = overlayAndHint.third,
            detectedOpening = insights.opening,
            detectedThreats = insights.threats,
            recommendedMoveExplanation = insights.moveExplanation,
            lastMoveAssessment = latestAssessment,
            savedGames = if (settings.enableGameSaveSlots) savedGames else emptyList()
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
                    if (!hasExplicitColorChoice && current.moveHistory.isEmpty() &&
                        current.initialFen == ChessRules.INITIAL_FEN &&
                        current.myColor != persistedColor
                    ) {
                        applyColorReset(persistedColor)
                    }
                }
        }

        // Observe Stockfish evaluations for caching & Blunder / Accuracy assessment
        scope.launch {
            engine.analysis.collect { analysis ->
                if (analysis == null) return@collect
                recordEvaluationAndAssessMove(analysis)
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
        positionEvaluations.clear()
        pendingAssessmentTarget = null
        val initial = ChessRules.initialPosition()
        positionCounts[initial.repetitionKey()] = 1
        _hintMessage.value = null
        _gameState.value = ChessGameState(
            myColor = color,
            initialFen = ChessRules.INITIAL_FEN,
            position = initial,
            fen = ChessRules.INITIAL_FEN
        )
        engine.newGame()
        triggerAnalysisIfMyTurn()
    }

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

        var restoredPos = ChessRules.fromFen(last.fenBefore)
        if (remaining.isNotEmpty() && remaining.last().isAssistantSuggested && !last.isAssistantSuggested) {
            val paired = remaining.last()
            decrementRepetition(restoredPos)
            restoredPos = ChessRules.fromFen(paired.fenBefore)
            remaining = remaining.dropLast(1)
        }

        pendingAssessmentTarget = null
        val status = ChessRules.evaluateStatus(restoredPos, positionCounts)
        val (capW, capB, adv) = computeCapturesAndAdvantage(current.initialFen, restoredPos, remaining)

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

    fun importFen(rawFen: String): FenImportOutcome {
        return when (val validation = ChessRules.validateAndParseFen(rawFen)) {
            is ChessRules.FenValidationResult.Invalid -> FenImportOutcome.Invalid(validation.reason)
            is ChessRules.FenValidationResult.Valid -> {
                val pos = validation.position
                val normalizedFen = ChessRules.toFen(pos)
                positionCounts.clear()
                positionEvaluations.clear()
                pendingAssessmentTarget = null
                positionCounts[pos.repetitionKey()] = 1
                val status = ChessRules.evaluateStatus(pos, positionCounts)
                val (capW, capB, adv) = computeCapturesAndAdvantage(normalizedFen, pos, emptyList())
                val currentColor = _gameState.value.myColor
                _hintMessage.value = null
                _gameState.value = ChessGameState(
                    myColor = currentColor,
                    initialFen = normalizedFen,
                    position = pos,
                    fen = normalizedFen,
                    moveHistory = emptyList(),
                    gameStatus = status,
                    capturedByWhite = capW,
                    capturedByBlack = capB,
                    materialAdvantageWhite = adv
                )
                engine.newGame()
                triggerAnalysisIfMyTurn()
                FenImportOutcome.Success
            }
        }
    }

    fun saveCurrentGame(customName: String): Boolean {
        val store = savedGamesStore ?: return false
        val state = _gameState.value
        val opening = if (settingsFlow.value.enableOpeningDetector) {
            OpeningDetector.detect(state.initialFen, state.moveHistory, state.position)?.fullTitle
        } else null
        val fallbackName = opening ?: if (state.moveHistory.isNotEmpty()) {
            "Game (${state.moveHistory.size} ply)"
        } else {
            "Position • ${if (state.myColor == PieceColor.WHITE) "White" else "Black"}"
        }
        val cleanName = customName.trim().ifEmpty { fallbackName }
        val slot = SavedGameSlot(
            id = UUID.randomUUID().toString(),
            name = cleanName,
            updatedAtMillis = System.currentTimeMillis(),
            myColor = state.myColor,
            initialFen = state.initialFen,
            currentFen = state.fen,
            movesUci = state.moveHistory.map { it.move.toUci() },
            assistantFlags = state.moveHistory.map { it.isAssistantSuggested },
            openingName = opening
        )
        scope.launch { store.saveSlot(slot) }
        return true
    }

    fun loadSavedGame(slotId: String): Boolean {
        val store = savedGamesStore ?: return false
        val slot = store.savedGamesFlow.value.firstOrNull { it.id == slotId } ?: return false
        val parsedStart = ChessRules.validateAndParseFen(slot.initialFen) as? ChessRules.FenValidationResult.Valid
            ?: return false

        hasExplicitColorChoice = true
        positionCounts.clear()
        positionEvaluations.clear()
        pendingAssessmentTarget = null

        var pos = parsedStart.position
        positionCounts[pos.repetitionKey()] = 1
        val rebuiltHistory = mutableListOf<MoveRecord>()

        for ((index, uci) in slot.movesUci.withIndex()) {
            val move = ChessRules.parseUciMove(pos, uci) ?: break
            val legal = ChessRules.legalMoves(pos)
            val fenBefore = ChessRules.toFen(pos)
            val next = ChessRules.applyMove(pos, move)
            val fenAfter = ChessRules.toFen(next)
            val san = ChessRules.toSan(pos, move, legal, next)
            val captured = extractCapturedPiece(pos, move)
            incrementRepetition(next)
            rebuiltHistory += MoveRecord(
                move = move,
                san = san,
                fenBefore = fenBefore,
                fenAfter = fenAfter,
                capturedPiece = captured,
                movedColor = pos.turn,
                isAssistantSuggested = slot.assistantFlags.getOrElse(index) { false }
            )
            pos = next
        }

        val status = ChessRules.evaluateStatus(pos, positionCounts)
        val (capW, capB, adv) = computeCapturesAndAdvantage(slot.initialFen, pos, rebuiltHistory)
        _hintMessage.value = null
        _gameState.value = ChessGameState(
            myColor = slot.myColor,
            initialFen = slot.initialFen,
            position = pos,
            fen = ChessRules.toFen(pos),
            moveHistory = rebuiltHistory,
            gameStatus = status,
            lastMove = rebuiltHistory.lastOrNull()?.move,
            capturedByWhite = capW,
            capturedByBlack = capB,
            materialAdvantageWhite = adv
        )
        scope.launch { settingsRepository.setMyColor(slot.myColor) }
        engine.newGame()
        triggerAnalysisIfMyTurn()
        return true
    }

    fun renameSavedGame(slotId: String, newName: String) {
        val store = savedGamesStore ?: return
        scope.launch { store.renameSlot(slotId, newName) }
    }

    fun deleteSavedGame(slotId: String) {
        val store = savedGamesStore ?: return
        scope.launch { store.deleteSlot(slotId) }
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

    fun updateEnableTop3Moves(enabled: Boolean) {
        scope.launch {
            settingsRepository.setEnableTop3Moves(enabled)
            triggerAnalysisIfMyTurn(multiPvOverride = if (enabled) 3 else 1)
        }
    }

    fun updateEnableOpeningDetector(enabled: Boolean) {
        scope.launch { settingsRepository.setEnableOpeningDetector(enabled) }
    }

    fun updateEnableThreatDetection(enabled: Boolean) {
        scope.launch { settingsRepository.setEnableThreatDetection(enabled) }
    }

    fun updateEnableBlunderDetection(enabled: Boolean) {
        scope.launch { settingsRepository.setEnableBlunderDetection(enabled) }
    }

    fun updateBlunderSensitivity(sensitivity: BlunderSensitivity) {
        scope.launch {
            settingsRepository.setBlunderSensitivity(sensitivity)
            reassessLatestStoredMove(sensitivity.thresholdCp)
        }
    }

    fun updateEnableMoveExplanations(enabled: Boolean) {
        scope.launch { settingsRepository.setEnableMoveExplanations(enabled) }
    }

    fun updateEnableCapturedAdvantagePanel(enabled: Boolean) {
        scope.launch { settingsRepository.setEnableCapturedAdvantagePanel(enabled) }
    }

    fun updateEnableAccuracyComparison(enabled: Boolean) {
        scope.launch { settingsRepository.setEnableAccuracyComparison(enabled) }
    }

    fun updateEnableFenImportExport(enabled: Boolean) {
        scope.launch { settingsRepository.setEnableFenImportExport(enabled) }
    }

    fun updateEnableGameSaveSlots(enabled: Boolean) {
        scope.launch { settingsRepository.setEnableGameSaveSlots(enabled) }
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
        val evalLookupFen: String = current.fen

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

        val oppColor = pos.turn
        val legalOpp = ChessRules.legalMoves(pos)
        val fenBeforeOpp = ChessRules.toFen(pos)
        val nextAfterOpp = ChessRules.applyMove(pos, opponentMove)
        val fenAfterOpp = ChessRules.toFen(nextAfterOpp)
        val sanOpp = ChessRules.toSan(pos, opponentMove, legalOpp, nextAfterOpp)
        val capOpp = extractCapturedPiece(pos, opponentMove)
        incrementRepetition(nextAfterOpp)

        val oppRecordIndex = history.size
        val newHistory = history + MoveRecord(
            move = opponentMove,
            san = sanOpp,
            fenBefore = fenBeforeOpp,
            fenAfter = fenAfterOpp,
            capturedPiece = capOpp,
            movedColor = oppColor,
            isAssistantSuggested = false
        )

        pendingAssessmentTarget = PendingAssessmentTarget(
            fenBeforeLookup = evalLookupFen,
            fenAfterTarget = fenAfterOpp,
            moveIndex = oppRecordIndex,
            playedUci = opponentMove.toUci(),
            playedSan = sanOpp,
            movedColor = oppColor
        )

        val status = ChessRules.evaluateStatus(nextAfterOpp, positionCounts)
        val (capW, capB, adv) = computeCapturesAndAdvantage(current.initialFen, nextAfterOpp, newHistory)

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

    private fun recordEvaluationAndAssessMove(analysis: EngineAnalysis) {
        val stored = StoredPositionEval(
            cpScoreWhite = analysis.cpScoreWhite,
            mateInMovesWhite = analysis.mateInMovesWhite,
            bestMoveUci = analysis.bestMoveUci,
            bestMoveSan = analysis.bestMoveSan,
            expectedReplyUci = analysis.pvUci.getOrNull(1),
            expectedReplySan = analysis.pvSan.getOrNull(1)
        )
        positionEvaluations[analysis.fen] = stored
        if (positionEvaluations.size > 120) {
            val firstKey = positionEvaluations.keys.firstOrNull()
            if (firstKey != null) positionEvaluations.remove(firstKey)
        }

        val settings = settingsFlow.value
        if (!settings.enableBlunderDetection && !settings.enableAccuracyComparison) return

        val target = pendingAssessmentTarget ?: return
        if (analysis.fen != target.fenAfterTarget) return
        if (!analysis.isComplete && analysis.depth < settings.searchDepth.coerceAtMost(6)) return

        val evalBefore = positionEvaluations[target.fenBeforeLookup] ?: return
        val current = _gameState.value
        val prevRecord = current.moveHistory.getOrNull(target.moveIndex - 1)
        val expectedBestUci = if (prevRecord != null && prevRecord.isAssistantSuggested) {
            evalBefore.expectedReplyUci
        } else {
            evalBefore.bestMoveUci
        }
        val expectedBestSan = if (prevRecord != null && prevRecord.isAssistantSuggested) {
            evalBefore.expectedReplySan
        } else {
            evalBefore.bestMoveSan
        }

        val assessment = ChessAnalysisInsights.evaluateMoveQuality(
            playedUci = target.playedUci,
            playedSan = target.playedSan,
            evalBeforeWhiteCp = evalBefore.cpScoreWhite,
            evalBeforeMateWhite = evalBefore.mateInMovesWhite,
            expectedBestUci = expectedBestUci,
            expectedBestSan = expectedBestSan,
            evalAfterWhiteCp = analysis.cpScoreWhite,
            evalAfterMateWhite = analysis.mateInMovesWhite,
            movedColor = target.movedColor,
            blunderThresholdCp = settings.blunderSensitivity.thresholdCp
        ) ?: return

        _gameState.update { state ->
            val rec = state.moveHistory.getOrNull(target.moveIndex) ?: return@update state
            if (rec.move.toUci() != target.playedUci) return@update state
            val updatedList = state.moveHistory.toMutableList()
            updatedList[target.moveIndex] = rec.copy(assessment = assessment)
            state.copy(moveHistory = updatedList)
        }
        if (analysis.isComplete) {
            pendingAssessmentTarget = null
        }
    }

    private fun reassessLatestStoredMove(thresholdCp: Int) {
        val current = _gameState.value
        val lastIdx = current.moveHistory.indexOfLast { it.assessment != null }
        if (lastIdx < 0) return
        val rec = current.moveHistory[lastIdx]
        val prevAss = rec.assessment ?: return
        val evalAfter = positionEvaluations[rec.fenAfter] ?: return
        val lookupFen = current.moveHistory.getOrNull(lastIdx - 1)
            ?.takeIf { it.isAssistantSuggested }?.fenBefore ?: rec.fenBefore
        val evalBefore = positionEvaluations[lookupFen] ?: return

        val updated = ChessAnalysisInsights.evaluateMoveQuality(
            playedUci = prevAss.playedUci,
            playedSan = prevAss.playedSan,
            evalBeforeWhiteCp = evalBefore.cpScoreWhite,
            evalBeforeMateWhite = evalBefore.mateInMovesWhite,
            expectedBestUci = prevAss.expectedBestUci,
            expectedBestSan = prevAss.expectedBestSan,
            evalAfterWhiteCp = evalAfter.cpScoreWhite,
            evalAfterMateWhite = evalAfter.mateInMovesWhite,
            movedColor = rec.movedColor,
            blunderThresholdCp = thresholdCp
        ) ?: return

        _gameState.update { state ->
            val targetRec = state.moveHistory.getOrNull(lastIdx) ?: return@update state
            val list = state.moveHistory.toMutableList()
            list[lastIdx] = targetRec.copy(assessment = updated)
            state.copy(moveHistory = list)
        }
    }

    private fun triggerAnalysisIfMyTurn(
        depthOverride: Int? = null,
        multiPvOverride: Int? = null
    ) {
        val state = _gameState.value
        if (isGameTerminal(state.gameStatus)) {
            engine.stopAnalysis()
            return
        }
        if (state.position.turn != state.myColor) {
            engine.stopAnalysis()
            return
        }
        val currentSettings = settingsFlow.value
        val depth = depthOverride ?: currentSettings.searchDepth
        val multiPv = multiPvOverride ?: if (currentSettings.enableTop3Moves) 3 else 1
        engine.analyzePosition(state.position, depth, multiPv)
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

    private fun computeCapturesAndAdvantage(
        initialFen: String,
        currentPos: ChessPosition,
        history: List<MoveRecord>
    ): Triple<List<ChessPiece>, List<ChessPiece>, Int> {
        val byWhite = mutableListOf<ChessPiece>()
        val byBlack = mutableListOf<ChessPiece>()

        if (initialFen != ChessRules.INITIAL_FEN) {
            val basePos = runCatching { ChessRules.fromFen(initialFen) }.getOrNull()
            if (basePos != null) {
                byWhite += ChessRules.computeMissingPiecesFromStandard(basePos, PieceColor.BLACK)
                byBlack += ChessRules.computeMissingPiecesFromStandard(basePos, PieceColor.WHITE)
            }
        }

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
        val advWhite = ChessRules.computeMaterialBalanceWhite(currentPos)
        return Triple(sortedWhite, sortedBlack, advWhite)
    }

    private fun isGameTerminal(status: GameStatus): Boolean =
        status == GameStatus.CHECKMATE ||
            status == GameStatus.STALEMATE ||
            status == GameStatus.DRAW_FIFTY_MOVE ||
            status == GameStatus.DRAW_INSUFFICIENT_MATERIAL ||
            status == GameStatus.DRAW_THREEFOLD
}

private data class Quad<A, B, C, D>(
    val first: A,
    val second: B,
    val third: C,
    val fourth: D
)
