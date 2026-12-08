package com.example.chess

import kotlin.math.abs

object ChessRules {

    const val INITIAL_FEN = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"

    fun initialPosition(): ChessPosition = fromFen(INITIAL_FEN)

    fun fromFen(fen: String): ChessPosition {
        val parts = fen.trim().split(Regex("\\s+"))
        require(parts.size >= 4) { "Invalid FEN string: $fen" }

        val board = MutableList<ChessPiece?>(64) { null }
        val ranks = parts[0].split('/')
        require(ranks.size == 8) { "Invalid FEN board ranks: $fen" }

        for (r in 0 until 8) {
            var c = 0
            for (ch in ranks[r]) {
                if (ch.isDigit()) {
                    c += ch - '0'
                } else {
                    val type = PieceType.fromFenChar(ch)
                        ?: throw IllegalArgumentException("Invalid FEN piece char: $ch")
                    val color = if (ch.isUpperCase()) PieceColor.WHITE else PieceColor.BLACK
                    if (c in 0..7) {
                        board[r * 8 + c] = ChessPiece(type, color)
                    }
                    c++
                }
            }
            require(c == 8) { "Invalid rank width in FEN at rank ${8 - r}" }
        }

        val turn = if (parts[1] == "b") PieceColor.BLACK else PieceColor.WHITE
        val castling = parts[2]
        val enPassant = if (parts[3] == "-") null else Square.fromAlgebraic(parts[3])
        val halfMove = parts.getOrNull(4)?.toIntOrNull() ?: 0
        val fullMove = parts.getOrNull(5)?.toIntOrNull() ?: 1

        return ChessPosition(
            board = board,
            turn = turn,
            whiteCastleKing = 'K' in castling,
            whiteCastleQueen = 'Q' in castling,
            blackCastleKing = 'k' in castling,
            blackCastleQueen = 'q' in castling,
            enPassantTarget = enPassant,
            halfMoveClock = halfMove,
            fullMoveNumber = fullMove
        )
    }

    fun toFen(pos: ChessPosition): String {
        val sb = StringBuilder()
        sb.append(pos.repetitionKey())
        sb.append(' ').append(pos.halfMoveClock)
        sb.append(' ').append(pos.fullMoveNumber)
        return sb.toString()
    }

    fun legalMoves(pos: ChessPosition): List<ChessMove> {
        val pseudo = mutableListOf<ChessMove>()
        for (idx in 0 until 64) {
            val piece = pos.board[idx] ?: continue
            if (piece.color != pos.turn) continue
            collectPseudoLegalMoves(pos, Square.fromIndex(idx), piece, pseudo)
        }
        return pseudo.filter { move ->
            val next = applyMoveUnchecked(pos, move)
            !isInCheck(next, pos.turn)
        }
    }

    fun legalMovesFrom(pos: ChessPosition, from: Square): List<ChessMove> {
        val piece = pos.pieceAt(from) ?: return emptyList()
        if (piece.color != pos.turn) return emptyList()
        val pseudo = mutableListOf<ChessMove>()
        collectPseudoLegalMoves(pos, from, piece, pseudo)
        return pseudo.filter { move ->
            val next = applyMoveUnchecked(pos, move)
            !isInCheck(next, pos.turn)
        }
    }

    fun isInCheck(pos: ChessPosition, color: PieceColor): Boolean {
        val kingIdx = pos.board.indexOfFirst { it?.type == PieceType.KING && it.color == color }
        if (kingIdx < 0) return false
        return isSquareAttacked(pos.board, Square.fromIndex(kingIdx), color.opposite())
    }

    fun isSquareAttacked(
        board: List<ChessPiece?>,
        target: Square,
        byColor: PieceColor
    ): Boolean {
        // Pawn attacks
        val pawnSourceRow = if (byColor == PieceColor.WHITE) target.row + 1 else target.row - 1
        if (pawnSourceRow in 0..7) {
            for (dc in intArrayOf(-1, 1)) {
                val c = target.col + dc
                if (c in 0..7) {
                    val p = board[pawnSourceRow * 8 + c]
                    if (p != null && p.color == byColor && p.type == PieceType.PAWN) return true
                }
            }
        }

        // Knight attacks
        for ((dr, dc) in KNIGHT_OFFSETS) {
            val r = target.row + dr
            val c = target.col + dc
            if (r in 0..7 && c in 0..7) {
                val p = board[r * 8 + c]
                if (p != null && p.color == byColor && p.type == PieceType.KNIGHT) return true
            }
        }

        // King attacks
        for (dr in -1..1) {
            for (dc in -1..1) {
                if (dr == 0 && dc == 0) continue
                val r = target.row + dr
                val c = target.col + dc
                if (r in 0..7 && c in 0..7) {
                    val p = board[r * 8 + c]
                    if (p != null && p.color == byColor && p.type == PieceType.KING) return true
                }
            }
        }

        // Rook / Queen orthogonal rays
        for ((dr, dc) in ORTHO_DIRS) {
            var r = target.row + dr
            var c = target.col + dc
            while (r in 0..7 && c in 0..7) {
                val p = board[r * 8 + c]
                if (p != null) {
                    if (p.color == byColor && (p.type == PieceType.ROOK || p.type == PieceType.QUEEN)) {
                        return true
                    }
                    break
                }
                r += dr
                c += dc
            }
        }

        // Bishop / Queen diagonal rays
        for ((dr, dc) in DIAG_DIRS) {
            var r = target.row + dr
            var c = target.col + dc
            while (r in 0..7 && c in 0..7) {
                val p = board[r * 8 + c]
                if (p != null) {
                    if (p.color == byColor && (p.type == PieceType.BISHOP || p.type == PieceType.QUEEN)) {
                        return true
                    }
                    break
                }
                r += dr
                c += dc
            }
        }

        return false
    }

    fun applyMove(pos: ChessPosition, move: ChessMove): ChessPosition {
        val legal = legalMovesFrom(pos, move.from)
        val matched = legal.firstOrNull {
            it.to == move.to && it.promotion == move.promotion
        } ?: throw IllegalArgumentException("Illegal move: ${move.toUci()}")
        return applyMoveUnchecked(pos, matched)
    }

    fun parseUciMove(pos: ChessPosition, uci: String): ChessMove? {
        val trimmed = uci.trim().lowercase()
        if (trimmed.length < 4) return null
        val from = Square.fromAlgebraic(trimmed.substring(0, 2)) ?: return null
        val to = Square.fromAlgebraic(trimmed.substring(2, 4)) ?: return null
        val promo = if (trimmed.length >= 5) PieceType.fromFenChar(trimmed[4]) else null
        return legalMovesFrom(pos, from).firstOrNull { move ->
            move.to == to && move.promotion == promo
        }
    }

    fun toSan(
        pos: ChessPosition,
        move: ChessMove,
        legalMovesInPos: List<ChessMove>,
        nextPos: ChessPosition
    ): String {
        val base = when {
            move.isCastleKingSide -> "O-O"
            move.isCastleQueenSide -> "O-O-O"
            else -> {
                val piece = pos.pieceAt(move.from)
                    ?: return move.toUci()
                val captureMarker = if (move.isCapture || move.isEnPassant) "x" else ""
                if (piece.type == PieceType.PAWN) {
                    val prefix = if (move.isCapture || move.isEnPassant) {
                        ('a' + move.from.col).toString()
                    } else {
                        ""
                    }
                    val promoSuffix = move.promotion?.let { "=${it.sanLetter}" }.orEmpty()
                    "$prefix$captureMarker${move.to.toAlgebraic()}$promoSuffix"
                } else {
                    val peers = legalMovesInPos.filter { other ->
                        other.from != move.from &&
                            other.to == move.to &&
                            pos.pieceAt(other.from)?.type == piece.type
                    }
                    val disambiguation = when {
                        peers.isEmpty() -> ""
                        peers.none { it.from.col == move.from.col } -> ('a' + move.from.col).toString()
                        peers.none { it.from.row == move.from.row } -> (8 - move.from.row).toString()
                        else -> move.from.toAlgebraic()
                    }
                    "${piece.type.sanLetter}$disambiguation$captureMarker${move.to.toAlgebraic()}"
                }
            }
        }

        val inCheck = isInCheck(nextPos, nextPos.turn)
        val suffix = if (inCheck) {
            if (legalMoves(nextPos).isEmpty()) "#" else "+"
        } else {
            ""
        }
        return "$base$suffix"
    }

    fun pvToSan(startPos: ChessPosition, uciPv: List<String>, maxMoves: Int = 8): List<String> {
        val result = mutableListOf<String>()
        var current = startPos
        for (uci in uciPv.take(maxMoves)) {
            val move = parseUciMove(current, uci) ?: break
            val legal = legalMoves(current)
            val next = applyMoveUnchecked(current, move)
            result += toSan(current, move, legal, next)
            current = next
        }
        return result
    }

    fun evaluateStatus(
        pos: ChessPosition,
        positionCounts: Map<String, Int> = emptyMap()
    ): GameStatus {
        val legal = legalMoves(pos)
        val inCheck = isInCheck(pos, pos.turn)
        if (legal.isEmpty()) {
            return if (inCheck) GameStatus.CHECKMATE else GameStatus.STALEMATE
        }
        if (pos.halfMoveClock >= 100) {
            return GameStatus.DRAW_FIFTY_MOVE
        }
        if ((positionCounts[pos.repetitionKey()] ?: 0) >= 3) {
            return GameStatus.DRAW_THREEFOLD
        }
        if (isInsufficientMaterial(pos)) {
            return GameStatus.DRAW_INSUFFICIENT_MATERIAL
        }
        return if (inCheck) GameStatus.CHECK else GameStatus.ONGOING
    }

    private fun isInsufficientMaterial(pos: ChessPosition): Boolean {
        val whitePieces = mutableListOf<Pair<Square, PieceType>>()
        val blackPieces = mutableListOf<Pair<Square, PieceType>>()
        for (idx in 0 until 64) {
            val piece = pos.board[idx] ?: continue
            if (piece.type == PieceType.KING) continue
            val pair = Square.fromIndex(idx) to piece.type
            if (piece.color == PieceColor.WHITE) whitePieces += pair else blackPieces += pair
        }
        if (whitePieces.isEmpty() && blackPieces.isEmpty()) return true
        if (whitePieces.size == 1 && blackPieces.isEmpty()) {
            val t = whitePieces[0].second
            return t == PieceType.KNIGHT || t == PieceType.BISHOP
        }
        if (blackPieces.size == 1 && whitePieces.isEmpty()) {
            val t = blackPieces[0].second
            return t == PieceType.KNIGHT || t == PieceType.BISHOP
        }
        if (whitePieces.size == 1 && blackPieces.size == 1 &&
            whitePieces[0].second == PieceType.BISHOP &&
            blackPieces[0].second == PieceType.BISHOP
        ) {
            val wSquareColor = (whitePieces[0].first.row + whitePieces[0].first.col) % 2
            val bSquareColor = (blackPieces[0].first.row + blackPieces[0].first.col) % 2
            return wSquareColor == bSquareColor
        }
        return false
    }

    private fun collectPseudoLegalMoves(
        pos: ChessPosition,
        from: Square,
        piece: ChessPiece,
        out: MutableList<ChessMove>
    ) {
        when (piece.type) {
            PieceType.PAWN -> collectPawnMoves(pos, from, piece.color, out)
            PieceType.KNIGHT -> collectStepMoves(pos, from, piece.color, KNIGHT_OFFSETS, out)
            PieceType.BISHOP -> collectRayMoves(pos, from, piece.color, DIAG_DIRS, out)
            PieceType.ROOK -> collectRayMoves(pos, from, piece.color, ORTHO_DIRS, out)
            PieceType.QUEEN -> collectRayMoves(pos, from, piece.color, ALL_DIRS, out)
            PieceType.KING -> collectKingMoves(pos, from, piece.color, out)
        }
    }

    private fun collectPawnMoves(
        pos: ChessPosition,
        from: Square,
        color: PieceColor,
        out: MutableList<ChessMove>
    ) {
        val dir = if (color == PieceColor.WHITE) -1 else 1
        val startRow = if (color == PieceColor.WHITE) 6 else 1
        val promoRow = if (color == PieceColor.WHITE) 0 else 7

        val oneStep = Square(from.row + dir, from.col)
        if (oneStep.isValid && pos.pieceAt(oneStep) == null) {
            if (oneStep.row == promoRow) {
                for (promo in PROMOTION_TYPES) {
                    out += ChessMove(from, oneStep, promotion = promo)
                }
            } else {
                out += ChessMove(from, oneStep)
                val twoStep = Square(from.row + 2 * dir, from.col)
                if (from.row == startRow && twoStep.isValid && pos.pieceAt(twoStep) == null) {
                    out += ChessMove(from, twoStep)
                }
            }
        }

        for (dc in intArrayOf(-1, 1)) {
            val target = Square(from.row + dir, from.col + dc)
            if (!target.isValid) continue
            val occupant = pos.pieceAt(target)
            if (occupant != null && occupant.color != color) {
                if (target.row == promoRow) {
                    for (promo in PROMOTION_TYPES) {
                        out += ChessMove(from, target, promotion = promo, isCapture = true)
                    }
                } else {
                    out += ChessMove(from, target, isCapture = true)
                }
            } else if (pos.enPassantTarget == target) {
                val capturedPawnSq = Square(from.row, target.col)
                val capturedPawn = pos.pieceAt(capturedPawnSq)
                if (capturedPawn != null && capturedPawn.color != color && capturedPawn.type == PieceType.PAWN) {
                    out += ChessMove(from, target, isCapture = true, isEnPassant = true)
                }
            }
        }
    }

    private fun collectStepMoves(
        pos: ChessPosition,
        from: Square,
        color: PieceColor,
        offsets: Array<IntArray>,
        out: MutableList<ChessMove>
    ) {
        for ((dr, dc) in offsets) {
            val target = Square(from.row + dr, from.col + dc)
            if (!target.isValid) continue
            val occupant = pos.pieceAt(target)
            if (occupant == null) {
                out += ChessMove(from, target)
            } else if (occupant.color != color) {
                out += ChessMove(from, target, isCapture = true)
            }
        }
    }

    private fun collectRayMoves(
        pos: ChessPosition,
        from: Square,
        color: PieceColor,
        dirs: Array<IntArray>,
        out: MutableList<ChessMove>
    ) {
        for ((dr, dc) in dirs) {
            var r = from.row + dr
            var c = from.col + dc
            while (r in 0..7 && c in 0..7) {
                val target = Square(r, c)
                val occupant = pos.pieceAt(target)
                if (occupant == null) {
                    out += ChessMove(from, target)
                } else {
                    if (occupant.color != color) {
                        out += ChessMove(from, target, isCapture = true)
                    }
                    break
                }
                r += dr
                c += dc
            }
        }
    }

    private fun collectKingMoves(
        pos: ChessPosition,
        from: Square,
        color: PieceColor,
        out: MutableList<ChessMove>
    ) {
        collectStepMoves(pos, from, color, ALL_DIRS, out)

        val homeRow = if (color == PieceColor.WHITE) 7 else 0
        if (from.row != homeRow || from.col != 4) return
        val enemy = color.opposite()
        if (isSquareAttacked(pos.board, from, enemy)) return

        val canKingSide = if (color == PieceColor.WHITE) pos.whiteCastleKing else pos.blackCastleKing
        if (canKingSide) {
            val fSq = Square(homeRow, 5)
            val gSq = Square(homeRow, 6)
            val hRook = pos.pieceAt(Square(homeRow, 7))
            if (hRook?.type == PieceType.ROOK && hRook.color == color &&
                pos.pieceAt(fSq) == null && pos.pieceAt(gSq) == null &&
                !isSquareAttacked(pos.board, fSq, enemy) &&
                !isSquareAttacked(pos.board, gSq, enemy)
            ) {
                out += ChessMove(from, gSq, isCastleKingSide = true)
            }
        }

        val canQueenSide = if (color == PieceColor.WHITE) pos.whiteCastleQueen else pos.blackCastleQueen
        if (canQueenSide) {
            val dSq = Square(homeRow, 3)
            val cSq = Square(homeRow, 2)
            val bSq = Square(homeRow, 1)
            val aRook = pos.pieceAt(Square(homeRow, 0))
            if (aRook?.type == PieceType.ROOK && aRook.color == color &&
                pos.pieceAt(dSq) == null && pos.pieceAt(cSq) == null && pos.pieceAt(bSq) == null &&
                !isSquareAttacked(pos.board, dSq, enemy) &&
                !isSquareAttacked(pos.board, cSq, enemy)
            ) {
                out += ChessMove(from, cSq, isCastleQueenSide = true)
            }
        }
    }

    private fun applyMoveUnchecked(pos: ChessPosition, move: ChessMove): ChessPosition {
        val newBoard = pos.board.toMutableList()
        val moving = newBoard[move.from.index]
            ?: throw IllegalStateException("No piece at ${move.from.toAlgebraic()}")
        val captured = newBoard[move.to.index]

        newBoard[move.from.index] = null

        if (move.isEnPassant) {
            val capturedPawnIdx = Square(move.from.row, move.to.col).index
            newBoard[capturedPawnIdx] = null
        }

        val placedPiece = if (move.promotion != null) {
            ChessPiece(move.promotion, moving.color)
        } else {
            moving
        }
        newBoard[move.to.index] = placedPiece

        if (move.isCastleKingSide) {
            val row = move.from.row
            val rook = newBoard[row * 8 + 7]
            newBoard[row * 8 + 7] = null
            newBoard[row * 8 + 5] = rook
        } else if (move.isCastleQueenSide) {
            val row = move.from.row
            val rook = newBoard[row * 8 + 0]
            newBoard[row * 8 + 0] = null
            newBoard[row * 8 + 3] = rook
        }

        var wK = pos.whiteCastleKing
        var wQ = pos.whiteCastleQueen
        var bK = pos.blackCastleKing
        var bQ = pos.blackCastleQueen

        if (moving.type == PieceType.KING) {
            if (moving.color == PieceColor.WHITE) {
                wK = false
                wQ = false
            } else {
                bK = false
                bQ = false
            }
        }
        if (moving.type == PieceType.ROOK) {
            when (move.from) {
                Square(7, 7) -> wK = false
                Square(7, 0) -> wQ = false
                Square(0, 7) -> bK = false
                Square(0, 0) -> bQ = false
            }
        }
        when (move.to) {
            Square(7, 7) -> wK = false
            Square(7, 0) -> wQ = false
            Square(0, 7) -> bK = false
            Square(0, 0) -> bQ = false
        }

        val newEnPassant = if (moving.type == PieceType.PAWN && abs(move.to.row - move.from.row) == 2) {
            Square((move.from.row + move.to.row) / 2, move.from.col)
        } else {
            null
        }

        val resetClock = moving.type == PieceType.PAWN || captured != null || move.isEnPassant
        val nextHalfMove = if (resetClock) 0 else pos.halfMoveClock + 1
        val nextFullMove = if (pos.turn == PieceColor.BLACK) pos.fullMoveNumber + 1 else pos.fullMoveNumber

        return ChessPosition(
            board = newBoard,
            turn = pos.turn.opposite(),
            whiteCastleKing = wK,
            whiteCastleQueen = wQ,
            blackCastleKing = bK,
            blackCastleQueen = bQ,
            enPassantTarget = newEnPassant,
            halfMoveClock = nextHalfMove,
            fullMoveNumber = nextFullMove
        )
    }

    private val PROMOTION_TYPES = listOf(
        PieceType.QUEEN,
        PieceType.ROOK,
        PieceType.BISHOP,
        PieceType.KNIGHT
    )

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

    private val ALL_DIRS = ORTHO_DIRS + DIAG_DIRS
}
