package com.satranckoc.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {

    private lateinit var permissionStatus: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                ActivityCompat.requestPermissions(
                    this,
                    arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                    101
                )
            }
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setBackgroundColor(Color.parseColor("#12151C"))
            setPadding(48, 84, 48, 48)
        }

        val title = TextView(this).apply {
            text = "♞ Satranç Koç"
            textSize = 28f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
        }
        root.addView(title)

        val subtitle = TextView(this).apply {
            text = "Çevrimdışı Stockfish 19 + Şeffaf Yüzen Mini Tahta\nEkran görüntüsü veya ücretli API kullanmaz."
            textSize = 14f
            setTextColor(Color.parseColor("#94A3B8"))
            gravity = Gravity.CENTER
            setPadding(0, 16, 0, 36)
        }
        root.addView(subtitle)

        permissionStatus = TextView(this).apply {
            textSize = 13f
            setPadding(0, 0, 0, 24)
            gravity = Gravity.CENTER
        }
        root.addView(permissionStatus)

        val permBtn = Button(this).apply {
            text = "Üstte Gösterme İznini Aç"
            setOnClickListener {
                val intent = Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")
                )
                startActivity(intent)
            }
        }
        root.addView(permBtn, matchWrap(16))

        val startBtn = Button(this).apply {
            text = "Yüzen Tahtayı Başlat"
            setBackgroundColor(Color.parseColor("#4CAF50"))
            setTextColor(Color.WHITE)
            setOnClickListener {
                if (!Settings.canDrawOverlays(this@MainActivity)) {
                    Toast.makeText(
                        this@MainActivity,
                        "Önce 'Üstte Gösterme' iznini verin.",
                        Toast.LENGTH_SHORT
                    ).show()
                    return@setOnClickListener
                }
                val svcIntent = Intent(this@MainActivity, FloatingChessService::class.java)
                ContextCompat.startForegroundService(this@MainActivity, svcIntent)
                moveTaskToBack(true)
            }
        }
        root.addView(startBtn, matchWrap(16))

        val stopBtn = Button(this).apply {
            text = "Yüzen Tahtayı Durdur"
            setBackgroundColor(Color.parseColor("#334155"))
            setTextColor(Color.WHITE)
            setOnClickListener {
                stopService(Intent(this@MainActivity, FloatingChessService::class.java))
            }
        }
        root.addView(stopBtn, matchWrap(28))

        val guide = TextView(this).apply {
            text = "• Taşlara dokunarak hamleyi işaretleyin.\n" +
                "• Yeşil ok en iyi hamleyi, mavi/sarı alternatifleri, kırmızı ok ise rakip tehdidini gösterir.\n" +
                "• Üst bardan ◐ ile şeffaflığı değiştirin, − ile baloncuk moduna küçültün.\n" +
                "• ↩ geri alır, ⇅ tahtayı çevirir, ⟲ başlangıç konumuna döner."
            textSize = 13f
            setTextColor(Color.parseColor("#CBD5E1"))
        }
        root.addView(guide, matchWrap(0))

        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        val granted = Settings.canDrawOverlays(this)
        permissionStatus.text = if (granted) {
            "İzin durumu: ✓ Üstte gösterme izni aktif"
        } else {
            "İzin durumu: ✗ Üstte gösterme izni gerekli"
        }
        permissionStatus.setTextColor(
            if (granted) Color.parseColor("#66BB6A") else Color.parseColor("#FFB74D")
        )
    }

    private fun matchWrap(bottomMarginPx: Int): LinearLayout.LayoutParams {
        return LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            bottomMargin = bottomMarginPx
        }
    }
}
