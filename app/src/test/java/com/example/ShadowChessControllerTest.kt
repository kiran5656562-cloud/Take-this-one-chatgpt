package com.example

import com.example.chess.ChessPosition
import com.example.chess.ChessRules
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
import org.junit.Assert.assertTrue
import org.junit.Test

private class InMemorySettingsStore : AssistantSettingsStore {
    private val _settings = MutableStateFlow(AssistantSettings())
    override val settingsFlow: StateFlow<AssistantSettings> = _settings.asStateFlow()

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

    override fun analyzePosition(position: ChessPosition, depth: Int) {
        val fen = ChessRules.toFen(position)
        val legal = ChessRules.legalMoves(position)
        val move = legal.firstOrNull() ?: return
        val next = ChessRules.applyMove(position, move)
        val san = ChessRules.toSan(position, move, legal, next)
        _analysis.value = EngineAnalysis(
            fen = fen,
            depth = depth,
            bestMoveUci = move.toUci(),
            bestMoveSan = san,
            scoreText = "+0.30",
            cpScoreWhite = 30,
            pvUci = listOf(move.toUci()),
            pvSan = listOf(san),
            isComplete = true
        )
    }

    fun emitError(msg: String) {
        _status.value = EngineStatus.Error(msg)
        _analysis.value = null
    }

    override fun stopAnalysis() {}
    override fun newGame() { _analysis.value = null }
    override fun retryInitialization() { _status.value = EngineStatus.Ready("Stockfish 19 Lite WASM") }
    override fun release() {}
}

class ShadowChessControllerTest {

    @Test
    fun gameplayMovesBestMoveUndoFlipResetAndOverlayStatesWork() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val engine = RecordingEngineClient()
        val settings = InMemorySettingsStore()
        val controller = ShadowChessController(engine, settings, scope)

        // Legal tap move: e2 -> e4
        controller.onSquareTapped(Square.fromAlgebraic("e2")!!)
        assertTrue(Square.fromAlgebraic("e4")!! in controller.uiState.value.game.legalTargetsForSelected)
        controller.onSquareTapped(Square.fromAlgebraic("e4")!!)
        assertEquals(1, controller.uiState.value.game.moveHistory.size)
        assertEquals("e4", controller.uiState.value.game.moveHistory[0].san)

        // Illegal move: e7 -> e4
        controller.onPieceDropped(Square.fromAlgebraic("e7")!!, Square.fromAlgebraic("e4")!!)
        assertEquals(1, controller.uiState.value.game.moveHistory.size)

        // Play suggested best move with one tap
        assertTrue(controller.playSuggestedBestMove())
        assertEquals(2, controller.uiState.value.game.moveHistory.size)

        // Flip board, update depth & theme
        controller.flipBoard()
        assertTrue(controller.uiState.value.game.isBoardFlipped)
        controller.updateSearchDepth(16)
        assertEquals(16, controller.uiState.value.settings.searchDepth)
        controller.updateBoardTheme(BoardThemeId.OBSIDIAN_GOLD)
        assertEquals(BoardThemeId.OBSIDIAN_GOLD, controller.uiState.value.settings.boardTheme)

        // Overlay active/minimized transitions
        controller.setOverlayState(active = true, minimized = false)
        assertTrue(controller.uiState.value.isOverlayActive)
        assertFalse(controller.uiState.value.isOverlayMinimized)
        controller.setOverlayMinimized(true)
        assertTrue(controller.uiState.value.isOverlayMinimized)
        controller.setOverlayState(active = false)
        assertFalse(controller.uiState.value.isOverlayActive)

        // Engine error prevents fake moves
        engine.emitError("WASM init failed")
        assertFalse(controller.playSuggestedBestMove())

        // Undo & Reset
        controller.undoMove()
        assertEquals(1, controller.uiState.value.game.moveHistory.size)
        controller.resetBoard()
        assertEquals(0, controller.uiState.value.game.moveHistory.size)
    }
}
