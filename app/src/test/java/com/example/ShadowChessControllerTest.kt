package com.example

import com.example.chess.ChessPosition
import com.example.chess.ChessRules
import com.example.chess.PieceColor
import com.example.chess.Square
import com.example.data.AssistantSettings
import com.example.data.AssistantSettingsStore
import com.example.data.BoardThemeId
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
}

private class RecordingEngineClient : ChessEngineClient {
    private val _status = MutableStateFlow<EngineStatus>(EngineStatus.Ready("Stockfish 19 Lite WASM"))
    override val status: StateFlow<EngineStatus> = _status.asStateFlow()

    private val _analysis = MutableStateFlow<EngineAnalysis?>(null)
    override val analysis: StateFlow<EngineAnalysis?> = _analysis.asStateFlow()

    val analyzedFens = mutableListOf<String>()
    var newGameCount: Int = 0
    var stopCount: Int = 0

    override fun analyzePosition(position: ChessPosition, depth: Int) {
        val fen = ChessRules.toFen(position)
        analyzedFens += fen
        val legal = ChessRules.legalMoves(position)
        // Prefer deterministic center pawn/knight moves when available so tests stay readable
        val preferred = listOf("e2e4", "d2d4", "e7e5", "c7c5", "g8f6", "g1f3")
            .firstNotNullOfOrNull { uci -> legal.firstOrNull { it.toUci() == uci } }
            ?: legal.firstOrNull()
            ?: return
        val next = ChessRules.applyMove(position, preferred)
        val san = ChessRules.toSan(position, preferred, legal, next)
        _analysis.value = EngineAnalysis(
            fen = fen,
            depth = depth,
            bestMoveUci = preferred.toUci(),
            bestMoveSan = san,
            scoreText = "+0.30",
            cpScoreWhite = 30,
            pvUci = listOf(preferred.toUci()),
            pvSan = listOf(san),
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
        val controller = ShadowChessController(engine, settings, scope)

        // Default: myColor = White, locked at bottom (isBoardFlipped = false)
        assertEquals(PieceColor.WHITE, controller.uiState.value.game.myColor)
        assertEquals(PieceColor.BLACK, controller.uiState.value.game.opponentColor)
        assertFalse(controller.uiState.value.game.isBoardFlipped)

        // Stockfish computes White's first recommendation without executing it on the board
        assertEquals(0, controller.uiState.value.game.moveHistory.size)
        assertEquals(PieceColor.WHITE, controller.uiState.value.game.position.turn)
        val firstRecommendation = controller.uiState.value.engineAnalysis
        assertNotNull(firstRecommendation)
        assertEquals(ChessRules.INITIAL_FEN, firstRecommendation!!.fen)

        // User cannot touch or move White's own pieces
        assertFalse(controller.canInteractPieceAt(Square.fromAlgebraic("e2")!!))
        controller.onSquareTapped(Square.fromAlgebraic("e2")!!)
        assertNull(controller.uiState.value.game.selectedSquare)
        controller.onPieceDropped(Square.fromAlgebraic("d2")!!, Square.fromAlgebraic("d4")!!)
        assertEquals(0, controller.uiState.value.game.moveHistory.size)

        // User enters ONLY Black's reply (c7 -> c5)
        assertTrue(controller.canInteractPieceAt(Square.fromAlgebraic("c7")!!))
        controller.onSquareTapped(Square.fromAlgebraic("c7")!!)
        assertTrue(Square.fromAlgebraic("c5")!! in controller.uiState.value.game.legalTargetsForSelected)
        controller.onSquareTapped(Square.fromAlgebraic("c5")!!)

        // Commits [White recommended move, Black c5], keeps orientation locked (not flipped), and triggers next analysis
        val history = controller.uiState.value.game.moveHistory
        assertEquals(2, history.size)
        assertTrue(history[0].isAssistantSuggested)
        assertEquals(PieceColor.WHITE, history[0].movedColor)
        assertFalse(history[1].isAssistantSuggested)
        assertEquals("c5", history[1].san)
        assertEquals(PieceColor.BLACK, history[1].movedColor)
        assertFalse(controller.uiState.value.game.isBoardFlipped)
        assertEquals(PieceColor.WHITE, controller.uiState.value.game.position.turn)
        assertEquals(controller.uiState.value.game.fen, controller.uiState.value.engineAnalysis?.fen)

        // Illegal opponent move (c5 -> c3) is ignored
        controller.onPieceDropped(Square.fromAlgebraic("c5")!!, Square.fromAlgebraic("c3")!!)
        assertEquals(2, controller.uiState.value.game.moveHistory.size)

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
        val controller = ShadowChessController(engine, settings, scope)

        val initialAnalyzeCount = engine.analyzedFens.size
        controller.selectMyColor(PieceColor.BLACK)

        // Orientation permanently locked with Black at bottom
        assertEquals(PieceColor.BLACK, controller.uiState.value.game.myColor)
        assertEquals(PieceColor.WHITE, controller.uiState.value.game.opponentColor)
        assertTrue(controller.uiState.value.game.isBoardFlipped)
        assertEquals(0, controller.uiState.value.game.moveHistory.size)
        // Waiting for White's first move; engine does not search White's turn
        assertEquals(initialAnalyzeCount, engine.analyzedFens.size)

        // Cannot drag or tap Black's own pieces
        assertFalse(controller.canInteractPieceAt(Square.fromAlgebraic("e7")!!))
        controller.onPieceDropped(Square.fromAlgebraic("e7")!!, Square.fromAlgebraic("e5")!!)
        assertEquals(0, controller.uiState.value.game.moveHistory.size)

        // Enter opponent (White) move e2 -> e4
        assertTrue(controller.canInteractPieceAt(Square.fromAlgebraic("e2")!!))
        controller.onPieceDropped(Square.fromAlgebraic("e2")!!, Square.fromAlgebraic("e4")!!)

        // Now turn is Black (user's turn), Stockfish suggests Black's reply WITHOUT executing it
        assertEquals(1, controller.uiState.value.game.moveHistory.size)
        assertEquals("e4", controller.uiState.value.game.moveHistory[0].san)
        assertEquals(PieceColor.BLACK, controller.uiState.value.game.position.turn)
        assertTrue(controller.uiState.value.game.isBoardFlipped)
        assertEquals(controller.uiState.value.game.fen, controller.uiState.value.engineAnalysis?.fen)

        // Next White opponent move (g1 -> f3) commits Black's suggested move + Nf3
        assertTrue(controller.canInteractPieceAt(Square.fromAlgebraic("g1")!!))
        controller.onPieceDropped(Square.fromAlgebraic("g1")!!, Square.fromAlgebraic("f3")!!)
        assertEquals(3, controller.uiState.value.game.moveHistory.size)
        assertTrue(controller.uiState.value.game.moveHistory[1].isAssistantSuggested)
        assertEquals("Nf3", controller.uiState.value.game.moveHistory[2].san)
        assertTrue(controller.uiState.value.game.isBoardFlipped)

        // Undo reverts paired (Black reply + White Nf3) back to 1. e4
        controller.undoMove()
        assertEquals(1, controller.uiState.value.game.moveHistory.size)
        assertEquals("e4", controller.uiState.value.game.moveHistory[0].san)

        // Switching color resets board completely
        controller.selectMyColor(PieceColor.WHITE)
        assertEquals(PieceColor.WHITE, controller.uiState.value.game.myColor)
        assertFalse(controller.uiState.value.game.isBoardFlipped)
        assertEquals(0, controller.uiState.value.game.moveHistory.size)
    }

    @Test
    fun engineErrorAndOverlayAndSettingsWorkCorrectly() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val engine = RecordingEngineClient()
        val settings = InMemorySettingsStore()
        val controller = ShadowChessController(engine, settings, scope)

        // Engine error prevents projecting a fake move on White's turn
        engine.emitError("WASM init failed")
        assertFalse(controller.canInteractPieceAt(Square.fromAlgebraic("c7")!!))
        controller.onPieceDropped(Square.fromAlgebraic("c7")!!, Square.fromAlgebraic("c5")!!)
        assertEquals(0, controller.uiState.value.game.moveHistory.size)
        assertNotNull(controller.uiState.value.assistantHintMessage)

        // Retry restores readiness
        controller.retryEngine()
        assertNotNull(controller.uiState.value.engineAnalysis)

        // Settings & overlay state transitions
        controller.updateSearchDepth(16)
        assertEquals(16, controller.uiState.value.settings.searchDepth)
        controller.updateBoardTheme(BoardThemeId.OBSIDIAN_GOLD)
        assertEquals(BoardThemeId.OBSIDIAN_GOLD, controller.uiState.value.settings.boardTheme)

        controller.setOverlayState(active = true, minimized = false)
        assertTrue(controller.uiState.value.isOverlayActive)
        assertFalse(controller.uiState.value.isOverlayMinimized)
        controller.setOverlayMinimized(true)
        assertTrue(controller.uiState.value.isOverlayMinimized)
        controller.setOverlayState(active = false)
        assertFalse(controller.uiState.value.isOverlayActive)
    }
}
