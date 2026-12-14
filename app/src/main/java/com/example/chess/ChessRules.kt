package com.example.chess

import kotlin.math.abs

object ChessRules {

    const val INITIAL_FEN = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"

    sealed interface FenValidationResult {
        data class Valid(val position: ChessPosition) : FenValidationResult
        data class Invalid(val reason: String) : FenValidationResult
    }

    fun initialPosition(): ChessPosition = fromFen(INITIAL_FEN)

    fun validateAndParseFen(fen: String): FenValidationResult {
        val trimmed = fen.trim()
        if (trimmed.isEmpty()) {
            return FenValidationResult.Invalid("FEN string cannot be empty.")
        }
        val parts = trimmed.split(Regex("\\s+"))
        if (parts.size !in 4..6) {
            return FenValidationResult.Invalid("FEN must contain 4 to 6 space-separated fields.")
        }

        val board = MutableList<ChessPiece?>(64) { null }
        val ranks = parts[0].split('/')
        if (ranks.size != 8) {
            return FenValidationResult.Invalid("Board section must have 8 ranks separated by '/'.")
        }

        var whiteKings = 0
        var blackKings = 0
        for (r in 0 until 8) {
            var c = 0
            for (ch in ranks[r]) {
                if (ch in '1'..'8') {
                    c += ch - '0'
                } else {
                    val type = PieceType.fromFenChar(ch)
                        ?: return FenValidationResult.Invalid("Invalid piece character '$ch' in rank ${8 - r}.")
                    val color = if (ch.isUpperCase()) PieceColor.WHITE else PieceColor.BLACK
                    if (type == PieceType.PAWN && (r == 0 || r == 7)) {
                        return FenValidationResult.Invalid("Pawns cannot be placed on rank 1 or rank 8.")
                    }
                    if (type == PieceType.KING) {
                        if (color == PieceColor.WHITE) whiteKings++ else blackKings++
                    }
                    if (c >= 8) {
                        return FenValidationResult.Invalid("Rank ${8 - r} has too many squares.")
                    }
                    board[r * 8 + c] = ChessPiece(type, color)
                    c++
                }
            }
            if (c != 8) {
                return FenValidationResult.Invalid("Rank ${8 - r} must total 8 squares (found $c).")
            }
        }

        if (whiteKings != 1 || blackKings != 1) {
            return FenValidationResult.Invalid("Position must contain exactly one White king and one Black king.")
        }

        val turn = when (parts[1]) {
            "w" -> PieceColor.WHITE
            "b" -> PieceColor.BLACK
            else -> return FenValidationResult.Invalid("Active color must be 'w' or 'b'.")
        }

        val castling = parts[2]
        if (castling != "-" && (castling.any { it !in "KQkq" } || castling.toSet().size != castling.length)) {
            return FenValidationResult.Invalid("Castling rights must be '-' or a unique subset of 'KQkq'.")
        }

        val enPassantToken = parts[3]
        val enPassant = if (enPassantToken == "-") {
            null
        } else {
            val sq = Square.fromAlgebraic(enPassantToken)
                ?: return FenValidationResult.Invalid("Invalid en passant square '$enPassantToken'.")
            val expectedRow = if (turn == PieceColor.WHITE) 2 else 5 // rank 6 for white to capture, rank 3 for black
            if (sq.row != expectedRow) {
                return FenValidationResult.Invalid("En passant square '$enPassantToken' is invalid for ${turn.name.lowercase()} to move.")
            }
            if (board[sq.index] != null) {
                return FenValidationResult.Invalid("En passant target square '$enPassantToken' must be empty.")
            }
            sq
        }

        val halfMove = if (parts.size >= 5) {
            parts[4].toIntOrNull()?.takeIf { it >= 0 }
                ?: return FenValidationResult.Invalid("Halfmove clock must be a non-negative integer.")
        } else 0

        val fullMove = if (parts.size >= 6) {
            parts[5].toIntOrNull()?.takeIf { it >= 1 }
                ?: return FenValidationResult.Invalid("Fullmove number must be >= 1.")
        } else 1

        // Ensure castling flags only stay enabled if matching king and rook actually stand on home squares
        val wK = ('K' in castling) &&
            board[Square(7, 4).index] == ChessPiece(PieceType.KING, PieceColor.WHITE) &&
            board[Square(7, 7).index] == ChessPiece(PieceType.ROOK, PieceColor.WHITE)
        val wQ = ('Q' in castling) &&
            board[Square(7, 4).index] == ChessPiece(PieceType.KING, PieceColor.WHITE) &&
            board[Square(7, 0).index] == ChessPiece(PieceType.ROOK, PieceColor.WHITE)
        val bK = ('k' in castling) &&
            board[Square(0, 4).index] == ChessPiece(PieceType.KING, PieceColor.BLACK) &&
            board[Square(0, 7).index] == ChessPiece(PieceType.ROOK, PieceColor.BLACK)
        val bQ = ('q' in castling) &&
            board[Square(0, 4).index] == ChessPiece(PieceType.KING, PieceColor.BLACK) &&
            board[Square(0, 0).index] == ChessPiece(PieceType.ROOK, PieceColor.BLACK)

        val position = ChessPosition(
            board = board,
            turn = turn,
            whiteCastleKing = wK,
            whiteCastleQueen = wQ,
            blackCastleKing = bK,
            blackCastleQueen = bQ,
            enPassantTarget = enPassant,
            halfMoveClock = halfMove,
            fullMoveNumber = fullMove
        )

        if (isInCheck(position, turn.opposite())) {
            return FenValidationResult.Invalid("Illegal position: side not to move cannot already be in check.")
        }

        return FenValidationResult.Valid(position)
    }

    fun fromFen(fen: String): ChessPosition {
        return when (val result = validateAndParseFen(fen)) {
            is FenValidationResult.Valid -> result.position
            is FenValidationResult.Invalid -> throw IllegalArgumentException(result.reason)
        }
    }

    fun toFen(pos: ChessPosition): String {
        val sb = StringBuilder()
        sb.append(pos.repetitionKey())
        sb.append(' ').append(pos.halfMoveClock)
        sb.append(' ').append(pos.fullMoveNumber)
        return sb.toString()
    }

    fun computeMaterialBalanceWhite(pos: ChessPosition): Int {
        var diff = 0
        for (piece in pos.board) {
            if (piece == null) continue
            if (piece.color == PieceColor.WHITE) diff += piece.type.materialValue
            else diff -= piece.type.materialValue
        }
        return diff
    }

    fun computeMissingPiecesFromStandard(
        pos: ChessPosition,
        colorToCount: PieceColor
    ): List<ChessPiece> {
        val standardCounts = mapOf(
            PieceType.QUEEN to 1,
            PieceType.ROOK to 2,
            PieceType.BISHOP to 2,
            PieceType.KNIGHT to 2,
            PieceType.PAWN to 8
        )
        val present = mutableMapOf<PieceType, Int>()
        for (piece in pos.board) {
            if (piece != null && piece.color == colorToCount && piece.type != PieceType.KING) {
                present[piece.type] = (present[piece.type] ?: 0) + 1
            }
        }
        val missing = mutableListOf<ChessPiece>()
        val order = listOf(PieceType.QUEEN, PieceType.ROOK, PieceType.BISHOP, PieceType.KNIGHT, PieceType.PAWN)
        for (type in order) {
            val diff = ((standardCounts[type] ?: 0) - (present[type] ?: 0)).coerceAtLeast(0)
            repeat(diff) {
                missing += ChessPiece(type, colorToCount)
            }
        }
        return missing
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
