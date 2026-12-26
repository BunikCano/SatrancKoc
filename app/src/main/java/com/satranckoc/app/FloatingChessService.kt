package com.satranckoc.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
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

    private var board = ChessBoard.fromFen(ChessBoard.START_FEN)
    private val playedMoves = mutableListOf<String>()
    private var previousBestCp: Int? = null
    private var isMinimized = false

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        engine = StockfishEngine(this)
        loadBoardBounds()
        startForegroundWithNotification()
        createArrowLayer()
        createControlBar()
        createCalibratePanel()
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

    private fun loadBoardBounds() {
        val dm = resources.displayMetrics
        val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
        val defaultSize = dm.widthPixels.toFloat()
        val defaultLeft = 0f
        val defaultTop = (dm.heightPixels - defaultSize) / 2f + dp(18)

        boardSize = prefs.getFloat(KEY_BOARD_SIZE, defaultSize)
        boardLeft = prefs.getFloat(KEY_BOARD_LEFT, defaultLeft)
        boardTop = prefs.getFloat(KEY_BOARD_TOP, defaultTop)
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
            .setContentTitle("Satranç Koç v2 Aktif")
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
            textSize = 10.5f
            setTextColor(Color.parseColor("#CBD5E1"))
        }
        accuracyText = accTv
        row.addView(accTv)

        row.addView(makeChip("⊞") {
            calibrateOutline = !calibrateOutline
            arrowLayer?.showBoardOutline = calibrateOutline
            calibratePanel?.visibility = if (calibrateOutline) View.VISIBLE else View.GONE
            arrowLayer?.invalidate()
        })
        row.addView(makeChip("⇅") {
            arrowLayer?.flipped = !(arrowLayer?.flipped ?: false)
        })
        row.addView(makeChip("−") { setMinimized(true) })
        row.addView(makeChip("✕") { stopSelf() })

        attachDragListener(row, bar)
        bar.addView(row)

        val info = TextView(this).apply {
            text = "${tempoMode.titleTr} • ${if (targetElo <= 0) "Tam Güç" else "$targetElo Elo"} • ⊞ ile tahtaya hizala"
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

    /** Izgarayı tahtaya tam oturtmak için alt kalibrasyon çubuğu */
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
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setPadding(dp(8), dp(4), dp(8), dp(4))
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
