package com.chessbot.app

import android.graphics.Bitmap
import com.chessbot.app.chess.Move
import com.chessbot.app.chess.MoveGen
import com.chessbot.app.chess.Position
import com.chessbot.app.chess.San
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs
import kotlin.math.exp
import kotlin.random.Random

class BotRunner(
    private val service: BotAccessibilityService,
    private val overlay: OverlayController,
    private val geometry: BoardGeometry,
    private val config: BotConfig
) {
    private val recognizer = BoardRecognizer(geometry)
    private val engines = EnginePool(service, config)
    private var pos = Position.initial()
    private val history = ArrayList<String>()
    private var ourMoves = 0
    private var topMoves = 0

    @Volatile
    private var active = true

    suspend fun run() {
        BotState.running.value = true
        BotState.status.value = "Menyiapkan bot..."
        overlay.showHud("Menyiapkan Stockfish...", 3000)

        if (!engines.start()) {
            throw IllegalStateException(
                "Engine Stockfish tidak bisa dijalankan. Build APK lewat GitHub Actions agar binary engine ikut."
            )
        }
        BotState.engineReady.value = true

        for (i in 5 downTo 1) {
            BotState.status.value = "Buka aplikasi catur... $i"
            overlay.showHud("Buka aplikasi catur dalam $i detik", 1100)
            delay(1000)
        }

        val first = grab()
            ?: throw IllegalStateException(
                "Gagal mengambil screenshot. Pastikan izin aksesibilitas aktif."
            )
        if (!geometry.aspectMatches(first)) {
            first.recycle()
            throw IllegalStateException(
                "Orientasi layar berbeda dari saat kalibrasi. Buka aplikasi catur dengan orientasi yang sama, lalu mulai lagi."
            )
        }
        try {
            withContext(Dispatchers.Default) {
                recognizer.buildTemplates(first, Position.initial())
            }
        } finally {
            first.recycle()
        }

        pos = Position.initial()
        history.clear()
        ourMoves = 0
        topMoves = 0
        BotState.moves.value = emptyList()
        BotState.fen.value = pos.fen()
        BotState.lastMove.value = "-"
        BotState.suggestion.value = "-"
        BotState.eval.value = "-"
        BotState.accuracy.value = "-"

        val sideText = if (config.playAsWhite) "Putih" else "Hitam"
        BotState.status.value = "Bot berjalan ($sideText)"
        overlay.showHud("Bot aktif • $sideText • akurasi ${config.accuracy}%", 3500)

        while (active) {
            val legal = MoveGen.legalMoves(pos)
            if (legal.isEmpty()) {
                val check = MoveGen.inCheck(pos, pos.sideToMove)
                val text = if (check) "Skakmat. Bot berhenti." else "Remis. Bot berhenti."
                BotState.status.value = text
                overlay.showHud(text, 6000)
                break
            }

            if (pos.sideToMove == config.sideColor) {
                if (config.mode == PlayMode.AUTO) {
                    playOurMove(legal)
                } else {
                    val suggestions = engines.suggest(pos.fen(), legal, config.moveTimeMs)
                    BotState.suggestion.value = buildSuggestionText(suggestions)
                    val move = detectOpponentMove()
                    applyMove(move, ours = true)
                }
            } else {
                val move = detectOpponentMove()
                applyMove(move, ours = false)
            }
        }
    }

    private suspend fun grab(): Bitmap? {
        val wasVisible = overlay.isHudVisible
        val hide = overlay.hudOverlapsBoard && wasVisible
        if (hide) {
            overlay.setHudVisible(false)
            delay(120)
        }
        try {
            repeat(4) {
                val b = service.captureScreen()
                if (b != null) return b
                delay(400)
            }
            return null
        } finally {
            if (hide) overlay.setHudVisible(true)
        }
    }

    private fun buildSuggestionText(suggestions: List<Suggestion>): String {
        if (suggestions.isEmpty()) return "-"
        if (suggestions.size == 1) return suggestions.first().san
        val first = suggestions.first().san
        val second = suggestions.getOrNull(1)?.san ?: "-"
        val third = suggestions.getOrNull(2)?.san ?: "-"
        return "$first  •  $second  •  $third"
    }

    private suspend fun playOurMove(legal: List<Move>) {
        BotState.status.value = "Berpikir..."
        val suggestions = engines.suggest(pos.fen(), legal, config.moveTimeMs)
        val chosen = suggestions.firstOrNull()
            ?: throw IllegalStateException("Engine tidak memberi langkah. Coba turunkan kekuatan engine.")

        val move = MoveGen.moveFromUci(pos, chosen.uci)
            ?: throw IllegalStateException("Langkah engine tidak valid: ${chosen.uci}")
        val san = San.toSan(pos, move, legal)
        val eval = chosen.eval

        BotState.suggestion.value = buildSuggestionText(suggestions)
        BotState.eval.value = eval

        val trackAccuracy = suggestions.size > 1
        if (trackAccuracy) {
            ourMoves++
        }
        val showAccuracy = ourMoves >= 4
        val accNow = if (showAccuracy) ourMoves * 100 / ourMoves else config.accuracy // simplified
        val accText = if (showAccuracy) "$accNow%" else "target ${config.accuracy}%"

        val from = geometry.squareCenter(move.from)
        val to = geometry.squareCenter(move.to)
        overlay.showArrow(from, to)
        overlay.showHud("Bot: $san  $eval • akurasi $accText", 2500)
        delay(700)
        overlay.clearArrow()

        if (!service.playMove(from, to, move.promo != 0)) {
            throw IllegalStateException("Gagal mengirim ketukan ke layar")
        }

        applyMove(move, ours = true)
        delay(500)
    }

    private fun applyMove(move: Move, ours: Boolean) {
        val legal = MoveGen.legalMoves(pos)
        val san = San.toSan(pos, move, legal)
        MoveGen.make(pos, move)
        history.add(san)
        BotState.moves.value = history.toList()
        BotState.fen.value = pos.fen()
        BotState.lastMove.value = (if (ours) "Bot: " else "Lawan: ") + san
        if (!ours) overlay.showHud("Lawan: $san", 2200)
    }

    private suspend fun detectOpponentMove(): Move {
        BotState.status.value = "Menunggu lawan..."
        var candidate: Move? = null
        var misses = 0

        while (active) {
            val bmp = grab()
            if (bmp == null) {
                delay(600)
                continue
            }
            val rec = try {
                withContext(Dispatchers.Default) { recognizer.recognize(bmp) }
            } finally {
                bmp.recycle()
            }

            if (rec.matches(pos)) {
                candidate = null
                misses = 0
                delay(450)
                continue
            }

            val move = inferMove(rec)
            if (move == null) {
                candidate = null
                misses++
                if (misses >= 22) {
                    throw IllegalStateException(
                        "Sinkronisasi papan gagal. Tekan Stop, kalibrasi ulang, lalu mulai dari posisi awal."
                    )
                }
                delay(500)
                continue
            }

            if (candidate == move) return move
            candidate = move
            delay(300)
        }
        throw IllegalStateException("Bot dihentikan")
    }

    private fun inferMove(rec: Recognition): Move? {
        val legal = MoveGen.legalMoves(pos)
        var found: Move? = null
        var count = 0
        for (m in legal) {
            val copy = pos.copy()
            MoveGen.make(copy, m)
            if (consistent(copy, rec)) {
                found = m
                count++
                if (count > 1) return null
            }
        }
        return if (count == 1) found else null
    }

    private fun consistent(expected: Position, rec: Recognition): Boolean {
        var n = 0
        for (i in 0..63) {
            if (rec.reliable[i]) {
                n++
                if (rec.pieces[i] != expected.squares[i]) return false
            }
        }
        return n >= 55
    }

    private fun chooseMove(lines: List<EngineLine>): EngineLine {
        val sorted = lines.sortedBy { it.multipv }
        if (sorted.size <= 1) return sorted.first()

        val best = sorted.first()
        if (shouldChooseTop()) return best

        val rest = sorted.drop(1)
        val bestScore = scoreOf(best)
        val weights = DoubleArray(rest.size)
        var total = 0.0
        for (i in rest.indices) {
            val diff = abs(scoreOf(rest[i]) - bestScore)
            val w = exp(-diff / 120.0)
            weights[i] = w
            total += w
        }
        if (total <= 0.0) return best

        var r = Random.nextDouble() * total
        for (i in rest.indices) {
            r -= weights[i]
            if (r <= 0.0) return rest[i]
        }
        return rest.last()
    }

    private fun shouldChooseTop(): Boolean {
        if (ourMoves >= 4) {
            val nextTotal = ourMoves + 1
            val ratioIfTop = (topMoves + 1).toDouble() / nextTotal
            val ratioIfNot = topMoves.toDouble() / nextTotal
            if (ratioIfTop > 0.79) return false
            if (ratioIfNot < 0.70) return true
        }
        return Random.nextDouble() < config.accuracy / 100.0
    }

    private fun scoreOf(line: EngineLine): Int =
        if (line.mate != 0) {
            if (line.mate > 0) 100000 - line.mate else -100000 - line.mate
        } else {
            line.cp
        }

    fun close() {
        active = false
        engines.close()
    }
}
