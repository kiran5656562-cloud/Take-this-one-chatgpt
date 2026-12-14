package com.example

import android.app.Application
import com.example.data.SavedGamesRepository
import com.example.data.SettingsRepository
import com.example.engine.WebViewStockfishEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class ShadowChessApp : Application() {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    lateinit var settingsRepository: SettingsRepository
        private set

    lateinit var savedGamesRepository: SavedGamesRepository
        private set

    lateinit var stockfishEngine: WebViewStockfishEngine
        private set

    lateinit var controller: ShadowChessController
        private set

    override fun onCreate() {
        super.onCreate()
        settingsRepository = SettingsRepository(this)
        savedGamesRepository = SavedGamesRepository(this)
        stockfishEngine = WebViewStockfishEngine(this, appScope)
        controller = ShadowChessController(
            engine = stockfishEngine,
            settingsRepository = settingsRepository,
            scope = appScope,
            savedGamesStore = savedGamesRepository
        )
    }
}
