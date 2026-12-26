package com.satranckoc.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.view.MotionEvent
import android.view.View
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

data class BoardArrow(
    val fromSq: String,
    val toSq: String,
    val color: Int,
    val strokeRatio: Float = 0.14f
)

class FloatingBoardView(context: Context) : View(context) {

    var board: ChessBoard = ChessBoard.fromFen(ChessBoard.START_FEN)
        set(value) {
            field = value
            invalidate()
        }

    var flipped: Boolean = false
        set(value) {
            field = value
            invalidate()
        }

    var selectedSquare: Pair<Int, Int>? = null
    var lastMoveFrom: Pair<Int, Int>? = null
    var lastMoveTo: Pair<Int, Int>? = null
    var arrows: List<BoardArrow> = emptyList()
        set(value) {
            field = value
            invalidate()
        }

    var onSquareTapped: ((row: Int, col: Int) -> Unit)? = null

    private val lightSquarePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#D8E2DC") }
    private val darkSquarePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#5C7B6E") }
    private val highlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#99FFEB3B") }
    private val selectedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#AA00E676") }

    private val piecePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
    }
    private val pieceShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        style = Paint.Style.STROKE
    }
    private val coordPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#CC1B2420")
    }
    private val arrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val arrowHeadPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val size = min(MeasureSpec.getSize(widthMeasureSpec), MeasureSpec.getSize(heightMeasureSpec))
        setMeasuredDimension(size, size)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val sqSize = width / 8f
        if (sqSize <= 0f) return

        // Kareleri çiz
        for (dr in 0..7) {
            for (dc in 0..7) {
                val br = if (flipped) 7 - dr else dr
                val bc = if (flipped) 7 - dc else dc
                val left = dc * sqSize
                val top = dr * sqSize
                val isLight = (br + bc) % 2 == 0
                canvas.drawRect(left, top, left + sqSize, top + sqSize, if (isLight) lightSquarePaint else darkSquarePaint)

                val sqPair = br to bc
                if (sqPair == lastMoveFrom || sqPair == lastMoveTo) {
                    canvas.drawRect(left, top, left + sqSize, top + sqSize, highlightPaint)
                }
                if (sqPair == selectedSquare) {
                    canvas.drawRect(left, top, left + sqSize, top + sqSize, selectedPaint)
                }
            }
        }

        // Koordinat etiketleri
        coordPaint.textSize = sqSize * 0.2f
        for (i in 0..7) {
            val fileChar = if (flipped) ('h' - i) else ('a' + i)
            val rankChar = if (flipped) ('1' + i) else ('8' - i)
            canvas.drawText(fileChar.toString(), i * sqSize + sqSize * 0.08f, height - sqSize * 0.08f, coordPaint)
            canvas.drawText(rankChar.toString(), sqSize * 0.06f, i * sqSize + sqSize * 0.24f, coordPaint)
        }

        // Taşları çiz
        piecePaint.textSize = sqSize * 0.78f
        pieceShadowPaint.textSize = sqSize * 0.78f
        pieceShadowPaint.strokeWidth = sqSize * 0.06f
        val fontMetrics = piecePaint.fontMetrics
        val baselineOffset = -(fontMetrics.ascent + fontMetrics.descent) / 2f

        for (r in 0..7) {
            for (c in 0..7) {
                val piece = board.get(r, c)
                if (piece == '.') continue
                val glyph = pieceToUnicode(piece)
                val dr = if (flipped) 7 - r else r
                val dc = if (flipped) 7 - c else c
                val cx = dc * sqSize + sqSize / 2f
                val cy = dr * sqSize + sqSize / 2f + baselineOffset

                if (ChessBoard.isWhite(piece)) {
                    pieceShadowPaint.color = Color.parseColor("#CC111111")
                    piecePaint.color = Color.WHITE
                } else {
                    pieceShadowPaint.color = Color.parseColor("#AAFFFFFF")
                    piecePaint.color = Color.parseColor("#111318")
                }
                canvas.drawText(glyph, cx, cy, pieceShadowPaint)
                canvas.drawText(glyph, cx, cy, piecePaint)
            }
        }

        // Okları çiz (Öneriler + Kırmızı Tehdit)
        for (arrow in arrows) {
            val from = ChessBoard.squareToCoords(arrow.fromSq) ?: continue
            val to = ChessBoard.squareToCoords(arrow.toSq) ?: continue
            val fx = ((if (flipped) 7 - from.second else from.second) + 0.5f) * sqSize
            val fy = ((if (flipped) 7 - from.first else from.first) + 0.5f) * sqSize
            val tx = ((if (flipped) 7 - to.second else to.second) + 0.5f) * sqSize
            val ty = ((if (flipped) 7 - to.first else to.first) + 0.5f) * sqSize
            drawArrow(canvas, fx, fy, tx, ty, arrow.color, sqSize * arrow.strokeRatio)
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
        val headLen = strokeWidth * 2.6f
        val lineEndX = (tx - headLen * 0.7f * cos(angle)).toFloat()
        val lineEndY = (ty - headLen * 0.7f * sin(angle)).toFloat()

        arrowPaint.color = color
        arrowPaint.strokeWidth = strokeWidth
        canvas.drawLine(fx, fy, lineEndX, lineEndY, arrowPaint)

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
        arrowHeadPaint.color = color
        canvas.drawPath(path, arrowHeadPaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.action == MotionEvent.ACTION_UP) {
            val sqSize = width / 8f
            if (sqSize > 0f) {
                val dc = (event.x / sqSize).toInt().coerceIn(0, 7)
                val dr = (event.y / sqSize).toInt().coerceIn(0, 7)
                val br = if (flipped) 7 - dr else dr
                val bc = if (flipped) 7 - dc else dc
                onSquareTapped?.invoke(br, bc)
                performClick()
            }
            return true
        }
        return true
    }

    override fun performClick(): Boolean {
        return super.performClick()
    }

    private fun pieceToUnicode(piece: Char): String = when (piece) {
        'K' -> "♔"
        'Q' -> "♕"
        'R' -> "♖"
        'B' -> "♗"
        'N' -> "♘"
        'P' -> "♙"
        'k' -> "♚"
        'q' -> "♛"
        'r' -> "♜"
        'b' -> "♝"
        'n' -> "♞"
        'p' -> "♟"
        else -> ""
    }
}
