package com.example.engine

import com.example.chess.ChessPosition
import com.example.chess.ChessRules
import com.example.chess.PieceColor
import kotlinx.coroutines.flow.StateFlow
import java.util.Locale

sealed interface EngineStatus {
    data object Initializing : EngineStatus
    data class Ready(val engineName: String) : EngineStatus
    data class Analyzing(val engineName: String, val depth: Int) : EngineStatus
    data class Error(val message: String) : EngineStatus
}

data class CandidateMove(
    val rank: Int,
    val moveUci: String,
    val moveSan: String,
    val scoreText: String,
    val cpScoreWhite: Int? = null,
    val mateInMovesWhite: Int? = null,
    val pvUci: List<String> = emptyList(),
    val pvSan: List<String> = emptyList(),
    val depth: Int = 0
)

data class EngineAnalysis(
    val fen: String,
    val depth: Int,
    val bestMoveUci: String,
    val bestMoveSan: String,
    val ponderUci: String? = null,
    val scoreText: String,
    val cpScoreWhite: Int? = null,
    val mateInMovesWhite: Int? = null,
    val pvUci: List<String> = emptyList(),
    val pvSan: List<String> = emptyList(),
    val candidateMoves: List<CandidateMove> = emptyList(),
    val nodes: Long = 0L,
    val nps: Long = 0L,
    val isComplete: Boolean = false
)

sealed interface UciEvent {
    data class IdName(val name: String) : UciEvent
    data object UciOk : UciEvent
    data object ReadyOk : UciEvent
    data class Info(
        val depth: Int,
        val selDepth: Int?,
        val multipv: Int,
        val cpScoreSideToMove: Int?,
        val mateSideToMove: Int?,
        val nodes: Long,
        val nps: Long,
        val pvUci: List<String>
    ) : UciEvent

    data class BestMove(val moveUci: String, val ponderUci: String?) : UciEvent
}

interface ChessEngineClient {
    val status: StateFlow<EngineStatus>
    val analysis: StateFlow<EngineAnalysis?>
    fun analyzePosition(position: ChessPosition, depth: Int, multiPv: Int = 1)
    fun stopAnalysis()
    fun newGame()
    fun retryInitialization()
    fun release()
}

object UciParser {

    fun parseLine(rawLine: String): UciEvent? {
        val line = rawLine.trim()
        if (line.isEmpty()) return null
        if (line == "uciok") return UciEvent.UciOk
        if (line == "readyok") return UciEvent.ReadyOk
        if (line.startsWith("id name ")) {
            return UciEvent.IdName(line.removePrefix("id name ").trim())
        }
        if (line.startsWith("bestmove ")) {
            val tokens = line.split(Regex("\\s+"))
            val best = tokens.getOrNull(1) ?: return null
            val ponderIdx = tokens.indexOf("ponder")
            val ponder = if (ponderIdx >= 0) tokens.getOrNull(ponderIdx + 1) else null
            return UciEvent.BestMove(best, ponder)
        }
        if (line.startsWith("info ")) {
            return parseInfoLine(line)
        }
        return null
    }

    private fun parseInfoLine(line: String): UciEvent.Info? {
        val tokens = line.split(Regex("\\s+"))
        var depth = 0
        var selDepth: Int? = null
        var cpScore: Int? = null
        var mateScore: Int? = null
        var nodes = 0L
        var nps = 0L
        var multipv = 1
        var pvList: List<String> = emptyList()

        var i = 1
        while (i < tokens.size) {
            when (tokens[i]) {
                "depth" -> {
                    depth = tokens.getOrNull(i + 1)?.toIntOrNull() ?: 0
                    i += 2
                }
                "seldepth" -> {
                    selDepth = tokens.getOrNull(i + 1)?.toIntOrNull()
                    i += 2
                }
                "multipv" -> {
                    multipv = tokens.getOrNull(i + 1)?.toIntOrNull() ?: 1
                    i += 2
                }
                "score" -> {
                    val kind = tokens.getOrNull(i + 1)
                    val value = tokens.getOrNull(i + 2)?.toIntOrNull()
                    if (kind == "cp" && value != null) {
                        cpScore = value
                        mateScore = null
                        i += 3
                    } else if (kind == "mate" && value != null) {
                        mateScore = value
                        cpScore = null
                        i += 3
                    } else {
                        i += 2
                    }
                }
                "nodes" -> {
                    nodes = tokens.getOrNull(i + 1)?.toLongOrNull() ?: 0L
                    i += 2
                }
                "nps" -> {
                    nps = tokens.getOrNull(i + 1)?.toLongOrNull() ?: 0L
                    i += 2
                }
                "pv" -> {
                    pvList = tokens.drop(i + 1)
                    break
                }
                else -> i++
            }
        }

        if (depth <= 0 || multipv !in 1..3 || pvList.isEmpty()) return null
        return UciEvent.Info(
            depth = depth,
            selDepth = selDepth,
            multipv = multipv,
            cpScoreSideToMove = cpScore,
            mateSideToMove = mateScore,
            nodes = nodes,
            nps = nps,
            pvUci = pvList
        )
    }

    fun formatScoreForWhite(
        cpSideToMove: Int?,
        mateSideToMove: Int?,
        sideToMove: PieceColor
    ): Triple<String, Int?, Int?> {
        val sign = if (sideToMove == PieceColor.WHITE) 1 else -1
        if (mateSideToMove != null) {
            val whiteMate = mateSideToMove * sign
            val text = if (whiteMate > 0) "M+$whiteMate" else "M$whiteMate"
            return Triple(text, null, whiteMate)
        }
        if (cpSideToMove != null) {
            val whiteCp = cpSideToMove * sign
            val pawns = whiteCp / 100.0
            val formatted = if (whiteCp >= 0) {
                String.format(Locale.US, "+%.2f", pawns)
            } else {
                String.format(Locale.US, "%.2f", pawns)
            }
            return Triple(formatted, whiteCp, null)
        }
        return Triple("0.00", 0, null)
    }

    fun formatSingleMoveSan(pos: ChessPosition, uci: String): String {
        val move = ChessRules.parseUciMove(pos, uci) ?: return uci
        val legal = ChessRules.legalMoves(pos)
        val next = ChessRules.applyMove(pos, move)
        return ChessRules.toSan(pos, move, legal, next)
    }
}
