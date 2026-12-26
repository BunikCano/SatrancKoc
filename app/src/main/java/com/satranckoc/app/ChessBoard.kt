package com.satranckoc.app

import kotlin.math.abs

data class MoveInfo(
    val uci: String,
    val fromRow: Int,
    val fromCol: Int,
    val toRow: Int,
    val toCol: Int,
    val movedPiece: Char,
    val capturedPiece: Char,
    val promotion: Char?,
    val isCastling: Boolean,
    val isEnPassant: Boolean,
    val givesCheck: Boolean
)

class ChessBoard(
    private val grid: Array<CharArray> = Array(8) { CharArray(8) { '.' } },
    var sideToMove: Char = 'w',
    var castling: String = "KQkq",
    var enPassant: String = "-",
    var halfMoveClock: Int = 0,
    var fullMoveNumber: Int = 1
) {
    companion object {
        const val START_FEN = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"

        fun fromFen(fen: String): ChessBoard {
            val parts = fen.trim().split(Regex("\\s+"))
            val grid = Array(8) { CharArray(8) { '.' } }
            val ranks = parts[0].split("/")
            for (r in 0 until 8) {
                var c = 0
                for (ch in ranks[r]) {
                    if (ch.isDigit()) {
                        c += ch.digitToInt()
                    } else if (c < 8) {
                        grid[r][c] = ch
                        c++
                    }
                }
            }
            val side = parts.getOrNull(1)?.firstOrNull() ?: 'w'
            val castle = parts.getOrNull(2) ?: "-"
            val ep = parts.getOrNull(3) ?: "-"
            val half = parts.getOrNull(4)?.toIntOrNull() ?: 0
            val full = parts.getOrNull(5)?.toIntOrNull() ?: 1
            return ChessBoard(grid, side, castle, ep, half, full)
        }

        fun squareToCoords(sq: String): Pair<Int, Int>? {
            if (sq.length != 2) return null
            val col = sq[0] - 'a'
            val row = 8 - (sq[1] - '0')
            return if (row in 0..7 && col in 0..7) row to col else null
        }

        fun coordsToSquare(row: Int, col: Int): String {
            return "${'a' + col}${8 - row}"
        }

        fun pieceValue(piece: Char): Int = when (piece.lowercaseChar()) {
            'p' -> 1
            'n' -> 3
            'b' -> 3
            'r' -> 5
            'q' -> 9
            'k' -> 100
            else -> 0
        }

        fun pieceNameTr(piece: Char): String = when (piece.lowercaseChar()) {
            'p' -> "Piyon"
            'n' -> "At"
            'b' -> "Fil"
            'r' -> "Kale"
            'q' -> "Vezir"
            'k' -> "Şah"
            else -> "Taş"
        }

        fun isWhite(piece: Char): Boolean = piece in 'A'..'Z'
        fun isBlack(piece: Char): Boolean = piece in 'a'..'z'
    }

    fun get(row: Int, col: Int): Char = grid[row][col]

    fun set(row: Int, col: Int, piece: Char) {
        grid[row][col] = piece
    }

    fun copy(): ChessBoard {
        val newGrid = Array(8) { r -> grid[r].clone() }
        return ChessBoard(newGrid, sideToMove, castling, enPassant, halfMoveClock, fullMoveNumber)
    }

    fun toFen(): String {
        val sb = StringBuilder()
        for (r in 0 until 8) {
            var empty = 0
            for (c in 0 until 8) {
                val p = grid[r][c]
                if (p == '.') {
                    empty++
                } else {
                    if (empty > 0) {
                        sb.append(empty)
                        empty = 0
                    }
                    sb.append(p)
                }
            }
            if (empty > 0) sb.append(empty)
            if (r < 7) sb.append('/')
        }
        sb.append(" $sideToMove $castling $enPassant $halfMoveClock $fullMoveNumber")
        return sb.toString()
    }

    fun isOwnPiece(row: Int, col: Int): Boolean {
        val p = grid[row][col]
        if (p == '.') return false
        return if (sideToMove == 'w') isWhite(p) else isBlack(p)
    }

    fun applyUciMove(uci: String): MoveInfo? {
        if (uci.length < 4) return null
        val from = squareToCoords(uci.substring(0, 2)) ?: return null
        val to = squareToCoords(uci.substring(2, 4)) ?: return null
        val (fr, fc) = from
        val (tr, tc) = to
        val piece = grid[fr][fc]
        if (piece == '.') return null

        val whiteMove = isWhite(piece)
        val promoChar = if (uci.length >= 5) uci[4].lowercaseChar() else null
        var captured = grid[tr][tc]
        var isEp = false
        var isCastle = false

        // En passant yakalama
        if (piece.lowercaseChar() == 'p' && tc != fc && captured == '.') {
            val epRow = if (whiteMove) tr + 1 else tr - 1
            if (epRow in 0..7) {
                captured = grid[epRow][tc]
                grid[epRow][tc] = '.'
                isEp = true
            }
        }

        // Taşı taşıma
        grid[fr][fc] = '.'
        val finalPiece = if (promoChar != null) {
            if (whiteMove) promoChar.uppercaseChar() else promoChar
        } else {
            piece
        }
        grid[tr][tc] = finalPiece

        // Rok kale hareketi
        if (piece.lowercaseChar() == 'k' && abs(tc - fc) == 2) {
            isCastle = true
            if (tc == 6) {
                grid[tr][5] = grid[tr][7]
                grid[tr][7] = '.'
            } else if (tc == 2) {
                grid[tr][3] = grid[tr][0]
                grid[tr][0] = '.'
            }
        }

        // Rok haklarını güncelle
        val updatedCastling = StringBuilder(castling)
        fun removeCastle(c: Char) {
            val idx = updatedCastling.indexOf(c)
            if (idx >= 0) updatedCastling.deleteCharAt(idx)
        }
        if (piece == 'K') { removeCastle('K'); removeCastle('Q') }
        if (piece == 'k') { removeCastle('k'); removeCastle('q') }
        if (fr == 7 && fc == 7 || tr == 7 && tc == 7) removeCastle('K')
        if (fr == 7 && fc == 0 || tr == 7 && tc == 0) removeCastle('Q')
        if (fr == 0 && fc == 7 || tr == 0 && tc == 7) removeCastle('k')
        if (fr == 0 && fc == 0 || tr == 0 && tc == 0) removeCastle('q')
        castling = if (updatedCastling.isEmpty()) "-" else updatedCastling.toString()

        // En passant karesi
        enPassant = if (piece.lowercaseChar() == 'p' && abs(tr - fr) == 2) {
            coordsToSquare((fr + tr) / 2, fc)
        } else {
            "-"
        }

        halfMoveClock = if (piece.lowercaseChar() == 'p' || captured != '.') 0 else halfMoveClock + 1
        if (!whiteMove) fullMoveNumber++
        sideToMove = if (whiteMove) 'b' else 'w'

        val givesCheck = isInCheck(sideToMove == 'w')
        return MoveInfo(
            uci = uci,
            fromRow = fr,
            fromCol = fc,
            toRow = tr,
            toCol = tc,
            movedPiece = piece,
            capturedPiece = captured,
            promotion = promoChar,
            isCastling = isCastle,
            isEnPassant = isEp,
            givesCheck = givesCheck
        )
    }

    fun canMovePseudoLegal(fr: Int, fc: Int, tr: Int, tc: Int): Boolean {
        if (fr == tr && fc == tc) return false
        val piece = grid[fr][fc]
        if (piece == '.') return false
        val white = isWhite(piece)
        val target = grid[tr][tc]
        if (target != '.' && isWhite(target) == white) return false

        val dr = tr - fr
        val dc = tc - fc
        return when (piece.lowercaseChar()) {
            'p' -> {
                val dir = if (white) -1 else 1
                val startRow = if (white) 6 else 1
                if (dc == 0 && dr == dir && target == '.') true
                else if (dc == 0 && dr == 2 * dir && fr == startRow && target == '.' && grid[fr + dir][fc] == '.') true
                else if (abs(dc) == 1 && dr == dir && (target != '.' || coordsToSquare(tr, tc) == enPassant)) true
                else false
            }
            'n' -> (abs(dr) == 2 && abs(dc) == 1) || (abs(dr) == 1 && abs(dc) == 2)
            'b' -> abs(dr) == abs(dc) && isPathClear(fr, fc, tr, tc)
            'r' -> (dr == 0 || dc == 0) && isPathClear(fr, fc, tr, tc)
            'q' -> (dr == 0 || dc == 0 || abs(dr) == abs(dc)) && isPathClear(fr, fc, tr, tc)
            'k' -> {
                if (abs(dr) <= 1 && abs(dc) <= 1) true
                else if (dr == 0 && abs(dc) == 2) {
                    val backRow = if (white) 7 else 0
                    if (fr != backRow || fc != 4 || isInCheck(white)) return false
                    if (tc == 6) {
                        val right = if (white) 'K' else 'k'
                        castling.contains(right) &&
                            grid[backRow][5] == '.' &&
                            grid[backRow][6] == '.' &&
                            !isSquareAttacked(backRow, 5, !white) &&
                            !isSquareAttacked(backRow, 6, !white)
                    } else if (tc == 2) {
                        val right = if (white) 'Q' else 'q'
                        castling.contains(right) &&
                            grid[backRow][3] == '.' &&
                            grid[backRow][2] == '.' &&
                            grid[backRow][1] == '.' &&
                            !isSquareAttacked(backRow, 3, !white) &&
                            !isSquareAttacked(backRow, 2, !white)
                    } else false
                } else false
            }
            else -> false
        }
    }

    fun tryMakeLegalMove(fr: Int, fc: Int, tr: Int, tc: Int): MoveInfo? {
        if (!isOwnPiece(fr, fc)) return null
        if (!canMovePseudoLegal(fr, fc, tr, tc)) return null

        val testBoard = copy()
        val piece = testBoard.get(fr, fc)
        val promo = if (piece.lowercaseChar() == 'p' && (tr == 0 || tr == 7)) "q" else ""
        val uci = coordsToSquare(fr, fc) + coordsToSquare(tr, tc) + promo
        val moverWhite = sideToMove == 'w'
        val info = testBoard.applyUciMove(uci) ?: return null
        if (testBoard.isInCheck(moverWhite)) return null

        return applyUciMove(uci) ?: info
    }

    private fun isPathClear(fr: Int, fc: Int, tr: Int, tc: Int): Boolean {
        val sr = (tr - fr).coerceIn(-1, 1)
        val sc = (tc - fc).coerceIn(-1, 1)
        var r = fr + sr
        var c = fc + sc
        while (r != tr || c != tc) {
            if (grid[r][c] != '.') return false
            r += sr
            c += sc
        }
        return true
    }

    fun findKing(white: Boolean): Pair<Int, Int>? {
        val k = if (white) 'K' else 'k'
        for (r in 0..7) {
            for (c in 0..7) {
                if (grid[r][c] == k) return r to c
            }
        }
        return null
    }

    fun isInCheck(white: Boolean): Boolean {
        val king = findKing(white) ?: return false
        return isSquareAttacked(king.first, king.second, !white)
    }

    fun isSquareAttacked(row: Int, col: Int, byWhite: Boolean): Boolean {
        return getAttackersOf(row, col, byWhite).isNotEmpty()
    }

    fun getAttackersOf(row: Int, col: Int, byWhite: Boolean): List<Pair<Int, Int>> {
        val attackers = mutableListOf<Pair<Int, Int>>()
        for (r in 0..7) {
            for (c in 0..7) {
                val p = grid[r][c]
                if (p == '.' || isWhite(p) != byWhite) continue
                if (attacksSquare(r, c, row, col, p)) {
                    attackers.add(r to c)
                }
            }
        }
        return attackers
    }

    private fun attacksSquare(fr: Int, fc: Int, tr: Int, tc: Int, p: Char): Boolean {
        if (fr == tr && fc == tc) return false
        val dr = tr - fr
        val dc = tc - fc
        return when (p.lowercaseChar()) {
            'p' -> {
                val dir = if (isWhite(p)) -1 else 1
                dr == dir && abs(dc) == 1
            }
            'n' -> (abs(dr) == 2 && abs(dc) == 1) || (abs(dr) == 1 && abs(dc) == 2)
            'b' -> abs(dr) == abs(dc) && isPathClear(fr, fc, tr, tc)
            'r' -> (dr == 0 || dc == 0) && isPathClear(fr, fc, tr, tc)
            'q' -> (dr == 0 || dc == 0 || abs(dr) == abs(dc)) && isPathClear(fr, fc, tr, tc)
            'k' -> abs(dr) <= 1 && abs(dc) <= 1
            else -> false
        }
    }

    fun getAttackedEnemyPieces(row: Int, col: Int): List<Triple<Int, Int, Char>> {
        val p = grid[row][col]
        if (p == '.') return emptyList()
        val attackerWhite = isWhite(p)
        val targets = mutableListOf<Triple<Int, Int, Char>>()
        for (r in 0..7) {
            for (c in 0..7) {
                val t = grid[r][c]
                if (t == '.' || isWhite(t) == attackerWhite) continue
                if (attacksSquare(row, col, r, c, p)) {
                    targets.add(Triple(r, c, t))
                }
            }
        }
        return targets
    }
}
