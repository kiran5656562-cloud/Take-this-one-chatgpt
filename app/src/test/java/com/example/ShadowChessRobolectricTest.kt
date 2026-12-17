package com.example

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.example.chess.ChessPosition
import com.example.chess.ChessRules
import com.example.chess.PieceColor
import com.example.chess.Square
import com.example.data.SettingsRepository
import com.example.engine.ChessEngineClient
import com.example.engine.EngineAnalysis
import com.example.engine.EngineStatus
import com.example.ui.overlay.FloatingOverlayContent
import com.example.ui.theme.ShadowChessTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private class FakeEngineClient : ChessEngineClient {
    private val _status = MutableStateFlow<EngineStatus>(EngineStatus.Ready("Vexron Tactical Engine"))
    override val status: StateFlow<EngineStatus> = _status.asStateFlow()

    private val _analysis = MutableStateFlow<EngineAnalysis?>(null)
    override val analysis: StateFlow<EngineAnalysis?> = _analysis.asStateFlow()

    var lastAnalyzedFen: String? = null
    var lastDepth: Int = 0
    var lastMultiPv: Int = 1

    override fun analyzePosition(position: ChessPosition, depth: Int, multiPv: Int) {
        val fen = ChessRules.toFen(position)
        lastAnalyzedFen = fen
        lastDepth = depth
        lastMultiPv = multiPv
        val legal = ChessRules.legalMoves(position)
        val firstMove = legal.firstOrNull()
        if (firstMove != null) {
            val next = ChessRules.applyMove(position, firstMove)
            val san = ChessRules.toSan(position, firstMove, legal, next)
            _analysis.value = EngineAnalysis(
                fen = fen,
                depth = depth,
                bestMoveUci = firstMove.toUci(),
                bestMoveSan = san,
                scoreText = "+0.25",
                cpScoreWhite = 25,
                pvUci = listOf(firstMove.toUci()),
                pvSan = listOf(san),
                isComplete = true
            )
        }
    }

    override fun stopAnalysis() {}
    override fun newGame() { _analysis.value = null }
    override fun retryInitialization() {}
    override fun release() {}
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ShadowChessRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun stockfishLocalAssetsAreBundledInApk() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val files = context.assets.list("stockfish")?.toSet().orEmpty()
        assertTrue(files.contains("engine.html"))
        assertTrue(files.contains("stockfish-19-lite-single.js"))
        assertTrue(files.contains("stockfish-19-lite-single.wasm"))
        assertTrue(files.contains("Copying.txt"))
    }

    @Test
    fun controllerSupportsWhiteAndBlackWorkflowsAndPlayBestWithLockedOrientation() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val engine = FakeEngineClient()
        val controller = ShadowChessController(engine, SettingsRepository(context), scope)

        // Default White: White moves first, board locked with White at bottom
        assertFalse(controller.uiState.value.game.isBoardFlipped)
        assertTrue(controller.canInteractPieceAt(Square.fromAlgebraic("e2")!!))
        controller.playBestMove()
        assertEquals(1, controller.uiState.value.game.moveHistory.size)

        // Switch to Black: board locked with Black at bottom, waits for White's move
        controller.selectMyColor(PieceColor.BLACK)
        assertTrue(controller.uiState.value.game.isBoardFlipped)
        assertEquals(0, controller.uiState.value.game.moveHistory.size)
        assertTrue(controller.canInteractPieceAt(Square.fromAlgebraic("e2")!!))

        controller.onPieceDropped(Square.fromAlgebraic("e2")!!, Square.fromAlgebraic("e4")!!)
        assertEquals(1, controller.uiState.value.game.moveHistory.size)
        assertEquals("e4", controller.uiState.value.game.moveHistory[0].san)
        assertTrue(controller.uiState.value.game.isBoardFlipped)

        controller.resetBoard()
        assertEquals(0, controller.uiState.value.game.moveHistory.size)
    }

    @Test
    fun overlayCanMinimizeRestoreCloseAndPlayBestMove() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val controller = ShadowChessController(FakeEngineClient(), SettingsRepository(context), scope)

        var minimized by mutableStateOf(false)
        var closed by mutableStateOf(false)
        var widthPresetCalled by mutableStateOf(0f)

        composeRule.setContent {
            val state = controller.uiState.value
            ShadowChessTheme {
                FloatingOverlayContent(
                    uiState = state,
                    isMinimized = minimized,
                    panelWidthDp = 320,
                    canInteractSquare = controller::canInteractPieceAt,
                    onSquareTap = controller::onSquareTapped,
                    onPieceDrop = controller::onPieceDropped,
                    onSelectPromotion = controller::selectPromotion,
                    onCancelPromotion = controller::cancelPromotion,
                    onSelectMyColor = controller::selectMyColor,
                    onPlayBestMove = controller::playBestMove,
                    onUndo = controller::undoMove,
                    onReset = controller::resetBoard,
                    onRetryEngine = controller::retryEngine,
                    onMinimize = { minimized = true },
                    onRestore = { minimized = false },
                    onClose = { closed = true },
                    onWindowDragStart = { 0 to 0 },
                    onWindowDragMove = { _, _, _, _ -> },
                    onResizeDragStart = { 900 },
                    onResizeDragMove = { _, _ -> },
                    onSetPresetSize = { widthPresetCalled = it }
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("expanded_floating_panel").assertIsDisplayed()
        composeRule.onNodeWithTag("overlay_drag_handle").assertIsDisplayed()
        composeRule.onNodeWithTag("overlay_resize_handle").assertIsDisplayed()
        composeRule.onNodeWithTag("play_best_move_button").assertIsDisplayed()
        composeRule.onNodeWithTag("flip_board_button").assertDoesNotExist()

        composeRule.onNodeWithTag("overlay_size_S").performClick()
        assertTrue(widthPresetCalled > 0f)

        composeRule.onNodeWithTag("overlay_minimize_button").performClick()
        composeRule.waitForIdle()
        assertTrue(minimized)
        composeRule.onNodeWithTag("minimized_floating_pill").assertIsDisplayed()

        composeRule.onNodeWithTag("minimized_close_button").performClick()
        assertTrue(closed)
    }

    @Test
    fun darkActivationScreenDisplaysBrandingTelegramAndExpiryInfo() {
        composeRule.setContent {
            ShadowChessTheme {
                DarkActivationScreen(
                    isChecking = false,
                    isSubmitting = false,
                    errorMessage = null,
                    successMessage = null,
                    expiryInfo = null,
                    canRetryVerify = false,
                    onActivate = {},
                    onRetryVerify = {}
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("dark_activation_screen").assertIsDisplayed()
        composeRule.onNodeWithText("Welcome to Vexron").assertIsDisplayed()
        composeRule.onNodeWithTag("network_status_indicator").assertIsDisplayed()
        composeRule.onNodeWithTag("license_key_input").assertIsDisplayed()
        composeRule.onNodeWithTag("toggle_key_visibility_button").assertIsDisplayed()
        composeRule.onNodeWithTag("activate_license_button").assertIsDisplayed()
        composeRule.onNodeWithTag("get_key_button").assertIsDisplayed()
        composeRule.onNodeWithTag("support_button").assertIsDisplayed()
        composeRule.onNodeWithTag("license_expiry_info").assertIsDisplayed()
        composeRule.onNodeWithTag("telegram_bot_link").assertIsDisplayed()
        composeRule.onNodeWithText("@ShadowChessKeyBot").assertIsDisplayed()
        composeRule.onNodeWithText("https://t.me/ShadowChessKeyBot").assertIsDisplayed()
    }

    @Test
    fun homeScreenDisplaysColorChoiceAndExcludesFenAndManualSaveControls() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val controller = ShadowChessController(FakeEngineClient(), SettingsRepository(context), scope)

        composeRule.setContent {
            ShadowChessRoot(controller = controller)
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithText("Vexron").assertIsDisplayed()
        composeRule.onNodeWithText("Stockfish 19", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("REGALIA", substring = true, ignoreCase = true).assertDoesNotExist()
        composeRule.onNodeWithTag("color_selection_card").assertIsDisplayed()
        composeRule.onNodeWithTag("start_floating_board_button").assertIsDisplayed()

        composeRule.onNodeWithTag("analysis_features_settings_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("switch_top3_moves").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("switch_fen_tools").assertDoesNotExist()
        composeRule.onNodeWithTag("switch_save_slots").assertDoesNotExist()
    }
}
