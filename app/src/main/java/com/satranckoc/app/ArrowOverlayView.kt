package com.satranckoc.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

data class OverlayArrow(
    val fromSq: String,
    val toSq: String,
    val color: Int,
    val strokeRatio: Float = 0.14f
)

data class SquareBadge(
    val square: String,
    val badge: MoveBadge
)

class ArrowOverlayView(context: Context) : View(context) {

    var boardBounds: RectF = RectF()
        set(value) {
            field = value
            invalidate()
        }

    var flipped: Boolean = false
        set(value) {
            field = value
            invalidate()
        }

    var arrows: List<OverlayArrow> = emptyList()
        set(value) {
            field = value
            invalidate()
        }

    var badges: List<SquareBadge> = emptyList()
        set(value) {
            field = value
            invalidate()
        }

    var evalCp: Int = 0
        set(value) {
            field = value
            invalidate()
        }

    var evalLabel: String = "0.0"
        set(value) {
            field = value
            invalidate()
        }

    var showEvalBar: Boolean = true
    var showBoardOutline: Boolean = false

    private val arrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val headPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val outlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 5f
        color = Color.parseColor("#EE00E676")
    }
    private val cornerDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#FF00E676")
    }
    private val badgeBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val badgeBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.WHITE
        strokeWidth = 3f
    }
    private val badgeTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }
    private val evalBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#D81E293B") }
    private val evalWhitePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#F1F5F9") }
    private val evalPillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#E60F172A") }
    private val evalTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        textSize = 24f
        isFakeBoldText = true
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (boardBounds.isEmpty) return

        val sqW = boardBounds.width() / 8f
        val sqH = boardBounds.height() / 8f
        if (sqW <= 0f || sqH <= 0f) return

        // Kalibrasyon ızgarası + 4 köşe noktası
        if (showBoardOutline) {
            outlinePaint.strokeWidth = 5f
            canvas.drawRect(boardBounds, outlinePaint)
            outlinePaint.strokeWidth = 2f
            for (i in 1..7) {
                val x = boardBounds.left + i * sqW
                val y = boardBounds.top + i * sqH
                canvas.drawLine(x, boardBounds.top, x, boardBounds.bottom, outlinePaint)
                canvas.drawLine(boardBounds.left, y, boardBounds.right, y, outlinePaint)
            }
            val dotR = 11f
            canvas.drawCircle(boardBounds.left, boardBounds.top, dotR, cornerDotPaint)
            canvas.drawCircle(boardBounds.right, boardBounds.top, dotR, cornerDotPaint)
            canvas.drawCircle(boardBounds.left, boardBounds.bottom, dotR, cornerDotPaint)
            canvas.drawCircle(boardBounds.right, boardBounds.bottom, dotR, cornerDotPaint)
        }

        // Eval Bar (tahtanın sol kenarına yapışık, ekran dışına taşmayan etiketli)
        if (showEvalBar) {
            val barW = 12f
            val left = (boardBounds.left + 4f).coerceAtLeast(6f)
            val rect = RectF(left, boardBounds.top, left + barW, boardBounds.bottom)
            canvas.drawRoundRect(rect, 6f, 6f, evalBgPaint)
            val clamped = evalCp.coerceIn(-800, 800)
            val whiteRatio = ((clamped + 800f) / 1600f).coerceIn(0.05f, 0.95f)
            val whiteHeight = rect.height() * whiteRatio
            val whiteRect = RectF(rect.left, rect.bottom - whiteHeight, rect.right, rect.bottom)
            canvas.drawRoundRect(whiteRect, 6f, 6f, evalWhitePaint)

            val textW = evalTextPaint.measureText(evalLabel)
            val pillLeft = (left + barW + 6f).coerceAtLeast(24f)
            val pillTop = (rect.top - 36f).coerceAtLeast(20f)
            val pillRect = RectF(pillLeft, pillTop, pillLeft + textW + 20f, pillTop + 34f)
            canvas.drawRoundRect(pillRect, 10f, 10f, evalPillPaint)
            val fm = evalTextPaint.fontMetrics
            val baseline = pillRect.centerY() - (fm.ascent + fm.descent) / 2f
            canvas.drawText(evalLabel, pillRect.centerX(), baseline, evalTextPaint)
        }

        // Oklar
        for (arrow in arrows) {
            val f = ChessBoard.squareToCoords(arrow.fromSq) ?: continue
            val t = ChessBoard.squareToCoords(arrow.toSq) ?: continue
            val fx = boardBounds.left + ((if (flipped) 7 - f.second else f.second) + 0.5f) * sqW
            val fy = boardBounds.top + ((if (flipped) 7 - f.first else f.first) + 0.5f) * sqH
            val tx = boardBounds.left + ((if (flipped) 7 - t.second else t.second) + 0.5f) * sqW
            val ty = boardBounds.top + ((if (flipped) 7 - t.first else t.first) + 0.5f) * sqH
            drawArrow(canvas, fx, fy, tx, ty, arrow.color, sqW * arrow.strokeRatio)
        }

        // Taşların sağ üstündeki renkli rozetler
        for (sb in badges) {
            val c = ChessBoard.squareToCoords(sb.square) ?: continue
            val col = if (flipped) 7 - c.second else c.second
            val row = if (flipped) 7 - c.first else c.first
            val radius = (sqW * 0.24f).coerceIn(14f, 34f)
            val cx = boardBounds.left + (col + 0.86f) * sqW
            val cy = boardBounds.top + (row + 0.16f) * sqH

            badgeBgPaint.color = sb.badge.colorHex
            canvas.drawCircle(cx, cy, radius, badgeBgPaint)
            canvas.drawCircle(cx, cy, radius, badgeBorderPaint)

            badgeTextPaint.textSize = radius * 1.1f
            val fm = badgeTextPaint.fontMetrics
            val baseline = cy - (fm.ascent + fm.descent) / 2f
            canvas.drawText(sb.badge.symbol, cx, baseline, badgeTextPaint)
        }
    }

    private fun drawArrow(
        canvas: Canvas,
        fx: Float,
        fy: Float,
        tx: Float,
        ty: Float,
        color: Int,
        strokeWidth: Float
    ) {
        val angle = atan2((ty - fy).toDouble(), (tx - fx).toDouble())
        val headLen = strokeWidth * 2.4f
        val endX = (tx - headLen * 0.65f * cos(angle)).toFloat()
        val endY = (ty - headLen * 0.65f * sin(angle)).toFloat()

        arrowPaint.color = color
        arrowPaint.strokeWidth = strokeWidth
        canvas.drawLine(fx, fy, endX, endY, arrowPaint)

        val path = Path().apply {
            moveTo(tx, ty)
            lineTo(
                (tx - headLen * cos(angle - Math.PI / 6)).toFloat(),
                (ty - headLen * sin(angle - Math.PI / 6)).toFloat()
            )
            lineTo(
                (tx - headLen * cos(angle + Math.PI / 6)).toFloat(),
                (ty - headLen * sin(angle + Math.PI / 6)).toFloat()
            )
            close()
        }
        headPaint.color = color
        canvas.drawPath(path, headPaint)
    }
}
