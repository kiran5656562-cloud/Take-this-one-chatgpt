package com.example.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.core.app.NotificationCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.example.MainActivity
import com.example.R
import com.example.ShadowChessApp
import com.example.ShadowChessController
import com.example.licensing.LicenseManager
import com.example.ui.overlay.FloatingOverlayContent
import com.example.ui.theme.RegaliaTheme
import kotlin.math.roundToInt

class FloatingChessService : Service() {

    private lateinit var windowManager: WindowManager
    private lateinit var controller: ShadowChessController
    private var overlayView: ComposeView? = null
    private var overlayLifecycleOwner: OverlayLifecycleOwner? = null
    private var windowLayoutParams: WindowManager.LayoutParams? = null

    private var isMinimizedState by mutableStateOf(false)
    private var panelWidthPxState by mutableIntStateOf(0)

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        controller = (application as ShadowChessApp).controller
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_MINIMIZE -> {
                if (!(application as ShadowChessApp).licenseManager.isAuthorized()) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                setMinimized(true)
                return START_NOT_STICKY
            }
            ACTION_RESTORE -> {
                if (!(application as ShadowChessApp).licenseManager.isAuthorized()) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                setMinimized(false)
                return START_NOT_STICKY
            }
        }

        val licenseManager = (application as ShadowChessApp).licenseManager
        if (!Settings.canDrawOverlays(this) || !licenseManager.isAuthorized()) {
            // Satisfy Android O+ startForegroundService contract if triggered via startForegroundService before stopping
            runCatching {
                startForegroundWithNotification()
                stopForeground(STOP_FOREGROUND_REMOVE)
            }
            stopSelf()
            return START_NOT_STICKY
        }

        startForegroundWithNotification()
        attachOverlayIfNeeded()
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        detachOverlay()
        controller.setOverlayState(active = false, minimized = false)
        super.onDestroy()
    }

    private fun startForegroundWithNotification() {
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun attachOverlayIfNeeded() {
        if (overlayView != null) return

        val (screenW, screenH) = getScreenBounds()
        val initialWidthPx = (screenW * 0.80f).roundToInt()
            .coerceIn(dpToPx(240), (screenW * 0.94f).roundToInt())
        panelWidthPxState = initialWidthPx

        val params = WindowManager.LayoutParams(
            initialWidthPx,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = ((screenW - initialWidthPx) / 2).coerceAtLeast(0)
            y = (screenH * 0.10f).roundToInt().coerceAtLeast(dpToPx(24))
        }
        windowLayoutParams = params

        val lifecycleOwner = OverlayLifecycleOwner().apply { onCreate() }
        overlayLifecycleOwner = lifecycleOwner

        val composeView = ComposeView(this).apply {
            setViewTreeLifecycleOwner(lifecycleOwner)
            setViewTreeViewModelStoreOwner(lifecycleOwner)
            setViewTreeSavedStateRegistryOwner(lifecycleOwner)
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)

            setContent {
                val uiState by controller.uiState.collectAsStateWithLifecycle()
                val density = resources.displayMetrics.density
                val panelWidthDp = (panelWidthPxState / density).roundToInt().coerceAtLeast(220)

                RegaliaTheme(accentOverride = uiState.settings.boardTheme.accentColor) {
                    FloatingOverlayContent(
                        uiState = uiState,
                        isMinimized = isMinimizedState,
                        panelWidthDp = panelWidthDp,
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
                        onMinimize = { setMinimized(true) },
                        onRestore = { setMinimized(false) },
                        onClose = { stopSelf() },
                        onWindowDragStart = {
                            val p = windowLayoutParams
                            (p?.x ?: 0) to (p?.y ?: 0)
                        },
                        onWindowDragMove = { startX, startY, dx, dy ->
                            updateWindowPosition(startX + dx, startY + dy)
                        },
                        onResizeDragStart = { panelWidthPxState },
                        onResizeDragMove = { startW, dx ->
                            updatePanelWidth(startW + dx)
                        },
                        onSetPresetSize = { fraction ->
                            val (sw, _) = getScreenBounds()
                            updatePanelWidth((sw * fraction).roundToInt())
                        }
                    )
                }
            }
        }

        overlayView = composeView
        windowManager.addView(composeView, params)
        controller.setOverlayState(active = true, minimized = isMinimizedState)
    }

    private fun setMinimized(minimized: Boolean) {
        if (isMinimizedState == minimized) return
        isMinimizedState = minimized
        controller.setOverlayMinimized(minimized)

        val params = windowLayoutParams ?: return
        val view = overlayView ?: return
        val (screenW, screenH) = getScreenBounds()
        params.width = if (minimized) {
            WindowManager.LayoutParams.WRAP_CONTENT
        } else {
            panelWidthPxState
        }
        params.x = params.x.coerceIn(0, (screenW - dpToPx(140)).coerceAtLeast(0))
        params.y = params.y.coerceIn(0, (screenH - dpToPx(120)).coerceAtLeast(0))
        try {
            windowManager.updateViewLayout(view, params)
        } catch (_: Throwable) {
            // View already detached
        }
    }

    private fun updateWindowPosition(newX: Int, newY: Int) {
        val params = windowLayoutParams ?: return
        val view = overlayView ?: return
        val (screenW, screenH) = getScreenBounds()
        val approxWidth = if (isMinimizedState) dpToPx(140) else panelWidthPxState
        val maxX = (screenW - approxWidth / 3).coerceAtLeast(0)
        val maxY = (screenH - dpToPx(80)).coerceAtLeast(0)
        val clampedX = newX.coerceIn(-approxWidth / 2, maxX)
        val clampedY = newY.coerceIn(0, maxY)
        if (params.x == clampedX && params.y == clampedY) return
        params.x = clampedX
        params.y = clampedY
        try {
            windowManager.updateViewLayout(view, params)
        } catch (_: Throwable) {
            // Safe guard
        }
    }

    private fun updatePanelWidth(targetWidthPx: Int) {
        if (isMinimizedState) return
        val (screenW, _) = getScreenBounds()
        val minW = dpToPx(220)
        val maxW = (screenW * 0.96f).roundToInt().coerceAtLeast(minW)
        val clamped = targetWidthPx.coerceIn(minW, maxW)
        if (clamped == panelWidthPxState) return
        panelWidthPxState = clamped

        val params = windowLayoutParams ?: return
        val view = overlayView ?: return
        params.width = clamped
        params.x = params.x.coerceIn(0, (screenW - clamped).coerceAtLeast(0))
        try {
            windowManager.updateViewLayout(view, params)
        } catch (_: Throwable) {
            // Safe guard
        }
    }

    private fun detachOverlay() {
        val view = overlayView
        overlayView = null
        if (view != null) {
            try {
                windowManager.removeView(view)
            } catch (_: Throwable) {
                // Already removed
            }
        }
        overlayLifecycleOwner?.onDestroy()
        overlayLifecycleOwner = null
        windowLayoutParams = null
    }

    private fun getScreenBounds(): Pair<Int, Int> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = windowManager.currentWindowMetrics.bounds
            bounds.width() to bounds.height()
        } else {
            val dm = resources.displayMetrics
            dm.widthPixels to dm.heightPixels
        }
    }

    private fun dpToPx(dp: Int): Int =
        (dp * resources.displayMetrics.density).roundToInt()

    private fun createNotificationChannel() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notification_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.notification_channel_description)
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, FloatingChessService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPending = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .setContentTitle(getString(R.string.notification_title))
            .setContentText(getString(R.string.notification_text))
            .setOngoing(true)
            .setContentIntent(openPending)
            .addAction(0, getString(R.string.notification_action_open), openPending)
            .addAction(0, getString(R.string.notification_action_stop), stopPending)
            .build()
    }

    companion object {
        const val CHANNEL_ID = "shadow_chess_overlay_channel"
        const val NOTIFICATION_ID = 4091
        const val ACTION_START = "com.example.action.START_OVERLAY"
        const val ACTION_STOP = "com.example.action.STOP_OVERLAY"
        const val ACTION_MINIMIZE = "com.example.action.MINIMIZE_OVERLAY"
        const val ACTION_RESTORE = "com.example.action.RESTORE_OVERLAY"

        fun start(context: Context) {
            val intent = Intent(context, FloatingChessService::class.java).apply {
                action = ACTION_START
            }
            context.startForegroundService(intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, FloatingChessService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }
    }
}
