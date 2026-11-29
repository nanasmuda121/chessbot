package com.chessbot.app.chess

/**
 * Compact piece encoding:
 *   bit 0..2 = type (1..6), bit 3 = color (0 = white, 8 = black)
 *   0 = empty
 */
object Piece {
    const val EMPTY = 0
    const val PAWN = 1
    const val KNIGHT = 2
    const val BISHOP = 3
    const val ROOK = 4
    const val QUEEN = 5
    const val KING = 6

    const val WHITE = 0
    const val BLACK = 8

    fun type(p: Int): Int = p and 7
    fun color(p: Int): Int = p and 8
    fun make(color: Int, type: Int): Int = color or type

    fun isWhite(p: Int): Boolean = p != 0 && (p and 8) == 0
    fun isBlack(p: Int): Boolean = (p and 8) != 0

    fun fenChar(p: Int): Char {
        val c = when (type(p)) {
            PAWN -> 'p'
            KNIGHT -> 'n'
            BISHOP -> 'b'
            ROOK -> 'r'
            QUEEN -> 'q'
            KING -> 'k'
            else -> return ' '
        }
        return if (isWhite(p)) c.uppercaseChar() else c
    }

    fun fromFenChar(ch: Char): Int {
        val color = if (ch.isUpperCase()) WHITE else BLACK
        val t = when (ch.lowercaseChar()) {
            'p' -> PAWN
            'n' -> KNIGHT
            'b' -> BISHOP
            'r' -> ROOK
            'q' -> QUEEN
            'k' -> KING
            else -> return EMPTY
        }
        return make(color, t)
    }

    fun letter(p: Int): String = when (type(p)) {
        PAWN -> "P"
        KNIGHT -> "N"
        BISHOP -> "B"
        ROOK -> "R"
        QUEEN -> "Q"
        KING -> "K"
        else -> "?"
    }
}

fun fileOf(sq: Int): Int = sq and 7
fun rankOf(sq: Int): Int = sq shr 3
fun squareName(sq: Int): String = "${'a' + fileOf(sq)}${rankOf(sq) + 1}"

class Move(
    val from: Int,
    val to: Int,
    val promo: Int = 0,
    val flags: Int = FLAG_NORMAL
) {
    companion object {
        const val FLAG_NORMAL = 0
        const val FLAG_EP = 1
        const val FLAG_CASTLE_K = 2
        const val FLAG_CASTLE_Q = 3
        const val FLAG_DOUBLE = 4

        fun fromUci(uci: String): Move? {
            if (uci.length < 4) return null
            val from = squareIndex(uci[0], uci[1]) ?: return null
            val to = squareIndex(uci[2], uci[3]) ?: return null
            val promo = if (uci.length >= 5) {
                when (uci[4].lowercaseChar()) {
                    'n' -> Piece.KNIGHT
                    'b' -> Piece.BISHOP
                    'r' -> Piece.ROOK
                    'q' -> Piece.QUEEN
                    else -> 0
                }
            } else 0
            return Move(from, to, promo)
        }

        private fun squareIndex(file: Char, rank: Char): Int? {
            val f = file - 'a'
            val r = rank - '1'
            if (f !in 0..7 || r !in 0..7) return null
            return r * 8 + f
        }
    }

    fun uci(): String {
        val sb = StringBuilder()
        sb.append(squareName(from)).append(squareName(to))
        if (promo != 0) sb.append("nbrq"[promo - Piece.KNIGHT])
        return sb.toString()
    }

    override fun toString(): String = uci()

    override fun equals(other: Any?): Boolean =
        other is Move && other.from == from && other.to == to &&
            other.promo == promo && other.flags == flags

    override fun hashCode(): Int = ((from * 31 + to) * 31 + promo) * 31 + flags
}
