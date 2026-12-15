package com.example

import com.example.chess.ChessPosition
import com.example.chess.ChessRules
import com.example.chess.MoveQuality
import com.example.chess.PieceColor
import com.example.chess.Square
import com.example.data.AssistantSettings
import com.example.data.AssistantSettingsStore
import com.example.data.AutoGameStateStore
import com.example.data.BlunderSensitivity
import com.example.data.BoardThemeId
import com.example.data.PersistedGameSnapshot
import com.example.engine.CandidateMove
import com.example.engine.ChessEngineClient
import com.example.engine.EngineAnalysis
import com.example.engine.EngineStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private class InMemorySettingsStore : AssistantSettingsStore {
    private val _settings = MutableStateFlow(AssistantSettings())
    override val settingsFlow: StateFlow<AssistantSettings> = _settings.asStateFlow()

    override suspend fun setMyColor(color: PieceColor) {
        _settings.update { it.copy(myColor = color) }
    }

    override suspend fun setSearchDepth(depth: Int) {
        _settings.update { it.copy(searchDepth = depth.coerceIn(4, 20)) }
    }

    override suspend fun setBoardTheme(theme: BoardThemeId) {
        _settings.update { it.copy(boardTheme = theme) }
    }

    override suspend fun setShowCoordinates(show: Boolean) {
        _settings.update { it.copy(showCoordinates = show) }
    }

    override suspend fun setShowBestMoveArrow(show: Boolean) {
        _settings.update { it.copy(showBestMoveArrow = show) }
    }

    override suspend fun setEnableTop3Moves(enabled: Boolean) {
        _settings.update { it.copy(enableTop3Moves = enabled) }
    }

    override suspend fun setEnableOpeningDetector(enabled: Boolean) {
        _settings.update { it.copy(enableOpeningDetector = enabled) }
    }

    override suspend fun setEnableThreatDetection(enabled: Boolean) {
        _settings.update { it.copy(enableThreatDetection = enabled) }
    }

    override suspend fun setEnableBlunderDetection(enabled: Boolean) {
        _settings.update { it.copy(enableBlunderDetection = enabled) }
    }

    override suspend fun setBlunderSensitivity(sensitivity: BlunderSensitivity) {
        _settings.update { it.copy(blunderSensitivity = sensitivity) }
    }

    override suspend fun setEnableMoveExplanations(enabled: Boolean) {
        _settings.update { it.copy(enableMoveExplanations = enabled) }
    }

    override suspend fun setEnableCapturedAdvantagePanel(enabled: Boolean) {
        _settings.update { it.copy(enableCapturedAdvantagePanel = enabled) }
    }

    override suspend fun setEnableAccuracyComparison(enabled: Boolean) {
        _settings.update { it.copy(enableAccuracyComparison = enabled) }
    }
}

private class InMemoryAutoGameStore : AutoGameStateStore {
    var currentSnapshot: PersistedGameSnapshot? = null

    override fun loadSnapshot(): PersistedGameSnapshot? = currentSnapshot

    override suspend fun saveSnapshot(snapshot: PersistedGameSnapshot) {
        currentSnapshot = snapshot
    }

    override suspend fun clearSnapshot() {
        currentSnapshot = null
    }
}

private class RecordingEngineClient : ChessEngineClient {
    private val _status = MutableStateFlow<EngineStatus>(EngineStatus.Ready("Stockfish 19 Lite WASM"))
    override val status: StateFlow<EngineStatus> = _status.asStateFlow()

    private val _analysis = MutableStateFlow<EngineAnalysis?>(null)
    override val analysis: StateFlow<EngineAnalysis?> = _analysis.asStateFlow()

    val analyzedFens = mutableListOf<String>()
    var lastRequestedMultiPv: Int = 1
    var nextEvalWhiteCp: Int = 30
    var newGameCount: Int = 0
    var stopCount: Int = 0

    override fun analyzePosition(position: ChessPosition, depth: Int, multiPv: Int) {
        val fen = ChessRules.toFen(position)
        analyzedFens += fen
        lastRequestedMultiPv = multiPv
        val legal = ChessRules.legalMoves(position)
        val ordered = mutableListOf<com.example.chess.ChessMove>()
        val preferred = listOf("e2e4", "d2d4", "g1f3", "e7e5", "c7c5", "g8f6")
            .mapNotNull { uci -> legal.firstOrNull { it.toUci() == uci } }
        ordered += preferred
        for (m in legal) {
            if (m !in ordered) ordered += m
        }
        val first = ordered.firstOrNull() ?: return
        val next = ChessRules.applyMove(position, first)
        val san = ChessRules.toSan(position, first, legal, next)
        val oppReply = ChessRules.legalMoves(next).firstOrNull()
        val oppReplySan = oppReply?.let {
            val nn = ChessRules.applyMove(next, it)
            ChessRules.toSan(next, it, ChessRules.legalMoves(next), nn)
        }
        val pvUci = listOfNotNull(first.toUci(), oppReply?.toUci())
        val pvSan = listOfNotNull(san, oppReplySan)

        val candidates = if (multiPv > 1) {
            ordered.take(multiPv).mapIndexed { idx, move ->
                val n = ChessRules.applyMove(position, move)
                val s = ChessRules.toSan(position, move, legal, n)
                CandidateMove(
                    rank = idx + 1,
                    moveUci = move.toUci(),
                    moveSan = s,
                    scoreText = "+0.${30 - idx * 8}",
                    cpScoreWhite = nextEvalWhiteCp - idx * 8,
                    depth = depth
                )
            }
        } else {
            emptyList()
        }

        _analysis.value = EngineAnalysis(
            fen = fen,
            depth = depth,
            bestMoveUci = first.toUci(),
            bestMoveSan = san,
            scoreText = "+0.30",
            cpScoreWhite = nextEvalWhiteCp,
            pvUci = pvUci,
            pvSan = pvSan,
            candidateMoves = candidates,
            isComplete = true
        )
    }

    fun emitError(msg: String) {
        _status.value = EngineStatus.Error(msg)
        _analysis.value = null
    }

    override fun stopAnalysis() { stopCount++ }
    override fun newGame() {
        newGameCount++
        _analysis.value = null
    }
    override fun retryInitialization() { _status.value = EngineStatus.Ready("Stockfish 19 Lite WASM") }
    override fun release() {}
}

class ShadowChessControllerTest {

    @Test
    fun advancedFeaturesDefaultToOffOnFreshInstallAndDoNotConsumeExtraResources() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val engine = RecordingEngineClient()
        val settings = InMemorySettingsStore()
        val autoStore = InMemoryAutoGameStore()
        val controller = ShadowChessController(engine, settings, scope, autoStore, Dispatchers.Unconfined)

        val s = controller.uiState.value.settings
        assertFalse(s.enableTop3Moves)
        assertFalse(s.enableOpeningDetector)
        assertFalse(s.enableThreatDetection)
        assertFalse(s.enableBlunderDetection)
        assertFalse(s.enableCapturedAdvantagePanel)
        assertFalse(s.enableAccuracyComparison)
        assertFalse(s.enableMoveExplanations)

        // Stockfish uses MultiPV 1 when Top 3 is OFF
        assertEquals(1, engine.lastRequestedMultiPv)
        assertTrue(controller.uiState.value.engineAnalysis?.candidateMoves.orEmpty().isEmpty())
        assertNull(controller.uiState.value.detectedOpening)
        assertTrue(controller.uiState.value.detectedThreats.isEmpty())
        assertNull(controller.uiState.value.recommendedMoveExplanation)

        // Making a White move switches to opponent's turn: Stockfish stops instead of wasting opponent-turn search
        val stopBefore = engine.stopCount
        controller.onPieceDropped(Square.fromAlgebraic("d2")!!, Square.fromAlgebraic("d4")!!)
        assertTrue(engine.stopCount > stopBefore)
    }

    @Test
    fun whiteWorkflowAllowsAnyLegalMoveOrPlayBestWithoutForcingBestMove() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val engine = RecordingEngineClient()
        val settings = InMemorySettingsStore()
        val autoStore = InMemoryAutoGameStore()
        val controller = ShadowChessController(engine, settings, scope, autoStore, Dispatchers.Unconfined)

        // Default White: White makes the first move; orientation locked to bottom
        assertEquals(PieceColor.WHITE, controller.uiState.value.game.myColor)
        assertFalse(controller.uiState.value.game.isBoardFlipped)
        assertEquals("e2e4", controller.uiState.value.engineAnalysis?.bestMoveUci)

        // User chooses their OWN legal move (d2 -> d4) instead of Stockfish's e2e4 recommendation
        assertTrue(controller.canInteractPieceAt(Square.fromAlgebraic("d2")!!))
        controller.onPieceDropped(Square.fromAlgebraic("d2")!!, Square.fromAlgebraic("d4")!!)
        assertEquals(1, controller.uiState.value.game.moveHistory.size)
        assertEquals("d4", controller.uiState.value.game.moveHistory[0].san)
        assertFalse(controller.uiState.value.game.moveHistory[0].isAssistantSuggested)
        assertEquals(PieceColor.BLACK, controller.uiState.value.game.position.turn)

        // Enter opponent's Black reply manually (d7 -> d5)
        assertTrue(controller.canInteractPieceAt(Square.fromAlgebraic("d7")!!))
        controller.onSquareTapped(Square.fromAlgebraic("d7")!!)
        controller.onSquareTapped(Square.fromAlgebraic("d5")!!)
        assertEquals(2, controller.uiState.value.game.moveHistory.size)
        assertEquals(PieceColor.WHITE, controller.uiState.value.game.position.turn)

        // On White's next turn, tap Play Best
        assertNotNull(controller.uiState.value.engineAnalysis)
        controller.playBestMove()
        assertEquals(3, controller.uiState.value.game.moveHistory.size)
        assertTrue(controller.uiState.value.game.moveHistory[2].isAssistantSuggested)
        assertEquals(PieceColor.BLACK, controller.uiState.value.game.position.turn)

        // Single-ply undo restores to before Play Best
        controller.undoMove()
        assertEquals(2, controller.uiState.value.game.moveHistory.size)
        assertEquals(PieceColor.WHITE, controller.uiState.value.game.position.turn)
    }

    @Test
    fun blackWorkflowWaitsForWhiteOpponentMoveThenAllowsPlayBestOrManualLegalMove() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val engine = RecordingEngineClient()
        val settings = InMemorySettingsStore()
        val autoStore = InMemoryAutoGameStore()
        val controller = ShadowChessController(engine, settings, scope, autoStore, Dispatchers.Unconfined)

        controller.selectMyColor(PieceColor.BLACK)
        assertEquals(PieceColor.BLACK, controller.uiState.value.game.myColor)
        assertTrue(controller.uiState.value.game.isBoardFlipped)
        assertEquals(PieceColor.WHITE, controller.uiState.value.game.position.turn)
        assertTrue(controller.canInteractPieceAt(Square.fromAlgebraic("e2")!!))

        // Play Best is ignored on opponent's turn
        controller.playBestMove()
        assertEquals(0, controller.uiState.value.game.moveHistory.size)

        // Enter opponent's White opening move (e2 -> e4)
        controller.onPieceDropped(Square.fromAlgebraic("e2")!!, Square.fromAlgebraic("e4")!!)
        assertEquals(1, controller.uiState.value.game.moveHistory.size)
        assertEquals(PieceColor.BLACK, controller.uiState.value.game.position.turn)
        assertNotNull(controller.uiState.value.engineAnalysis)

        // Black can either tap Play Best or move any legal Black piece (e.g. c7 -> c5)
        controller.onPieceDropped(Square.fromAlgebraic("c7")!!, Square.fromAlgebraic("c5")!!)
        assertEquals(2, controller.uiState.value.game.moveHistory.size)
        assertEquals("c5", controller.uiState.value.game.moveHistory[1].san)
        assertEquals(PieceColor.WHITE, controller.uiState.value.game.position.turn)
        assertTrue(controller.uiState.value.game.isBoardFlipped)
    }

    @Test
    fun automaticGamePersistenceRestoresColorMovesAndCapturedPiecesAcrossRestart() {
        val scope1 = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val autoStore = InMemoryAutoGameStore()
        val c1 = ShadowChessController(
            RecordingEngineClient(),
            InMemorySettingsStore(),
            scope1,
            autoStore,
            Dispatchers.Unconfined
        )

        c1.selectMyColor(PieceColor.BLACK)
        c1.onPieceDropped(Square.fromAlgebraic("e2")!!, Square.fromAlgebraic("e4")!!)
        c1.onPieceDropped(Square.fromAlgebraic("d7")!!, Square.fromAlgebraic("d5")!!)
        c1.onPieceDropped(Square.fromAlgebraic("e4")!!, Square.fromAlgebraic("d5")!!) // White captures d5 pawn
        assertEquals(3, c1.uiState.value.game.moveHistory.size)
        assertEquals(1, c1.uiState.value.game.capturedByWhite.size)
        assertEquals(1, c1.uiState.value.game.materialAdvantageWhite)

        // Simulate app closure / crash / reboot: create new controller using the same persisted store
        val scope2 = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val c2 = ShadowChessController(
            RecordingEngineClient(),
            InMemorySettingsStore(),
            scope2,
            autoStore,
            Dispatchers.Unconfined
        )

        assertEquals(PieceColor.BLACK, c2.uiState.value.game.myColor)
        assertTrue(c2.uiState.value.game.isBoardFlipped)
        assertEquals(3, c2.uiState.value.game.moveHistory.size)
        assertEquals(listOf("e4", "d5", "exd5"), c2.uiState.value.game.moveHistory.map { it.san })
        assertEquals(1, c2.uiState.value.game.capturedByWhite.size)
        assertEquals(1, c2.uiState.value.game.materialAdvantageWhite)
        assertEquals(c1.uiState.value.game.fen, c2.uiState.value.game.fen)
    }

    @Test
    fun enabledAdvancedFeaturesWorkProperlyAndDetectBlunders() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val engine = RecordingEngineClient()
        val settings = InMemorySettingsStore()
        val controller = ShadowChessController(engine, settings, scope, InMemoryAutoGameStore(), Dispatchers.Unconfined)

        controller.updateEnableTop3Moves(true)
        controller.updateEnableOpeningDetector(true)
        controller.updateEnableThreatDetection(true)
        controller.updateEnableBlunderDetection(true)
        controller.updateEnableMoveExplanations(true)
        controller.updateEnableAccuracyComparison(true)
        controller.updateEnableCapturedAdvantagePanel(true)

        assertEquals(3, engine.lastRequestedMultiPv)
        assertEquals(3, controller.uiState.value.engineAnalysis?.candidateMoves?.size)

        // White plays e2->e4 (+30cp), then Black plays g7->g5 (+290cp loss = Blunder at Standard 200cp)
        controller.onPieceDropped(Square.fromAlgebraic("e2")!!, Square.fromAlgebraic("e4")!!)
        engine.nextEvalWhiteCp = 290
        controller.onPieceDropped(Square.fromAlgebraic("g7")!!, Square.fromAlgebraic("g5")!!)

        val assessment = controller.uiState.value.lastMoveAssessment
        assertNotNull(assessment)
        assertEquals(MoveQuality.BLUNDER, assessment!!.quality)

        // Adjusting sensitivity to Relaxed (320cp) downgrades a 260cp loss to Mistake
        controller.updateBlunderSensitivity(BlunderSensitivity.RELAXED)
        assertEquals(MoveQuality.MISTAKE, controller.uiState.value.lastMoveAssessment?.quality)
    }

    @Test
    fun engineErrorStillAllowsManualMovesAndRecoversOnRetry() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val engine = RecordingEngineClient()
        val settings = InMemorySettingsStore()
        val controller = ShadowChessController(engine, settings, scope, InMemoryAutoGameStore(), Dispatchers.Unconfined)

        engine.emitError("WASM init failed")
        // Manual legal moves still work offline on the board
        assertTrue(controller.canInteractPieceAt(Square.fromAlgebraic("e2")!!))
        controller.playBestMove()
        assertEquals(0, controller.uiState.value.game.moveHistory.size)
        assertNotNull(controller.uiState.value.assistantHintMessage)

        controller.retryEngine()
        assertNotNull(controller.uiState.value.engineAnalysis)
    }

    @Test
    fun unauthorizedControllerBlocksMovesColorSelectionAndEngineAnalysis() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val engine = RecordingEngineClient()
        val settings = InMemorySettingsStore()
        var authorized = false
        val controller = ShadowChessController(
            engine = engine,
            settingsRepository = settings,
            scope = scope,
            autoGameStore = InMemoryAutoGameStore(),
            computeDispatcher = Dispatchers.Unconfined,
            isAuthorized = { authorized }
        )

        // Blocked while locked
        assertTrue(engine.analyzedFens.isEmpty())
        assertFalse(controller.canInteractPieceAt(Square.fromAlgebraic("e2")!!))
        controller.onPieceDropped(Square.fromAlgebraic("e2")!!, Square.fromAlgebraic("e4")!!)
        controller.playBestMove()
        controller.selectMyColor(PieceColor.BLACK)
        assertEquals(0, controller.uiState.value.game.moveHistory.size)
        assertEquals(PieceColor.WHITE, controller.uiState.value.game.myColor)

        // Unlocked after server confirmation
        authorized = true
        controller.analyzeNow()
        assertTrue(engine.analyzedFens.isNotEmpty())
        assertTrue(controller.canInteractPieceAt(Square.fromAlgebraic("e2")!!))
        controller.onPieceDropped(Square.fromAlgebraic("e2")!!, Square.fromAlgebraic("e4")!!)
        assertEquals(1, controller.uiState.value.game.moveHistory.size)

        // Revoked mid-session -> immediately blocks subsequent interactions
        authorized = false
        assertFalse(controller.canInteractPieceAt(Square.fromAlgebraic("e7")!!))
        controller.onPieceDropped(Square.fromAlgebraic("e7")!!, Square.fromAlgebraic("e5")!!)
        assertEquals(1, controller.uiState.value.game.moveHistory.size)
    }
}
