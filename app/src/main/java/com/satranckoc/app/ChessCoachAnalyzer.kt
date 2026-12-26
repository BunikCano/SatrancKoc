package com.satranckoc.app

import kotlin.math.abs

enum class MoveGrade(val label: String, val colorHex: Int) {
    BRILLIANT("Harika Hamle (!!)", 0xFF00E5FF.toInt()),
    BEST("En İyi Hamle", 0xFF66BB6A.toInt()),
    GOOD("İyi", 0xFF9CCC65.toInt()),
    MISTAKE("Hata (?)", 0xFFFFB74D.toInt()),
    BLUNDER("Büyük Hata (??)", 0xFFEF5350.toInt())
}

data class CoachFeedback(
    val grade: MoveGrade?,
    val gradeDetail: String,
    val strategicReason: String,
    val threatMessage: String?,
    val threatFromSq: String?,
    val threatToSq: String?
)

class ChessCoachAnalyzer {

    /**
     * Önceki konumun en iyi puanı ile hamle sonrası puan farkına (centipawn loss)
     * göre yapılan hamleyi sınıflandırır.
     */
    fun classifyMove(bestCpBefore: Int?, currentBestOpponentCp: Int?, moveWasBest: Boolean): Pair<MoveGrade, String> {
        if (bestCpBefore == null || currentBestOpponentCp == null) {
            return MoveGrade.GOOD to "Hamle değerlendiriliyor."
        }
        // Hamle sonrası motorun bulduğu puan rakip perspektifindedir; işaretini çevir.
        val playedCp = -currentBestOpponentCp
        val cpLoss = (bestCpBefore - playedCp).coerceAtLeast(0)

        return when {
            moveWasBest && playedCp >= 200 && bestCpBefore < 150 ->
                MoveGrade.BRILLIANT to "Konumu belirgin üstünlüğe çeviren güçlü taktik hamle!"
            cpLoss <= 15 ->
                MoveGrade.BEST to "Motorun önerdiği en güçlü hamle (−${cpLoss} sp)."
            cpLoss <= 55 ->
                MoveGrade.GOOD to "Sağlam ve oynanabilir hamle (−${cpLoss} sp)."
            cpLoss <= 180 ->
                MoveGrade.MISTAKE to "Daha iyi bir fırsat kaçtı (−${cpLoss} sp)."
            else ->
                MoveGrade.BLUNDER to "Ciddi kayıp veya taktik açık oluştu (−${cpLoss} sp)."
        }
    }

    /**
     * Önerilen hamlenin stratejik / taktik sebebini 1-2 cümlelik Türkçe açıklama olarak üretir.
     */
    fun explainMove(board: ChessBoard, line: PvLine): String {
        val uci = line.moveUci
        if (uci.length < 4) return "Konumsal geliştirme hamlesi."

        val copy = board.copy()
        val info = copy.applyUciMove(uci) ?: return "Bu hamle konumu dengede tutuyor."
        val pieceName = ChessBoard.pieceNameTr(info.movedPiece)
        val toSq = uci.substring(2, 4)
        val reasons = mutableListOf<String>()

        if (line.scoreMate != null && line.scoreMate > 0) {
            reasons.add("${line.scoreMate} hamlede mat ağı kuruyor")
        } else if (info.givesCheck) {
            reasons.add("şah çekerek rakibi savunmaya zorluyor")
        }

        if (info.capturedPiece != '.') {
            val capturedName = ChessBoard.pieceNameTr(info.capturedPiece)
            val diff = ChessBoard.pieceValue(info.capturedPiece) - ChessBoard.pieceValue(info.movedPiece)
            if (diff > 0) {
                reasons.add("daha değerli $capturedName kazanarak materyal üstünlüğü sağlıyor")
            } else {
                reasons.add("$toSq karesindeki $capturedName taşını alıyor")
            }
        }

        if (info.isCastling) {
            reasons.add("rok atarak şah güvenliğini artırıyor ve kaleyi oyuna sokuyor")
        }

        // Çatal (Fork) tespiti
        val attackedTargets = copy.getAttackedEnemyPieces(info.toRow, info.toCol)
            .filter { ChessBoard.pieceValue(it.third) >= 5 || it.third.lowercaseChar() == 'k' }
        if (attackedTargets.size >= 2) {
            val names = attackedTargets.take(2).joinToString(" ve ") { ChessBoard.pieceNameTr(it.third) }
            reasons.add("$names taşlarına çatal atıyor")
        }

        // Merkez kontrolü
        val centerSquares = setOf("e4", "d4", "e5", "d5")
        if (toSq in centerSquares) {
            reasons.add("merkez kontrolünü güçlendiriyor")
        }

        // Gelişim üstünlüğü
        val isWhite = ChessBoard.isWhite(info.movedPiece)
        val homeRow = if (isWhite) 7 else 0
        if (info.fromRow == homeRow && info.movedPiece.lowercaseChar() in listOf('n', 'b')) {
            reasons.add("taş gelişimini hızlandırıyor")
        }

        // Açmaz (Pin) basit kontrolü: hareket eden uzun menzilli taş rakip Şah/Vezir ile aynı hizadaysa
        if (info.movedPiece.lowercaseChar() in listOf('b', 'r', 'q')) {
            val enemyKing = copy.findKing(!isWhite)
            if (enemyKing != null && isAligned(info.toRow, info.toCol, enemyKing.first, enemyKing.second)) {
                val piecesBetween = countPiecesBetween(copy, info.toRow, info.toCol, enemyKing.first, enemyKing.second)
                if (piecesBetween == 1) {
                    reasons.add("rakip Şah hizasında açmaz baskısı oluşturuyor")
                }
            }
        }

        return if (reasons.isEmpty()) {
            "$pieceName ile $toSq karesine yerleşerek konumu iyileştiriyor."
        } else {
            val joined = reasons.take(2).joinToString(" ve ")
            "$pieceName $toSq: $joined."
        }
    }

    /**
     * Güncel konumda rakibin bir sonraki hamlede oluşturacağı en ciddi tehdidi tespit eder.
     */
    fun detectOpponentThreat(board: ChessBoard, opponentTopLine: PvLine?): Triple<String?, String?, String?> {
        if (opponentTopLine == null || opponentTopLine.moveUci.length < 4) {
            return findHangingPieceWarning(board)
        }

        val uci = opponentTopLine.moveUci
        val fromSq = uci.substring(0, 2)
        val toSq = uci.substring(2, 4)

        val sim = board.copy()
        val info = sim.applyUciMove(uci) ?: return findHangingPieceWarning(board)
        val pieceName = ChessBoard.pieceNameTr(info.movedPiece)

        // Mat tehdidi
        if (opponentTopLine.scoreMate != null && opponentTopLine.scoreMate > 0) {
            return Triple(
                "Dikkat: Rakip $pieceName ile $toSq karesine gelip ${opponentTopLine.scoreMate} hamlede mat tehdit ediyor!",
                fromSq,
                toSq
            )
        }

        // Çatal tehdidi
        val forks = sim.getAttackedEnemyPieces(info.toRow, info.toCol)
            .filter { ChessBoard.pieceValue(it.third) >= 5 || it.third.lowercaseChar() == 'k' }
        if (forks.size >= 2) {
            val names = forks.take(2).joinToString(" ve ") { ChessBoard.pieceNameTr(it.third) }
            return Triple(
                "Dikkat: Rakip $pieceName $toSq karesine gelerek $names çatalı tehdit ediyor!",
                fromSq,
                toSq
            )
        }

        // Korunmayan taş tehdidi
        if (info.capturedPiece != '.') {
            val capturedName = ChessBoard.pieceNameTr(info.capturedPiece)
            val defenders = board.getAttackersOf(info.toRow, info.toCol, ChessBoard.isWhite(info.capturedPiece))
            if (defenders.isEmpty()) {
                return Triple(
                    "Dikkat: $toSq karesindeki $capturedName savunmasız kaldı, rakip $pieceName ile alabilir.",
                    fromSq,
                    toSq
                )
            }
            if (ChessBoard.pieceValue(info.capturedPiece) > ChessBoard.pieceValue(info.movedPiece)) {
                return Triple(
                    "Dikkat: Rakip $pieceName ile $toSq karesindeki $capturedName taşını hedefliyor.",
                    fromSq,
                    toSq
                )
            }
        }

        return findHangingPieceWarning(board)
    }

    private fun findHangingPieceWarning(board: ChessBoard): Triple<String?, String?, String?> {
        val defendingWhite = board.sideToMove == 'w'
        val attackingWhite = !defendingWhite
        var worstValue = 0
        var bestMsg: String? = null
        var worstFrom: String? = null
        var worstTo: String? = null

        for (r in 0..7) {
            for (c in 0..7) {
                val p = board.get(r, c)
                if (p == '.' || ChessBoard.isWhite(p) != defendingWhite || p.lowercaseChar() == 'k') continue
                val attackers = board.getAttackersOf(r, c, attackingWhite)
                val defenders = board.getAttackersOf(r, c, defendingWhite)
                if (attackers.isNotEmpty() && defenders.isEmpty()) {
                    val v = ChessBoard.pieceValue(p)
                    if (v > worstValue) {
                        worstValue = v
                        val sq = ChessBoard.coordsToSquare(r, c)
                        val atkSq = ChessBoard.coordsToSquare(attackers[0].first, attackers[0].second)
                        bestMsg = "Dikkat: $sq karesindeki ${ChessBoard.pieceNameTr(p)} savunmasız kaldı."
                        worstFrom = atkSq
                        worstTo = sq
                    }
                }
            }
        }
        return Triple(bestMsg, worstFrom, worstTo)
    }

    private fun isAligned(r1: Int, c1: Int, r2: Int, c2: Int): Boolean {
        return r1 == r2 || c1 == c2 || abs(r1 - r2) == abs(c1 - c2)
    }

    private fun countPiecesBetween(board: ChessBoard, r1: Int, c1: Int, r2: Int, c2: Int): Int {
        val sr = (r2 - r1).coerceIn(-1, 1)
        val sc = (c2 - c1).coerceIn(-1, 1)
        var r = r1 + sr
        var c = c1 + sc
        var count = 0
        while (r != r2 || c != c2) {
            if (board.get(r, c) != '.') count++
            r += sr
            c += sc
        }
        return count
    }
}
