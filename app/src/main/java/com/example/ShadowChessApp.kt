package com.example

import android.app.Application
import com.example.data.AutoGameStateRepository
import com.example.data.SettingsRepository
import com.example.engine.WebViewStockfishEngine
import com.example.licensing.LicenseGateState
import com.example.licensing.LicenseManager
import com.example.service.FloatingChessService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class ShadowChessApp : Application() {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    lateinit var settingsRepository: SettingsRepository
        private set

    lateinit var autoGameRepository: AutoGameStateRepository
        private set

    lateinit var stockfishEngine: WebViewStockfishEngine
        private set

    lateinit var licenseManager: LicenseManager
        private set

    lateinit var controller: ShadowChessController
        private set

    override fun onCreate() {
        super.onCreate()
        settingsRepository = SettingsRepository(this)
        autoGameRepository = AutoGameStateRepository(this)
        stockfishEngine = WebViewStockfishEngine(this, appScope)
        licenseManager = LicenseManager.createDefault(this)
        controller = ShadowChessController(
            engine = stockfishEngine,
            settingsRepository = settingsRepository,
            scope = appScope,
            autoGameStore = autoGameRepository,
            isAuthorized = { licenseManager.isAuthorized() }
        )

        // Immediately stop any active floating overlay if live server authorization drops
        appScope.launch {
            licenseManager.state.collect { state ->
                if (state is LicenseGateState.Locked && controller.uiState.value.isOverlayActive) {
                    runCatching { FloatingChessService.stop(this@ShadowChessApp) }
                }
            }
        }
    }
}
