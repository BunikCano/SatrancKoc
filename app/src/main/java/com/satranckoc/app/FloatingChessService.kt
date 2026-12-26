package com.satranckoc.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

class FloatingChessService : Service() {

    companion object {
        const val ACTION_STOP = "com.satranckoc.app.ACTION_STOP"
        private const val CHANNEL_ID = "satranc_koc_overlay"
        private const val NOTIF_ID = 1001
    }

    private lateinit var windowManager: WindowManager
    private lateinit var engine: StockfishEngine
    private val coach = ChessCoachAnalyzer()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var analysisJob: Job? = null

    private var rootContainer: LinearLayout? = null
    private var bubbleView: TextView? = null
    private var expandedView: LinearLayout? = null
    private var boardView: FloatingBoardView? = null
    private var topLinesView: TextView? = null
    private var gradeBadgeView: TextView? = null
    private var coachTextView: TextView? = null
    private var threatTextView: TextView? = null
    private var layoutParams: WindowManager.LayoutParams? = null

    private var board = ChessBoard.fromFen(ChessBoard.START_FEN)
    private val historyStack = ArrayDeque<String>()
    private var previousBestCp: Int? = null
    private var previousTopMove: String? = null
    private var isMinimized = false
    private var alphaLevel = 0
    private val alphaLevels = floatArrayOf(0.92f, 0.72f, 0.50f)

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        engine = StockfishEngine(this)
        startForegroundWithNotification()
        createOverlayUi()

        scope.launch {
            val ok = engine.start()
            if (ok) {
                runAnalysis(playedMove = null)
            } else {
                coachTextView?.text = "Stockfish motoru başlatılamadı. APK'nın ARM64/ARMv7 ile derlendiğinden emin olun."
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        analysisJob?.cancel()
        scope.cancel()
        engine.close()
        rootContainer?.let {
            try {
                windowManager.removeView(it)
            } catch (_: Exception) {
            }
        }
        super.onDestroy()
    }

    private fun startForegroundWithNotification() {
        val mgr = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Satranç Koç Yüzen Tahta",
            NotificationManager.IMPORTANCE_LOW
        )
        mgr.createNotificationChannel(channel)

        val stopIntent = Intent(this, FloatingChessService::class.java).apply { action = ACTION_STOP }
        val stopPending = PendingIntent.getService(
            this, 0, stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .setContentTitle("Satranç Koç Aktif")
            .setContentText("Şeffaf analiz tahtası ekranın üzerinde çalışıyor.")
            .addAction(0, "Kapat", stopPending)
            .setOngoing(true)
            .build()

        startForeground(NOTIF_ID, notification)
    }

    private fun createOverlayUi() {
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 24
            y = 140
        }
        layoutParams = params

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        rootContainer = root

        // 1. Baloncuk Modu
        val bubble = TextView(this).apply {
            text = "♞"
            textSize = 26f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#E61E293B"))
                setStroke(dp(2), Color.parseColor("#4CAF50"))
            }
            visibility = View.GONE
            setOnClickListener { setMinimized(false) }
        }
        attachDragListener(bubble)
        bubbleView = bubble
        root.addView(bubble, LinearLayout.LayoutParams(dp(54), dp(54)))

        // 2. Genişletilmiş Mini Panel
        val panelWidth = dp(270)
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            alpha = alphaLevels[alphaLevel]
            background = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat()
                setColor(Color.parseColor("#F0141821"))
                setStroke(dp(1), Color.parseColor("#44FFFFFF"))
            }
            setPadding(dp(8), dp(6), dp(8), dp(8))
        }
        expandedView = panel

        // Üst Taşıma & Kontrol Çubuğu
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2), dp(2), dp(2), dp(6))
        }
        val title = TextView(this).apply {
            text = "Satranç Koç"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        }
        header.addView(title, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        header.addView(makeIconBtn("↩") { undoMove() })
        header.addView(makeIconBtn("⇅") {
            boardView?.flipped = !(boardView?.flipped ?: false)
        })
        header.addView(makeIconBtn("◐") {
            alphaLevel = (alphaLevel + 1) % alphaLevels.size
            expandedView?.alpha = alphaLevels[alphaLevel]
        })
        header.addView(makeIconBtn("⟲") { resetBoard() })
        header.addView(makeIconBtn("−") { setMinimized(true) })
        header.addView(makeIconBtn("✕") { stopSelf() })
        attachDragListener(header)
        panel.addView(header)

        // Mini Tahta
        val boardSize = panelWidth - dp(16)
        val bView = FloatingBoardView(this).apply {
            board = this@FloatingChessService.board
            onSquareTapped = { r, c -> handleSquareTap(r, c) }
        }
        boardView = bView
        panel.addView(bView, LinearLayout.LayoutParams(boardSize, boardSize))

        // MultiPV 3 Özet Satırı
        val topLines = TextView(this).apply {
            setTextColor(Color.parseColor("#E2E8F0"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            setPadding(dp(2), dp(6), dp(2), dp(2))
            text = "Analiz hazırlanıyor..."
        }
        topLinesView = topLines
        panel.addView(topLines)

        // Sınıflandırma Rozeti
        val gradeBadge = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setTextColor(Color.parseColor("#66BB6A"))
            setPadding(dp(2), dp(2), dp(2), dp(1))
            visibility = View.GONE
        }
        gradeBadgeView = gradeBadge
        panel.addView(gradeBadge)

        // Stratejik Açıklama
        val coachText = TextView(this).apply {
            setTextColor(Color.parseColor("#CBD5E1"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            setPadding(dp(2), dp(1), dp(2), dp(2))
            text = "Taşlara dokunarak hamleyi işaretleyin."
        }
        coachTextView = coachText
        panel.addView(coachText)

        // Tehdit Uyarısı
        val threatText = TextView(this).apply {
            setTextColor(Color.parseColor("#FF8A80"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            setPadding(dp(2), dp(1), dp(2), dp(1))
            visibility = View.GONE
        }
        threatTextView = threatText
        panel.addView(threatText)

        root.addView(panel, LinearLayout.LayoutParams(panelWidth, LinearLayout.LayoutParams.WRAP_CONTENT))
        windowManager.addView(root, params)
    }

    private fun makeIconBtn(label: String, onClick: () -> Unit): TextView {
        return TextView(this).apply {
            text = label
            setTextColor(Color.parseColor("#E2E8F0"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            gravity = Gravity.CENTER
            setPadding(dp(6), dp(2), dp(6), dp(2))
            setOnClickListener { onClick() }
        }
    }

    private fun attachDragListener(target: View) {
        var initialX = 0
        var initialY = 0
        var touchX = 0f
        var touchY = 0f
        var moved = false

        target.setOnTouchListener { v, event ->
            val lp = layoutParams ?: return@setOnTouchListener false
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = lp.x
                    initialY = lp.y
                    touchX = event.rawX
                    touchY = event.rawY
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - touchX).toInt()
                    val dy = (event.rawY - touchY).toInt()
                    if (abs(dx) > 6 || abs(dy) > 6) moved = true
                    lp.x = initialX + dx
                    lp.y = initialY + dy
                    windowManager.updateViewLayout(rootContainer, lp)
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) v.performClick()
                    true
                }
                else -> false
            }
        }
    }

    private fun setMinimized(minimize: Boolean) {
        isMinimized = minimize
        expandedView?.visibility = if (minimize) View.GONE else View.VISIBLE
        bubbleView?.visibility = if (minimize) View.VISIBLE else View.GONE
    }

    private fun handleSquareTap(row: Int, col: Int) {
        val bv = boardView ?: return
        val selected = bv.selectedSquare
        if (selected == null) {
            if (board.isOwnPiece(row, col)) {
                bv.selectedSquare = row to col
                bv.invalidate()
            }
            return
        }

        if (selected == (row to col)) {
            bv.selectedSquare = null
            bv.invalidate()
            return
        }

        if (board.isOwnPiece(row, col)) {
            bv.selectedSquare = row to col
            bv.invalidate()
            return
        }

        val prevFen = board.toFen()
        val moved = board.tryMakeLegalMove(selected.first, selected.second, row, col)
        if (moved != null) {
            historyStack.addLast(prevFen)
            bv.selectedSquare = null
            bv.lastMoveFrom = selected
            bv.lastMoveTo = row to col
            bv.board = board
            runAnalysis(playedMove = moved.uci)
        } else {
            bv.selectedSquare = null
            bv.invalidate()
        }
    }

    private fun undoMove() {
        val prev = historyStack.removeLastOrNull() ?: return
        board = ChessBoard.fromFen(prev)
        boardView?.apply {
            selectedSquare = null
            lastMoveFrom = null
            lastMoveTo = null
            this.board = this@FloatingChessService.board
        }
        previousBestCp = null
        previousTopMove = null
        runAnalysis(playedMove = null)
    }

    private fun resetBoard() {
        historyStack.clear()
        board = ChessBoard.fromFen(ChessBoard.START_FEN)
        boardView?.apply {
            selectedSquare = null
            lastMoveFrom = null
            lastMoveTo = null
            arrows = emptyList()
            this.board = this@FloatingChessService.board
        }
        previousBestCp = null
        previousTopMove = null
        runAnalysis(playedMove = null)
    }

    private fun runAnalysis(playedMove: String?) {
        analysisJob?.cancel()
        val currentFen = board.toFen()
        val snapshotBoard = board.copy()
        val prevBestCp = previousBestCp
        val prevBestMove = previousTopMove

        topLinesView?.text = "Stockfish düşünüyor..."

        analysisJob = scope.launch {
            val lines = engine.analyze(currentFen, moveTimeMs = 650, multiPv = 3)
            if (lines.isEmpty()) return@launch

            // Rakibin bir sonraki hamle tehdidi için tarafı çevrilmiş hızlı kontrol
            val threatBoard = snapshotBoard.copy().apply {
                sideToMove = if (sideToMove == 'w') 'b' else 'w'
                enPassant = "-"
            }
            val opponentLines = if (!snapshotBoard.isInCheck(snapshotBoard.sideToMove == 'w')) {
                engine.analyze(threatBoard.toFen(), moveTimeMs = 280, multiPv = 1)
            } else {
                emptyList()
            }

            withContext(Dispatchers.Main) {
                // MultiPV 3 satırlarını yazdır
                val summary = lines.take(3).joinToString("  |  ") { line ->
                    "#${line.rank} ${line.moveUci} (${line.formattedScore()})"
                }
                topLinesView?.text = summary

                // Oklar: Yeşil (#1), Mavi (#2), Kehribar (#3), Kırmızı (Tehdit)
                val newArrows = mutableListOf<BoardArrow>()
                val arrowColors = listOf(
                    Color.parseColor("#D900E676"),
                    Color.parseColor("#BF42A5F5"),
                    Color.parseColor("#B3FFCA28")
                )
                lines.take(3).forEachIndexed { idx, pv ->
                    if (pv.moveUci.length >= 4) {
                        newArrows.add(
                            BoardArrow(
                                pv.moveUci.substring(0, 2),
                                pv.moveUci.substring(2, 4),
                                arrowColors[idx],
                                if (idx == 0) 0.14f else 0.09f
                            )
                        )
                    }
                }

                // Hamle sınıflandırması
                if (playedMove != null && prevBestCp != null) {
                    val (grade, detail) = coach.classifyMove(
                        bestCpBefore = prevBestCp,
                        currentBestOpponentCp = lines.firstOrNull()?.normalizedCp(),
                        moveWasBest = playedMove == prevBestMove
                    )
                    gradeBadgeView?.apply {
                        text = "${grade.label} • $detail"
                        setTextColor(grade.colorHex)
                        visibility = View.VISIBLE
                    }
                } else {
                    gradeBadgeView?.visibility = View.GONE
                }

                // Stratejik açıklama (#1 önerilen hamle için)
                val bestLine = lines.first()
                coachTextView?.text = "Öneri: ${coach.explainMove(snapshotBoard, bestLine)}"

                // Rakip tehdit analizi
                val (threatMsg, tFrom, tTo) = coach.detectOpponentThreat(threatBoard, opponentLines.firstOrNull())
                if (threatMsg != null) {
                    threatTextView?.text = threatMsg
                    threatTextView?.visibility = View.VISIBLE
                    if (tFrom != null && tTo != null) {
                        newArrows.add(BoardArrow(tFrom, tTo, Color.parseColor("#CCFF1744"), 0.11f))
                    }
                } else {
                    threatTextView?.visibility = View.GONE
                }

                boardView?.arrows = newArrows
                previousBestCp = bestLine.normalizedCp()
                previousTopMove = bestLine.moveUci
            }
        }
    }

    private fun dp(value: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            resources.displayMetrics
        ).toInt()
    }
}
