package com.example

import com.example.chess.ChessRules
import com.example.chess.GameStatus
import com.example.chess.PieceColor
import com.example.chess.PieceType
import com.example.chess.Square
import com.example.engine.UciEvent
import com.example.engine.UciParser
import org.junit.Assert.assertEquals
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
    fun uciParserParsesStockfish19LinesAndAdjustsPerspective() {
        assertEquals(UciEvent.UciOk, UciParser.parseLine("uciok"))
        assertEquals(UciEvent.ReadyOk, UciParser.parseLine("readyok"))

        val info = UciParser.parseLine(
            "info depth 12 seldepth 15 multipv 1 score cp 45 nodes 18420 nps 145000 pv e2e4 e7e5 g1f3"
        ) as UciEvent.Info
        assertEquals(12, info.depth)
        assertEquals(45, info.cpScoreSideToMove)
        assertEquals(listOf("e2e4", "e7e5", "g1f3"), info.pvUci)

        val whiteScore = UciParser.formatScoreForWhite(45, null, PieceColor.WHITE)
        assertEquals("+0.45", whiteScore.first)

        // When it's Black to move and Stockfish says +45 cp, that favors Black (-0.45 from White's perspective)
        val blackTurnScore = UciParser.formatScoreForWhite(45, null, PieceColor.BLACK)
        assertEquals("-0.45", blackTurnScore.first)

        val best = UciParser.parseLine("bestmove b1c3 ponder e7e6") as UciEvent.BestMove
        assertEquals("b1c3", best.moveUci)
        assertEquals("e7e6", best.ponderUci)
    }
}
