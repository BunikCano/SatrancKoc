package com.satranckoc.app

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.RectF
import kotlin.math.abs

/**
 * Tek bir ekran görüntüsü karesinde (Bitmap) 8x8 satranç tahtasının
 * açık–koyu kare geçişlerini tarayıp dış çerçevesini otomatik bulur.
 */
object BoardAutoDetector {

    fun detectBoard(bitmap: Bitmap): RectF? {
        val w = bitmap.width
        val h = bitmap.height
        if (w < 200 || h < 200) return null

        val rowStep = 6
        val colStep = 6
        val matchingRows = mutableListOf<Int>()
        val leftEdges = mutableListOf<Int>()
        val rightEdges = mutableListOf<Int>()

        for (y in (h * 0.10f).toInt() until (h * 0.90f).toInt() step rowStep) {
            val transitions = mutableListOf<Int>()
            var prevLum = luminance(bitmap.getPixel(0, y))

            var x = colStep
            while (x < w) {
                val lum = luminance(bitmap.getPixel(x, y))
                if (abs(lum - prevLum) > 22) {
                    if (transitions.isEmpty() || (x - transitions.last()) > w / 20) {
                        transitions.add(x)
                    }
                    prevLum = lum
                }
                x += colStep
            }

            // Satranç tahtası satırında genelde ~7 düzenli kare geçişi bulunur
            if (transitions.size in 5..12) {
                val first = transitions.first()
                val last = transitions.last()
                val span = last - first
                if (span > w * 0.50f) {
                    matchingRows.add(y)
                    leftEdges.add(first)
                    rightEdges.add(last)
                }
            }
        }

        if (matchingRows.size < 10) return null

        // En uzun kesintisiz tahta satır bloğunu seç
        var bestStartIdx = 0
        var bestEndIdx = 0
        var curStartIdx = 0
        for (i in 1 until matchingRows.size) {
            if (matchingRows[i] - matchingRows[i - 1] > rowStep * 4) {
                if (i - 1 - curStartIdx > bestEndIdx - bestStartIdx) {
                    bestStartIdx = curStartIdx
                    bestEndIdx = i - 1
                }
                curStartIdx = i
            }
        }
        if (matchingRows.lastIndex - curStartIdx > bestEndIdx - bestStartIdx) {
            bestStartIdx = curStartIdx
            bestEndIdx = matchingRows.lastIndex
        }

        val top = matchingRows[bestStartIdx].toFloat()
        val bottom = matchingRows[bestEndIdx].toFloat()
        val height = bottom - top
        if (height < w * 0.45f || height > w * 1.25f) return null

        val estLeft = leftEdges.subList(bestStartIdx, bestEndIdx + 1).sorted()
            .let { it[it.size / 2] }.toFloat()
        val estRight = rightEdges.subList(bestStartIdx, bestEndIdx + 1).sorted()
            .let { it[it.size / 2] }.toFloat()

        // 7 iç çizgi genelde 6 iç kare aralığı + 2 kenar karesi oluşturur -> tam kare boyutu yakala
        val boardSize = (height.coerceAtLeast((estRight - estLeft) * 1.15f))
            .coerceAtMost(w.toFloat())
        val left = ((w - boardSize) / 2f).coerceAtLeast(0f)
        return RectF(left, top, left + boardSize, top + boardSize)
    }

    private fun luminance(pixel: Int): Int {
        val r = Color.red(pixel)
        val g = Color.green(pixel)
        val b = Color.blue(pixel)
        return (r * 299 + g * 587 + b * 114) / 1000
    }
}
