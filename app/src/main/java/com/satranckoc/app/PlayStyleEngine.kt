package com.satranckoc.app

import android.graphics.Color
import kotlin.math.abs
import kotlin.math.exp

enum class PlayStyle(
    val titleTr: String,
    val arrowColor: Int,
    val shortHint: String
) {
    DEFAULT("Dengeli", Color.parseColor("#E600E676"), "En sağlam Stockfish hamlesi"),
    AGGRESSIVE("Agresif", Color.parseColor("#E6FF9100"), "Saldırı ve gambit öncelikli"),
    DEFENSIVE("Defansif", Color.parseColor("#E642A5F5"), "Şah güvenliği ve savunma"),
    HUMAN("İnsansı", Color.parseColor("#E626C6DA"), "Doğal gelişim ve mantıklı hamle"),
    CRAZY("Çılgın", Color.parseColor("#E6FF4081"), "Keskin taktik ve cesur fedalar"),
    TRAPPER("Tuzakçı", Color.parseColor("#E6BA68C8"), "Açılış tuzakları ve kurnazlık"),
    TRADER("Takasçı", Color.parseColor("#E6B0BEC5"), "Taş değişip sadeleştirme")
}

enum class TempoMode(
    val titleTr: String,
    val moveTimeMs: Int,
    val multiPv: Int,
    val showCoachText: Boolean,
    val badgeDurationMs: Long
) {
    BULLET("Kurşun", 150, 3, false, 1400L),
    BLITZ("Yıldırım", 350, 5, false, 2200L),
    RAPID("Hızlı", 750, 5, true, 0L),
    CLASSIC("Klasik", 1500, 5, true, 0L)
}

enum class MoveBadge(val symbol: String, val labelTr: String, val colorHex: Int) {
    BRILLIANT("!!", "Harika", Color.parseColor("#00E5FF")),
    GREAT("!", "Mükemmel", Color.parseColor("#2979FF")),
    BEST("★", "En İyi", Color.parseColor("#00C853")),
    GOOD("✓", "İyi", Color.parseColor("#8BC34A")),
    INACCURACY("?!", "İhmal", Color.parseColor("#FFD600")),
    MISTAKE("?", "Hata", Color.parseColor("#FF9100")),
    BLUNDER("??", "Büyük Hata", Color.parseColor("#FF1744"))
}

data class StyledRecommendation(
    val pvLine: PvLine,
    val style: PlayStyle,
    val openingName: String?,
    val noteTr: String
)

class AccuracyTracker {
    private val whiteLosses = mutableListOf<Double>()
    private val blackLosses = mutableListOf<Double>()

    fun recordMove(isWhite: Boolean, cpLoss: Int) {
        // Centipawn kaybından yaklaşık 0–100 doğruluk yüzdesi
        val acc = (103.1668 * exp(-0.004354 * cpLoss.coerceAtLeast(0)) - 3.1669).coerceIn(0.0, 100.0)
        if (isWhite) whiteLosses.add(acc) else blackLosses.add(acc)
    }

    fun whiteAccuracy(): Int = if (whiteLosses.isEmpty()) 100 else whiteLosses.average().toInt()
    fun blackAccuracy(): Int = if (blackLosses.isEmpty()) 100 else blackLosses.average().toInt()

    fun reset() {
        whiteLosses.clear()
        blackLosses.clear()
    }
}

class PlayStyleEngine {

    fun pickMove(
        board: ChessBoard,
        candidates: List<PvLine>,
        style: PlayStyle,
        playedMoves: List<String>
    ): StyledRecommendation? {
        if (candidates.isEmpty()) return null
        val bestCp = candidates.first().normalizedCp()
        val openingName = OpeningsDb.detectOpeningName(playedMoves)

        // Gambit / Tuzak veritabanı önceliği + güvenlik freni
        if (style == PlayStyle.TRAPPER || style == PlayStyle.AGGRESSIVE) {
            val dbHits = OpeningsDb.findSuggestions(
                playedUciMoves = playedMoves,
                wantGambits = style == PlayStyle.AGGRESSIVE || style == PlayStyle.TRAPPER,
                wantTraps = style == PlayStyle.TRAPPER
            )
            for (hit in dbHits) {
                val matchingCandidate = candidates.firstOrNull { it.moveUci == hit.nextSuggestedUci }
                val acceptable = matchingCandidate == null || (bestCp - matchingCandidate.normalizedCp() <= 220)
                if (acceptable) {
                    val chosen = matchingCandidate ?: PvLine(
                        rank = 1,
                        moveUci = hit.nextSuggestedUci,
                        pvMoves = listOf(hit.nextSuggestedUci),
                        scoreCp = candidates.first().scoreCp,
                        scoreMate = candidates.first().scoreMate
                    )
                    return StyledRecommendation(chosen, style, hit.name, "${hit.name}: ${hit.noteTr}")
                }
            }
        }

        if (style == PlayStyle.DEFAULT || candidates.size == 1) {
            return StyledRecommendation(candidates.first(), style, openingName, "En dengeli ve güçlü hamle.")
        }

        // Tarza göre adayları puanla (çok büyük kayıp veren hamleleri ele)
        val maxAllowedLoss = when (style) {
            PlayStyle.CRAZY -> 180
            PlayStyle.TRAPPER -> 140
            PlayStyle.AGGRESSIVE -> 120
            PlayStyle.TRADER -> 110
            PlayStyle.DEFENSIVE -> 90
            PlayStyle.HUMAN -> 80
            PlayStyle.DEFAULT -> 20
        }

        val filtered = candidates.filter { (bestCp - it.normalizedCp()) <= maxAllowedLoss }
            .ifEmpty { listOf(candidates.first()) }

        val bestCandidate = filtered.maxByOrNull { pv ->
            scoreForStyle(board, pv, bestCp, style)
        } ?: candidates.first()

        val reason = when (style) {
            PlayStyle.AGGRESSIVE -> "Saldırı temposunu ve rakip şah baskısını artırıyor."
            PlayStyle.DEFENSIVE -> "Şah güvenliğini güçlendirip rakip karşı oyununu kesiyor."
            PlayStyle.HUMAN -> "Doğal gelişim ve insan gözüne en yatkın hamle."
            PlayStyle.CRAZY -> "Konumu keskinleştirip rakibi zor hesaplamaya itiyor."
            PlayStyle.TRAPPER -> "Rakibin hata yapma ihtimalini artıran kurnaz hamle."
            PlayStyle.TRADER -> "Taş değişerek konumu sadeleştirmeyi hedefliyor."
            PlayStyle.DEFAULT -> "En dengeli ve güçlü hamle."
        }

        return StyledRecommendation(bestCandidate, style, openingName, reason)
    }

    private fun scoreForStyle(board: ChessBoard, pv: PvLine, bestCp: Int, style: PlayStyle): Int {
        val cpLoss = (bestCp - pv.normalizedCp()).coerceAtLeast(0)
        var score = -cpLoss
        val copy = board.copy()
        val info = copy.applyUciMove(pv.moveUci) ?: return score
        val toSq = pv.moveUci.take(4).takeLast(2)
        val isWhite = ChessBoard.isWhite(info.movedPiece)
        val homeRow = if (isWhite) 7 else 0
        val enemyBackHalf = if (isWhite) info.toRow <= 3 else info.toRow >= 4

        when (style) {
            PlayStyle.AGGRESSIVE -> {
                if (info.givesCheck) score += 70
                if (enemyBackHalf) score += 35
                if (info.movedPiece.lowercaseChar() in listOf('q', 'n', 'b')) score += 25
                if (info.capturedPiece != '.') score += 20
            }
            PlayStyle.DEFENSIVE -> {
                if (info.isCastling) score += 90
                if (info.capturedPiece != '.') score += 30
                if (!enemyBackHalf) score += 25
                if (info.movedPiece.lowercaseChar() == 'p' && abs(info.toCol - 4) >= 2) score -= 25
            }
            PlayStyle.HUMAN -> {
                if (info.isCastling) score += 60
                if (info.fromRow == homeRow && info.movedPiece.lowercaseChar() in listOf('n', 'b')) score += 45
                if (toSq in setOf("e4", "d4", "e5", "d5")) score += 40
            }
            PlayStyle.CRAZY -> {
                if (info.givesCheck) score += 85
                if (info.capturedPiece != '.') score += 45
                if (info.movedPiece.lowercaseChar() in listOf('p', 'n') && enemyBackHalf) score += 50
            }
            PlayStyle.TRAPPER -> {
                val forks = copy.getAttackedEnemyPieces(info.toRow, info.toCol)
                    .count { ChessBoard.pieceValue(it.third) >= 3 || it.third.lowercaseChar() == 'k' }
                score += forks * 45
                if (info.givesCheck) score += 35
                if (enemyBackHalf) score += 20
            }
            PlayStyle.TRADER -> {
                if (info.capturedPiece != '.') {
                    score += 80 + ChessBoard.pieceValue(info.capturedPiece) * 12
                }
            }
            PlayStyle.DEFAULT -> Unit
        }
        return score
    }

    fun badgeForCpLoss(cpLoss: Int, wasOnlyBestSwing: Boolean): MoveBadge {
        return when {
            wasOnlyBestSwing && cpLoss <= 10 -> MoveBadge.BRILLIANT
            cpLoss <= 10 -> MoveBadge.BEST
            cpLoss <= 30 -> MoveBadge.GREAT
            cpLoss <= 65 -> MoveBadge.GOOD
            cpLoss <= 120 -> MoveBadge.INACCURACY
            cpLoss <= 230 -> MoveBadge.MISTAKE
            else -> MoveBadge.BLUNDER
        }
    }
}
