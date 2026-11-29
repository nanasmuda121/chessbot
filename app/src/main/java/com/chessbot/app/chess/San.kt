package com.chessbot.app.chess

object San {
    fun toSan(pos: Position, move: Move, legal: List<Move>): String {
        if (move.flags == Move.FLAG_CASTLE_K) return withSuffix(pos, move, "O-O")
        if (move.flags == Move.FLAG_CASTLE_Q) return withSuffix(pos, move, "O-O-O")

        val piece = pos.squares[move.from]
        val type = Piece.type(piece)
        val capture = pos.squares[move.to] != Piece.EMPTY || move.flags == Move.FLAG_EP
        val sb = StringBuilder()

        if (type == Piece.PAWN) {
            if (capture) {
                sb.append('a' + fileOf(move.from))
                sb.append('x')
            }
            sb.append(squareName(move.to))
            if (move.promo != 0) sb.append('=').append(Piece.letter(move.promo))
        } else {
            sb.append(Piece.letter(piece))
            val sameTarget = legal.filter {
                it.from != move.from && it.to == move.to &&
                    Piece.type(pos.squares[it.from]) == type &&
                    Piece.color(pos.squares[it.from]) == Piece.color(piece)
            }
            if (sameTarget.isNotEmpty()) {
                val sameFile = sameTarget.any { fileOf(it.from) == fileOf(move.from) }
                val sameRank = sameTarget.any { rankOf(it.from) == rankOf(move.from) }
                if (!sameFile) {
                    sb.append('a' + fileOf(move.from))
                } else if (!sameRank) {
                    sb.append('1' + rankOf(move.from))
                } else {
                    sb.append(squareName(move.from))
                }
            }
            if (capture) sb.append('x')
            sb.append(squareName(move.to))
        }

        return withSuffix(pos, move, sb.toString())
    }

    private fun withSuffix(pos: Position, move: Move, base: String): String {
        val u = MoveGen.make(pos, move)
        val opponent = pos.sideToMove
        val king = MoveGen.findKing(pos, opponent)
        val check = king >= 0 && MoveGen.isAttacked(pos, king, pos.sideToMove xor Piece.BLACK)
        val hasMoves = MoveGen.legalMoves(pos).isNotEmpty()
        MoveGen.unmake(pos, move, u)
        return base + when {
            !check -> ""
            hasMoves -> "+"
            else -> "#"
        }
    }
}
