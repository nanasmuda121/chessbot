package com.chessbot.app

import com.chessbot.app.chess.Piece
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.BufferedWriter
import java.io.File
import java.io.OutputStreamWriter
import java.util.Locale
import java.util.TreeMap
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

data class EngineLine(
    val multipv: Int,
    val cp: Int,
    val mate: Int,
    val uci: String,
    val pv: List<String>
) {
    fun evalText(sideToMove: Int): String {
        if (mate != 0) {
            val whiteMate = if (sideToMove == Piece.WHITE) mate else -mate
            return if (whiteMate > 0) "#$whiteMate" else "#-${-whiteMate}"
        }
        val white = if (sideToMove == Piece.WHITE) cp else -cp
        return String.format(Locale.US, "%+.2f", white / 100.0)
    }
}

class StockfishEngine(
    private val binary: File,
    private val workDir: File,
    private val skillLevel: Int
) {
    private var process: Process? = null
    private var writer: BufferedWriter? = null
    private var readerThread: Thread? = null
    private val lines = LinkedBlockingQueue<String>()
    private val mutex = Mutex()

    @Volatile
    private var alive = false

    val isActive get() = alive

    suspend fun start(multiPv: Int = 5): Boolean = withContext(Dispatchers.IO) {
        if (!binary.exists()) return@withContext false
        binary.setExecutable(true, false)
        try {
            val pb = ProcessBuilder(binary.absolutePath)
            pb.redirectErrorStream(true)
            pb.directory(workDir)
            val p = pb.start()
            process = p
            writer = BufferedWriter(OutputStreamWriter(p.outputStream, Charsets.UTF_8))
            readerThread = Thread {
                try {
                    p.inputStream.bufferedReader(Charsets.UTF_8).useLines { seq ->
                        for (line in seq) {
                            lines.put(line)
                        }
                    }
                } catch (_: Throwable) {
                }
            }.also {
                it.isDaemon = true
                it.start()
            }

            send("uci")
            if (waitFor("uciok", 10000) == null) {
                close()
                return@withContext false
            }
            send("setoption name Threads value 1")
            send("setoption name Hash value 64")
            send("setoption name MultiPV value ${multiPv}")
            send("setoption name Skill Level value ${skillLevel.coerceIn(0, 20)}")
            send("isready")
            if (waitFor("readyok", 10000) == null) {
                close()
                return@withContext false
            }
            alive = true
            true
        } catch (_: Throwable) {
            close()
            false
        }
    }

    suspend fun analyse(fen: String, movetimeMs: Long): List<EngineLine> =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                if (!alive) return@withLock emptyList<EngineLine>()
                lines.clear()
                send("position fen $fen")
                send("go movetime $movetimeMs")

                val result = TreeMap<Int, EngineLine>()
                val deadline = System.currentTimeMillis() + movetimeMs + 6000
                var gotBest = false

                while (System.currentTimeMillis() < deadline) {
                    if (!alive) break
                    currentCoroutineContext().ensureActive()
                    val line = lines.poll(100, TimeUnit.MILLISECONDS) ?: continue
                    if (line.startsWith("bestmove")) {
                        gotBest = true
                        break
                    }
                    if (!line.startsWith("info ") || !line.contains(" pv ")) continue

                    val tokens = line.split(' ').filter { it.isNotEmpty() }
                    var mp = 1
                    var cp = 0
                    var mate = 0
                    var pvStart = -1
                    for (i in tokens.indices) {
                        when (tokens[i]) {
                            "multipv" -> mp = tokens.getOrNull(i + 1)?.toIntOrNull() ?: 1
                            "cp" -> cp = tokens.getOrNull(i + 1)?.toIntOrNull() ?: 0
                            "mate" -> mate = tokens.getOrNull(i + 1)?.toIntOrNull() ?: 0
                            "pv" -> pvStart = i + 1
                        }
                    }
                    if (pvStart < 0 || pvStart >= tokens.size) continue
                    val pv = tokens.subList(pvStart, tokens.size)
                    result[mp] = EngineLine(mp, cp, mate, pv[0], ArrayList(pv))
                }

                if (!gotBest && alive) {
                    send("stop")
                    val stopDeadline = System.currentTimeMillis() + 1500
                    while (System.currentTimeMillis() < stopDeadline) {
                        val line = lines.poll(50, TimeUnit.MILLISECONDS) ?: continue
                        if (line.startsWith("bestmove")) break
                    }
                }

                result.values.toList()
            }
        }

    private fun send(cmd: String) {
        try {
            writer?.write(cmd)
            writer?.write("\n")
            writer?.flush()
        } catch (_: Throwable) {
        }
    }

    private fun waitFor(prefix: String, timeoutMs: Long): String? {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val line = lines.poll(100, TimeUnit.MILLISECONDS) ?: continue
            if (line == prefix || line.startsWith(prefix)) return line
        }
        return null
    }

    fun close() {
        alive = false
        try {
            send("quit")
        } catch (_: Throwable) {
        }
        try {
            process?.destroy()
        } catch (_: Throwable) {
        }
        process = null
        writer = null
        readerThread = null
    }
}
