package com.example

import com.example.chess.ChessPosition
import com.example.chess.ChessRules
import com.example.chess.MoveQuality
import com.example.chess.PieceColor
import com.example.chess.Square
import com.example.data.AssistantSettings
import com.example.data.AssistantSettingsStore
import com.example.data.BlunderSensitivity
import com.example.data.BoardThemeId
import com.example.data.SavedGameSlot
import com.example.data.SavedGamesStore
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

    override suspend fun setEnableFenImportExport(enabled: Boolean) {
        _settings.update { it.copy(enableFenImportExport = enabled) }
    }

    override suspend fun setEnableGameSaveSlots(enabled: Boolean) {
        _settings.update { it.copy(enableGameSaveSlots = enabled) }
    }
}

private class InMemorySavedGamesStore : SavedGamesStore {
    private val _slots = MutableStateFlow<List<SavedGameSlot>>(emptyList())
    override val savedGamesFlow: StateFlow<List<SavedGameSlot>> = _slots.asStateFlow()

    override suspend fun saveSlot(slot: SavedGameSlot) {
        _slots.value = (_slots.value.filterNot { it.id == slot.id } + slot)
            .sortedByDescending { it.updatedAtMillis }
    }

    override suspend fun renameSlot(id: String, newName: String) {
        _slots.value = _slots.value.map {
            if (it.id == id) it.copy(name = newName.trim()) else it
        }
    }

    override suspend fun deleteSlot(id: String) {
        _slots.value = _slots.value.filterNot { it.id == id }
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
    fun playingAsWhiteNeverAutoExecutesMyMoveAndAcceptsOnlyOpponentMoves() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val engine = RecordingEngineClient()
        val settings = InMemorySettingsStore()
        val controller = ShadowChessController(engine, settings, scope, InMemorySavedGamesStore(), Dispatchers.Unconfined)

        // Default: myColor = White, locked at bottom (isBoardFlipped = false), Top 3 enabled
        assertEquals(PieceColor.WHITE, controller.uiState.value.game.myColor)
        assertEquals(PieceColor.BLACK, controller.uiState.value.game.opponentColor)
        assertFalse(controller.uiState.value.game.isBoardFlipped)
        assertEquals(3, engine.lastRequestedMultiPv)
        assertEquals(3, controller.uiState.value.engineAnalysis?.candidateMoves?.size)

        // User cannot touch or move White's own pieces
        assertFalse(controller.canInteractPieceAt(Square.fromAlgebraic("e2")!!))
        controller.onSquareTapped(Square.fromAlgebraic("e2")!!)
        assertNull(controller.uiState.value.game.selectedSquare)
        controller.onPieceDropped(Square.fromAlgebraic("d2")!!, Square.fromAlgebraic("d4")!!)
        assertEquals(0, controller.uiState.value.game.moveHistory.size)

        // User enters ONLY Black's reply (c7 -> c5); trigger a significant eval drop (+260cp) to verify blunder detection
        engine.nextEvalWhiteCp = 290
        assertTrue(controller.canInteractPieceAt(Square.fromAlgebraic("c7")!!))
        controller.onSquareTapped(Square.fromAlgebraic("c7")!!)
        assertTrue(Square.fromAlgebraic("c5")!! in controller.uiState.value.game.legalTargetsForSelected)
        controller.onSquareTapped(Square.fromAlgebraic("c5")!!)

        val history = controller.uiState.value.game.moveHistory
        assertEquals(2, history.size)
        assertTrue(history[0].isAssistantSuggested)
        assertFalse(history[1].isAssistantSuggested)
        assertEquals("c5", history[1].san)
        assertFalse(controller.uiState.value.game.isBoardFlipped)

        // Blunder & accuracy assessment detected + Opening detected (Sicilian Defense)
        val assessment = controller.uiState.value.lastMoveAssessment
        assertNotNull(assessment)
        assertEquals(MoveQuality.BLUNDER, assessment!!.quality)
        assertEquals("Sicilian Defense", controller.uiState.value.detectedOpening?.name)

        // Adjusting sensitivity to Relaxed (320cp) downgrades a 260cp loss to Mistake
        controller.updateBlunderSensitivity(BlunderSensitivity.RELAXED)
        assertEquals(MoveQuality.MISTAKE, controller.uiState.value.lastMoveAssessment?.quality)

        // Paired undo returns cleanly to start position
        controller.undoMove()
        assertEquals(0, controller.uiState.value.game.moveHistory.size)
        assertEquals(ChessRules.INITIAL_FEN, controller.uiState.value.game.fen)
    }

    @Test
    fun playingAsBlackLocksBlackAtBottomWaitsForWhiteOpponentMoveAndResetsOnColorChange() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val engine = RecordingEngineClient()
        val settings = InMemorySettingsStore()
        val controller = ShadowChessController(engine, settings, scope, InMemorySavedGamesStore(), Dispatchers.Unconfined)

        val initialAnalyzeCount = engine.analyzedFens.size
        controller.selectMyColor(PieceColor.BLACK)

        assertEquals(PieceColor.BLACK, controller.uiState.value.game.myColor)
        assertTrue(controller.uiState.value.game.isBoardFlipped)
        assertEquals(0, controller.uiState.value.game.moveHistory.size)
        assertEquals(initialAnalyzeCount, engine.analyzedFens.size)

        // Enter opponent (White) move e2 -> e4
        controller.onPieceDropped(Square.fromAlgebraic("e2")!!, Square.fromAlgebraic("e4")!!)
        assertEquals(1, controller.uiState.value.game.moveHistory.size)
        assertEquals("e4", controller.uiState.value.game.moveHistory[0].san)
        assertEquals(PieceColor.BLACK, controller.uiState.value.game.position.turn)
        assertTrue(controller.uiState.value.game.isBoardFlipped)
        assertNotNull(controller.uiState.value.recommendedMoveExplanation)

        // Next White opponent move (g1 -> f3) commits Black's suggested move + Nf3
        controller.onPieceDropped(Square.fromAlgebraic("g1")!!, Square.fromAlgebraic("f3")!!)
        assertEquals(3, controller.uiState.value.game.moveHistory.size)
        assertTrue(controller.uiState.value.game.isBoardFlipped)

        // Switching color resets board completely
        controller.selectMyColor(PieceColor.WHITE)
        assertEquals(PieceColor.WHITE, controller.uiState.value.game.myColor)
        assertFalse(controller.uiState.value.game.isBoardFlipped)
        assertEquals(0, controller.uiState.value.game.moveHistory.size)
    }

    @Test
    fun fenImportAndSavedGameSlotsAndFeatureTogglesWorkProperly() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val engine = RecordingEngineClient()
        val settings = InMemorySettingsStore()
        val savedStore = InMemorySavedGamesStore()
        val controller = ShadowChessController(engine, settings, scope, savedStore, Dispatchers.Unconfined)

        // Invalid FEN is rejected cleanly
        val invalidRes = controller.importFen("8/8/8/8/8/8/8/8 w - - 0 1")
        assertTrue(invalidRes is FenImportOutcome.Invalid)

        // Valid FEN loads and computes board material advantage (White up a Rook +5)
        val validFen = "4k3/8/8/8/8/8/8/4K2R w K - 0 1"
        assertEquals(FenImportOutcome.Success, controller.importFen(validFen))
        assertEquals(5, controller.uiState.value.game.materialAdvantageWhite)
        assertEquals(validFen, controller.uiState.value.game.fen)

        // Save, rename, reset, reopen, and delete saved slot
        assertTrue(controller.saveCurrentGame("Rook Endgame"))
        assertEquals(1, controller.uiState.value.savedGames.size)
        val slotId = controller.uiState.value.savedGames.first().id

        controller.renameSavedGame(slotId, "Renamed Rook Endgame")
        assertEquals("Renamed Rook Endgame", controller.uiState.value.savedGames.first().name)

        controller.resetBoard()
        assertEquals(ChessRules.INITIAL_FEN, controller.uiState.value.game.fen)

        assertTrue(controller.loadSavedGame(slotId))
        assertEquals(validFen, controller.uiState.value.game.fen)

        controller.deleteSavedGame(slotId)
        assertTrue(controller.uiState.value.savedGames.isEmpty())

        // Disabling features turns off MultiPV 3 and hides insights without losing existing settings
        controller.updateSearchDepth(16)
        controller.updateBoardTheme(BoardThemeId.OBSIDIAN_GOLD)
        controller.updateEnableTop3Moves(false)
        assertEquals(1, engine.lastRequestedMultiPv)
        controller.updateEnableMoveExplanations(false)
        assertNull(controller.uiState.value.recommendedMoveExplanation)
        controller.updateEnableThreatDetection(false)
        assertTrue(controller.uiState.value.detectedThreats.isEmpty())
        controller.updateEnableOpeningDetector(false)
        assertNull(controller.uiState.value.detectedOpening)

        // Existing settings remain intact
        assertEquals(16, controller.uiState.value.settings.searchDepth)
        assertEquals(BoardThemeId.OBSIDIAN_GOLD, controller.uiState.value.settings.boardTheme)
    }

    @Test
    fun engineErrorPreventsFakeMovesAndRecoversOnRetry() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val engine = RecordingEngineClient()
        val settings = InMemorySettingsStore()
        val controller = ShadowChessController(engine, settings, scope, InMemorySavedGamesStore(), Dispatchers.Unconfined)

        engine.emitError("WASM init failed")
        assertFalse(controller.canInteractPieceAt(Square.fromAlgebraic("c7")!!))
        controller.onPieceDropped(Square.fromAlgebraic("c7")!!, Square.fromAlgebraic("c5")!!)
        assertEquals(0, controller.uiState.value.game.moveHistory.size)
        assertNotNull(controller.uiState.value.assistantHintMessage)

        controller.retryEngine()
        assertNotNull(controller.uiState.value.engineAnalysis)
    }
}
