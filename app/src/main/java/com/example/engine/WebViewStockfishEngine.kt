package com.example.engine

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import com.example.chess.ChessPosition
import com.example.chess.ChessRules
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class WebViewStockfishEngine(
    context: Context,
    private val scope: CoroutineScope
) : ChessEngineClient {

    private data class SearchRequest(
        val position: ChessPosition,
        val fen: String,
        val depth: Int
    )

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val engineDispatcher = Dispatchers.Default.limitedParallelism(1)

    private val _status = MutableStateFlow<EngineStatus>(EngineStatus.Initializing)
    override val status: StateFlow<EngineStatus> = _status.asStateFlow()

    private val _analysis = MutableStateFlow<EngineAnalysis?>(null)
    override val analysis: StateFlow<EngineAnalysis?> = _analysis.asStateFlow()

    private var webView: WebView? = null
    private var engineName: String = "Stockfish 19 Lite WASM"
    private var isEngineReady = false
    private var isDisposed = false
    private var isSearching = false
    private var stopSentForActiveSearch = false

    private var activeRequest: SearchRequest? = null
    private var activeGeneration: Long = 0L
    private var latestInfoForActiveSearch: EngineAnalysis? = null
    private var lastInfoEmitUptimeMs: Long = 0L

    private var pendingRequest: SearchRequest? = null
    private var lastCompletedKey: Pair<String, Int>? = null

    private var initTimeoutJob: Job? = null
    private var stopWatchdogJob: Job? = null

    init {
        initializeWebView()
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun initializeWebView() {
        mainHandler.post {
            if (isDisposed) return@post
            cleanupWebViewOnly()
            scope.launch(engineDispatcher) {
                isEngineReady = false
                isSearching = false
                stopSentForActiveSearch = false
                activeRequest = null
                latestInfoForActiveSearch = null
                lastCompletedKey = null
                _status.value = EngineStatus.Initializing
                startInitTimeout()
            }

            try {
                val wv = WebView(appContext)
                wv.settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = false
                    allowFileAccess = false
                    allowContentAccess = false
                    cacheMode = WebSettings.LOAD_NO_CACHE
                    mediaPlaybackRequiresUserGesture = true
                }
                wv.addJavascriptInterface(StockfishJsBridge(), "AndroidStockfish")
                wv.webViewClient = object : WebViewClient() {
                    override fun shouldInterceptRequest(
                        view: WebView?,
                        request: WebResourceRequest?
                    ): WebResourceResponse? {
                        val uri = request?.url ?: return null
                        if (uri.host != ASSET_HOST) return null
                        val path = uri.path ?: return null
                        if (!path.startsWith(ASSET_PREFIX)) return null
                        val assetRelPath = "stockfish/" + path.removePrefix(ASSET_PREFIX)
                        val mimeType = when {
                            assetRelPath.endsWith(".html") -> "text/html"
                            assetRelPath.endsWith(".js") -> "application/javascript"
                            assetRelPath.endsWith(".wasm") -> "application/wasm"
                            else -> "application/octet-stream"
                        }
                        return try {
                            val stream = appContext.assets.open(assetRelPath)
                            val headers = mapOf(
                                "Access-Control-Allow-Origin" to "*",
                                "Cache-Control" to "no-store"
                            )
                            WebResourceResponse(
                                mimeType,
                                if (mimeType == "application/wasm") null else "UTF-8",
                                200,
                                "OK",
                                headers,
                                stream
                            )
                        } catch (_: IOException) {
                            scope.launch(engineDispatcher) {
                                reportError("Missing local engine asset: $assetRelPath")
                            }
                            null
                        }
                    }

                    override fun onReceivedError(
                        view: WebView?,
                        request: WebResourceRequest?,
                        error: WebResourceError?
                    ) {
                        if (request?.isForMainFrame == true) {
                            scope.launch(engineDispatcher) {
                                reportError("Stockfish bridge load error: ${error?.description}")
                            }
                        }
                    }

                    override fun onRenderProcessGone(
                        view: WebView?,
                        detail: RenderProcessGoneDetail?
                    ): Boolean {
                        scope.launch(engineDispatcher) {
                            reportError("Engine WebView process exited unexpectedly. Tap retry to restart.")
                        }
                        mainHandler.post { cleanupWebViewOnly() }
                        return true
                    }
                }
                webView = wv
                wv.loadUrl(BRIDGE_URL)
            } catch (t: Throwable) {
                scope.launch(engineDispatcher) {
                    reportError("Unable to create local Stockfish runtime: ${t.message ?: "Unknown error"}")
                }
            }
        }
    }

    private fun startInitTimeout() {
        initTimeoutJob?.cancel()
        initTimeoutJob = scope.launch(engineDispatcher) {
            delay(15_000L)
            if (!isEngineReady && !isDisposed && _status.value is EngineStatus.Initializing) {
                reportError("Stockfish initialization timed out on this device.")
            }
        }
    }

    override fun analyzePosition(position: ChessPosition, depth: Int) {
        val clampedDepth = depth.coerceIn(4, 20)
        scope.launch(engineDispatcher) {
            if (isDisposed) return@launch
            val legal = ChessRules.legalMoves(position)
            if (legal.isEmpty()) {
                cancelActiveAndClearPending(clearAnalysis = true)
                return@launch
            }

            val fen = ChessRules.toFen(position)
            val key = fen to clampedDepth

            // Skip duplicate search if already analyzing or already finished for exact same FEN & depth
            val currentActive = activeRequest
            if (isSearching && !stopSentForActiveSearch && currentActive != null &&
                currentActive.fen == fen && currentActive.depth == clampedDepth
            ) {
                return@launch
            }
            val currentAnalysis = _analysis.value
            if (!isSearching && pendingRequest == null && lastCompletedKey == key &&
                currentAnalysis != null && currentAnalysis.fen == fen && currentAnalysis.isComplete
            ) {
                return@launch
            }

            pendingRequest = SearchRequest(position = position, fen = fen, depth = clampedDepth)
            if (_analysis.value?.fen != fen) {
                _analysis.value = null
            }

            if (!isEngineReady) {
                return@launch
            }

            if (isSearching) {
                activeGeneration++
                if (!stopSentForActiveSearch) {
                    stopSentForActiveSearch = true
                    sendCommand("stop")
                    scheduleStopWatchdog(activeGeneration)
                }
            } else {
                dispatchPendingSearch()
            }
        }
    }

    override fun stopAnalysis() {
        scope.launch(engineDispatcher) {
            if (isDisposed) return@launch
            cancelActiveAndClearPending(clearAnalysis = false)
        }
    }

    override fun newGame() {
        scope.launch(engineDispatcher) {
            if (isDisposed) return@launch
            pendingRequest = null
            lastCompletedKey = null
            latestInfoForActiveSearch = null
            activeGeneration++
            _analysis.value = null
            if (isEngineReady) {
                if (isSearching && !stopSentForActiveSearch) {
                    stopSentForActiveSearch = true
                    sendCommand("stop")
                    scheduleStopWatchdog(activeGeneration)
                }
                sendCommand("ucinewgame")
            }
        }
    }

    override fun retryInitialization() {
        initializeWebView()
    }

    override fun release() {
        isDisposed = true
        initTimeoutJob?.cancel()
        stopWatchdogJob?.cancel()
        mainHandler.post {
            cleanupWebViewOnly()
        }
    }

    private fun cancelActiveAndClearPending(clearAnalysis: Boolean) {
        pendingRequest = null
        activeGeneration++
        if (clearAnalysis) {
            latestInfoForActiveSearch = null
            lastCompletedKey = null
            _analysis.value = null
        }
        if (isEngineReady && isSearching && !stopSentForActiveSearch) {
            stopSentForActiveSearch = true
            sendCommand("stop")
            scheduleStopWatchdog(activeGeneration)
        }
        if (!isSearching && isEngineReady) {
            _status.value = EngineStatus.Ready(engineName)
        }
    }

    private fun scheduleStopWatchdog(expectedGen: Long) {
        stopWatchdogJob?.cancel()
        stopWatchdogJob = scope.launch(engineDispatcher) {
            delay(1_500L)
            if (!isDisposed && isSearching && stopSentForActiveSearch && activeGeneration == expectedGen) {
                isSearching = false
                stopSentForActiveSearch = false
                if (pendingRequest != null && isEngineReady) {
                    dispatchPendingSearch()
                } else if (isEngineReady) {
                    _status.value = EngineStatus.Ready(engineName)
                }
            }
        }
    }

    private fun cleanupWebViewOnly() {
        val existing = webView
        webView = null
        if (existing != null) {
            try {
                existing.evaluateJavascript("window.shutdownEngine && window.shutdownEngine();", null)
                existing.removeJavascriptInterface("AndroidStockfish")
                existing.stopLoading()
                existing.destroy()
            } catch (_: Throwable) {
                // Safe teardown
            }
        }
    }

    private fun dispatchPendingSearch() {
        val req = pendingRequest ?: return
        pendingRequest = null
        stopWatchdogJob?.cancel()

        activeGeneration++
        activeRequest = req
        latestInfoForActiveSearch = null
        lastInfoEmitUptimeMs = 0L
        isSearching = true
        stopSentForActiveSearch = false
        _status.value = EngineStatus.Analyzing(engineName, req.depth)

        sendCommand("position fen ${req.fen}")
        sendCommand("go depth ${req.depth}")
    }

    private fun sendCommand(cmd: String) {
        val quoted = JSONObject.quote(cmd)
        mainHandler.post {
            val wv = webView ?: return@post
            wv.evaluateJavascript("window.sendUciCommand && window.sendUciCommand($quoted);", null)
        }
    }

    private fun handleUciLine(line: String) {
        val event = UciParser.parseLine(line) ?: return
        when (event) {
            is UciEvent.IdName -> {
                engineName = event.name
            }
            is UciEvent.UciOk -> {
                sendCommand("setoption name MultiPV value 1")
                sendCommand("isready")
            }
            is UciEvent.ReadyOk -> {
                initTimeoutJob?.cancel()
                isEngineReady = true
                if (!isSearching) {
                    _status.value = EngineStatus.Ready(engineName)
                }
                if (pendingRequest != null && !isSearching) {
                    dispatchPendingSearch()
                }
            }
            is UciEvent.Info -> {
                val req = activeRequest ?: return
                if (stopSentForActiveSearch) return
                val firstUci = event.pvUci.firstOrNull() ?: return
                if (ChessRules.parseUciMove(req.position, firstUci) == null) return

                val now = SystemClock.uptimeMillis()
                val shouldEmit = event.depth >= req.depth ||
                    (event.depth >= 4 && now - lastInfoEmitUptimeMs >= INFO_EMIT_INTERVAL_MS)

                val (scoreText, cpWhite, mateWhite) = UciParser.formatScoreForWhite(
                    cpSideToMove = event.cpScoreSideToMove,
                    mateSideToMove = event.mateSideToMove,
                    sideToMove = req.position.turn
                )

                if (!shouldEmit) {
                    // Cache lightweight summary without running full PV-to-SAN conversion on every early ply
                    latestInfoForActiveSearch = EngineAnalysis(
                        fen = req.fen,
                        depth = event.depth,
                        bestMoveUci = firstUci,
                        bestMoveSan = latestInfoForActiveSearch?.takeIf { it.bestMoveUci == firstUci }?.bestMoveSan
                            ?: UciParser.formatSingleMoveSan(req.position, firstUci),
                        scoreText = scoreText,
                        cpScoreWhite = cpWhite,
                        mateInMovesWhite = mateWhite,
                        pvUci = event.pvUci,
                        pvSan = emptyList(),
                        nodes = event.nodes,
                        nps = event.nps,
                        isComplete = false
                    )
                    return
                }

                lastInfoEmitUptimeMs = now
                val pvSan = ChessRules.pvToSan(req.position, event.pvUci, maxMoves = 6)
                val bestSan = pvSan.firstOrNull() ?: UciParser.formatSingleMoveSan(req.position, firstUci)

                val update = EngineAnalysis(
                    fen = req.fen,
                    depth = event.depth,
                    bestMoveUci = firstUci,
                    bestMoveSan = bestSan,
                    scoreText = scoreText,
                    cpScoreWhite = cpWhite,
                    mateInMovesWhite = mateWhite,
                    pvUci = event.pvUci,
                    pvSan = pvSan,
                    nodes = event.nodes,
                    nps = event.nps,
                    isComplete = false
                )
                latestInfoForActiveSearch = update
                _analysis.value = update
            }
            is UciEvent.BestMove -> {
                stopWatchdogJob?.cancel()
                isSearching = false
                val wasCanceled = stopSentForActiveSearch
                stopSentForActiveSearch = false
                val req = activeRequest

                if (pendingRequest != null) {
                    dispatchPendingSearch()
                    return
                }
                _status.value = EngineStatus.Ready(engineName)
                if (wasCanceled || req == null || event.moveUci == "(none)") {
                    return
                }

                val prev = latestInfoForActiveSearch
                val bestSan = if (prev != null && prev.bestMoveUci == event.moveUci) {
                    prev.bestMoveSan
                } else {
                    UciParser.formatSingleMoveSan(req.position, event.moveUci)
                }
                val pvUci = if (prev != null && prev.bestMoveUci == event.moveUci && prev.pvUci.isNotEmpty()) {
                    prev.pvUci
                } else {
                    listOf(event.moveUci)
                }
                val pvSan = if (prev != null && prev.bestMoveUci == event.moveUci && prev.pvSan.isNotEmpty()) {
                    prev.pvSan
                } else {
                    ChessRules.pvToSan(req.position, pvUci, maxMoves = 6).ifEmpty { listOf(bestSan) }
                }

                lastCompletedKey = req.fen to req.depth
                _analysis.value = EngineAnalysis(
                    fen = req.fen,
                    depth = prev?.depth ?: req.depth,
                    bestMoveUci = event.moveUci,
                    bestMoveSan = bestSan,
                    ponderUci = event.ponderUci,
                    scoreText = prev?.scoreText ?: "0.00",
                    cpScoreWhite = prev?.cpScoreWhite,
                    mateInMovesWhite = prev?.mateInMovesWhite,
                    pvUci = pvUci,
                    pvSan = pvSan,
                    nodes = prev?.nodes ?: 0L,
                    nps = prev?.nps ?: 0L,
                    isComplete = true
                )
            }
        }
    }

    private fun reportError(message: String) {
        initTimeoutJob?.cancel()
        stopWatchdogJob?.cancel()
        isEngineReady = false
        isSearching = false
        stopSentForActiveSearch = false
        _status.value = EngineStatus.Error(message)
    }

    private inner class StockfishJsBridge {
        @JavascriptInterface
        fun onWorkerCreated(@Suppress("UNUSED_PARAMETER") msg: String) {
            sendCommand("uci")
        }

        @JavascriptInterface
        fun onUciLine(line: String) {
            if (!isDisposed) {
                scope.launch(engineDispatcher) {
                    if (!isDisposed) {
                        handleUciLine(line)
                    }
                }
            }
        }

        @JavascriptInterface
        fun onEngineError(errorMessage: String) {
            if (!isDisposed) {
                scope.launch(engineDispatcher) {
                    if (!isDisposed) {
                        reportError(errorMessage.ifBlank { "Stockfish engine failed to start." })
                    }
                }
            }
        }
    }

    companion object {
        private const val ASSET_HOST = "appassets.androidplatform.net"
        private const val ASSET_PREFIX = "/assets/stockfish/"
        private const val BRIDGE_URL = "https://$ASSET_HOST${ASSET_PREFIX}engine.html"
        private const val INFO_EMIT_INTERVAL_MS = 120L
    }
}
