package com.satranckoc.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

class FloatingChessService : Service() {

    companion object {
        const val ACTION_STOP = "com.satranckoc.app.ACTION_STOP"
        const val EXTRA_ELO = "extra_elo"
        const val EXTRA_STYLE = "extra_style"
        const val EXTRA_TEMPO = "extra_tempo"
        const val EXTRA_SHOW_THREAT = "extra_show_threat"
        const val EXTRA_HINT_MODE = "extra_hint_mode"
        const val PREFS_NAME = "satranc_koc_prefs"
        private const val KEY_BOARD_LEFT = "board_left"
        private const val KEY_BOARD_TOP = "board_top"
        private const val KEY_BOARD_SIZE = "board_size"
        private const val CHANNEL_ID = "satranc_koc_v2"
        private const val NOTIF_ID = 2001
    }

    private lateinit var windowManager: WindowManager
    private lateinit var engine: StockfishEngine
    private val coach = ChessCoachAnalyzer()
    private val styleEngine = PlayStyleEngine()
    private val accuracyTracker = AccuracyTracker()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var analysisJob: Job? = null
    private var badgeClearJob: Job? = null
    private var scanLoopJob: Job? = null

    private var arrowLayer: ArrowOverlayView? = null
    private var controlBar: LinearLayout? = null
    private var calibratePanel: LinearLayout? = null
    private var bubbleView: TextView? = null
    private var accuracyText: TextView? = null
    private var stylePill: TextView? = null
    private var infoText: TextView? = null

    private var boardLeft = 0f
    private var boardTop = 0f
    private var boardSize = 0f

    private var targetElo: Int = 1800
    private var currentStyle: PlayStyle = PlayStyle.DEFAULT
    private var tempoMode: TempoMode = TempoMode.RAPID
    private var showThreatArrow: Boolean = true
    private var hintOnlyMode: Boolean = false
    private var calibrateOutline: Boolean = false
    private var autoScanActive: Boolean = true

    private var board = ChessBoard.fromFen(ChessBoard.START_FEN)
    private val playedMoves = mutableListOf<String>()
    private var previousBestCp: Int? = null
    private var isMinimized = false
    private var lastFrameSigs: DoubleArray? = null
    private var lastFrameBusy = false

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        engine = StockfishEngine(this)
        loadBoardBounds()
        startForegroundWithNotification()
        createArrowLayer()
        createControlBar()
        createCalibratePanel()
        startScreenScanLoop()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        intent?.let {
            targetElo = it.getIntExtra(EXTRA_ELO, targetElo)
            val styleName = it.getStringExtra(EXTRA_STYLE)
            if (styleName != null) {
                currentStyle = PlayStyle.entries.firstOrNull { s -> s.name == styleName } ?: currentStyle
            }
            val tempoName = it.getStringExtra(EXTRA_TEMPO)
            if (tempoName != null) {
                tempoMode = TempoMode.entries.firstOrNull { t -> t.name == tempoName } ?: tempoMode
            }
            showThreatArrow = it.getBooleanExtra(EXTRA_SHOW_THREAT, showThreatArrow)
            hintOnlyMode = it.getBooleanExtra(EXTRA_HINT_MODE, hintOnlyMode)
        }

        stylePill?.text = currentStyle.titleTr
        scope.launch {
            val ok = engine.start()
            if (ok) {
                engine.configureElo(targetElo)
                analyzeCurrentPosition(playedMoveUci = null)
            } else {
                infoText?.text = "Stockfish başlatılamadı."
            }
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        scanLoopJob?.cancel()
        analysisJob?.cancel()
        badgeClearJob?.cancel()
        scope.cancel()
        engine.close()
        arrowLayer?.let { runCatching { windowManager.removeView(it) } }
        controlBar?.let { runCatching { windowManager.removeView(it) } }
        calibratePanel?.let { runCatching { windowManager.removeView(it) } }
        bubbleView?.let { runCatching { windowManager.removeView(it) } }
        super.onDestroy()
    }

    private fun startScreenScanLoop() {
        scanLoopJob?.cancel()
        scanLoopJob = scope.launch {
            while (isActive) {
                delay(1100L)
                if (!autoScanActive || isMinimized || lastFrameBusy) continue
                val reader = ScreenReaderService.instance ?: continue
                lastFrameBusy = true
                reader.captureScreen { bmp ->
                    if (bmp == null) {
                        lastFrameBusy = false
                        return@captureScreen
                    }
                    scope.launch(Dispatchers.Default) {
                        try {
                            processFrameForMove(bmp)
                        } finally {
                            bmp.recycle()
                            lastFrameBusy = false
                        }
                    }
                }
            }
        }
    }

    private fun autoAlignFromScreen() {
        val reader = ScreenReaderService.instance
        if (reader == null) {
            infoText?.text = "Önce ayarlardan Satranç Koç Erişilebilirlik iznini aç."
            return
        }
        infoText?.text = "Ekran taranıyor..."
        reader.captureScreen { bmp ->
            if (bmp == null) {
                infoText?.text = "Ekran görüntüsü alınamadı (izin veya engel)."
                return@captureScreen
            }
            scope.launch(Dispatchers.Default) {
                val detected = BoardAutoDetector.detectBoard(bmp)
                val sigs = if (detected != null) computeSquareSignatures(bmp, detected) else null
                bmp.recycle()
                withContext(Dispatchers.Main) {
                    if (detected != null) {
                        boardLeft = detected.left
                        boardTop = detected.top
                        boardSize = detected.width()
                        saveBoardBounds()
                        applyBoardBounds()
                        lastFrameSigs = sigs
                        infoText?.text = "✓ Tahta otomatik hizalandı! Canlı takip açık."
                    } else {
                        infoText?.text = "Tahta bulunamadı, ⊞ ile elle hizalayın."
                    }
                }
            }
        }
    }

    /** Önceki kare ile 64 hücrenin farkını karşılaştırıp yasal hamleyi otomatik uygular */
    private suspend fun processFrameForMove(bmp: Bitmap) {
        val rect = RectF(boardLeft, boardTop, boardLeft + boardSize, boardTop + boardSize)
        if (rect.width() < 100f || rect.right > bmp.width + 40 || rect.bottom > bmp.height + 40) return

        val currSigs = computeSquareSignatures(bmp, rect)
        val prevSigs = lastFrameSigs
        if (prevSigs == null) {
            lastFrameSigs = currSigs
            return
        }

        val diffs = (0 until 64).map { idx ->
            idx to abs(currSigs[idx] - prevSigs[idx])
        }.sortedByDescending { it.second }

        val topChanged = diffs.filter { it.second > 16.0 }
        if (topChanged.size < 2) return

        val flipped = arrowLayer?.flipped ?: false
        fun idxToBoardCoords(screenIdx: Int): Pair<Int, Int> {
            val sr = screenIdx / 8
            val sc = screenIdx % 8
            return if (flipped) (7 - sr) to (7 - sc) else sr to sc
        }

        // En çok değişen 2–4 kareden yasal hamle bul
        val candidateSquares = topChanged.take(4).map { idxToBoardCoords(it.first) }
        var matchedMove: MoveInfo? = null
        outer@ for (from in candidateSquares) {
            if (!board.isOwnPiece(from.first, from.second)) continue
            for (to in candidateSquares) {
                if (from == to) continue
                val test = board.copy()
                val info = test.tryMakeLegalMove(from.first, from.second, to.first, to.second)
                if (info != null) {
                    matchedMove = info
                    break@outer
                }
            }
        }

        if (matchedMove != null) {
            val m = matchedMove
            val applied = board.tryMakeLegalMove(m.fromRow, m.fromCol, m.toRow, m.toCol)
            if (applied != null) {
                playedMoves.add(applied.uci)
                lastFrameSigs = currSigs
                withContext(Dispatchers.Main) {
                    analyzeCurrentPosition(playedMoveUci = applied.uci)
                }
            }
        }
    }

    private fun computeSquareSignatures(bmp: Bitmap, rect: RectF): DoubleArray {
        val sigs = DoubleArray(64)
        val sqW = rect.width() / 8f
        val sqH = rect.height() / 8f
        for (r in 0 until 8) {
            for (c in 0 until 8) {
                val x0 = (rect.left + c * sqW + sqW * 0.22f).toInt().coerceIn(0, bmp.width - 1)
                val x1 = (rect.left + c * sqW + sqW * 0.78f).toInt().coerceIn(x0 + 1, bmp.width)
                val y0 = (rect.top + r * sqH + sqH * 0.22f).toInt().coerceIn(0, bmp.height - 1)
                val y1 = (rect.top + r * sqH + sqH * 0.78f).toInt().coerceIn(y0 + 1, bmp.height)

                var sum = 0.0
                var count = 0
                val stepX = ((x1 - x0) / 6).coerceAtLeast(1)
                val stepY = ((y1 - y0) / 6).coerceAtLeast(1)
                var y = y0
                while (y < y1) {
                    var x = x0
                    while (x < x1) {
                        val p = bmp.getPixel(x, y)
                        sum += (Color.red(p) * 0.299 + Color.green(p) * 0.587 + Color.blue(p) * 0.114)
                        count++
                        x += stepX
                    }
                    y += stepY
                }
                sigs[r * 8 + c] = if (count > 0) sum / count else 0.0
            }
        }
        return sigs
    }

    private fun loadBoardBounds() {
        val dm = resources.displayMetrics
        val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
        val defaultSize = dm.widthPixels.toFloat()
        boardSize = prefs.getFloat(KEY_BOARD_SIZE, defaultSize)
        boardLeft = prefs.getFloat(KEY_BOARD_LEFT, 0f)
        boardTop = prefs.getFloat(KEY_BOARD_TOP, (dm.heightPixels - defaultSize) / 2f + dp(18))
    }

    private fun saveBoardBounds() {
        getSharedPreferences(PREFS_NAME, MODE_PRIVATE).edit()
            .putFloat(KEY_BOARD_LEFT, boardLeft)
            .putFloat(KEY_BOARD_TOP, boardTop)
            .putFloat(KEY_BOARD_SIZE, boardSize)
            .apply()
    }

    private fun applyBoardBounds() {
        arrowLayer?.boardBounds = RectF(boardLeft, boardTop, boardLeft + boardSize, boardTop + boardSize)
    }

    private fun startForegroundWithNotification() {
        val mgr = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(CHANNEL_ID, "Satranç Koç v2", NotificationManager.IMPORTANCE_LOW)
        mgr.createNotificationChannel(channel)

        val stopIntent = Intent(this, FloatingChessService::class.java).apply { action = ACTION_STOP }
        val stopPending = PendingIntent.getService(
            this, 0, stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .setContentTitle("Satranç Koç Aktif")
            .setContentText("Tarz: ${currentStyle.titleTr} • ${tempoMode.titleTr}")
            .addAction(0, "Kapat", stopPending)
            .setOngoing(true)
            .build()

        startForeground(NOTIF_ID, notification)
    }

    private fun createArrowLayer() {
        val layer = ArrowOverlayView(this).apply {
            showBoardOutline = calibrateOutline
        }
        arrowLayer = layer
        applyBoardBounds()

        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        )
        windowManager.addView(layer, lp)
    }

    private fun createControlBar() {
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = dp(10)
        }

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                setColor(Color.parseColor("#E8141821"))
                setStroke(dp(1), Color.parseColor("#55FFFFFF"))
            }
            setPadding(dp(10), dp(5), dp(10), dp(5))
        }

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val styleBtn = TextView(this).apply {
            text = currentStyle.titleTr
            textSize = 11.5f
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                cornerRadius = dp(10).toFloat()
                setColor(Color.parseColor("#33FFFFFF"))
            }
            setPadding(dp(8), dp(3), dp(8), dp(3))
            setOnClickListener {
                val all = PlayStyle.entries
                val nextIdx = (all.indexOf(currentStyle) + 1) % all.size
                currentStyle = all[nextIdx]
                text = currentStyle.titleTr
                analyzeCurrentPosition(playedMoveUci = null)
            }
        }
        stylePill = styleBtn
        row.addView(styleBtn)

        val accTv = TextView(this).apply {
            text = "  Sen %100 | Rakip %100  "
            textSize = 10f
            setTextColor(Color.parseColor("#CBD5E1"))
        }
        accuracyText = accTv
        row.addView(accTv)

        row.addView(makeChip("⊙") { autoAlignFromScreen() })
        row.addView(makeChip("⊞") {
            calibrateOutline = !calibrateOutline
            arrowLayer?.showBoardOutline = calibrateOutline
            calibratePanel?.visibility = if (calibrateOutline) View.VISIBLE else View.GONE
            arrowLayer?.invalidate()
        })
        row.addView(makeChip("⟲") {
            board = ChessBoard.fromFen(ChessBoard.START_FEN)
            playedMoves.clear()
            lastFrameSigs = null
            accuracyTracker.reset()
            previousBestCp = null
            arrowLayer?.badges = emptyList()
            accuracyText?.text = "  Sen %100 | Rakip %100  "
            analyzeCurrentPosition(playedMoveUci = null)
        })
        row.addView(makeChip("⇅") {
            arrowLayer?.flipped = !(arrowLayer?.flipped ?: false)
        })
        row.addView(makeChip("−") { setMinimized(true) })
        row.addView(makeChip("✕") { stopSelf() })

        attachDragListener(row, bar)
        bar.addView(row)

        val info = TextView(this).apply {
            val accStatus = if (ScreenReaderService.isConnected()) "Ekran okuyucu hazır • ⊙ otomatik hizala" else "Erişilebilirlik izni kapalı!"
            text = "${tempoMode.titleTr} • $accStatus"
            textSize = 10f
            setTextColor(Color.parseColor("#94A3B8"))
            setPadding(dp(2), dp(2), dp(2), 0)
        }
        infoText = info
        bar.addView(info)

        controlBar = bar
        windowManager.addView(bar, params)

        val bubble = TextView(this).apply {
            text = "♞"
            textSize = 24f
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
        attachDragListener(bubble, bubble)
        bubbleView = bubble
        val bParams = WindowManager.LayoutParams(
            dp(50), dp(50),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(12)
            y = dp(120)
        }
        windowManager.addView(bubble, bParams)
    }

    private fun createCalibratePanel() {
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = dp(76)
        }

        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                setColor(Color.parseColor("#EE0F172A"))
                setStroke(dp(1), Color.parseColor("#CC00E676"))
            }
            setPadding(dp(8), dp(6), dp(8), dp(6))
        }

        val step = 12f
        panel.addView(makeChip("◀") { boardLeft -= step; applyBoardBounds() })
        panel.addView(makeChip("▶") { boardLeft += step; applyBoardBounds() })
        panel.addView(makeChip("▲") { boardTop -= step; applyBoardBounds() })
        panel.addView(makeChip("▼") { boardTop += step; applyBoardBounds() })
        panel.addView(makeChip("−") {
            boardSize = (boardSize - 16f).coerceAtLeast(240f)
            boardLeft += 8f
            boardTop += 8f
            applyBoardBounds()
        })
        panel.addView(makeChip("+") {
            boardSize += 16f
            boardLeft -= 8f
            boardTop -= 8f
            applyBoardBounds()
        })
        panel.addView(TextView(this).apply {
            text = "✓ Kaydet"
            setTextColor(Color.parseColor("#00E676"))
            textSize = 12f
            setPadding(dp(10), dp(4), dp(8), dp(4))
            setOnClickListener {
                saveBoardBounds()
                lastFrameSigs = null
                calibrateOutline = false
                arrowLayer?.showBoardOutline = false
                panel.visibility = View.GONE
                arrowLayer?.invalidate()
            }
        })

        calibratePanel = panel
        windowManager.addView(panel, params)
    }

    private fun makeChip(label: String, onClick: () -> Unit): TextView {
        return TextView(this).apply {
            text = label
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            setPadding(dp(6), dp(4), dp(6), dp(4))
            setOnClickListener { onClick() }
        }
    }

    private fun attachDragListener(handle: View, targetView: View) {
        var initX = 0
        var initY = 0
        var touchX = 0f
        var touchY = 0f
        var moved = false

        handle.setOnTouchListener { v, event ->
            val lp = targetView.layoutParams as? WindowManager.LayoutParams ?: return@setOnTouchListener false
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initX = lp.x
                    initY = lp.y
                    touchX = event.rawX
                    touchY = event.rawY
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - touchX).toInt()
                    val dy = (event.rawY - touchY).toInt()
                    if (abs(dx) > 6 || abs(dy) > 6) moved = true
                    lp.x = initX + dx
                    lp.y = initY + dy
                    windowManager.updateViewLayout(targetView, lp)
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

    private fun setMinimized(min: Boolean) {
        isMinimized = min
        controlBar?.visibility = if (min) View.GONE else View.VISIBLE
        arrowLayer?.visibility = if (min) View.GONE else View.VISIBLE
        if (min) calibratePanel?.visibility = View.GONE
        bubbleView?.visibility = if (min) View.VISIBLE else View.GONE
    }

    private fun analyzeCurrentPosition(playedMoveUci: String?) {
        analysisJob?.cancel()
        val snapBoard = board.copy()
        val fen = snapBoard.toFen()
        val prevBest = previousBestCp

        analysisJob = scope.launch {
            val lines = engine.analyze(fen, moveTimeMs = tempoMode.moveTimeMs, multiPv = tempoMode.multiPv)
            if (lines.isEmpty()) return@launch

            val rec = styleEngine.pickMove(snapBoard, lines, currentStyle, playedMoves) ?: return@launch

            val threatBoard = snapBoard.copy().apply {
                sideToMove = if (sideToMove == 'w') 'b' else 'w'
                enPassant = "-"
            }
            val oppLine = if (showThreatArrow && !snapBoard.isInCheck(snapBoard.sideToMove == 'w')) {
                engine.analyze(threatBoard.toFen(), moveTimeMs = (tempoMode.moveTimeMs / 2).coerceAtLeast(100), multiPv = 1).firstOrNull()
            } else null

            withContext(Dispatchers.Main) {
                val bestLine = lines.first()
                val newArrows = mutableListOf<OverlayArrow>()

                val uci = rec.pvLine.moveUci
                if (uci.length >= 4 && !hintOnlyMode) {
                    newArrows.add(OverlayArrow(uci.substring(0, 2), uci.substring(2, 4), currentStyle.arrowColor, 0.14f))
                }

                val (threatMsg, tFrom, tTo) = if (showThreatArrow) {
                    coach.detectOpponentThreat(threatBoard, oppLine)
                } else Triple(null, null, null)

                if (tFrom != null && tTo != null && threatMsg != null) {
                    newArrows.add(OverlayArrow(tFrom, tTo, Color.parseColor("#B3FF1744"), 0.08f))
                }

                val whitePerspectiveCp = if (snapBoard.sideToMove == 'w') bestLine.normalizedCp() else -bestLine.normalizedCp()
                arrowLayer?.evalCp = whitePerspectiveCp
                arrowLayer?.evalLabel = bestLine.formattedScore()
                arrowLayer?.arrows = newArrows

                if (playedMoveUci != null && playedMoveUci.length >= 4 && prevBest != null) {
                    val playedCp = -bestLine.normalizedCp()
                    val cpLoss = (prevBest - playedCp).coerceAtLeast(0)
                    val wasMoverWhite = snapBoard.sideToMove == 'b'
                    accuracyTracker.recordMove(wasMoverWhite, cpLoss)
                    accuracyText?.text = "  Sen %${accuracyTracker.whiteAccuracy()} | Rakip %${accuracyTracker.blackAccuracy()}  "

                    val badge = styleEngine.badgeForCpLoss(cpLoss, playedCp > prevBest + 80)
                    arrowLayer?.badges = listOf(SquareBadge(playedMoveUci.substring(2, 4), badge))

                    badgeClearJob?.cancel()
                    if (tempoMode.badgeDurationMs > 0L) {
                        badgeClearJob = scope.launch {
                            delay(tempoMode.badgeDurationMs)
                            arrowLayer?.badges = emptyList()
                        }
                    }
                }

                val openingPrefix = rec.openingName?.let { "$it • " } ?: ""
                infoText?.text = if (tempoMode.showCoachText) {
                    "${openingPrefix}${rec.pvLine.moveUci} — ${rec.noteTr}"
                } else {
                    "${openingPrefix}${rec.pvLine.moveUci} (${bestLine.formattedScore()})"
                }
                if (threatMsg != null && tempoMode.showCoachText) {
                    infoText?.text = "${infoText?.text}\n⚠ $threatMsg"
                }

                previousBestCp = bestLine.normalizedCp()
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
