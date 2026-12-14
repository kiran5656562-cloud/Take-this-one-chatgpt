package com.example

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.outlined.GridOn
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.service.FloatingChessService
import com.example.ui.screens.BoardScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.theme.CharcoalSurface
import com.example.ui.theme.ShadowChessTheme

private enum class MainTab(val label: String) {
    HOME("Assistant"),
    BOARD("Board")
}

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val controller = (application as ShadowChessApp).controller

        setContent {
            LicenseGate {
                ShadowChessRoot(controller = controller)
            }
        }
    }
}

@Composable
fun ShadowChessRoot(controller: ShadowChessController) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val uiState by controller.uiState.collectAsStateWithLifecycle()

    var selectedTab by rememberSaveable { mutableStateOf(MainTab.HOME) }
    var hasOverlayPermission by remember { mutableStateOf(Settings.canDrawOverlays(context)) }
    var pendingStartAfterNotification by remember { mutableStateOf(false) }

    val notificationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ ->
        if (pendingStartAfterNotification && Settings.canDrawOverlays(context)) {
            pendingStartAfterNotification = false
            FloatingChessService.start(context)
        }
    }

    val overlaySettingsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        val granted = Settings.canDrawOverlays(context)
        hasOverlayPermission = granted
        if (granted) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                pendingStartAfterNotification = true
                notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                FloatingChessService.start(context)
            }
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasOverlayPermission = Settings.canDrawOverlays(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    fun requestOverlayPermissionFlow() {
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:${context.packageName}")
        )
        overlaySettingsLauncher.launch(intent)
    }

    fun startOrStopOverlay() {
        if (uiState.isOverlayActive) {
            FloatingChessService.stop(context)
            return
        }
        if (!Settings.canDrawOverlays(context)) {
            requestOverlayPermissionFlow()
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            pendingStartAfterNotification = true
            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            FloatingChessService.start(context)
        }
    }

    if (selectedTab == MainTab.BOARD) {
        BackHandler {
            selectedTab = MainTab.HOME
        }
    }

    val isExpandedScreen = LocalConfiguration.current.screenWidthDp >= 720

    ShadowChessTheme(accentOverride = uiState.settings.boardTheme.accentColor) {
        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            containerColor = MaterialTheme.colorScheme.background,
            bottomBar = {
                if (!isExpandedScreen) {
                    NavigationBar(containerColor = CharcoalSurface) {
                        MainTab.entries.forEach { tab ->
                            val selected = selectedTab == tab
                            NavigationBarItem(
                                selected = selected,
                                onClick = { selectedTab = tab },
                                icon = {
                                    Icon(
                                        imageVector = when (tab) {
                                            MainTab.HOME -> if (selected) Icons.Filled.Home else Icons.Outlined.Home
                                            MainTab.BOARD -> if (selected) Icons.Filled.GridOn else Icons.Outlined.GridOn
                                        },
                                        contentDescription = tab.label
                                    )
                                },
                                label = { Text(tab.label) },
                                modifier = Modifier.testTag("nav_tab_${tab.name.lowercase()}")
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (isExpandedScreen) {
                    NavigationRail(containerColor = CharcoalSurface) {
                        MainTab.entries.forEach { tab ->
                            val selected = selectedTab == tab
                            NavigationRailItem(
                                selected = selected,
                                onClick = { selectedTab = tab },
                                icon = {
                                    Icon(
                                        imageVector = when (tab) {
                                            MainTab.HOME -> if (selected) Icons.Filled.Home else Icons.Outlined.Home
                                            MainTab.BOARD -> if (selected) Icons.Filled.GridOn else Icons.Outlined.GridOn
                                        },
                                        contentDescription = tab.label
                                    )
                                },
                                label = { Text(tab.label) },
                                modifier = Modifier.testTag("rail_tab_${tab.name.lowercase()}")
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f)) {
                    when (selectedTab) {
                        MainTab.HOME -> HomeScreen(
                            uiState = uiState,
                            hasOverlayPermission = hasOverlayPermission,
                            onStartOrStopOverlay = ::startOrStopOverlay,
                            onMinimizeOrRestoreOverlay = {
                                val action = if (uiState.isOverlayMinimized) {
                                    FloatingChessService.ACTION_RESTORE
                                } else {
                                    FloatingChessService.ACTION_MINIMIZE
                                }
                                context.startService(
                                    Intent(context, FloatingChessService::class.java).setAction(action)
                                )
                            },
                            onRequestOverlayPermission = ::requestOverlayPermissionFlow,
                            onOpenPracticeBoard = { selectedTab = MainTab.BOARD },
                            onSelectMyColor = controller::selectMyColor,
                            onDepthChanged = controller::updateSearchDepth,
                            onThemeSelected = controller::updateBoardTheme,
                            onShowCoordinatesChanged = controller::updateShowCoordinates,
                            onShowBestMoveArrowChanged = controller::updateShowBestMoveArrow,
                            onToggleTop3Moves = controller::updateEnableTop3Moves,
                            onToggleOpeningDetector = controller::updateEnableOpeningDetector,
                            onToggleThreatDetection = controller::updateEnableThreatDetection,
                            onToggleBlunderDetection = controller::updateEnableBlunderDetection,
                            onSelectBlunderSensitivity = controller::updateBlunderSensitivity,
                            onToggleMoveExplanations = controller::updateEnableMoveExplanations,
                            onToggleCapturedAdvantagePanel = controller::updateEnableCapturedAdvantagePanel,
                            onToggleAccuracyComparison = controller::updateEnableAccuracyComparison,
                            onToggleFenImportExport = controller::updateEnableFenImportExport,
                            onToggleGameSaveSlots = controller::updateEnableGameSaveSlots,
                            onImportFen = controller::importFen,
                            onSaveGame = controller::saveCurrentGame,
                            onLoadGame = { slotId ->
                                val loaded = controller.loadSavedGame(slotId)
                                if (loaded) selectedTab = MainTab.BOARD
                                loaded
                            },
                            onRenameGame = controller::renameSavedGame,
                            onDeleteGame = controller::deleteSavedGame,
                            onRetryEngine = controller::retryEngine,
                            onAnalyzeNow = controller::analyzeNow
                        )

                        MainTab.BOARD -> BoardScreen(
                            uiState = uiState,
                            canInteractSquare = controller::canInteractPieceAt,
                            onSquareTap = controller::onSquareTapped,
                            onPieceDrop = controller::onPieceDropped,
                            onSelectPromotion = controller::selectPromotion,
                            onCancelPromotion = controller::cancelPromotion,
                            onSelectMyColor = controller::selectMyColor,
                            onUndo = controller::undoMove,
                            onReset = controller::resetBoard,
                            onRetryEngine = controller::retryEngine,
                            onLaunchOverlay = ::startOrStopOverlay,
                            onImportFen = controller::importFen,
                            onSaveGame = controller::saveCurrentGame,
                            onLoadGame = controller::loadSavedGame,
                            onRenameGame = controller::renameSavedGame,
                            onDeleteGame = controller::deleteSavedGame
                        )
                    }
                }
            }
        }
    }
}
