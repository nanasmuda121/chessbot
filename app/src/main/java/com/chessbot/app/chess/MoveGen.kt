package com.chessbot.app.chess

class Undo(
    val captured: Int,
    val capturedSquare: Int,
    val castling: Int,
    val epSquare: Int,
    val halfmove: Int,
    val fullmove: Int
)

object MoveGen {
    private val KNIGHT_DELTAS = arrayOf(
        intArrayOf(1, 2), intArrayOf(2, 1), intArrayOf(2, -1), intArrayOf(1, -2),
        intArrayOf(-1, -2), intArrayOf(-2, -1), intArrayOf(-2, 1), intArrayOf(-1, 2)
    )
    private val KING_DELTAS = arrayOf(
        intArrayOf(1, 0), intArrayOf(-1, 0), intArrayOf(0, 1), intArrayOf(0, -1),
        intArrayOf(1, 1), intArrayOf(1, -1), intArrayOf(-1, 1), intArrayOf(-1, -1)
    )
    private val BISHOP_DIRS = arrayOf(
        intArrayOf(1, 1), intArrayOf(1, -1), intArrayOf(-1, 1), intArrayOf(-1, -1)
    )
    private val ROOK_DIRS = arrayOf(
        intArrayOf(1, 0), intArrayOf(-1, 0), intArrayOf(0, 1), intArrayOf(0, -1)
    )

    fun legalMoves(pos: Position): List<Move> {
        val mover = pos.sideToMove
        val pseudo = pseudoMoves(pos)
        val result = ArrayList<Move>(pseudo.size)
        for (m in pseudo) {
            val u = make(pos, m)
            val king = findKing(pos, mover)
            val ok = king < 0 || !isAttacked(pos, king, mover xor Piece.BLACK)
            unmake(pos, m, u)
            if (ok) result.add(m)
        }
        return result
    }

    fun pseudoMoves(pos: Position): List<Move> {
        val moves = ArrayList<Move>(64)
        val color = pos.sideToMove
        val enemy = color xor Piece.BLACK
        val pawnStep = if (color == Piece.WHITE) 1 else -1
        val startRank = if (color == Piece.WHITE) 1 else 6
        val promoRank = if (color == Piece.WHITE) 7 else 0

        for (sq in 0..63) {
            val piece = pos.squares[sq]
            if (piece == Piece.EMPTY || Piece.color(piece) != color) continue
            when (Piece.type(piece)) {
                Piece.PAWN -> {
                    val f = fileOf(sq)
                    val r = rankOf(sq)
                    val oneR = r + pawnStep
                    if (oneR in 0..7) {
                        val one = oneR * 8 + f
                        if (pos.squares[one] == Piece.EMPTY) {
                            addPawnMove(moves, sq, one, oneR == promoRank)
                            if (r == startRank) {
                                val twoR = r + pawnStep * 2
                                val two = twoR * 8 + f
                                if (pos.squares[two] == Piece.EMPTY) {
                                    moves.add(Move(sq, two, 0, Move.FLAG_DOUBLE))
                                }
                            }
                        }
                        for (df in intArrayOf(-1, 1)) {
                            val nf = f + df
                            if (nf !in 0..7) continue
                            val to = oneR * 8 + nf
                            val target = pos.squares[to]
                            if (target != Piece.EMPTY && Piece.color(target) == enemy) {
                                addPawnMove(moves, sq, to, oneR == promoRank)
                            } else if (target == Piece.EMPTY && to == pos.epSquare) {
                                moves.add(Move(sq, to, 0, Move.FLAG_EP))
                            }
                        }
                    }
                }

                Piece.KNIGHT -> {
                    for (d in KNIGHT_DELTAS) {
                        val nf = fileOf(sq) + d[0]
                        val nr = rankOf(sq) + d[1]
                        if (nf !in 0..7 || nr !in 0..7) continue
                        val to = nr * 8 + nf
                        val target = pos.squares[to]
                        if (target == Piece.EMPTY || Piece.color(target) == enemy) {
                            moves.add(Move(sq, to))
                        }
                    }
                }

                Piece.BISHOP -> addSliding(moves, pos, sq, color, BISHOP_DIRS)
                Piece.ROOK -> addSliding(moves, pos, sq, color, ROOK_DIRS)
                Piece.QUEEN -> {
                    addSliding(moves, pos, sq, color, BISHOP_DIRS)
                    addSliding(moves, pos, sq, color, ROOK_DIRS)
                }

                Piece.KING -> {
                    for (d in KING_DELTAS) {
                        val nf = fileOf(sq) + d[0]
                        val nr = rankOf(sq) + d[1]
                        if (nf !in 0..7 || nr !in 0..7) continue
                        val to = nr * 8 + nf
                        val target = pos.squares[to]
                        if (target == Piece.EMPTY || Piece.color(target) == enemy) {
                            moves.add(Move(sq, to))
                        }
                    }
                    addCastling(moves, pos, color)
                }
            }
        }
        return moves
    }

    private fun addPawnMove(moves: MutableList<Move>, from: Int, to: Int, promotion: Boolean) {
        if (promotion) {
            for (t in intArrayOf(Piece.QUEEN, Piece.ROOK, Piece.BISHOP, Piece.KNIGHT)) {
                moves.add(Move(from, to, t))
            }
        } else {
            moves.add(Move(from, to))
        }
    }

    private fun addSliding(
        moves: MutableList<Move>,
        pos: Position,
        sq: Int,
        color: Int,
        dirs: Array<IntArray>
    ) {
        val enemy = color xor Piece.BLACK
        for (d in dirs) {
            var f = fileOf(sq) + d[0]
            var r = rankOf(sq) + d[1]
            while (f in 0..7 && r in 0..7) {
                val to = r * 8 + f
                val target = pos.squares[to]
                if (target == Piece.EMPTY) {
                    moves.add(Move(sq, to))
                } else {
                    if (Piece.color(target) == enemy) moves.add(Move(sq, to))
                    break
                }
                f += d[0]
                r += d[1]
            }
        }
    }

    private fun addCastling(moves: MutableList<Move>, pos: Position, color: Int) {
        if (color == Piece.WHITE) {
            if (pos.squares[4] != Piece.make(Piece.WHITE, Piece.KING)) return
            if (pos.castling and Position.CASTLE_WK != 0 &&
                pos.squares[7] == Piece.make(Piece.WHITE, Piece.ROOK) &&
                pos.squares[5] == Piece.EMPTY && pos.squares[6] == Piece.EMPTY &&
                !isAttacked(pos, 4, Piece.BLACK) &&
                !isAttacked(pos, 5, Piece.BLACK) &&
                !isAttacked(pos, 6, Piece.BLACK)
            ) {
                moves.add(Move(4, 6, 0, Move.FLAG_CASTLE_K))
            }
            if (pos.castling and Position.CASTLE_WQ != 0 &&
                pos.squares[0] == Piece.make(Piece.WHITE, Piece.ROOK) &&
                pos.squares[1] == Piece.EMPTY && pos.squares[2] == Piece.EMPTY &&
                pos.squares[3] == Piece.EMPTY &&
                !isAttacked(pos, 4, Piece.BLACK) &&
                !isAttacked(pos, 3, Piece.BLACK) &&
                !isAttacked(pos, 2, Piece.BLACK)
            ) {
                moves.add(Move(4, 2, 0, Move.FLAG_CASTLE_Q))
            }
        } else {
            if (pos.squares[60] != Piece.make(Piece.BLACK, Piece.KING)) return
            if (pos.castling and Position.CASTLE_BK != 0 &&
                pos.squares[63] == Piece.make(Piece.BLACK, Piece.ROOK) &&
                pos.squares[61] == Piece.EMPTY && pos.squares[62] == Piece.EMPTY &&
                !isAttacked(pos, 60, Piece.WHITE) &&
                !isAttacked(pos, 61, Piece.WHITE) &&
                !isAttacked(pos, 62, Piece.WHITE)
            ) {
                moves.add(Move(60, 62, 0, Move.FLAG_CASTLE_K))
            }
            if (pos.castling and Position.CASTLE_BQ != 0 &&
                pos.squares[56] == Piece.make(Piece.BLACK, Piece.ROOK) &&
                pos.squares[57] == Piece.EMPTY && pos.squares[58] == Piece.EMPTY &&
                pos.squares[59] == Piece.EMPTY &&
                !isAttacked(pos, 60, Piece.WHITE) &&
                !isAttacked(pos, 59, Piece.WHITE) &&
                !isAttacked(pos, 58, Piece.WHITE)
            ) {
                moves.add(Move(60, 58, 0, Move.FLAG_CASTLE_Q))
            }
        }
    }

    fun make(pos: Position, m: Move): Undo {
        val moving = pos.squares[m.from]
        val color = Piece.color(moving)
        val capturedSquare = if (m.flags == Move.FLAG_EP) {
            m.to + if (color == Piece.WHITE) -8 else 8
        } else {
            m.to
        }
        val captured = pos.squares[capturedSquare]
        val undo = Undo(
            captured, capturedSquare, pos.castling, pos.epSquare,
            pos.halfmove, pos.fullmove
        )

        pos.squares[m.from] = Piece.EMPTY
        if (m.flags == Move.FLAG_EP) pos.squares[capturedSquare] = Piece.EMPTY
        pos.squares[m.to] = if (m.promo != 0) Piece.make(color, m.promo) else moving

        when (m.flags) {
            Move.FLAG_CASTLE_K -> {
                if (color == Piece.WHITE) {
                    pos.squares[5] = pos.squares[7]
                    pos.squares[7] = Piece.EMPTY
                } else {
                    pos.squares[61] = pos.squares[63]
                    pos.squares[63] = Piece.EMPTY
                }
            }
            Move.FLAG_CASTLE_Q -> {
                if (color == Piece.WHITE) {
                    pos.squares[3] = pos.squares[0]
                    pos.squares[0] = Piece.EMPTY
                } else {
                    pos.squares[59] = pos.squares[56]
                    pos.squares[56] = Piece.EMPTY
                }
            }
        }

        if (Piece.type(moving) == Piece.KING) {
            pos.castling = if (color == Piece.WHITE) {
                pos.castling and (Position.CASTLE_BK or Position.CASTLE_BQ)
            } else {
                pos.castling and (Position.CASTLE_WK or Position.CASTLE_WQ)
            }
        }
        if (Piece.type(moving) == Piece.ROOK) clearRookRight(pos, m.from)
        if (Piece.type(captured) == Piece.ROOK) clearRookRight(pos, capturedSquare)

        pos.epSquare = if (m.flags == Move.FLAG_DOUBLE) (m.from + m.to) / 2 else -1
        pos.halfmove = if (Piece.type(moving) == Piece.PAWN || captured != Piece.EMPTY) 0 else pos.halfmove + 1
        if (color == Piece.BLACK) pos.fullmove++
        pos.sideToMove = color xor Piece.BLACK
        return undo
    }

    fun unmake(pos: Position, m: Move, u: Undo) {
        val moved = pos.squares[m.to]
        val color = Piece.color(moved)
        pos.squares[m.to] = Piece.EMPTY
        pos.squares[m.from] = if (m.promo != 0) Piece.make(color, Piece.PAWN) else moved

        when (m.flags) {
            Move.FLAG_CASTLE_K -> {
                if (color == Piece.WHITE) {
                    pos.squares[7] = pos.squares[5]
                    pos.squares[5] = Piece.EMPTY
                } else {
                    pos.squares[63] = pos.squares[61]
                    pos.squares[61] = Piece.EMPTY
                }
            }
            Move.FLAG_CASTLE_Q -> {
                if (color == Piece.WHITE) {
                    pos.squares[0] = pos.squares[3]
                    pos.squares[3] = Piece.EMPTY
                } else {
                    pos.squares[56] = pos.squares[59]
                    pos.squares[59] = Piece.EMPTY
                }
            }
        }

        if (m.flags == Move.FLAG_EP) {
            pos.squares[u.capturedSquare] = u.captured
        } else {
            pos.squares[m.to] = u.captured
        }

        pos.sideToMove = color
        pos.castling = u.castling
        pos.epSquare = u.epSquare
        pos.halfmove = u.halfmove
        pos.fullmove = u.fullmove
    }

    private fun clearRookRight(pos: Position, sq: Int) {
        when (sq) {
            0 -> pos.castling = pos.castling and Position.CASTLE_WQ.inv()
            7 -> pos.castling = pos.castling and Position.CASTLE_WK.inv()
            56 -> pos.castling = pos.castling and Position.CASTLE_BQ.inv()
            63 -> pos.castling = pos.castling and Position.CASTLE_BK.inv()
        }
    }

    fun isAttacked(pos: Position, sq: Int, byColor: Int): Boolean {
        val f = fileOf(sq)
        val r = rankOf(sq)

        val pawnDir = if (byColor == Piece.WHITE) -1 else 1
        for (df in intArrayOf(-1, 1)) {
            val af = f + df
            val ar = r + pawnDir
            if (af in 0..7 && ar in 0..7) {
                if (pos.squares[ar * 8 + af] == Piece.make(byColor, Piece.PAWN)) return true
            }
        }

        for (d in KNIGHT_DELTAS) {
            val nf = f + d[0]
            val nr = r + d[1]
            if (nf in 0..7 && nr in 0..7) {
                if (pos.squares[nr * 8 + nf] == Piece.make(byColor, Piece.KNIGHT)) return true
            }
        }

        for (d in KING_DELTAS) {
            val nf = f + d[0]
            val nr = r + d[1]
            if (nf in 0..7 && nr in 0..7) {
                if (pos.squares[nr * 8 + nf] == Piece.make(byColor, Piece.KING)) return true
            }
        }

        for (d in BISHOP_DIRS) {
            var nf = f + d[0]
            var nr = r + d[1]
            while (nf in 0..7 && nr in 0..7) {
                val p = pos.squares[nr * 8 + nf]
                if (p != Piece.EMPTY) {
                    if (Piece.color(p) == byColor) {
                        val t = Piece.type(p)
                        if (t == Piece.BISHOP || t == Piece.QUEEN) return true
                    }
                    break
                }
                nf += d[0]
                nr += d[1]
            }
        }

        for (d in ROOK_DIRS) {
            var nf = f + d[0]
            var nr = r + d[1]
            while (nf in 0..7 && nr in 0..7) {
                val p = pos.squares[nr * 8 + nf]
                if (p != Piece.EMPTY) {
                    if (Piece.color(p) == byColor) {
                        val t = Piece.type(p)
                        if (t == Piece.ROOK || t == Piece.QUEEN) return true
                    }
                    break
                }
                nf += d[0]
                nr += d[1]
            }
        }

        return false
    }

    fun findKing(pos: Position, color: Int): Int {
        val target = Piece.make(color, Piece.KING)
        for (i in 0..63) if (pos.squares[i] == target) return i
        return -1
    }

    fun inCheck(pos: Position, color: Int): Boolean {
        val k = findKing(pos, color)
        return k >= 0 && isAttacked(pos, k, color xor Piece.BLACK)
    }

    fun moveFromUci(pos: Position, uci: String): Move? {
        val m = Move.fromUci(uci) ?: return null
        return legalMoves(pos).firstOrNull {
            it.from == m.from && it.to == m.to && (m.promo == 0 || it.promo == m.promo)
        }
    }
}
