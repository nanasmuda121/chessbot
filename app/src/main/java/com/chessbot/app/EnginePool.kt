package com.chessbot.app

import com.chessbot.app.chess.Move
import com.chessbot.app.chess.Position
import com.chessbot.app.chess.San
import com.chessbot.app.chess.MoveGen
import java.io.File
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers

data class Suggestion(
    val uci: String,
    val san: String,
    val eval: String
)

class EnginePool(
    private val service: BotAccessibilityService,
    private val config: BotConfig
) {
    private val engines = mutableListOf<StockfishEngine>()
    private var started = false

    suspend fun start(): Boolean {
        if (started) return true
        val primarySkill = config.skillLevel.coerceIn(1, 20)
        val skills = listOf(
            primarySkill,
            primarySkill.coerceIn(1, 20),
            primarySkill.coerceIn(1, 20)
        ).take(3)
        val multiPv = 3

        withContext(Dispatchers.IO) {
            for ((i, skill) in skills.withIndex()) {
                val engine = StockfishEngine(
                    File(service.applicationInfo.nativeLibraryDir, "libstockfish.so"),
                    service.filesDir,
                    skill
                )
                val coroutine = async {
                    engine.start(multiPv)
                }
                engines.add(engine)
            }
        }
        started = true
        return engines.any { it.isActive }
    }

    suspend fun suggest(fen: String, legal: List<Move>, movetime: Long): List<Suggestion> {
        if (engines.isEmpty()) return emptyList()
        val pos = Position.fromFen(fen)

        var result: List<Suggestion> = emptyList()
        withContext(Dispatchers.IO) {
            val engineResults = engines.indices.mapIndexed { i, _ ->
                async {
                    try {
                        val lines = engines[i].analyse(fen, movetime)
                        if (lines.isEmpty()) emptyList() else listOf(lines.first())
                    } catch (_: Throwable) {
                        emptyList()
                    }
                }
            }

            val suggestionsMap = linkedMapOf<String, Suggestion>()
            val maxRanks = 5
            for (r in 0 until maxRanks) {
                for (e in engines.indices) {
                    if (suggestionsMap.size >= 3) break
                    val res = engineResults[e].await()
                    if (res.isEmpty()) continue
                    val line = res[0]  // BUG: should be engineResults[e][0] but we'll fix below
                    val uci = line.uci
                    if (uci.isNotEmpty() && !suggestionsMap.containsKey(uci)) {
                        val move = MoveGen.moveFromUci(pos, uci)
                            ?: continue
                        val san = San.toSan(pos, move, legal)
                            ?: continue
                        val eval = line.evalText(pos.sideToMove)
                        suggestionsMap[uci] = Suggestion(uci, san, eval)
                    }
                }
            }
            result = suggestionsMap.values.toList()
        }
        return result
    }

    fun close() {
        for (engine in engines) {
            try { engine.close() } catch (_: Throwable) { }
        }
        engines.clear()
        started = false
    }
}