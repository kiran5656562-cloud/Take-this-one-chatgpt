package com.example.chess

import com.example.engine.EngineAnalysis
import kotlin.math.abs
import kotlin.math.max
import java.util.Locale

object ChessAnalysisInsights {

    fun detectThreats(pos: ChessPosition): List<ChessThreat> {
        val threats = mutableListOf<ChessThreat>()
        val defender = pos.turn
        val attacker = defender.opposite()
        val defenderName = defender.displayName()
        val attackerName = attacker.displayName()

        val defKingIdx = pos.board.indexOfFirst { it?.type == PieceType.KING && it.color == defender }
        val defKingSq = if (defKingIdx >= 0) Square.fromIndex(defKingIdx) else null

        // 1. Direct check on side to move
        if (defKingSq != null && ChessRules.isInCheck(pos, defender)) {
            val checkers = findDirectAttackers(pos.board, defKingSq, attacker)
            val checkerDesc = checkers.firstOrNull()?.let { (sq, p) ->
                "${p.type.displayName()} on ${sq.toAlgebraic()}"
            } ?: "enemy piece"
            threats += ChessThreat(
                severity = ThreatSeverity.CRITICAL,
                title = "$defenderName king in check",
                detail = "$defenderName king on ${defKingSq.toAlgebraic()} is attacked by $checkerDesc."
            )
        } else if (defKingSq != null && !ChessRules.isInCheck(pos, attacker)) {
            // 2. Immediate Mate-in-1 threat if side to move ignores defense
            val nullMovePos = pos.copy(turn = attacker, enPassantTarget = null)
            val oppMoves = ChessRules.legalMoves(nullMovePos)
            val mateMove = oppMoves.firstOrNull { move ->
                val next = ChessRules.applyMove(nullMovePos, move)
                ChessRules.legalMoves(next).isEmpty() && ChessRules.isInCheck(next, defender)
            }
            if (mateMove != null) {
                val mateSan = ChessRules.toSan(
                    nullMovePos,
                    mateMove,
                    oppMoves,
                    ChessRules.applyMove(nullMovePos, mateMove)
                )
                threats += ChessThreat(
                    severity = ThreatSeverity.CRITICAL,
                    title = "Mate threat ($mateSan)",
                    detail = "$attackerName threatens immediate checkmate with $mateSan."
                )
            }
        }

        // 3. Hanging / undefended pieces and losing material trades for the side to move
        val flaggedSquares = HashSet<Square>()
        for (idx in 0 until 64) {
            val piece = pos.board[idx] ?: continue
            if (piece.color != defender || piece.type == PieceType.KING) continue
            val sq = Square.fromIndex(idx)
            val attackers = findDirectAttackers(pos.board, sq, attacker)
            if (attackers.isEmpty()) continue

            val isDefended = ChessRules.isSquareAttacked(pos.board, sq, defender)
            val lowestAttacker = attackers.minByOrNull { it.second.type.materialValue } ?: continue

            if (!isDefended && piece.type.materialValue >= 3) {
                flaggedSquares += sq
                threats += ChessThreat(
                    severity = ThreatSeverity.HIGH,
                    title = "Undefended ${piece.type.displayName()} on ${sq.toAlgebraic()}",
                    detail = "$attackerName's ${lowestAttacker.second.type.displayName()} on ${lowestAttacker.first.toAlgebraic()} threatens your undefended ${piece.type.displayName()}."
                )
            } else if (lowestAttacker.second.type.materialValue < piece.type.materialValue) {
                flaggedSquares += sq
                threats += ChessThreat(
                    severity = ThreatSeverity.HIGH,
                    title = "${piece.type.displayName()} under attack (${sq.toAlgebraic()})",
                    detail = "Lower-value $attackerName ${lowestAttacker.second.type.displayName()} on ${lowestAttacker.first.toAlgebraic()} attacks ${piece.type.displayName()}."
                )
            }
        }

        // 4. Pawn promotion threat by attacker
        val promoSourceRow = if (attacker == PieceColor.WHITE) 1 else 6
        val promoDestRow = if (attacker == PieceColor.WHITE) 0 else 7
        for (c in 0 until 8) {
            val sq = Square(promoSourceRow, c)
            val p = pos.pieceAt(sq)
            if (p != null && p.color == attacker && p.type == PieceType.PAWN) {
                val pushSq = Square(promoDestRow, c)
                if (pos.pieceAt(pushSq) == null) {
                    threats += ChessThreat(
                        severity = ThreatSeverity.HIGH,
                        title = "Promotion threat on ${pushSq.toAlgebraic()}",
                        detail = "$attackerName pawn on ${sq.toAlgebraic()} is one square from queening."
                    )
                }
            }
        }

        // 5. Absolute pins against defender's king
        if (defKingSq != null) {
            detectAbsolutePins(pos.board, defKingSq, defender, attacker, flaggedSquares, threats)
        }

        // 6. Undefended opponent targets (tactical opportunities) if no severe incoming threats
        if (threats.isEmpty()) {
            for (idx in 0 until 64) {
                val piece = pos.board[idx] ?: continue
                if (piece.color != attacker || piece.type == PieceType.KING || piece.type == PieceType.PAWN) continue
                val sq = Square.fromIndex(idx)
                val defAttackers = findDirectAttackers(pos.board, sq, defender)
                if (defAttackers.isNotEmpty() && !ChessRules.isSquareAttacked(pos.board, sq, attacker)) {
                    val att = defAttackers.first()
                    threats += ChessThreat(
                        severity = ThreatSeverity.MEDIUM,
                        title = "Target: $attackerName ${piece.type.displayName()} on ${sq.toAlgebraic()}",
                        detail = "${att.second.type.displayName()} on ${att.first.toAlgebraic()} attacks an undefended ${piece.type.displayName()}."
                    )
                    break
                }
            }
        }

        return threats
            .sortedBy { it.severity.ordinal }
            .take(3)
    }

    fun explainRecommendedMove(
        pos: ChessPosition,
        analysis: EngineAnalysis
    ): String {
        val move = ChessRules.parseUciMove(pos, analysis.bestMoveUci) ?: return ""
        val moving = pos.pieceAt(move.from) ?: return ""
        val nextPos = ChessRules.applyMove(pos, move)
        val enemy = pos.turn.opposite()
        val reasons = mutableListOf<String>()

        // 1. Checkmate / Check
        if (ChessRules.legalMoves(nextPos).isEmpty() && ChessRules.isInCheck(nextPos, nextPos.turn)) {
            reasons += "Delivers checkmate"
        } else if (analysis.mateInMovesWhite != null) {
            val matePly = abs(analysis.mateInMovesWhite)
            reasons += "Forces checkmate in $matePly"
        } else if (ChessRules.isInCheck(nextPos, nextPos.turn)) {
            reasons += "Gives check to force a reply"
        }

        // 2. Escapes check
        if (ChessRules.isInCheck(pos, pos.turn) && reasons.none { it.startsWith("Delivers") }) {
            reasons += "gets the king out of check"
        }

        // 3. Promotion
        if (move.promotion != null) {
            reasons += "promotes pawn to ${move.promotion.displayName()}"
        }

        // 4. Material capture
        if (move.isEnPassant) {
            reasons += "captures pawn en passant"
        } else if (move.isCapture) {
            val captured = pos.pieceAt(move.to)
            if (captured != null) {
                val defended = ChessRules.isSquareAttacked(nextPos.board, move.to, enemy)
                if (!defended) {
                    reasons += "wins undefended ${captured.type.displayName()} on ${move.to.toAlgebraic()}"
                } else if (captured.type.materialValue > moving.type.materialValue) {
                    reasons += "gains material capturing ${captured.type.displayName()}"
                } else {
                    reasons += "captures ${captured.type.displayName()} on ${move.to.toAlgebraic()}"
                }
            }
        }

        // 5. King safety / Castling
        if (move.isCastleKingSide) {
            reasons += "castles kingside for king safety and rook activation"
        } else if (move.isCastleQueenSide) {
            reasons += "castles queenside to shelter the king and centralize the rook"
        }

        // 6. Saves a threatened piece
        if (!move.isCapture && moving.type != PieceType.KING && moving.type != PieceType.PAWN) {
            val wasThreatened = findDirectAttackers(pos.board, move.from, enemy).any {
                !ChessRules.isSquareAttacked(pos.board, move.from, pos.turn) ||
                    it.second.type.materialValue < moving.type.materialValue
            }
            val safeAfter = !ChessRules.isSquareAttacked(nextPos.board, move.to, enemy) ||
                ChessRules.isSquareAttacked(nextPos.board, move.to, pos.turn)
            if (wasThreatened && safeAfter) {
                reasons += "moves ${moving.type.displayName()} to safety"
            }
        }

        // 7. New tactical attacks created by moved piece on nextPos
        val newTargets = mutableListOf<Pair<Square, ChessPiece>>()
        for (idx in 0 until 64) {
            val p = nextPos.board[idx] ?: continue
            if (p.color != enemy || p.type == PieceType.PAWN || p.type == PieceType.KING) continue
            val sq = Square.fromIndex(idx)
            if (doesPieceAttackSquare(nextPos.board, move.to, moving.type, pos.turn, sq)) {
                val undefended = !ChessRules.isSquareAttacked(nextPos.board, sq, enemy)
                if (undefended || p.type.materialValue > moving.type.materialValue || p.type == PieceType.QUEEN) {
                    newTargets += sq to p
                }
            }
        }
        if (newTargets.size >= 2) {
            val tDesc = newTargets.take(2).joinToString(" & ") { "${it.second.type.displayName()} on ${it.first.toAlgebraic()}" }
            reasons += "creates a double attack on $tDesc"
        } else if (newTargets.size == 1) {
            val (tSq, tPiece) = newTargets[0]
            if (tPiece.type == PieceType.QUEEN) {
                reasons += "pressures enemy queen on ${tSq.toAlgebraic()}"
            } else if (!ChessRules.isSquareAttacked(nextPos.board, tSq, enemy)) {
                reasons += "targets undefended ${tPiece.type.displayName()} on ${tSq.toAlgebraic()}"
            }
        }

        // 8. Opening development & center control
        val backRow = if (pos.turn == PieceColor.WHITE) 7 else 0
        if ((moving.type == PieceType.KNIGHT || moving.type == PieceType.BISHOP) &&
            move.from.row == backRow && move.to.row != backRow
        ) {
            reasons += "develops ${moving.type.displayName()} to an active square"
        } else if (move.to.toAlgebraic() in CENTER_SQUARES && reasons.isEmpty()) {
            reasons += "claims central control on ${move.to.toAlgebraic()}"
        }

        // 9. Rook on open / semi-open file
        if (moving.type == PieceType.ROOK && reasons.isEmpty()) {
            val hasFriendlyPawn = (0..7).any { r ->
                nextPos.pieceAt(Square(r, move.to.col)) == ChessPiece(PieceType.PAWN, pos.turn)
            }
            if (!hasFriendlyPawn) {
                val hasEnemyPawn = (0..7).any { r ->
                    nextPos.pieceAt(Square(r, move.to.col)) == ChessPiece(PieceType.PAWN, enemy)
                }
                reasons += if (!hasEnemyPawn) {
                    "places rook on open ${'a' + move.to.col}-file"
                } else {
                    "places rook on semi-open ${'a' + move.to.col}-file"
                }
            }
        }

        if (reasons.isEmpty()) {
            return "Strongest positional continuation (${analysis.scoreText} at depth ${analysis.depth})."
        }

        val combined = reasons.distinct().take(2).joinToString(" and ")
        return combined.replaceFirstChar { it.uppercaseChar() } + "."
    }

    fun evaluateMoveQuality(
        playedUci: String,
        playedSan: String,
        evalBeforeWhiteCp: Int?,
        evalBeforeMateWhite: Int?,
        expectedBestUci: String?,
        expectedBestSan: String?,
        evalAfterWhiteCp: Int?,
        evalAfterMateWhite: Int?,
        movedColor: PieceColor,
        blunderThresholdCp: Int
    ): MoveAssessment? {
        val beforeCpWhite = toComparableWhiteCp(evalBeforeWhiteCp, evalBeforeMateWhite) ?: return null
        val afterCpWhite = toComparableWhiteCp(evalAfterWhiteCp, evalAfterMateWhite) ?: return null

        val sign = if (movedColor == PieceColor.WHITE) 1 else -1
        val expectedScore = beforeCpWhite * sign
        val actualScore = afterCpWhite * sign

        val matchesBest = !expectedBestUci.isNullOrBlank() &&
            playedUci.equals(expectedBestUci, ignoreCase = true)

        val rawDiff = actualScore - expectedScore
        val cpLoss = if (matchesBest) 0 else max(0, -rawDiff)
        val displayDiff = if (matchesBest) 0 else rawDiff

        val blunderCutoff = blunderThresholdCp.coerceIn(100, 400)
        val mistakeCutoff = (blunderCutoff * 0.5).toInt().coerceIn(75, blunderCutoff - 20)
        val inaccuracyCutoff = (mistakeCutoff * 0.5).toInt().coerceIn(40, mistakeCutoff - 15)

        val quality = when {
            matchesBest || cpLoss <= 15 -> MoveQuality.BEST
            cpLoss <= 30 -> MoveQuality.EXCELLENT
            cpLoss < inaccuracyCutoff -> MoveQuality.GOOD
            cpLoss < mistakeCutoff -> MoveQuality.INACCURACY
            cpLoss < blunderCutoff -> MoveQuality.MISTAKE
            else -> MoveQuality.BLUNDER
        }

        val hadWinningBefore = expectedScore >= 250 || (evalBeforeMateWhite != null && evalBeforeMateWhite * sign > 0)
        val lostWinningAfter = actualScore <= 50 && (evalAfterMateWhite == null || evalAfterMateWhite * sign <= 0)
        val isMissedOpportunity = !matchesBest && (
            (hadWinningBefore && lostWinningAfter) ||
                (cpLoss >= mistakeCutoff && expectedBestSan != null)
            )

        val diffText = if (displayDiff >= 0) {
            String.format(Locale.US, "+%.2f", displayDiff / 100.0)
        } else {
            String.format(Locale.US, "%.2f", displayDiff / 100.0)
        }

        val summary = when (quality) {
            MoveQuality.BEST -> "$playedSan matches top REGALIA move ($diffText)"
            MoveQuality.EXCELLENT, MoveQuality.GOOD -> {
                val bestHint = expectedBestSan?.let { " • Best: $it" }.orEmpty()
                "$playedSan is ${quality.label} ($diffText)$bestHint"
            }
            MoveQuality.INACCURACY, MoveQuality.MISTAKE, MoveQuality.BLUNDER -> {
                val missPrefix = if (isMissedOpportunity) "Missed " else "Best was "
                val bestHint = expectedBestSan?.let { " ($missPrefix$it)" }.orEmpty()
                "$playedSan is a ${quality.label} ($diffText)$bestHint"
            }
        }

        return MoveAssessment(
            playedSan = playedSan,
            playedUci = playedUci,
            expectedBestSan = expectedBestSan,
            expectedBestUci = expectedBestUci,
            evalDiffCp = displayDiff,
            cpLoss = cpLoss,
            quality = quality,
            isMissedOpportunity = isMissedOpportunity,
            summary = summary
        )
    }

    fun toComparableWhiteCp(cpWhite: Int?, mateWhite: Int?): Int? {
        if (mateWhite != null) {
            val sign = if (mateWhite > 0) 1 else -1
            return sign * (10_000 - abs(mateWhite).coerceAtMost(50) * 50)
        }
        return cpWhite
    }

    private fun detectAbsolutePins(
        board: List<ChessPiece?>,
        kingSq: Square,
        defender: PieceColor,
        attacker: PieceColor,
        flaggedSquares: MutableSet<Square>,
        out: MutableList<ChessThreat>
    ) {
        val dirs = arrayOf(
            Triple(-1, 0, true), Triple(1, 0, true), Triple(0, -1, true), Triple(0, 1, true),
            Triple(-1, -1, false), Triple(-1, 1, false), Triple(1, -1, false), Triple(1, 1, false)
        )
        for ((dr, dc, isOrtho) in dirs) {
            var r = kingSq.row + dr
            var c = kingSq.col + dc
            var candidateSq: Square? = null
            var candidatePiece: ChessPiece? = null
            while (r in 0..7 && c in 0..7) {
                val sq = Square(r, c)
                val p = board[sq.index]
                if (p != null) {
                    if (candidatePiece == null) {
                        if (p.color == defender) {
                            candidateSq = sq
                            candidatePiece = p
                        } else {
                            break
                        }
                    } else {
                        val isSlider = p.color == attacker && (
                            p.type == PieceType.QUEEN ||
                                (isOrtho && p.type == PieceType.ROOK) ||
                                (!isOrtho && p.type == PieceType.BISHOP)
                            )
                        if (isSlider && candidateSq != null && candidatePiece.type != PieceType.PAWN && candidateSq !in flaggedSquares) {
                            out += ChessThreat(
                                severity = ThreatSeverity.MEDIUM,
                                title = "Pinned ${candidatePiece.type.displayName()} on ${candidateSq.toAlgebraic()}",
                                detail = "${p.type.displayName()} on ${sq.toAlgebraic()} pins ${candidatePiece.type.displayName()} to the ${defender.displayName()} king."
                            )
                        }
                        break
                    }
                }
                r += dr
                c += dc
            }
        }
    }

    private fun findDirectAttackers(
        board: List<ChessPiece?>,
        target: Square,
        byColor: PieceColor
    ): List<Pair<Square, ChessPiece>> {
        val result = mutableListOf<Pair<Square, ChessPiece>>()

        // Pawns
        val pawnRow = if (byColor == PieceColor.WHITE) target.row + 1 else target.row - 1
        if (pawnRow in 0..7) {
            for (dc in intArrayOf(-1, 1)) {
                val c = target.col + dc
                if (c in 0..7) {
                    val sq = Square(pawnRow, c)
                    val p = board[sq.index]
                    if (p != null && p.color == byColor && p.type == PieceType.PAWN) {
                        result += sq to p
                    }
                }
            }
        }

        // Knights
        for ((dr, dc) in KNIGHT_OFFSETS) {
            val r = target.row + dr
            val c = target.col + dc
            if (r in 0..7 && c in 0..7) {
                val sq = Square(r, c)
                val p = board[sq.index]
                if (p != null && p.color == byColor && p.type == PieceType.KNIGHT) {
                    result += sq to p
                }
            }
        }

        // Ortho rays
        for ((dr, dc) in ORTHO_DIRS) {
            var r = target.row + dr
            var c = target.col + dc
            while (r in 0..7 && c in 0..7) {
                val sq = Square(r, c)
                val p = board[sq.index]
                if (p != null) {
                    if (p.color == byColor && (p.type == PieceType.ROOK || p.type == PieceType.QUEEN)) {
                        result += sq to p
                    }
                    break
                }
                r += dr
                c += dc
            }
        }

        // Diag rays
        for ((dr, dc) in DIAG_DIRS) {
            var r = target.row + dr
            var c = target.col + dc
            while (r in 0..7 && c in 0..7) {
                val sq = Square(r, c)
                val p = board[sq.index]
                if (p != null) {
                    if (p.color == byColor && (p.type == PieceType.BISHOP || p.type == PieceType.QUEEN)) {
                        result += sq to p
                    }
                    break
                }
                r += dr
                c += dc
            }
        }

        return result
    }

    private fun doesPieceAttackSquare(
        board: List<ChessPiece?>,
        from: Square,
        type: PieceType,
        color: PieceColor,
        target: Square
    ): Boolean {
        val dr = target.row - from.row
        val dc = target.col - from.col
        if (dr == 0 && dc == 0) return false
        return when (type) {
            PieceType.PAWN -> {
                val step = if (color == PieceColor.WHITE) -1 else 1
                dr == step && abs(dc) == 1
            }
            PieceType.KNIGHT -> (abs(dr) == 2 && abs(dc) == 1) || (abs(dr) == 1 && abs(dc) == 2)
            PieceType.KING -> abs(dr) <= 1 && abs(dc) <= 1
            PieceType.BISHOP -> abs(dr) == abs(dc) && isRayClear(board, from, target)
            PieceType.ROOK -> (dr == 0 || dc == 0) && isRayClear(board, from, target)
            PieceType.QUEEN -> (dr == 0 || dc == 0 || abs(dr) == abs(dc)) && isRayClear(board, from, target)
        }
    }

    private fun isRayClear(board: List<ChessPiece?>, from: Square, target: Square): Boolean {
        val stepR = (target.row - from.row).coerceIn(-1, 1)
        val stepC = (target.col - from.col).coerceIn(-1, 1)
        var r = from.row + stepR
        var c = from.col + stepC
        while (r != target.row || c != target.col) {
            if (board[r * 8 + c] != null) return false
            r += stepR
            c += stepC
        }
        return true
    }

    private fun PieceColor.displayName(): String = if (this == PieceColor.WHITE) "White" else "Black"

    private fun PieceType.displayName(): String = when (this) {
        PieceType.PAWN -> "pawn"
        PieceType.KNIGHT -> "knight"
        PieceType.BISHOP -> "bishop"
        PieceType.ROOK -> "rook"
        PieceType.QUEEN -> "queen"
        PieceType.KING -> "king"
    }

    private val CENTER_SQUARES = setOf("d4", "d5", "e4", "e5")

    private val KNIGHT_OFFSETS = arrayOf(
        intArrayOf(-2, -1), intArrayOf(-2, 1),
        intArrayOf(-1, -2), intArrayOf(-1, 2),
        intArrayOf(1, -2), intArrayOf(1, 2),
        intArrayOf(2, -1), intArrayOf(2, 1)
    )

    private val ORTHO_DIRS = arrayOf(
        intArrayOf(-1, 0), intArrayOf(1, 0),
        intArrayOf(0, -1), intArrayOf(0, 1)
    )

    private val DIAG_DIRS = arrayOf(
        intArrayOf(-1, -1), intArrayOf(-1, 1),
        intArrayOf(1, -1), intArrayOf(1, 1)
    )
}
