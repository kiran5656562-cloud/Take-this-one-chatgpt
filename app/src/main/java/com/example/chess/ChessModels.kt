package com.example.chess

enum class PieceColor {
    WHITE,
    BLACK;

    fun opposite(): PieceColor = if (this == WHITE) BLACK else WHITE
}

enum class PieceType(
    val fenChar: Char,
    val sanLetter: String,
    val materialValue: Int
) {
    PAWN('p', "", 1),
    KNIGHT('n', "N", 3),
    BISHOP('b', "B", 3),
    ROOK('r', "R", 5),
    QUEEN('q', "Q", 9),
    KING('k', "K", 0);

    companion object {
        fun fromFenChar(c: Char): PieceType? = when (c.lowercaseChar()) {
            'p' -> PAWN
            'n' -> KNIGHT
            'b' -> BISHOP
            'r' -> ROOK
            'q' -> QUEEN
            'k' -> KING
            else -> null
        }
    }
}

data class ChessPiece(
    val type: PieceType,
    val color: PieceColor
) {
    fun fenChar(): Char =
        if (color == PieceColor.WHITE) type.fenChar.uppercaseChar() else type.fenChar.lowercaseChar()
}

data class Square(val row: Int, val col: Int) {
    val index: Int get() = row * 8 + col
    val isValid: Boolean get() = row in 0..7 && col in 0..7

    fun toAlgebraic(): String {
        val file = ('a' + col)
        val rank = (8 - row)
        return "$file$rank"
    }

    companion object {
        fun fromIndex(index: Int): Square = Square(index / 8, index % 8)

        fun fromAlgebraic(sq: String): Square? {
            if (sq.length != 2) return null
            val file = sq[0].lowercaseChar() - 'a'
            val rank = sq[1] - '0'
            if (file !in 0..7 || rank !in 1..8) return null
            return Square(8 - rank, file)
        }
    }
}

data class ChessMove(
    val from: Square,
    val to: Square,
    val promotion: PieceType? = null,
    val isCapture: Boolean = false,
    val isEnPassant: Boolean = false,
    val isCastleKingSide: Boolean = false,
    val isCastleQueenSide: Boolean = false
) {
    fun toUci(): String {
        val promo = promotion?.fenChar?.lowercaseChar()?.toString().orEmpty()
        return "${from.toAlgebraic()}${to.toAlgebraic()}$promo"
    }
}

enum class MoveQuality(val label: String) {
    BEST("Best"),
    EXCELLENT("Excellent"),
    GOOD("Good"),
    INACCURACY("Inaccuracy"),
    MISTAKE("Mistake"),
    BLUNDER("Blunder")
}

data class MoveAssessment(
    val playedSan: String,
    val playedUci: String,
    val expectedBestSan: String?,
    val expectedBestUci: String?,
    val evalDiffCp: Int,
    val cpLoss: Int,
    val quality: MoveQuality,
    val isMissedOpportunity: Boolean = false,
    val summary: String
)

enum class ThreatSeverity {
    CRITICAL,
    HIGH,
    MEDIUM
}

data class ChessThreat(
    val severity: ThreatSeverity,
    val title: String,
    val detail: String
)

data class DetectedOpening(
    val eco: String,
    val name: String,
    val variation: String? = null
) {
    val fullTitle: String
        get() = if (variation.isNullOrBlank()) name else "$name: $variation"
}

data class MoveRecord(
    val move: ChessMove,
    val san: String,
    val fenBefore: String,
    val fenAfter: String,
    val capturedPiece: ChessPiece?,
    val movedColor: PieceColor,
    val isAssistantSuggested: Boolean = false,
    val assessment: MoveAssessment? = null
)

enum class GameStatus {
    ONGOING,
    CHECK,
    CHECKMATE,
    STALEMATE,
    DRAW_FIFTY_MOVE,
    DRAW_INSUFFICIENT_MATERIAL,
    DRAW_THREEFOLD
}

data class ChessPosition(
    val board: List<ChessPiece?>,
    val turn: PieceColor,
    val whiteCastleKing: Boolean,
    val whiteCastleQueen: Boolean,
    val blackCastleKing: Boolean,
    val blackCastleQueen: Boolean,
    val enPassantTarget: Square?,
    val halfMoveClock: Int,
    val fullMoveNumber: Int
) {
    fun pieceAt(square: Square): ChessPiece? =
        if (square.isValid) board[square.index] else null

    fun repetitionKey(): String {
        val sb = StringBuilder(80)
        for (row in 0 until 8) {
            var empty = 0
            for (col in 0 until 8) {
                val p = board[row * 8 + col]
                if (p == null) {
                    empty++
                } else {
                    if (empty > 0) {
                        sb.append(empty)
                        empty = 0
                    }
                    sb.append(p.fenChar())
                }
            }
            if (empty > 0) sb.append(empty)
            if (row < 7) sb.append('/')
        }
        sb.append(' ').append(if (turn == PieceColor.WHITE) 'w' else 'b').append(' ')
        val castling = buildString {
            if (whiteCastleKing) append('K')
            if (whiteCastleQueen) append('Q')
            if (blackCastleKing) append('k')
            if (blackCastleQueen) append('q')
        }
        sb.append(castling.ifEmpty { "-" }).append(' ')
        sb.append(enPassantTarget?.toAlgebraic() ?: "-")
        return sb.toString()
    }
}
