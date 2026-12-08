package com.example.engine

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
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
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.IOException

class WebViewStockfishEngine(
    context: Context,
    private val scope: CoroutineScope
) : ChessEngineClient {

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())

    private val _status = MutableStateFlow<EngineStatus>(EngineStatus.Initializing)
    override val status: StateFlow<EngineStatus> = _status.asStateFlow()

    private val _analysis = MutableStateFlow<EngineAnalysis?>(null)
    override val analysis: StateFlow<EngineAnalysis?> = _analysis.asStateFlow()

    private var webView: WebView? = null
    private var engineName: String = "Stockfish 19 Lite WASM"
    private var isEngineReady = false
    private var isDisposed = false
    private var isSearching = false

    private var activePosition: ChessPosition? = null
    private var activeFen: String? = null
    private var activeDepth: Int = 12
    private var latestInfoForActiveSearch: EngineAnalysis? = null

    private var pendingPosition: ChessPosition? = null
    private var pendingDepth: Int = 12
    private var initTimeoutJob: Job? = null
    private var searchGeneration: Long = 0L

    init {
        initializeWebView()
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun initializeWebView() {
        mainHandler.post {
            if (isDisposed) return@post
            cleanupWebViewOnly()
            isEngineReady = false
            isSearching = false
            _status.value = EngineStatus.Initializing
            startInitTimeout()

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
                        } catch (e: IOException) {
                            reportError("Missing local engine asset: $assetRelPath")
                            null
                        }
                    }

                    override fun onReceivedError(
                        view: WebView?,
                        request: WebResourceRequest?,
                        error: WebResourceError?
                    ) {
                        if (request?.isForMainFrame == true) {
                            reportError("Stockfish bridge load error: ${error?.description}")
                        }
                    }

                    override fun onRenderProcessGone(
                        view: WebView?,
                        detail: RenderProcessGoneDetail?
                    ): Boolean {
                        reportError("Engine WebView process exited unexpectedly. Tap retry to restart.")
                        cleanupWebViewOnly()
                        return true
                    }
                }
                webView = wv
                wv.loadUrl(BRIDGE_URL)
            } catch (t: Throwable) {
                reportError("Unable to create local Stockfish runtime: ${t.message ?: "Unknown error"}")
            }
        }
    }

    private fun startInitTimeout() {
        initTimeoutJob?.cancel()
        initTimeoutJob = scope.launch {
            delay(15_000L)
            if (!isEngineReady && !isDisposed && _status.value is EngineStatus.Initializing) {
                reportError("Stockfish initialization timed out on this device.")
            }
        }
    }

    override fun analyzePosition(position: ChessPosition, depth: Int) {
        val clampedDepth = depth.coerceIn(4, 20)
        val legal = ChessRules.legalMoves(position)
        if (legal.isEmpty()) {
            stopAnalysis()
            _analysis.value = null
            return
        }

        mainHandler.post {
            if (isDisposed) return@post
            pendingPosition = position
            pendingDepth = clampedDepth

            if (!isEngineReady) {
                return@post
            }

            if (isSearching) {
                // Stop current search first; once bestmove arrives, pending search starts cleanly.
                sendCommand("stop")
            } else {
                dispatchPendingSearch()
            }
        }
    }

    override fun stopAnalysis() {
        mainHandler.post {
            pendingPosition = null
            if (isEngineReady && isSearching) {
                sendCommand("stop")
            }
        }
    }

    override fun newGame() {
        mainHandler.post {
            pendingPosition = null
            latestInfoForActiveSearch = null
            _analysis.value = null
            if (isEngineReady) {
                if (isSearching) {
                    sendCommand("stop")
                }
                sendCommand("ucinewgame")
                sendCommand("isready")
            }
        }
    }

    override fun retryInitialization() {
        initializeWebView()
    }

    override fun release() {
        isDisposed = true
        initTimeoutJob?.cancel()
        mainHandler.post {
            cleanupWebViewOnly()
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
        val pos = pendingPosition ?: return
        val depth = pendingDepth
        pendingPosition = null

        val fen = ChessRules.toFen(pos)
        searchGeneration++
        activePosition = pos
        activeFen = fen
        activeDepth = depth
        latestInfoForActiveSearch = null
        isSearching = true
        _status.value = EngineStatus.Analyzing(engineName, depth)

        sendCommand("position fen $fen")
        sendCommand("go depth $depth")
    }

    private fun sendCommand(cmd: String) {
        val wv = webView ?: return
        val quoted = JSONObject.quote(cmd)
        wv.evaluateJavascript("window.sendUciCommand && window.sendUciCommand($quoted);", null)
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
                if (pendingPosition != null && !isSearching) {
                    dispatchPendingSearch()
                }
            }
            is UciEvent.Info -> {
                val pos = activePosition ?: return
                val fen = activeFen ?: return
                val firstUci = event.pvUci.firstOrNull() ?: return
                if (ChessRules.parseUciMove(pos, firstUci) == null) return

                val (scoreText, cpWhite, mateWhite) = UciParser.formatScoreForWhite(
                    cpSideToMove = event.cpScoreSideToMove,
                    mateSideToMove = event.mateSideToMove,
                    sideToMove = pos.turn
                )
                val pvSan = ChessRules.pvToSan(pos, event.pvUci, maxMoves = 7)
                val bestSan = pvSan.firstOrNull() ?: UciParser.formatSingleMoveSan(pos, firstUci)

                val update = EngineAnalysis(
                    fen = fen,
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
                isSearching = false
                val pos = activePosition
                val fen = activeFen
                if (pendingPosition != null) {
                    // Position already changed while previous search was stopping; discard stale result and analyze new board.
                    dispatchPendingSearch()
                    return
                }
                _status.value = EngineStatus.Ready(engineName)
                if (pos != null && fen != null && event.moveUci != "(none)") {
                    val prev = latestInfoForActiveSearch
                    val bestSan = if (prev != null && prev.bestMoveUci == event.moveUci) {
                        prev.bestMoveSan
                    } else {
                        UciParser.formatSingleMoveSan(pos, event.moveUci)
                    }
                    val pvUci = if (prev != null && prev.bestMoveUci == event.moveUci && prev.pvUci.isNotEmpty()) {
                        prev.pvUci
                    } else {
                        listOf(event.moveUci)
                    }
                    val pvSan = if (prev != null && prev.bestMoveUci == event.moveUci && prev.pvSan.isNotEmpty()) {
                        prev.pvSan
                    } else {
                        listOf(bestSan)
                    }
                    _analysis.value = EngineAnalysis(
                        fen = fen,
                        depth = prev?.depth ?: activeDepth,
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
    }

    private fun reportError(message: String) {
        initTimeoutJob?.cancel()
        isEngineReady = false
        isSearching = false
        _status.value = EngineStatus.Error(message)
    }

    private inner class StockfishJsBridge {
        @JavascriptInterface
        fun onWorkerCreated(@Suppress("UNUSED_PARAMETER") msg: String) {
            mainHandler.post {
                if (!isDisposed) {
                    sendCommand("uci")
                }
            }
        }

        @JavascriptInterface
        fun onUciLine(line: String) {
            mainHandler.post {
                if (!isDisposed) {
                    handleUciLine(line)
                }
            }
        }

        @JavascriptInterface
        fun onEngineError(errorMessage: String) {
            mainHandler.post {
                if (!isDisposed) {
                    reportError(errorMessage.ifBlank { "Stockfish engine failed to start." })
                }
            }
        }
    }

    companion object {
        private const val ASSET_HOST = "appassets.androidplatform.net"
        private const val ASSET_PREFIX = "/assets/stockfish/"
        private const val BRIDGE_URL = "https://$ASSET_HOST${ASSET_PREFIX}engine.html"
    }
}
