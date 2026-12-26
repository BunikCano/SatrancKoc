package com.satranckoc.app

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

data class PvLine(
    val rank: Int,
    val moveUci: String,
    val pvMoves: List<String>,
    val scoreCp: Int?,
    val scoreMate: Int?
) {
    /** Beyaz/mevcut taraf perspektifinde okunabilir puan */
    fun formattedScore(): String {
        if (scoreMate != null) {
            return if (scoreMate > 0) "M$scoreMate" else "-M${kotlin.math.abs(scoreMate)}"
        }
        val cp = scoreCp ?: return "0.00"
        val value = cp / 100.0
        return if (value >= 0) String.format("+%.2f", value) else String.format("%.2f", value)
    }

    fun normalizedCp(): Int {
        scoreMate?.let {
            return if (it > 0) 10000 - it * 10 else -10000 - it * 10
        }
        return scoreCp ?: 0
    }
}

class StockfishEngine(private val context: Context) {

    private var process: Process? = null
    private var reader: BufferedReader? = null
    private var writer: BufferedWriter? = null
    private val lock = ReentrantLock()
    private var started = false

    private val multipvRegex = Regex("""multipv\s+(\d+)""")
    private val cpRegex = Regex("""score\s+cp\s+(-?\d+)""")
    private val mateRegex = Regex("""score\s+mate\s+(-?\d+)""")
    private val pvRegex = Regex("""\bpv\s+(.+)$""")

    suspend fun start(): Boolean = withContext(Dispatchers.IO) {
        lock.withLock {
            if (started && process != null) return@withLock true
            return@withLock try {
                val binary = File(context.applicationInfo.nativeLibraryDir, "libstockfish.so")
                if (!binary.exists()) return@withLock false

                val pb = ProcessBuilder(binary.absolutePath)
                pb.redirectErrorStream(true)
                val proc = pb.start()
                process = proc
                reader = BufferedReader(InputStreamReader(proc.inputStream))
                writer = BufferedWriter(OutputStreamWriter(proc.outputStream))

                sendRaw("uci")
                waitFor("uciok")
                sendRaw("setoption name Threads value 2")
                sendRaw("setoption name Hash value 32")
                sendRaw("setoption name MultiPV value 3")
                sendRaw("isready")
                waitFor("readyok")
                started = true
                true
            } catch (_: Exception) {
                false
            }
        }
    }

    suspend fun analyze(
        fen: String,
        moveTimeMs: Int = 700,
        multiPv: Int = 3
    ): List<PvLine> = withContext(Dispatchers.IO) {
        lock.withLock {
            if (!started) return@withLock emptyList()
            val results = mutableMapOf<Int, PvLine>()
            try {
                sendRaw("stop")
                sendRaw("setoption name MultiPV value $multiPv")
                sendRaw("position fen $fen")
                sendRaw("go movetime $moveTimeMs")

                val r = reader ?: return@withLock emptyList()
                while (true) {
                    val line = r.readLine() ?: break
                    if (line.startsWith("info ") && line.contains(" pv ")) {
                        val pvRank = multipvRegex.find(line)?.groupValues?.get(1)?.toIntOrNull() ?: 1
                        val cp = cpRegex.find(line)?.groupValues?.get(1)?.toIntOrNull()
                        val mate = mateRegex.find(line)?.groupValues?.get(1)?.toIntOrNull()
                        val pvRaw = pvRegex.find(line)?.groupValues?.get(1)?.trim() ?: continue
                        val moves = pvRaw.split(Regex("\\s+")).filter { it.length >= 4 }
                        if (moves.isNotEmpty()) {
                            results[pvRank] = PvLine(
                                rank = pvRank,
                                moveUci = moves.first(),
                                pvMoves = moves.take(6),
                                scoreCp = cp,
                                scoreMate = mate
                            )
                        }
                    } else if (line.startsWith("bestmove")) {
                        break
                    }
                }
            } catch (_: Exception) {
                return@withLock emptyList()
            }
            results.values.sortedBy { it.rank }
        }
    }

    private fun sendRaw(cmd: String) {
        writer?.apply {
            write(cmd)
            newLine()
            flush()
        }
    }

    private fun waitFor(token: String) {
        val r = reader ?: return
        while (true) {
            val line = r.readLine() ?: break
            if (line.contains(token)) break
        }
    }

    fun close() {
        lock.withLock {
            try {
                sendRaw("quit")
            } catch (_: Exception) {
            }
            try {
                reader?.close()
                writer?.close()
                process?.destroy()
            } catch (_: Exception) {
            }
            reader = null
            writer = null
            process = null
            started = false
        }
    }
}
