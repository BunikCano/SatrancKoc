package com.satranckoc.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

enum class ChessPlatform(val label: String) {
    CHESS_COM("Chess.com"),
    LICHESS("Lichess")
}

data class RecentMatch(
    val opponent: String,
    val resultTr: String,
    val timeControl: String,
    val pgn: String
)

data class PlayerProfileSummary(
    val platform: ChessPlatform,
    val username: String,
    val bulletRating: String,
    val blitzRating: String,
    val rapidRating: String,
    val recordSummary: String,
    val recentMatches: List<RecentMatch>
)

class PlayerStatsRepository {

    suspend fun fetchProfile(platform: ChessPlatform, rawUsername: String): Result<PlayerProfileSummary> =
        withContext(Dispatchers.IO) {
            val username = rawUsername.trim()
            if (username.isEmpty()) {
                return@withContext Result.failure(IllegalArgumentException("Kullanıcı adı boş olamaz."))
            }
            try {
                val summary = when (platform) {
                    ChessPlatform.LICHESS -> fetchLichess(username)
                    ChessPlatform.CHESS_COM -> fetchChessCom(username)
                }
                Result.success(summary)
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    private fun fetchLichess(username: String): PlayerProfileSummary {
        val userJson = JSONObject(httpGet("https://lichess.org/api/user/$username"))
        val perfs = userJson.optJSONObject("perfs")
        val bullet = perfs?.optJSONObject("bullet")?.optInt("rating")?.toString() ?: "—"
        val blitz = perfs?.optJSONObject("blitz")?.optInt("rating")?.toString() ?: "—"
        val rapid = perfs?.optJSONObject("rapid")?.optInt("rating")?.toString() ?: "—"

        val count = userJson.optJSONObject("count")
        val wins = count?.optInt("win") ?: 0
        val draws = count?.optInt("draw") ?: 0
        val losses = count?.optInt("loss") ?: 0
        val record = "G: $wins  •  B: $draws  •  M: $losses"

        val matches = mutableListOf<RecentMatch>()
        val ndjson = httpGet(
            "https://lichess.org/api/games/user/$username?max=8&pgnInJson=true&moves=false",
            accept = "application/x-ndjson"
        )
        ndjson.lineSequence().filter { it.isNotBlank() }.forEach { line ->
            val g = JSONObject(line)
            val players = g.optJSONObject("players")
            val whiteObj = players?.optJSONObject("white")
            val blackObj = players?.optJSONObject("black")
            val whiteUser = whiteObj?.optJSONObject("user")?.optString("name") ?: "Anonim"
            val blackUser = blackObj?.optJSONObject("user")?.optString("name") ?: "Anonim"
            val amWhite = whiteUser.equals(username, ignoreCase = true)
            val opponent = if (amWhite) blackUser else whiteUser
            val winner = g.optString("winner", "")
            val resultTr = when {
                winner.isEmpty() -> "Beraberlik"
                (winner == "white" && amWhite) || (winner == "black" && !amWhite) -> "Kazandın"
                else -> "Kaybettin"
            }
            val speed = g.optString("speed", "—").replaceFirstChar { it.uppercase() }
            val pgn = g.optString("pgn", "")
            matches.add(RecentMatch(opponent, resultTr, speed, pgn))
        }

        return PlayerProfileSummary(ChessPlatform.LICHESS, username, bullet, blitz, rapid, record, matches)
    }

    private fun fetchChessCom(username: String): PlayerProfileSummary {
        val lower = username.lowercase()
        val statsJson = JSONObject(httpGet("https://api.chess.com/pub/player/$lower/stats"))

        fun rating(key: String): String =
            statsJson.optJSONObject(key)?.optJSONObject("last")?.optInt("rating")?.toString() ?: "—"

        val bullet = rating("chess_bullet")
        val blitz = rating("chess_blitz")
        val rapid = rating("chess_rapid")

        val blitzRec = statsJson.optJSONObject("chess_blitz")?.optJSONObject("record")
        val rapidRec = statsJson.optJSONObject("chess_rapid")?.optJSONObject("record")
        val wins = (blitzRec?.optInt("win") ?: 0) + (rapidRec?.optInt("win") ?: 0)
        val draws = (blitzRec?.optInt("draw") ?: 0) + (rapidRec?.optInt("draw") ?: 0)
        val losses = (blitzRec?.optInt("loss") ?: 0) + (rapidRec?.optInt("loss") ?: 0)
        val record = "G: $wins  •  B: $draws  •  M: $losses"

        val matches = mutableListOf<RecentMatch>()
        val archivesObj = JSONObject(httpGet("https://api.chess.com/pub/player/$lower/games/archives"))
        val archives: JSONArray? = archivesObj.optJSONArray("archives")
        if (archives != null && archives.length() > 0) {
            val latestUrl = archives.getString(archives.length() - 1)
            val gamesObj = JSONObject(httpGet(latestUrl))
            val gamesArr = gamesObj.optJSONArray("games") ?: JSONArray()
            val start = (gamesArr.length() - 8).coerceAtLeast(0)
            for (i in (gamesArr.length() - 1) downTo start) {
                val g = gamesArr.getJSONObject(i)
                val whiteObj = g.optJSONObject("white")
                val blackObj = g.optJSONObject("black")
                val wUser = whiteObj?.optString("username") ?: "?"
                val bUser = blackObj?.optString("username") ?: "?"
                val amWhite = wUser.equals(lower, ignoreCase = true)
                val myResult = (if (amWhite) whiteObj else blackObj)?.optString("result") ?: ""
                val resultTr = when (myResult) {
                    "win" -> "Kazandın"
                    "agreed", "repetition", "stalemate", "insufficient", "50move" -> "Beraberlik"
                    else -> "Kaybettin"
                }
                val opp = if (amWhite) bUser else wUser
                val tc = g.optString("time_class", "—").replaceFirstChar { it.uppercase() }
                val pgn = g.optString("pgn", "")
                matches.add(RecentMatch(opp, resultTr, tc, pgn))
            }
        }

        return PlayerProfileSummary(ChessPlatform.CHESS_COM, username, bullet, blitz, rapid, record, matches)
    }

    private fun httpGet(urlStr: String, accept: String = "application/json"): String {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 8000
            readTimeout = 8000
            setRequestProperty("Accept", accept)
            setRequestProperty("User-Agent", "SatrancKocAndroid/2.0")
        }
        return try {
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("Sunucu yanıtı: HTTP $code")
            }
            BufferedReader(InputStreamReader(conn.inputStream)).use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }
}
