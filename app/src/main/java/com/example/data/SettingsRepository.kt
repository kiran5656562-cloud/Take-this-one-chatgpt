package com.example.data

import android.content.Context
import androidx.compose.ui.graphics.Color
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "shadow_chess_settings")

enum class BoardThemeId(
    val title: String,
    val subtitle: String,
    val lightSquare: Color,
    val darkSquare: Color,
    val selectedSquare: Color,
    val lastMoveSquare: Color,
    val bestMoveArrow: Color,
    val accentColor: Color
) {
    CLASSIC_EMERALD(
        title = "Emerald & Cream",
        subtitle = "Tournament green & warm ivory",
        lightSquare = Color(0xFFEEEED2),
        darkSquare = Color(0xFF6B8E4E),
        selectedSquare = Color(0xFFE6C85C),
        lastMoveSquare = Color(0x88BACB44),
        bestMoveArrow = Color(0xFF2EE59D),
        accentColor = Color(0xFF3FD68C)
    ),
    MIDNIGHT_SLATE(
        title = "Midnight Slate",
        subtitle = "Cool slate & alabaster",
        lightSquare = Color(0xFFDCE2E8),
        darkSquare = Color(0xFF4F6275),
        selectedSquare = Color(0xFF64B5F6),
        lastMoveSquare = Color(0x885C9EAD),
        bestMoveArrow = Color(0xFF38BDF8),
        accentColor = Color(0xFF38BDF8)
    ),
    ROYAL_WALNUT(
        title = "Royal Walnut",
        subtitle = "Burled walnut & parchment",
        lightSquare = Color(0xFFF0D9B5),
        darkSquare = Color(0xFF946B45),
        selectedSquare = Color(0xFFFFD166),
        lastMoveSquare = Color(0x88D4A359),
        bestMoveArrow = Color(0xFF2EC4B6),
        accentColor = Color(0xFFE0A96D)
    ),
    OBSIDIAN_GOLD(
        title = "Obsidian Gold",
        subtitle = "Stealth charcoal & champagne",
        lightSquare = Color(0xFFD5CFC0),
        darkSquare = Color(0xFF3C414A),
        selectedSquare = Color(0xFFE5B84B),
        lastMoveSquare = Color(0x88C89B3C),
        bestMoveArrow = Color(0xFFF4C44E),
        accentColor = Color(0xFFE5B84B)
    )
}

enum class BlunderSensitivity(val label: String, val shortLabel: String, val thresholdCp: Int) {
    STRICT("Strict (1.2 pawns)", "Strict", 120),
    STANDARD("Standard (2.0 pawns)", "Standard", 200),
    RELAXED("Relaxed (3.2 pawns)", "Relaxed", 320)
}

data class AssistantSettings(
    val myColor: com.example.chess.PieceColor = com.example.chess.PieceColor.WHITE,
    val searchDepth: Int = 12,
    val boardTheme: BoardThemeId = BoardThemeId.CLASSIC_EMERALD,
    val showCoordinates: Boolean = true,
    val showBestMoveArrow: Boolean = true,
    val enableTop3Moves: Boolean = true,
    val enableOpeningDetector: Boolean = true,
    val enableThreatDetection: Boolean = true,
    val enableBlunderDetection: Boolean = true,
    val blunderSensitivity: BlunderSensitivity = BlunderSensitivity.STANDARD,
    val enableMoveExplanations: Boolean = true,
    val enableCapturedAdvantagePanel: Boolean = true,
    val enableAccuracyComparison: Boolean = true,
    val enableFenImportExport: Boolean = true,
    val enableGameSaveSlots: Boolean = true
)

interface AssistantSettingsStore {
    val settingsFlow: Flow<AssistantSettings>
    suspend fun setMyColor(color: com.example.chess.PieceColor)
    suspend fun setSearchDepth(depth: Int)
    suspend fun setBoardTheme(theme: BoardThemeId)
    suspend fun setShowCoordinates(show: Boolean)
    suspend fun setShowBestMoveArrow(show: Boolean)
    suspend fun setEnableTop3Moves(enabled: Boolean)
    suspend fun setEnableOpeningDetector(enabled: Boolean)
    suspend fun setEnableThreatDetection(enabled: Boolean)
    suspend fun setEnableBlunderDetection(enabled: Boolean)
    suspend fun setBlunderSensitivity(sensitivity: BlunderSensitivity)
    suspend fun setEnableMoveExplanations(enabled: Boolean)
    suspend fun setEnableCapturedAdvantagePanel(enabled: Boolean)
    suspend fun setEnableAccuracyComparison(enabled: Boolean)
    suspend fun setEnableFenImportExport(enabled: Boolean)
    suspend fun setEnableGameSaveSlots(enabled: Boolean)
}

class SettingsRepository(private val context: Context) : AssistantSettingsStore {

    override val settingsFlow: Flow<AssistantSettings> = context.dataStore.data.map { prefs ->
        val colorName = prefs[KEY_MY_COLOR] ?: com.example.chess.PieceColor.WHITE.name
        val myColor = com.example.chess.PieceColor.entries.firstOrNull { it.name == colorName }
            ?: com.example.chess.PieceColor.WHITE
        val depth = (prefs[KEY_DEPTH] ?: 12).coerceIn(4, 20)
        val themeName = prefs[KEY_THEME] ?: BoardThemeId.CLASSIC_EMERALD.name
        val theme = BoardThemeId.entries.firstOrNull { it.name == themeName }
            ?: BoardThemeId.CLASSIC_EMERALD
        val coords = prefs[KEY_COORDS] ?: true
        val arrow = prefs[KEY_ARROW] ?: true
        val sensitivityName = prefs[KEY_BLUNDER_SENSITIVITY] ?: BlunderSensitivity.STANDARD.name
        val sensitivity = BlunderSensitivity.entries.firstOrNull { it.name == sensitivityName }
            ?: BlunderSensitivity.STANDARD

        AssistantSettings(
            myColor = myColor,
            searchDepth = depth,
            boardTheme = theme,
            showCoordinates = coords,
            showBestMoveArrow = arrow,
            enableTop3Moves = prefs[KEY_ENABLE_TOP3] ?: true,
            enableOpeningDetector = prefs[KEY_ENABLE_OPENING] ?: true,
            enableThreatDetection = prefs[KEY_ENABLE_THREAT] ?: true,
            enableBlunderDetection = prefs[KEY_ENABLE_BLUNDER] ?: true,
            blunderSensitivity = sensitivity,
            enableMoveExplanations = prefs[KEY_ENABLE_EXPLANATIONS] ?: true,
            enableCapturedAdvantagePanel = prefs[KEY_ENABLE_CAPTURED] ?: true,
            enableAccuracyComparison = prefs[KEY_ENABLE_ACCURACY] ?: true,
            enableFenImportExport = prefs[KEY_ENABLE_FEN] ?: true,
            enableGameSaveSlots = prefs[KEY_ENABLE_SAVES] ?: true
        )
    }

    override suspend fun setMyColor(color: com.example.chess.PieceColor) {
        context.dataStore.edit { it[KEY_MY_COLOR] = color.name }
    }

    override suspend fun setSearchDepth(depth: Int) {
        context.dataStore.edit { it[KEY_DEPTH] = depth.coerceIn(4, 20) }
    }

    override suspend fun setBoardTheme(theme: BoardThemeId) {
        context.dataStore.edit { it[KEY_THEME] = theme.name }
    }

    override suspend fun setShowCoordinates(show: Boolean) {
        context.dataStore.edit { it[KEY_COORDS] = show }
    }

    override suspend fun setShowBestMoveArrow(show: Boolean) {
        context.dataStore.edit { it[KEY_ARROW] = show }
    }

    override suspend fun setEnableTop3Moves(enabled: Boolean) {
        context.dataStore.edit { it[KEY_ENABLE_TOP3] = enabled }
    }

    override suspend fun setEnableOpeningDetector(enabled: Boolean) {
        context.dataStore.edit { it[KEY_ENABLE_OPENING] = enabled }
    }

    override suspend fun setEnableThreatDetection(enabled: Boolean) {
        context.dataStore.edit { it[KEY_ENABLE_THREAT] = enabled }
    }

    override suspend fun setEnableBlunderDetection(enabled: Boolean) {
        context.dataStore.edit { it[KEY_ENABLE_BLUNDER] = enabled }
    }

    override suspend fun setBlunderSensitivity(sensitivity: BlunderSensitivity) {
        context.dataStore.edit { it[KEY_BLUNDER_SENSITIVITY] = sensitivity.name }
    }

    override suspend fun setEnableMoveExplanations(enabled: Boolean) {
        context.dataStore.edit { it[KEY_ENABLE_EXPLANATIONS] = enabled }
    }

    override suspend fun setEnableCapturedAdvantagePanel(enabled: Boolean) {
        context.dataStore.edit { it[KEY_ENABLE_CAPTURED] = enabled }
    }

    override suspend fun setEnableAccuracyComparison(enabled: Boolean) {
        context.dataStore.edit { it[KEY_ENABLE_ACCURACY] = enabled }
    }

    override suspend fun setEnableFenImportExport(enabled: Boolean) {
        context.dataStore.edit { it[KEY_ENABLE_FEN] = enabled }
    }

    override suspend fun setEnableGameSaveSlots(enabled: Boolean) {
        context.dataStore.edit { it[KEY_ENABLE_SAVES] = enabled }
    }

    companion object {
        private val KEY_MY_COLOR = stringPreferencesKey("my_color")
        private val KEY_DEPTH = intPreferencesKey("search_depth")
        private val KEY_THEME = stringPreferencesKey("board_theme")
        private val KEY_COORDS = booleanPreferencesKey("show_coordinates")
        private val KEY_ARROW = booleanPreferencesKey("show_best_move_arrow")
        private val KEY_ENABLE_TOP3 = booleanPreferencesKey("enable_top3_moves")
        private val KEY_ENABLE_OPENING = booleanPreferencesKey("enable_opening_detector")
        private val KEY_ENABLE_THREAT = booleanPreferencesKey("enable_threat_detection")
        private val KEY_ENABLE_BLUNDER = booleanPreferencesKey("enable_blunder_detection")
        private val KEY_BLUNDER_SENSITIVITY = stringPreferencesKey("blunder_sensitivity")
        private val KEY_ENABLE_EXPLANATIONS = booleanPreferencesKey("enable_move_explanations")
        private val KEY_ENABLE_CAPTURED = booleanPreferencesKey("enable_captured_advantage_panel")
        private val KEY_ENABLE_ACCURACY = booleanPreferencesKey("enable_accuracy_comparison")
        private val KEY_ENABLE_FEN = booleanPreferencesKey("enable_fen_import_export")
        private val KEY_ENABLE_SAVES = booleanPreferencesKey("enable_game_save_slots")
    }
}
