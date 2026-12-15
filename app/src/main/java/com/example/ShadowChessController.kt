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
import com.example.data.AutoGameStateStore
import com.example.data.BlunderSensitivity
import com.example.data.BoardThemeId
import com.example.data.PersistedGameSnapshot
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
     * Orientation stays pinned to the user's selected side:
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
    val lastMoveAssessment: MoveAssessment? = null
)

private data class StoredPositionEval(
    val cpScoreWhite: Int?,
    val mateInMovesWhite: Int?,
    val bestMoveUci: String,
    val bestMoveSan: String
)

private data class PendingAssessmentTarget(
    val fenBefore: String,
    val fenAfter: String,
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
    private val autoGameStore: AutoGameStateStore? = null,
    private val computeDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val isAuthorized: () -> Boolean = { true }
) {
    private val _gameState = MutableStateFlow(ChessGameState())
    private val _overlayActive = MutableStateFlow(false)
    private val _overlayMinimized = MutableStateFlow(false)
    private val _hintMessage = MutableStateFlow<String?>(null)
    private val positionCounts = mutableMapOf<String, Int>()
    private val positionEvaluations = LinkedHashMap<String, StoredPositionEval>(64)
    private var pendingAssessmentTarget: PendingAssessmentTarget? = null
    private var hasExplicitColorChoice = false
    private var restoredFromStorage = false

    val settingsFlow: StateFlow<AssistantSettings> = settingsRepository.settingsFlow.stateIn(
        scope = scope,
        started = SharingStarted.Eagerly,
        initialValue = AssistantSettings()
    )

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
        _gameState,
        settingsFlow,
        engine.status,
        engine.analysis,
        combine(_overlayActive, _overlayMinimized, _hintMessage) { active, minimized, hint ->
            Triple(active, minimized, hint)
        },
        insightsFlow
    ) { arr ->
        val game = arr[0] as ChessGameState
        val settings = arr[1] as AssistantSettings
        val engineStatus = arr[2] as EngineStatus
        val analysis = arr[3] as EngineAnalysis?
        @Suppress("UNCHECKED_CAST")
        val overlayAndHint = arr[4] as Triple<Boolean, Boolean, String?>
        val insights = arr[5] as ComputedInsights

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
            lastMoveAssessment = latestAssessment
        )
    }.stateIn(
        scope = scope,
        started = SharingStarted.Eagerly,
        initialValue = ShadowChessUiState()
    )

    init {
        val restored = autoGameStore?.loadSnapshot()
        if (restored != null && restoreSnapshotInternal(restored)) {
            restoredFromStorage = true
            hasExplicitColorChoice = true
        } else {
            val initialKey = _gameState.value.position.repetitionKey()
            positionCounts[initialKey] = 1
        }
        triggerAnalysisIfNeeded()

        // Sync initial persisted color from DataStore only when no saved game snapshot exists
        scope.launch {
            settingsRepository.settingsFlow
                .map { it.myColor }
                .distinctUntilChanged()
                .collect { persistedColor ->
                    val current = _gameState.value
                    if (!hasExplicitColorChoice && !restoredFromStorage &&
                        current.moveHistory.isEmpty() &&
                        current.initialFen == ChessRules.INITIAL_FEN &&
                        current.myColor != persistedColor
                    ) {
                        applyColorReset(persistedColor, persistSnapshot = false)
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
        if (!isAuthorized()) return
        hasExplicitColorChoice = true
        scope.launch {
            settingsRepository.setMyColor(color)
        }
        applyColorReset(color, persistSnapshot = true)
    }

    private fun applyColorReset(color: PieceColor, persistSnapshot: Boolean) {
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
        if (persistSnapshot) {
            persistCurrentGame()
        }
        engine.newGame()
        triggerAnalysisIfNeeded()
    }

    fun canInteractPieceAt(square: Square): Boolean {
        if (!isAuthorized()) return false
        val current = _gameState.value
        if (current.pendingPromotion != null || isGameTerminal(current.gameStatus)) return false
        val piece = current.position.pieceAt(square) ?: return false
        if (piece.color != current.position.turn) return false
        return ChessRules.legalMovesFrom(current.position, square).isNotEmpty()
    }

    fun onSquareTapped(square: Square) {
        if (!isAuthorized()) return
        val current = _gameState.value
        if (current.pendingPromotion != null || isGameTerminal(current.gameStatus)) return

        val pos = current.position
        val selected = current.selectedSquare
        if (selected != null && square in current.legalTargetsForSelected) {
            attemptMove(pos, selected, square)
            return
        }

        val piece = pos.pieceAt(square)
        if (piece != null && piece.color == pos.turn) {
            _hintMessage.value = null
            if (selected == square) {
                _gameState.update { it.copy(selectedSquare = null, legalTargetsForSelected = emptySet()) }
            } else {
                val targets = ChessRules.legalMovesFrom(pos, square).map { it.to }.toSet()
                _gameState.update { it.copy(selectedSquare = square, legalTargetsForSelected = targets) }
            }
        } else {
            _gameState.update { it.copy(selectedSquare = null, legalTargetsForSelected = emptySet()) }
        }
    }

    fun onPieceDropped(from: Square, to: Square) {
        if (!isAuthorized()) return
        val current = _gameState.value
        if (current.pendingPromotion != null || isGameTerminal(current.gameStatus)) return
        if (from == to) {
            onSquareTapped(from)
            return
        }

        val pos = current.position
        val pieceAtFrom = pos.pieceAt(from)
        if (pieceAtFrom == null || pieceAtFrom.color != pos.turn) {
            return
        }

        val legalFrom = ChessRules.legalMovesFrom(pos, from)
        if (legalFrom.any { it.to == to }) {
            _hintMessage.value = null
            attemptMove(pos, from, to)
        } else {
            val targets = legalFrom.map { it.to }.toSet()
            _gameState.update { it.copy(selectedSquare = from, legalTargetsForSelected = targets) }
        }
    }

    fun playBestMove() {
        if (!isAuthorized()) return
        val current = _gameState.value
        if (current.pendingPromotion != null || isGameTerminal(current.gameStatus)) return
        if (current.position.turn != current.myColor) return

        val matchingAnalysis = engine.analysis.value?.takeIf { it.fen == current.fen } ?: run {
            _hintMessage.value = "Waiting for REGALIA analysis..."
            return
        }
        val move = ChessRules.parseUciMove(current.position, matchingAnalysis.bestMoveUci) ?: return
        _hintMessage.value = null
        commitMove(move, isAssistantSuggested = true)
    }

    fun selectPromotion(pieceType: PieceType) {
        if (!isAuthorized()) return
        val promo = _gameState.value.pendingPromotion ?: return
        val pos = _gameState.value.position
        val matchingMove = ChessRules.legalMovesFrom(pos, promo.from)
            .firstOrNull { it.to == promo.to && it.promotion == pieceType }
        _gameState.update { it.copy(pendingPromotion = null) }
        if (matchingMove != null) {
            commitMove(matchingMove, isAssistantSuggested = false)
        }
    }

    fun cancelPromotion() {
        _gameState.update {
            it.copy(pendingPromotion = null, selectedSquare = null, legalTargetsForSelected = emptySet())
        }
    }

    fun undoMove() {
        if (!isAuthorized()) return
        val current = _gameState.value
        if (current.moveHistory.isEmpty()) return

        val last = current.moveHistory.last()
        decrementRepetition(current.position)
        val remaining = current.moveHistory.dropLast(1)
        val restoredPos = ChessRules.fromFen(last.fenBefore)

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
        persistCurrentGame()
        triggerAnalysisIfNeeded()
    }

    fun resetBoard() {
        if (!isAuthorized()) return
        applyColorReset(_gameState.value.myColor, persistSnapshot = true)
    }

    fun updateSearchDepth(depth: Int) {
        val clamped = depth.coerceIn(4, 20)
        scope.launch {
            settingsRepository.setSearchDepth(clamped)
            triggerAnalysisIfNeeded(depthOverride = clamped)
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
            triggerAnalysisIfNeeded(multiPvOverride = if (enabled) 3 else 1)
        }
    }

    fun updateEnableOpeningDetector(enabled: Boolean) {
        scope.launch { settingsRepository.setEnableOpeningDetector(enabled) }
    }

    fun updateEnableThreatDetection(enabled: Boolean) {
        scope.launch { settingsRepository.setEnableThreatDetection(enabled) }
    }

    fun updateEnableBlunderDetection(enabled: Boolean) {
        scope.launch {
            settingsRepository.setEnableBlunderDetection(enabled)
            triggerAnalysisIfNeeded(
                blunderOverride = enabled,
                accuracyOverride = settingsFlow.value.enableAccuracyComparison
            )
        }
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
        scope.launch {
            settingsRepository.setEnableAccuracyComparison(enabled)
            triggerAnalysisIfNeeded(
                blunderOverride = settingsFlow.value.enableBlunderDetection,
                accuracyOverride = enabled
            )
        }
    }

    fun retryEngine() {
        if (!isAuthorized()) return
        _hintMessage.value = null
        engine.retryInitialization()
        triggerAnalysisIfNeeded()
    }

    fun analyzeNow() {
        if (!isAuthorized()) return
        _hintMessage.value = null
        triggerAnalysisIfNeeded()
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

    private fun attemptMove(
        pos: ChessPosition,
        from: Square,
        to: Square
    ) {
        val candidates = ChessRules.legalMovesFrom(pos, from).filter { it.to == to }
        if (candidates.isEmpty()) return

        if (candidates.any { it.promotion != null }) {
            _gameState.update {
                it.copy(
                    pendingPromotion = PendingPromotion(from, to, pos.turn),
                    selectedSquare = null,
                    legalTargetsForSelected = emptySet()
                )
            }
            return
        }

        commitMove(candidates.first(), isAssistantSuggested = false)
    }

    private fun commitMove(
        move: ChessMove,
        isAssistantSuggested: Boolean
    ) {
        val current = _gameState.value
        val pos = current.position
        val movedColor = pos.turn
        val legal = ChessRules.legalMoves(pos)
        val fenBefore = current.fen
        val nextPos = ChessRules.applyMove(pos, move)
        val fenAfter = ChessRules.toFen(nextPos)
        val san = ChessRules.toSan(pos, move, legal, nextPos)
        val captured = extractCapturedPiece(pos, move)
        incrementRepetition(nextPos)

        val moveIndex = current.moveHistory.size
        val newHistory = current.moveHistory + MoveRecord(
            move = move,
            san = san,
            fenBefore = fenBefore,
            fenAfter = fenAfter,
            capturedPiece = captured,
            movedColor = movedColor,
            isAssistantSuggested = isAssistantSuggested
        )

        val settings = settingsFlow.value
        pendingAssessmentTarget = if (settings.enableBlunderDetection || settings.enableAccuracyComparison) {
            PendingAssessmentTarget(
                fenBefore = fenBefore,
                fenAfter = fenAfter,
                moveIndex = moveIndex,
                playedUci = move.toUci(),
                playedSan = san,
                movedColor = movedColor
            )
        } else {
            null
        }

        val status = ChessRules.evaluateStatus(nextPos, positionCounts)
        val (capW, capB, adv) = computeCapturesAndAdvantage(current.initialFen, nextPos, newHistory)

        _hintMessage.value = null
        _gameState.value = current.copy(
            position = nextPos,
            fen = fenAfter,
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

        persistCurrentGame()
        triggerAnalysisIfNeeded()
    }

    private fun persistCurrentGame() {
        val store = autoGameStore ?: return
        val state = _gameState.value
        val snapshot = PersistedGameSnapshot(
            myColor = state.myColor,
            initialFen = state.initialFen,
            movesUci = state.moveHistory.map { it.move.toUci() },
            assistantFlags = state.moveHistory.map { it.isAssistantSuggested },
            updatedAtMillis = System.currentTimeMillis()
        )
        scope.launch { store.saveSnapshot(snapshot) }
    }

    private fun restoreSnapshotInternal(snapshot: PersistedGameSnapshot): Boolean {
        val startParsed = ChessRules.validateAndParseFen(snapshot.initialFen)
            as? ChessRules.FenValidationResult.Valid ?: return false

        positionCounts.clear()
        positionEvaluations.clear()
        pendingAssessmentTarget = null

        var pos = startParsed.position
        positionCounts[pos.repetitionKey()] = 1
        val rebuiltHistory = mutableListOf<MoveRecord>()

        for ((index, uci) in snapshot.movesUci.withIndex()) {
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
                isAssistantSuggested = snapshot.assistantFlags.getOrElse(index) { false }
            )
            pos = next
        }

        val status = ChessRules.evaluateStatus(pos, positionCounts)
        val (capW, capB, adv) = computeCapturesAndAdvantage(snapshot.initialFen, pos, rebuiltHistory)
        _gameState.value = ChessGameState(
            myColor = snapshot.myColor,
            initialFen = snapshot.initialFen,
            position = pos,
            fen = ChessRules.toFen(pos),
            moveHistory = rebuiltHistory,
            gameStatus = status,
            lastMove = rebuiltHistory.lastOrNull()?.move,
            capturedByWhite = capW,
            capturedByBlack = capB,
            materialAdvantageWhite = adv
        )
        return true
    }

    private fun recordEvaluationAndAssessMove(analysis: EngineAnalysis) {
        val settings = settingsFlow.value
        val needsAssessments = settings.enableBlunderDetection || settings.enableAccuracyComparison
        if (!needsAssessments) return

        val stored = StoredPositionEval(
            cpScoreWhite = analysis.cpScoreWhite,
            mateInMovesWhite = analysis.mateInMovesWhite,
            bestMoveUci = analysis.bestMoveUci,
            bestMoveSan = analysis.bestMoveSan
        )
        positionEvaluations[analysis.fen] = stored
        if (positionEvaluations.size > 120) {
            val firstKey = positionEvaluations.keys.firstOrNull()
            if (firstKey != null) positionEvaluations.remove(firstKey)
        }

        val target = pendingAssessmentTarget ?: return
        if (analysis.fen != target.fenAfter) return
        if (!analysis.isComplete && analysis.depth < settings.searchDepth.coerceAtMost(6)) return

        val evalBefore = positionEvaluations[target.fenBefore] ?: return

        val assessment = ChessAnalysisInsights.evaluateMoveQuality(
            playedUci = target.playedUci,
            playedSan = target.playedSan,
            evalBeforeWhiteCp = evalBefore.cpScoreWhite,
            evalBeforeMateWhite = evalBefore.mateInMovesWhite,
            expectedBestUci = evalBefore.bestMoveUci,
            expectedBestSan = evalBefore.bestMoveSan,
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
        val evalBefore = positionEvaluations[rec.fenBefore] ?: return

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

    private fun triggerAnalysisIfNeeded(
        depthOverride: Int? = null,
        multiPvOverride: Int? = null,
        blunderOverride: Boolean? = null,
        accuracyOverride: Boolean? = null
    ) {
        if (!isAuthorized()) {
            engine.stopAnalysis()
            return
        }
        val state = _gameState.value
        if (isGameTerminal(state.gameStatus)) {
            engine.stopAnalysis()
            return
        }
        val currentSettings = settingsFlow.value
        val depth = depthOverride ?: currentSettings.searchDepth
        val isMyTurn = state.position.turn == state.myColor
        val blunderEnabled = blunderOverride ?: currentSettings.enableBlunderDetection
        val accuracyEnabled = accuracyOverride ?: currentSettings.enableAccuracyComparison
        val needsOpponentEval = blunderEnabled || accuracyEnabled

        if (isMyTurn) {
            val multiPv = multiPvOverride ?: if (currentSettings.enableTop3Moves) 3 else 1
            engine.analyzePosition(state.position, depth, multiPv)
        } else if (needsOpponentEval) {
            engine.analyzePosition(state.position, depth, 1)
        } else {
            engine.stopAnalysis()
        }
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
