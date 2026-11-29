package com.chessbot.app.chess

class Position {
    val squares = IntArray(64)
    var sideToMove = Piece.WHITE
    var castling = 0
    var epSquare = -1
    var halfmove = 0
    var fullmove = 1

    companion object {
        const val CASTLE_WK = 1
        const val CASTLE_WQ = 2
        const val CASTLE_BK = 4
        const val CASTLE_BQ = 8

        fun initial(): Position {
            val p = Position()
            val back = intArrayOf(
                Piece.ROOK, Piece.KNIGHT, Piece.BISHOP, Piece.QUEEN,
                Piece.KING, Piece.BISHOP, Piece.KNIGHT, Piece.ROOK
            )
            for (f in 0..7) {
                p.squares[f] = Piece.make(Piece.WHITE, back[f])
                p.squares[8 + f] = Piece.make(Piece.WHITE, Piece.PAWN)
                p.squares[48 + f] = Piece.make(Piece.BLACK, Piece.PAWN)
                p.squares[56 + f] = Piece.make(Piece.BLACK, back[f])
            }
            p.castling = CASTLE_WK or CASTLE_WQ or CASTLE_BK or CASTLE_BQ
            return p
        }

        fun fromFen(fen: String): Position {
            val parts = fen.trim().split(Regex("\\s+"))
            val p = Position()
            val rows = parts[0].split('/')
            require(rows.size == 8) { "FEN tidak valid" }
            for (r in 0..7) {
                var file = 0
                for (ch in rows[r]) {
                    if (ch.isDigit()) {
                        file += ch - '0'
                    } else {
                        if (file in 0..7) {
                            p.squares[(7 - r) * 8 + file] = Piece.fromFenChar(ch)
                        }
                        file++
                    }
                }
            }
            p.sideToMove = if (parts.getOrNull(1) == "b") Piece.BLACK else Piece.WHITE
            val c = parts.getOrNull(2) ?: "-"
            if (c.contains('K')) p.castling = p.castling or CASTLE_WK
            if (c.contains('Q')) p.castling = p.castling or CASTLE_WQ
            if (c.contains('k')) p.castling = p.castling or CASTLE_BK
            if (c.contains('q')) p.castling = p.castling or CASTLE_BQ
            val ep = parts.getOrNull(3) ?: "-"
            p.epSquare = if (ep.length >= 2) {
                val f = ep[0] - 'a'
                val r = ep[1] - '1'
                if (f in 0..7 && r in 0..7) r * 8 + f else -1
            } else -1
            p.halfmove = parts.getOrNull(4)?.toIntOrNull() ?: 0
            p.fullmove = parts.getOrNull(5)?.toIntOrNull() ?: 1
            return p
        }
    }

    fun copy(): Position {
        val p = Position()
        squares.copyInto(p.squares)
        p.sideToMove = sideToMove
        p.castling = castling
        p.epSquare = epSquare
        p.halfmove = halfmove
        p.fullmove = fullmove
        return p
    }

    fun fen(): String {
        val sb = StringBuilder()
        for (r in 7 downTo 0) {
            var empty = 0
            for (f in 0..7) {
                val piece = squares[r * 8 + f]
                if (piece == Piece.EMPTY) {
                    empty++
                } else {
                    if (empty > 0) {
                        sb.append(empty)
                        empty = 0
                    }
                    sb.append(Piece.fenChar(piece))
                }
            }
            if (empty > 0) sb.append(empty)
            if (r > 0) sb.append('/')
        }
        sb.append(' ').append(if (sideToMove == Piece.WHITE) 'w' else 'b').append(' ')
        val c = StringBuilder()
        if (castling and CASTLE_WK != 0) c.append('K')
        if (castling and CASTLE_WQ != 0) c.append('Q')
        if (castling and CASTLE_BK != 0) c.append('k')
        if (castling and CASTLE_BQ != 0) c.append('q')
        sb.append(if (c.isEmpty()) "-" else c.toString())
        sb.append(' ')
        sb.append(if (epSquare >= 0) squareName(epSquare) else "-")
        sb.append(' ').append(halfmove).append(' ').append(fullmove)
        return sb.toString()
    }
}
