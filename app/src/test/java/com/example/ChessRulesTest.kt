package com.example

import com.example.chess.ChessAnalysisInsights
import com.example.chess.ChessRules
import com.example.chess.GameStatus
import com.example.chess.MoveQuality
import com.example.chess.MoveRecord
import com.example.chess.OpeningDetector
import com.example.chess.PieceColor
import com.example.chess.PieceType
import com.example.chess.Square
import com.example.chess.ThreatSeverity
import com.example.engine.EngineAnalysis
import com.example.engine.UciEvent
import com.example.engine.UciParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChessRulesTest {

    @Test
    fun initialPositionHasTwentyLegalMoves() {
        val pos = ChessRules.initialPosition()
        assertEquals(20, ChessRules.legalMoves(pos).size)
        assertEquals(ChessRules.INITIAL_FEN, ChessRules.toFen(pos))
    }

    @Test
    fun foolsMateDetectsCheckmateAndSanHash() {
        var pos = ChessRules.initialPosition()
        val ucis = listOf("f2f3", "e7e5", "g2g4", "d8h4")
        var lastSan = ""
        for (uci in ucis) {
            val legal = ChessRules.legalMoves(pos)
            val move = ChessRules.parseUciMove(pos, uci)
            assertNotNull("Expected legal move $uci", move)
            val next = ChessRules.applyMove(pos, move!!)
            lastSan = ChessRules.toSan(pos, move, legal, next)
            pos = next
        }
        assertEquals("Qh4#", lastSan)
        assertEquals(GameStatus.CHECKMATE, ChessRules.evaluateStatus(pos))
    }

    @Test
    fun enPassantAndCastlingAndPromotionWorkCorrectly() {
        val enPassantPos = ChessRules.fromFen("rnbqkbnr/ppp1pppp/8/3pP3/8/8/PPPP1PPP/RNBQKBNR w KQkq d6 0 3")
        val epMove = ChessRules.parseUciMove(enPassantPos, "e5d6")
        assertNotNull(epMove)
        assertTrue(epMove!!.isEnPassant)
        val afterEp = ChessRules.applyMove(enPassantPos, epMove)
        assertNull(afterEp.pieceAt(Square.fromAlgebraic("d5")!!))
        assertEquals(PieceType.PAWN, afterEp.pieceAt(Square.fromAlgebraic("d6")!!)?.type)

        val castlePos = ChessRules.fromFen("r3k2r/8/8/8/8/8/8/R3K2R w KQkq - 0 1")
        val oo = ChessRules.parseUciMove(castlePos, "e1g1")
        assertNotNull(oo)
        assertTrue(oo!!.isCastleKingSide)
        val afterCastle = ChessRules.applyMove(castlePos, oo)
        assertEquals(PieceType.KING, afterCastle.pieceAt(Square.fromAlgebraic("g1")!!)?.type)
        assertEquals(PieceType.ROOK, afterCastle.pieceAt(Square.fromAlgebraic("f1")!!)?.type)

        val promoPos = ChessRules.fromFen("4k3/P7/8/8/8/8/8/4K3 w - - 0 1")
        val promoMove = ChessRules.parseUciMove(promoPos, "a7a8q")
        assertNotNull(promoMove)
        val afterPromo = ChessRules.applyMove(promoPos, promoMove!!)
        assertEquals(PieceType.QUEEN, afterPromo.pieceAt(Square.fromAlgebraic("a8")!!)?.type)
    }

    @Test
    fun uciParserParsesMultiPvAndAdjustsPerspective() {
        assertEquals(UciEvent.UciOk, UciParser.parseLine("uciok"))
        assertEquals(UciEvent.ReadyOk, UciParser.parseLine("readyok"))

        val info1 = UciParser.parseLine(
            "info depth 12 seldepth 15 multipv 1 score cp 45 nodes 18420 nps 145000 pv e2e4 e7e5 g1f3"
        ) as UciEvent.Info
        assertEquals(12, info1.depth)
        assertEquals(1, info1.multipv)
        assertEquals(45, info1.cpScoreSideToMove)
        assertEquals(listOf("e2e4", "e7e5", "g1f3"), info1.pvUci)

        val info3 = UciParser.parseLine(
            "info depth 12 seldepth 13 multipv 3 score cp 18 nodes 18420 nps 145000 pv g1f3 d7d5"
        ) as UciEvent.Info
        assertEquals(3, info3.multipv)
        assertEquals("g1f3", info3.pvUci.first())

        val whiteScore = UciParser.formatScoreForWhite(45, null, PieceColor.WHITE)
        assertEquals("+0.45", whiteScore.first)

        val blackTurnScore = UciParser.formatScoreForWhite(45, null, PieceColor.BLACK)
        assertEquals("-0.45", blackTurnScore.first)

        val best = UciParser.parseLine("bestmove b1c3 ponder e7e6") as UciEvent.BestMove
        assertEquals("b1c3", best.moveUci)
        assertEquals("e7e6", best.ponderUci)
    }

    @Test
    fun fenValidatorAcceptsValidAndRejectsIllegalPositions() {
        assertTrue(ChessRules.validateAndParseFen(ChessRules.INITIAL_FEN) is ChessRules.FenValidationResult.Valid)
        assertTrue(
            ChessRules.validateAndParseFen("4k3/P7/8/8/8/8/8/4K3 w - - 0 1") is ChessRules.FenValidationResult.Valid
        )
        // Missing black king
        assertTrue(
            ChessRules.validateAndParseFen("8/8/8/8/8/8/8/4K3 w - - 0 1") is ChessRules.FenValidationResult.Invalid
        )
        // Pawn on 8th rank
        assertTrue(
            ChessRules.validateAndParseFen("P3k3/8/8/8/8/8/8/4K3 w - - 0 1") is ChessRules.FenValidationResult.Invalid
        )
        // Opponent king already in check (White to move, Black king in check by White rook)
        assertTrue(
            ChessRules.validateAndParseFen("4k3/4R3/8/8/8/8/8/4K3 w - - 0 1") is ChessRules.FenValidationResult.Invalid
        )
    }

    @Test
    fun openingDetectorIdentifiesMovesAndTransposedPositions() {
        val start = ChessRules.initialPosition()
        assertNull(OpeningDetector.detect(ChessRules.INITIAL_FEN, emptyList(), start))

        val ucis = listOf("e2e4", "c7c5", "g1f3", "d7d6", "d2d4", "c5d4", "f3d4", "g8f6", "b1c3", "a7a6")
        var pos = start
        val history = mutableListOf<MoveRecord>()
        for (uci in ucis) {
            val legal = ChessRules.legalMoves(pos)
            val move = ChessRules.parseUciMove(pos, uci)!!
            val next = ChessRules.applyMove(pos, move)
            val san = ChessRules.toSan(pos, move, legal, next)
            history += MoveRecord(move, san, ChessRules.toFen(pos), ChessRules.toFen(next), null, pos.turn)
            pos = next
        }
        val detected = OpeningDetector.detect(ChessRules.INITIAL_FEN, history, pos)
        assertNotNull(detected)
        assertEquals("Sicilian Defense", detected!!.name)
        assertEquals("Najdorf Variation", detected.variation)

        // Imported FEN at the same position without move history should still detect Najdorf!
        val byFen = OpeningDetector.detect(ChessRules.toFen(pos), emptyList(), pos)
        assertNotNull(byFen)
        assertEquals("Najdorf Variation", byFen!!.variation)

        // Verify every single ECO opening entry compiles with 100% legal moves
        assertEquals(emptyList<String>(), OpeningDetector.findInvalidBookEntries())
    }

    @Test
    fun threatDetectionAndMoveExplanationAndQualityAssessmentAreGrounded() {
        // Starting position has no threats
        assertTrue(ChessAnalysisInsights.detectThreats(ChessRules.initialPosition()).isEmpty())

        // Undefended knight attacked by queen + mate threat
        val threatPos = ChessRules.fromFen("6k1/5ppp/8/8/8/4N3/4q3/6K1 w - - 0 1")
        val threats = ChessAnalysisInsights.detectThreats(threatPos)
        assertTrue(threats.any { it.severity == ThreatSeverity.HIGH || it.severity == ThreatSeverity.CRITICAL })

        // Mate threat: White Queen on f3 + Bc4 vs f7 mate-in-1 if Black ignores
        val mateThreatPos = ChessRules.fromFen("r1bqkbnr/pppp1ppp/2n5/4p3/2B1P3/5Q2/PPPP1PPP/RNB1K1NR b KQkq - 3 3")
        val mateThreats = ChessAnalysisInsights.detectThreats(mateThreatPos)
        assertTrue(mateThreats.any { it.severity == ThreatSeverity.CRITICAL && it.title.contains("Mate threat") })

        // Move explanation for Qxf7#
        val whiteMovePos = ChessRules.fromFen("r1bqkbnr/pppp1ppp/2n5/4p3/2B1P3/5Q2/PPPP1PPP/RNB1K1NR w KQkq - 3 3")
        val explanation = ChessAnalysisInsights.explainRecommendedMove(
            whiteMovePos,
            EngineAnalysis(
                fen = ChessRules.toFen(whiteMovePos),
                depth = 10,
                bestMoveUci = "f3f7",
                bestMoveSan = "Qxf7#",
                scoreText = "M+1",
                mateInMovesWhite = 1
            )
        )
        assertTrue(explanation.contains("checkmate", ignoreCase = true))

        // Blunder & Best assessment
        val best = ChessAnalysisInsights.evaluateMoveQuality(
            playedUci = "e7e5",
            playedSan = "e5",
            evalBeforeWhiteCp = 30,
            evalBeforeMateWhite = null,
            expectedBestUci = "e7e5",
            expectedBestSan = "e5",
            evalAfterWhiteCp = 40,
            evalAfterMateWhite = null,
            movedColor = PieceColor.BLACK,
            blunderThresholdCp = 200
        )!!
        assertEquals(MoveQuality.BEST, best.quality)
        assertFalse(best.isMissedOpportunity)

        val blunder = ChessAnalysisInsights.evaluateMoveQuality(
            playedUci = "g7g5",
            playedSan = "g5",
            evalBeforeWhiteCp = 30,
            evalBeforeMateWhite = null,
            expectedBestUci = "e7e5",
            expectedBestSan = "e5",
            evalAfterWhiteCp = 320, // White gained +2.90 pawns after Black's g5
            evalAfterMateWhite = null,
            movedColor = PieceColor.BLACK,
            blunderThresholdCp = 200
        )!!
        assertEquals(MoveQuality.BLUNDER, blunder.quality)
        assertTrue(blunder.cpLoss >= 200)
        assertTrue(blunder.isMissedOpportunity)
    }
}
