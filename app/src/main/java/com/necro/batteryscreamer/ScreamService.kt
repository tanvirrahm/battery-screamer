package com.necro.batteryscreamer

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager

/** Foreground service: watches the battery and screams when it's low and unplugged. */
class ScreamService : Service() {

    private lateinit var screamer: Screamer
    private val handler = Handler(Looper.getMainLooper())
    private var wakeLock: PowerManager.WakeLock? = null
    private var lastPct = -1
    private var lastPlugged = true
    private var testing = false

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
            if (level < 0 || scale <= 0) return
            lastPct = level * 100 / scale
            lastPlugged = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
            evaluate()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        screamer = Screamer(this)
        createChannels()
        val n = monitorNotification("Starting…")
        if (Build.VERSION.SDK_INT >= 34)
            startForeground(ID_MONITOR, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(ID_MONITOR, n)

        val filter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(batteryReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        else registerReceiver(batteryReceiver, filter)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_SNOOZE -> {
                prefs(this).edit().putLong(KEY_SNOOZE, System.currentTimeMillis() + SNOOZE_MS).apply()
                stopScream()
                handler.postDelayed({ evaluate() }, SNOOZE_MS + 1000)
                evaluate()
            }
            ACTION_TEST -> {
                testing = true
                startScream("Test scream")
                handler.postDelayed({
                    testing = false; stopScream()
                    if (!prefs(this).getBoolean(KEY_ENABLED, false)) shutDown() else evaluate()
                }, 3000)
            }
            ACTION_STOP_SERVICE -> {
                prefs(this).edit().putBoolean(KEY_ENABLED, false).apply()
                shutDown()
                return START_NOT_STICKY
            }
            else -> {
                if (!prefs(this).getBoolean(KEY_ENABLED, false)) { shutDown(); return START_NOT_STICKY }
                evaluate()
            }
        }
        return START_STICKY
    }

    private fun shutDown() {
        stopScream()
        stopForeground(Service.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun evaluate() {
        if (lastPct < 0) return
        val p = prefs(this)
        val thr = p.getInt(KEY_THRESHOLD, 10)
        val snoozed = System.currentTimeMillis() < p.getLong(KEY_SNOOZE, 0)
        val low = !lastPlugged && lastPct < thr

        val text = when {
            lastPlugged -> "$lastPct% · charging · screams below $thr%"
            low && snoozed -> "$lastPct% · LOW · snoozed"
            low -> "$lastPct% · PLUG ME IN!"
            else -> "$lastPct% · on battery · screams below $thr%"
        }
        nm().notify(ID_MONITOR, monitorNotification(text))

        if (testing) return
        if (!p.getBoolean(KEY_ENABLED, false)) { stopScream(); return }
        if (low && !snoozed) startScream("Battery at $lastPct% — plug in the charger!")
        else stopScream()
    }

    private fun startScream(msg: String) {
        if (!screamer.isPlaying) {
            wakeLock = (getSystemService(POWER_SERVICE) as PowerManager)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "BatteryScreamer:scream")
                .apply { acquire(10 * 60 * 1000L) }
            screamer.start()
        }
        nm().notify(ID_ALARM, alarmNotification(msg))
    }

    private fun stopScream() {
        if (screamer.isPlaying) screamer.stop()
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
        nm().cancel(ID_ALARM)
    }

    override fun onDestroy() {
        try { unregisterReceiver(batteryReceiver) } catch (_: Exception) {}
        handler.removeCallbacksAndMessages(null)
        stopScream()
        super.onDestroy()
    }

    // ---- notifications ----

    private fun nm() = getSystemService(NOTIFICATION_SERVICE) as NotificationManager

    private fun createChannels() {
        nm().createNotificationChannel(
            NotificationChannel(CH_MONITOR, "Battery watch", NotificationManager.IMPORTANCE_LOW)
        )
        nm().createNotificationChannel(
            NotificationChannel(CH_ALARM, "Low battery scream", NotificationManager.IMPORTANCE_HIGH)
                .apply { setSound(null, null) } // the service plays its own sound
        )
    }

    private fun openApp() = PendingIntent.getActivity(
        this, 0, Intent(this, MainActivity::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    private fun serviceAction(action: String, code: Int) = PendingIntent.getService(
        this, code, Intent(this, ScreamService::class.java).setAction(action),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    private fun monitorNotification(text: String): Notification =
        Notification.Builder(this, CH_MONITOR)
            .setSmallIcon(android.R.drawable.ic_lock_idle_low_battery)
            .setContentTitle("Battery Screamer is watching")
            .setContentText(text)
            .setOngoing(true)
            .setContentIntent(openApp())
            .addAction(Notification.Action.Builder(null, "Turn off", serviceAction(ACTION_STOP_SERVICE, 1)).build())
            .build()

    private fun alarmNotification(text: String): Notification =
        Notification.Builder(this, CH_ALARM)
            .setSmallIcon(android.R.drawable.ic_lock_idle_low_battery)
            .setContentTitle("AAAAAAAAH! LOW BATTERY")
            .setContentText(text)
            .setCategory(Notification.CATEGORY_ALARM)
            .setOngoing(true)
            .setContentIntent(openApp())
            .addAction(Notification.Action.Builder(null, "Stop (5 min)", serviceAction(ACTION_SNOOZE, 2)).build())
            .build()

    companion object {
        const val ACTION_SNOOZE = "snooze"
        const val ACTION_TEST = "test"
        const val ACTION_STOP_SERVICE = "stop_service"
        const val KEY_THRESHOLD = "threshold"
        const val KEY_ENABLED = "enabled"
        const val KEY_SNOOZE = "snooze_until"
        private const val SNOOZE_MS = 5 * 60 * 1000L
        private const val CH_MONITOR = "monitor"
        private const val CH_ALARM = "alarm"
        private const val ID_MONITOR = 1
        private const val ID_ALARM = 2

        fun prefs(c: Context) = c.getSharedPreferences("screamer", Context.MODE_PRIVATE)

        fun start(c: Context, action: String? = null) {
            c.startForegroundService(Intent(c, ScreamService::class.java).setAction(action))
        }
    }
}
