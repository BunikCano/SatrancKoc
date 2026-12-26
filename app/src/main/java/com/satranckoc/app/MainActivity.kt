package com.satranckoc.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private lateinit var permissionStatus: TextView
    private lateinit var eloLabel: TextView
    private lateinit var statsOutput: TextView
    private lateinit var matchesContainer: LinearLayout

    private val repo = PlayerStatsRepository()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private var selectedElo = 1800
    private var selectedStyle = PlayStyle.DEFAULT
    private var selectedTempo = TempoMode.RAPID

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 101)
            }
        }

        val scroll = ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#12151C"))
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(42, 64, 42, 64)
        }
        scroll.addView(root)

        root.addView(TextView(this).apply {
            text = "♞ Satranç Koç v2.0"
            textSize = 26f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
        })

        root.addView(TextView(this).apply {
            text = "Tahtasız canlı oklar • 7 oyun tarzı • Elo & Tempo • İstatistikler"
            textSize = 13f
            setTextColor(Color.parseColor("#94A3B8"))
            gravity = Gravity.CENTER
            setPadding(0, 8, 0, 24)
        })

        permissionStatus = TextView(this).apply {
            textSize = 13f
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 16)
        }
        root.addView(permissionStatus)

        // --- KONTROL KARTI ---
        val controlCard = cardLayout()

        val permBtn = Button(this).apply {
            text = "Üstte Gösterme İznini Aç"
            setOnClickListener {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            }
        }
        controlCard.addView(permBtn, matchWrap(18))

        // Elo Ayarı
        eloLabel = TextView(this).apply {
            text = "Hedef Elo: $selectedElo"
            textSize = 14f
            setTextColor(Color.WHITE)
        }
        controlCard.addView(eloLabel)

        val eloSeek = SeekBar(this).apply {
            max = 22 // 800..3000 (3000 = Tam Güç)
            progress = 10
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    val valElo = 800 + progress * 100
                    selectedElo = if (valElo >= 3000) 0 else valElo
                    eloLabel.text = if (selectedElo == 0) "Hedef Elo: Tam Güç (Sınırsız)" else "Hedef Elo: $selectedElo"
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            })
        }
        controlCard.addView(eloSeek, matchWrap(16))

        // Oynama Tarzı
        controlCard.addView(label("Oynama Tarzı (Tek Ok):"))
        val styleSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(
                this@MainActivity,
                android.R.layout.simple_spinner_dropdown_item,
                PlayStyle.entries.map { "${it.titleTr} — ${it.shortHint}" }
            )
        }
        controlCard.addView(styleSpinner, matchWrap(14))

        // Tempo Modu
        controlCard.addView(label("Tempo Modu (Düşünme Hızı):"))
        val tempoSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(
                this@MainActivity,
                android.R.layout.simple_spinner_dropdown_item,
                TempoMode.entries.map { "${it.titleTr} (${it.moveTimeMs} ms)" }
            )
            setSelection(2)
        }
        controlCard.addView(tempoSpinner, matchWrap(12))

        val threatCb = CheckBox(this).apply {
            text = "Ciddi tehditlerde ince kırmızı ok göster"
            setTextColor(Color.parseColor("#CBD5E1"))
            isChecked = true
        }
        controlCard.addView(threatCb)

        val hintCb = CheckBox(this).apply {
            text = "İpucu modu (oku gizle, sadece metin/değerlendirme)"
            setTextColor(Color.parseColor("#CBD5E1"))
            isChecked = false
        }
        controlCard.addView(hintCb, matchWrap(16))

        val startBtn = Button(this).apply {
            text = "Canlı Ok Katmanını Başlat"
            setBackgroundColor(Color.parseColor("#4CAF50"))
            setTextColor(Color.WHITE)
            setOnClickListener {
                if (!Settings.canDrawOverlays(this@MainActivity)) {
                    Toast.makeText(this@MainActivity, "Önce Üstte Gösterme iznini verin.", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                selectedStyle = PlayStyle.entries[styleSpinner.selectedItemPosition]
                selectedTempo = TempoMode.entries[tempoSpinner.selectedItemPosition]

                val svc = Intent(this@MainActivity, FloatingChessService::class.java).apply {
                    putExtra(FloatingChessService.EXTRA_ELO, selectedElo)
                    putExtra(FloatingChessService.EXTRA_STYLE, selectedStyle.name)
                    putExtra(FloatingChessService.EXTRA_TEMPO, selectedTempo.name)
                    putExtra(FloatingChessService.EXTRA_SHOW_THREAT, threatCb.isChecked)
                    putExtra(FloatingChessService.EXTRA_HINT_MODE, hintCb.isChecked)
                }
                ContextCompat.startForegroundService(this@MainActivity, svc)
                moveTaskToBack(true)
            }
        }
        controlCard.addView(startBtn, matchWrap(10))

        val stopBtn = Button(this).apply {
            text = "Katmanı Durdur"
            setBackgroundColor(Color.parseColor("#334155"))
            setTextColor(Color.WHITE)
            setOnClickListener {
                stopService(Intent(this@MainActivity, FloatingChessService::class.java))
            }
        }
        controlCard.addView(stopBtn, matchWrap(0))
        root.addView(controlCard, matchWrap(24))

        // --- PROFİL, İSTATİSTİK VE SON MAÇLAR KARTI ---
        val statsCard = cardLayout()
        statsCard.addView(TextView(this).apply {
            text = "Profil, İstatistikler ve Son Maçlar"
            textSize = 16f
            setTextColor(Color.WHITE)
            setPadding(0, 0, 0, 12)
        })

        val platformSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(
                this@MainActivity,
                android.R.layout.simple_spinner_dropdown_item,
                ChessPlatform.entries.map { it.label }
            )
        }
        statsCard.addView(platformSpinner, matchWrap(10))

        val usernameInput = EditText(this).apply {
            hint = "Kullanıcı adını yaz (örn: magnuscarlsen)"
            setHintTextColor(Color.parseColor("#64748B"))
            setTextColor(Color.WHITE)
            setSingleLine(true)
        }
        statsCard.addView(usernameInput, matchWrap(12))

        val fetchBtn = Button(this).apply {
            text = "İstatistikleri ve Maçları Getir"
            setBackgroundColor(Color.parseColor("#2563EB"))
            setTextColor(Color.WHITE)
        }
        statsCard.addView(fetchBtn, matchWrap(14))

        statsOutput = TextView(this).apply {
            text = "Henüz profil sorgulanmadı."
            textSize = 13f
            setTextColor(Color.parseColor("#CBD5E1"))
        }
        statsCard.addView(statsOutput, matchWrap(12))

        matchesContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        statsCard.addView(matchesContainer)

        fetchBtn.setOnClickListener {
            val platform = ChessPlatform.entries[platformSpinner.selectedItemPosition]
            val user = usernameInput.text.toString().trim()
            if (user.isEmpty()) {
                Toast.makeText(this, "Lütfen kullanıcı adı girin.", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            statsOutput.text = "Yükleniyor..."
            matchesContainer.removeAllViews()
            scope.launch {
                val result = repo.fetchProfile(platform, user)
                result.onSuccess { profile ->
                    statsOutput.text = "${profile.platform.label} — ${profile.username}\n" +
                        "Kurşun: ${profile.bulletRating}   •   Yıldırım: ${profile.blitzRating}   •   Hızlı: ${profile.rapidRating}\n" +
                        profile.recordSummary
                    matchesContainer.removeAllViews()
                    if (profile.recentMatches.isEmpty()) {
                        matchesContainer.addView(label("Son maç bulunamadı."))
                    } else {
                        profile.recentMatches.forEach { m ->
                            val row = TextView(this@MainActivity).apply {
                                val resColor = when (m.resultTr) {
                                    "Kazandın" -> "#66BB6A"
                                    "Kaybettin" -> "#EF5350"
                                    else -> "#CBD5E1"
                                }
                                text = "• ${m.timeControl} vs ${m.opponent} — ${m.resultTr}"
                                setTextColor(Color.parseColor(resColor))
                                textSize = 12.5f
                                setPadding(0, 6, 0, 6)
                            }
                            matchesContainer.addView(row)
                        }
                    }
                }.onFailure { err ->
                    statsOutput.text = "Profil alınamadı: ${err.message ?: "Kullanıcı adını kontrol edin."}"
                }
            }
        }

        root.addView(statsCard, matchWrap(0))
        setContentView(scroll)
    }

    override fun onResume() {
        super.onResume()
        val granted = Settings.canDrawOverlays(this)
        permissionStatus.text = if (granted) {
            "İzin durumu: ✓ Üstte gösterme aktif"
        } else {
            "İzin durumu: ✗ Üstte gösterme izni gerekli"
        }
        permissionStatus.setTextColor(if (granted) Color.parseColor("#66BB6A") else Color.parseColor("#FFB74D"))
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun cardLayout(): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                cornerRadius = 24f
                setColor(Color.parseColor("#1B202C"))
                setStroke(2, Color.parseColor("#33FFFFFF"))
            }
            setPadding(32, 28, 32, 28)
        }
    }

    private fun label(text: String): TextView {
        return TextView(this).apply {
            this.text = text
            textSize = 12.5f
            setTextColor(Color.parseColor("#94A3B8"))
            setPadding(0, 0, 0, 4)
        }
    }

    private fun matchWrap(bottomMarginPx: Int): LinearLayout.LayoutParams {
        return LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = bottomMarginPx }
    }
}
