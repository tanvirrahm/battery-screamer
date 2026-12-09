package com.necro.batteryscreamer

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView

class MainActivity : Activity() {

    private lateinit var pctView: TextView
    private lateinit var statusView: TextView
    private lateinit var thrLabel: TextView
    private lateinit var toggle: Button
    private lateinit var batteryOptBtn: Button
    private val handler = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() { refresh(); handler.postDelayed(this, 5000) }
    }

    private val yellow = Color.parseColor("#FFD400")
    private val ink = Color.parseColor("#121008")
    private val red = Color.parseColor("#FF2D2D")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val p = ScreamService.prefs(this)
        val dp = resources.displayMetrics.density

        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((24 * dp).toInt(), (40 * dp).toInt(), (24 * dp).toInt(), (24 * dp).toInt())
            setBackgroundColor(yellow)
        }
        fun text(size: Float, bold: Boolean = false) = TextView(this).apply {
            textSize = size; setTextColor(ink)
            if (bold) typeface = Typeface.DEFAULT_BOLD
        }.also { col.addView(it) }
        fun button(label: String, onClick: () -> Unit) = Button(this).apply {
            text = label; textSize = 18f
            setOnClickListener { onClick() }
            layoutParams = LinearLayout.LayoutParams(-1, (60 * dp).toInt()).apply { topMargin = (10 * dp).toInt() }
        }.also { col.addView(it) }

        text(34f, true).text = "Battery Screamer"
        text(16f).text = "Screams when the battery drops below your limit and the charger isn't plugged in."
        pctView = text(96f, true).apply { gravity = Gravity.CENTER }
        statusView = text(18f, true).apply { gravity = Gravity.CENTER }

        thrLabel = text(18f, true).apply { setPadding(0, (24 * dp).toInt(), 0, 0) }
        val thr = p.getInt(ScreamService.KEY_THRESHOLD, 10)
        thrLabel.text = "Scream below $thr%"
        col.addView(SeekBar(this).apply {
            max = 45; progress = thr - 5
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, v: Int, fromUser: Boolean) {
                    val t = v + 5
                    thrLabel.text = "Scream below $t%"
                    p.edit().putInt(ScreamService.KEY_THRESHOLD, t).apply()
                }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {
                    if (p.getBoolean(ScreamService.KEY_ENABLED, false)) ScreamService.start(this@MainActivity)
                    refresh()
                }
            })
        })

        toggle = button("") {
            val on = !p.getBoolean(ScreamService.KEY_ENABLED, false)
            if (on) {
                p.edit().putBoolean(ScreamService.KEY_ENABLED, true).apply()
                ScreamService.start(this)
            } else ScreamService.start(this, ScreamService.ACTION_STOP_SERVICE)
            handler.postDelayed({ refresh() }, 300)
        }
        button("Test scream (3 s)") { ScreamService.start(this, ScreamService.ACTION_TEST) }
        button("Stop screaming (5 min)") { ScreamService.start(this, ScreamService.ACTION_SNOOZE) }
        batteryOptBtn = button("Let it run in background") {
            try {
                startActivity(
                    Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
                        .setData(Uri.parse("package:$packageName"))
                )
            } catch (_: Exception) {
                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            }
        }
        text(14f).apply {
            setPadding(0, (16 * dp).toInt(), 0, 0)
            text = "Tip: keep notifications on and tap \"Let it run in background\" so Lenovo's battery saver doesn't kill the watcher."
        }

        setContentView(ScrollView(this).apply { setBackgroundColor(yellow); addView(col) })

        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
    }

    override fun onResume() { super.onResume(); handler.post(tick) }
    override fun onPause() { super.onPause(); handler.removeCallbacks(tick) }

    private fun refresh() {
        val p = ScreamService.prefs(this)
        val enabled = p.getBoolean(ScreamService.KEY_ENABLED, false)
        val thr = p.getInt(ScreamService.KEY_THRESHOLD, 10)
        val i = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = i?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = i?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val plugged = (i?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
        val pct = if (level >= 0 && scale > 0) level * 100 / scale else -1

        pctView.text = if (pct >= 0) "$pct%" else "--%"
        pctView.setTextColor(if (pct in 0 until thr) red else ink)
        statusView.text = when {
            !enabled -> "Alarm is OFF"
            plugged -> "Armed · charging"
            pct in 0 until thr -> "Armed · PLUG ME IN!"
            else -> "Armed · on battery"
        }
        toggle.text = if (enabled) "Turn alarm off" else "Turn alarm on"

        val pm = getSystemService(POWER_SERVICE) as PowerManager
        batteryOptBtn.visibility =
            if (pm.isIgnoringBatteryOptimizations(packageName)) android.view.View.GONE else android.view.View.VISIBLE
    }
}
