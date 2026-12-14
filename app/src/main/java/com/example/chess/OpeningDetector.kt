package com.example.chess

object OpeningDetector {

    private data class OpeningSpec(
        val eco: String,
        val name: String,
        val variation: String?,
        val uciLine: List<String>
    )

    private data class CompiledBook(
        val byMoves: List<OpeningSpec>,
        val byPositionKey: Map<String, DetectedOpening>
    )

    private val book: CompiledBook by lazy { compileBook() }

    fun detect(
        initialFen: String,
        moveHistory: List<MoveRecord>,
        currentPosition: ChessPosition
    ): DetectedOpening? {
        if (initialFen == ChessRules.INITIAL_FEN && moveHistory.isEmpty()) {
            return null
        }

        val compiled = book

        if (initialFen == ChessRules.INITIAL_FEN && moveHistory.isNotEmpty()) {
            val playedUci = moveHistory.map { it.move.toUci() }
            var bestMatch: OpeningSpec? = null
            for (spec in compiled.byMoves) {
                if (spec.uciLine.size <= playedUci.size &&
                    playedUci.subList(0, spec.uciLine.size) == spec.uciLine
                ) {
                    if (bestMatch == null || spec.uciLine.size > bestMatch.uciLine.size) {
                        bestMatch = spec
                    }
                }
            }
            if (bestMatch != null) {
                return DetectedOpening(bestMatch.eco, bestMatch.name, bestMatch.variation)
            }
        }

        // Transposition / imported FEN fallback lookup
        return compiled.byPositionKey[positionOpeningKey(currentPosition)]
    }

    private fun positionOpeningKey(pos: ChessPosition): String {
        val fullKey = pos.repetitionKey()
        // Strip trailing en passant square so transpositions match reliably
        val lastSpace = fullKey.lastIndexOf(' ')
        return if (lastSpace > 0) fullKey.substring(0, lastSpace) else fullKey
    }

    private fun compileBook(): CompiledBook {
        val specs = RAW_OPENINGS.map { row ->
            val eco = requireNotNull(row[0])
            val name = requireNotNull(row[1])
            val variation = row[2]
            val line = requireNotNull(row[3])
            OpeningSpec(
                eco = eco,
                name = name,
                variation = variation,
                uciLine = line.split(' ').filter { it.isNotBlank() }
            )
        }
        val posMap = HashMap<String, DetectedOpening>(specs.size * 2)
        for (spec in specs) {
            var pos = ChessRules.initialPosition()
            var valid = true
            for (uci in spec.uciLine) {
                val move = ChessRules.parseUciMove(pos, uci)
                if (move == null) {
                    valid = false
                    break
                }
                pos = ChessRules.applyMove(pos, move)
            }
            if (valid) {
                posMap.putIfAbsent(
                    positionOpeningKey(pos),
                    DetectedOpening(spec.eco, spec.name, spec.variation)
                )
            }
        }
        return CompiledBook(byMoves = specs, byPositionKey = posMap)
    }

    internal fun findInvalidBookEntries(): List<String> {
        val invalid = mutableListOf<String>()
        for (row in RAW_OPENINGS) {
            val eco = row[0].orEmpty()
            val name = row[1].orEmpty()
            val line = row[3].orEmpty().split(' ').filter { it.isNotBlank() }
            var pos = ChessRules.initialPosition()
            for (uci in line) {
                val move = ChessRules.parseUciMove(pos, uci)
                if (move == null) {
                    invalid += "$eco $name: illegal move $uci"
                    break
                }
                pos = ChessRules.applyMove(pos, move)
            }
        }
        return invalid
    }

    // Verified legal UCI move sequences covering major A00-E99 openings & variations
    private val RAW_OPENINGS: List<Array<String?>> = listOf(
        // King's Pawn & Open Games
        arrayOf("B00", "King's Pawn Opening", null, "e2e4"),
        arrayOf("C20", "Open Game", null, "e2e4 e7e5"),
        arrayOf("C21", "Center Game", null, "e2e4 e7e5 d2d4 e5d4"),
        arrayOf("C23", "Bishop's Opening", null, "e2e4 e7e5 f1c4"),
        arrayOf("C24", "Bishop's Opening", "Berlin Defense", "e2e4 e7e5 f1c4 g8f6"),
        arrayOf("C25", "Vienna Game", null, "e2e4 e7e5 b1c3"),
        arrayOf("C26", "Vienna Game", "Falkbeer Variation", "e2e4 e7e5 b1c3 g8f6"),
        arrayOf("C30", "King's Gambit", null, "e2e4 e7e5 f2f4"),
        arrayOf("C33", "King's Gambit Accepted", null, "e2e4 e7e5 f2f4 e5f4"),
        arrayOf("C40", "King's Knight Opening", null, "e2e4 e7e5 g1f3"),
        arrayOf("C41", "Philidor Defense", null, "e2e4 e7e5 g1f3 d7d6"),
        arrayOf("C42", "Petrov's Defense", null, "e2e4 e7e5 g1f3 g8f6"),
        arrayOf("C43", "Petrov's Defense", "Modern Attack", "e2e4 e7e5 g1f3 g8f6 d2d4"),
        arrayOf("C44", "Scotch Game", null, "e2e4 e7e5 g1f3 b8c6 d2d4"),
        arrayOf("C45", "Scotch Game", "Classical Variation", "e2e4 e7e5 g1f3 b8c6 d2d4 e5d4 f3d4 f8c5"),
        arrayOf("C47", "Four Knights Game", null, "e2e4 e7e5 g1f3 b8c6 b1c3 g8f6"),
        arrayOf("C50", "Italian Game", null, "e2e4 e7e5 g1f3 b8c6 f1c4"),
        arrayOf("C50", "Italian Game", "Giuoco Piano", "e2e4 e7e5 g1f3 b8c6 f1c4 f8c5"),
        arrayOf("C51", "Italian Game", "Evans Gambit", "e2e4 e7e5 g1f3 b8c6 f1c4 f8c5 b2b4"),
        arrayOf("C53", "Italian Game", "Giuoco Pianissimo", "e2e4 e7e5 g1f3 b8c6 f1c4 f8c5 d2d3"),
        arrayOf("C54", "Italian Game", "Main Line", "e2e4 e7e5 g1f3 b8c6 f1c4 f8c5 c2c3 g8f6 d2d4"),
        arrayOf("C55", "Italian Game", "Two Knights Defense", "e2e4 e7e5 g1f3 b8c6 f1c4 g8f6"),
        arrayOf("C57", "Italian Game", "Fried Liver Attack", "e2e4 e7e5 g1f3 b8c6 f1c4 g8f6 f3g5"),
        arrayOf("C60", "Ruy Lopez", null, "e2e4 e7e5 g1f3 b8c6 f1b5"),
        arrayOf("C65", "Ruy Lopez", "Berlin Defense", "e2e4 e7e5 g1f3 b8c6 f1b5 g8f6"),
        arrayOf("C67", "Ruy Lopez", "Berlin Endgame", "e2e4 e7e5 g1f3 b8c6 f1b5 g8f6 e1g1 f6e4"),
        arrayOf("C68", "Ruy Lopez", "Exchange Variation", "e2e4 e7e5 g1f3 b8c6 f1b5 a7a6 b5c6"),
        arrayOf("C78", "Ruy Lopez", "Morphy Defense", "e2e4 e7e5 g1f3 b8c6 f1b5 a7a6 b5a4 g8f6"),
        arrayOf("C88", "Ruy Lopez", "Closed", "e2e4 e7e5 g1f3 b8c6 f1b5 a7a6 b5a4 g8f6 e1g1 f8e7"),
        arrayOf("C89", "Ruy Lopez", "Marshall Attack", "e2e4 e7e5 g1f3 b8c6 f1b5 a7a6 b5a4 g8f6 e1g1 f8e7 f1e1 b7b5 a4b3 e8g8 c2c3 d7d5"),

        // Sicilian Defense
        arrayOf("B20", "Sicilian Defense", null, "e2e4 c7c5"),
        arrayOf("B21", "Sicilian Defense", "Smith-Morra Gambit", "e2e4 c7c5 d2d4 c5d4 c2c3"),
        arrayOf("B22", "Sicilian Defense", "Alapin Variation", "e2e4 c7c5 c2c3"),
        arrayOf("B23", "Sicilian Defense", "Closed Sicilian", "e2e4 c7c5 b1c3"),
        arrayOf("B27", "Sicilian Defense", "Hyperaccelerated Dragon", "e2e4 c7c5 g1f3 g7g6"),
        arrayOf("B30", "Sicilian Defense", "Rossolimo Variation", "e2e4 c7c5 g1f3 b8c6 f1b5"),
        arrayOf("B33", "Sicilian Defense", "Sveshnikov Variation", "e2e4 c7c5 g1f3 b8c6 d2d4 c5d4 f3d4 g8f6 b1c3 e7e5"),
        arrayOf("B40", "Sicilian Defense", "Kan / Paulsen", "e2e4 c7c5 g1f3 e7e6"),
        arrayOf("B44", "Sicilian Defense", "Taimanov Variation", "e2e4 c7c5 g1f3 e7e6 d2d4 c5d4 f3d4 b8c6"),
        arrayOf("B50", "Sicilian Defense", "Open Sicilian", "e2e4 c7c5 g1f3 d7d6 d2d4 c5d4 f3d4"),
        arrayOf("B56", "Sicilian Defense", "Classical Variation", "e2e4 c7c5 g1f3 d7d6 d2d4 c5d4 f3d4 g8f6 b1c3 b8c6"),
        arrayOf("B70", "Sicilian Defense", "Dragon Variation", "e2e4 c7c5 g1f3 d7d6 d2d4 c5d4 f3d4 g8f6 b1c3 g7g6"),
        arrayOf("B80", "Sicilian Defense", "Scheveningen Variation", "e2e4 c7c5 g1f3 d7d6 d2d4 c5d4 f3d4 g8f6 b1c3 e7e6"),
        arrayOf("B90", "Sicilian Defense", "Najdorf Variation", "e2e4 c7c5 g1f3 d7d6 d2d4 c5d4 f3d4 g8f6 b1c3 a7a6"),

        // French, Caro-Kann, Scandinavian, Pirc, Alekhine
        arrayOf("C00", "French Defense", null, "e2e4 e7e6"),
        arrayOf("C01", "French Defense", "Exchange Variation", "e2e4 e7e6 d2d4 d7d5 e4d5 e6d5"),
        arrayOf("C02", "French Defense", "Advance Variation", "e2e4 e7e6 d2d4 d7d5 e4e5"),
        arrayOf("C03", "French Defense", "Tarrasch Variation", "e2e4 e7e6 d2d4 d7d5 b1d2"),
        arrayOf("C11", "French Defense", "Classical Variation", "e2e4 e7e6 d2d4 d7d5 b1c3 g8f6"),
        arrayOf("C15", "French Defense", "Winawer Variation", "e2e4 e7e6 d2d4 d7d5 b1c3 f8b4"),
        arrayOf("B10", "Caro-Kann Defense", null, "e2e4 c7c6"),
        arrayOf("B12", "Caro-Kann Defense", "Advance Variation", "e2e4 c7c6 d2d4 d7d5 e4e5"),
        arrayOf("B13", "Caro-Kann Defense", "Exchange Variation", "e2e4 c7c6 d2d4 d7d5 e4d5 c6d5"),
        arrayOf("B14", "Caro-Kann Defense", "Panov-Botvinnik Attack", "e2e4 c7c6 d2d4 d7d5 e4d5 c6d5 c2c4"),
        arrayOf("B18", "Caro-Kann Defense", "Classical Variation", "e2e4 c7c6 d2d4 d7d5 b1c3 d5e4 c3e4 c8f5"),
        arrayOf("B01", "Scandinavian Defense", null, "e2e4 d7d5"),
        arrayOf("B01", "Scandinavian Defense", "Main Line", "e2e4 d7d5 e4d5 d8d5 b1c3 d5a5"),
        arrayOf("B02", "Alekhine's Defense", null, "e2e4 g8f6"),
        arrayOf("B06", "Modern Defense", null, "e2e4 g7g6"),
        arrayOf("B07", "Pirc Defense", null, "e2e4 d7d6 d2d4 g8f6 b1c3"),

        // Queen's Pawn & Closed Games
        arrayOf("D00", "Queen's Pawn Game", null, "d2d4"),
        arrayOf("D02", "London System", null, "d2d4 d7d5 g1f3 g8f6 c1f4"),
        arrayOf("D00", "London System", "Jobava / Accelerated", "d2d4 d7d5 c1f4"),
        arrayOf("A45", "Trompowsky Attack", null, "d2d4 g8f6 c1g5"),
        arrayOf("D06", "Queen's Gambit", null, "d2d4 d7d5 c2c4"),
        arrayOf("D10", "Slav Defense", null, "d2d4 d7d5 c2c4 c7c6"),
        arrayOf("D20", "Queen's Gambit Accepted", null, "d2d4 d7d5 c2c4 d5c4"),
        arrayOf("D30", "Queen's Gambit Declined", null, "d2d4 d7d5 c2c4 e7e6"),
        arrayOf("D32", "Tarrasch Defense", null, "d2d4 d7d5 c2c4 e7e6 b1c3 c7c5"),
        arrayOf("D35", "Queen's Gambit Declined", "Exchange Variation", "d2d4 d7d5 c2c4 e7e6 b1c3 g8f6 c4d5 e6d5"),
        arrayOf("D43", "Semi-Slav Defense", null, "d2d4 d7d5 c2c4 c7c6 g1f3 g8f6 b1c3 e7e6"),
        arrayOf("D53", "Queen's Gambit Declined", "Orthodox Defense", "d2d4 d7d5 c2c4 e7e6 b1c3 g8f6 c1g5 f8e7"),
        arrayOf("E00", "Catalan Opening", null, "d2d4 g8f6 c2c4 e7e6 g2g3"),
        arrayOf("E12", "Queen's Indian Defense", null, "d2d4 g8f6 c2c4 e7e6 g1f3 b7b6"),
        arrayOf("E15", "Queen's Indian Defense", "Fianchetto Variation", "d2d4 g8f6 c2c4 e7e6 g1f3 b7b6 g2g3"),
        arrayOf("E20", "Nimzo-Indian Defense", null, "d2d4 g8f6 c2c4 e7e6 b1c3 f8b4"),
        arrayOf("E32", "Nimzo-Indian Defense", "Classical Variation", "d2d4 g8f6 c2c4 e7e6 b1c3 f8b4 d1c2"),
        arrayOf("E46", "Nimzo-Indian Defense", "Rubinstein Variation", "d2d4 g8f6 c2c4 e7e6 b1c3 f8b4 e2e3"),
        arrayOf("A56", "Benoni Defense", null, "d2d4 g8f6 c2c4 c7c5 d4d5"),
        arrayOf("A57", "Benko Gambit", null, "d2d4 g8f6 c2c4 c7c5 d4d5 b7b5"),
        arrayOf("D80", "Grunfeld Defense", null, "d2d4 g8f6 c2c4 g7g6 b1c3 d7d5"),
        arrayOf("D85", "Grunfeld Defense", "Exchange Variation", "d2d4 g8f6 c2c4 g7g6 b1c3 d7d5 c4d5 f6d5 e2e4"),
        arrayOf("E60", "King's Indian Defense", null, "d2d4 g8f6 c2c4 g7g6"),
        arrayOf("E70", "King's Indian Defense", "Classical / Normal", "d2d4 g8f6 c2c4 g7g6 b1c3 f8g7 e2e4 d7d6"),
        arrayOf("E80", "King's Indian Defense", "Saemisch Variation", "d2d4 g8f6 c2c4 g7g6 b1c3 f8g7 e2e4 d7d6 f2f3"),
        arrayOf("E90", "King's Indian Defense", "Main Line", "d2d4 g8f6 c2c4 g7g6 b1c3 f8g7 e2e4 d7d6 g1f3 e8g8"),
        arrayOf("A80", "Dutch Defense", null, "d2d4 f7f5"),
        arrayOf("A87", "Dutch Defense", "Leningrad Variation", "d2d4 f7f5 c2c4 g8f6 g2g3 g7g6"),

        // Flank Openings
        arrayOf("A10", "English Opening", null, "c2c4"),
        arrayOf("A20", "English Opening", "Reversed Sicilian", "c2c4 e7e5"),
        arrayOf("A30", "English Opening", "Symmetrical Variation", "c2c4 c7c5"),
        arrayOf("A04", "Reti Opening", null, "g1f3"),
        arrayOf("A06", "Reti Opening", "King's Indian Attack", "g1f3 d7d5 g2g3"),
        arrayOf("A02", "Bird's Opening", null, "f2f4"),
        arrayOf("A00", "King's Fianchetto Opening", null, "g2g3")
    )
}
