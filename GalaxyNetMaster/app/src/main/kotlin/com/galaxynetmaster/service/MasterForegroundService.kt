package com.galaxynetmaster.service

import android.app.*
import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import com.galaxynetmaster.*
import kotlinx.coroutines.*

class MasterForegroundService : Service() {

    private val serviceJob = SupervisorJob()
    private val serviceScope = CoroutineScope(Dispatchers.IO + serviceJob)
    private var monitorJob: Job? = null
    @Volatile
    private var screenInteractive = true
    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    screenInteractive = false
                    monitorJob?.cancel()
                    monitorJob = null
                }
                Intent.ACTION_SCREEN_ON -> {
                    screenInteractive = true
                    if (isRunning) startPollingLoop()
                }
            }
        }
    }

    companion object {
        const val CHANNEL_ID = "galaxy_suite_monitor_silent_v2"
        const val NOTIFICATION_ID = 1001
        private const val PREFS_NAME = "galaxy_suite_prefs"
        private const val PREF_MONITOR_ENABLED = "autostart_monitor"
        private const val MONITOR_INTERVAL_MS = 20_000L

        const val ACTION_START = "com.galaxynetmaster.action.START_MONITOR"
        const val ACTION_STOP = "com.galaxynetmaster.action.STOP_MONITOR"
        const val ACTION_REFRESH = "com.galaxynetmaster.action.REFRESH_MONITOR"

        @Volatile
        var isRunning = false
            private set

        fun hasNotificationPermission(context: Context): Boolean =
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

        fun isMonitorEnabled(context: Context): Boolean =
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getBoolean(PREF_MONITOR_ENABLED, false)

        fun start(context: Context): Boolean {
            if (!hasNotificationPermission(context)) return false
            val preferences = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            preferences
                .edit()
                .putBoolean(PREF_MONITOR_ENABLED, true)
                .apply()
            val intent = Intent(context, MasterForegroundService::class.java).apply {
                action = ACTION_START
            }
            return try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
                true
            } catch (_: RuntimeException) {
                preferences.edit().putBoolean(PREF_MONITOR_ENABLED, false).apply()
                false
            }
        }

        fun stop(context: Context) {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(PREF_MONITOR_ENABLED, false)
                .apply()
            context.stopService(Intent(context, MasterForegroundService::class.java))
        }

        fun toggle(context: Context) {
            if (isMonitorEnabled(context)) stop(context) else start(context)
        }

        fun refreshIfRunning(context: Context) {
            if (!isRunning) return
            val intent = Intent(context, MasterForegroundService::class.java).apply {
                action = ACTION_REFRESH
            }
            try {
                context.startService(intent)
            } catch (_: IllegalStateException) {
                // Service stopped concurrently or background start restricted
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java)?.cancel(NOTIFICATION_ID)
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putBoolean(PREF_MONITOR_ENABLED, false)
                    .apply()
                stopForegroundService()
                return START_NOT_STICKY
            }
            ACTION_REFRESH -> {
                if (isRunning) {
                    serviceScope.launch { updateNotification() }
                } else {
                    stopSelf(startId)
                    return START_NOT_STICKY
                }
            }
            else -> {
                if (!isMonitorEnabled(this)) {
                    stopSelf(startId)
                    return START_NOT_STICKY
                }
                startForegroundService()
            }
        }
        return START_STICKY
    }

    private fun startForegroundService() {
        if (isRunning) return
        isRunning = true

        val pm = getSystemService(PowerManager::class.java)
        screenInteractive = pm?.isInteractive ?: true
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(screenReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(screenReceiver, filter)
        }

        val initialNotification = buildNotification("Initializing Galaxy Monitor...", "Paused while screen is off to save battery")
        startForeground(NOTIFICATION_ID, initialNotification)

        if (screenInteractive) startPollingLoop()
    }

    private fun startPollingLoop() {
        monitorJob?.cancel()
        monitorJob = serviceScope.launch {
            while (isActive && screenInteractive) {
                try {
                    updateNotification()
                } catch (_: Exception) {
                    // Ignore transient root shell timeouts
                }
                delay(MONITOR_INTERVAL_MS)
            }
        }
    }

    private fun stopForegroundService() {
        isRunning = false
        monitorJob?.cancel()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private suspend fun updateNotification() {
        val speed = TrafficStatsManager.updateSpeed()
        val stealth = TetherStealthManager.getStatus()
        val perf = PerfManager.getStatus()
        val battery = BatteryAccManager.getBatteryInfo()

        val title = if (stealth.masterStealthActive) {
            "Galaxy Net Master • Stealth active"
        } else {
            "Galaxy Net Master • ${perf.activeProfile}"
        }

        val powerInfo = if (battery.plugged) {
            if (battery.isDirectWallPower) "Wall Bypass (0W Bat)"
            else "Chg ${battery.chargerPowerW}W"
        } else "Bat ${battery.batteryPowerW}W"

        val text = "⬇ ${speed.rxFormatted}  ⬆ ${speed.txFormatted} | $powerInfo | CPU ${perf.cpuTemp}°C | Bat ${battery.tempC}°C (${battery.capacity}%)"

        val subText = if (stealth.masterStealthActive) "Stealth: Active ✓" else "Stealth: Off (${stealth.detectionRiskPercent}% Risk)"

        val notification = buildNotification(title, text, subText, stealth.masterStealthActive)
        val nm = getSystemService(NotificationManager::class.java)
        nm?.notify(NOTIFICATION_ID, notification)
    }

    private fun buildNotification(
        title: String,
        content: String,
        subText: String? = null,
        isStealthActive: Boolean = false
    ): Notification {
        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPendingIntent = PendingIntent.getActivity(
            this,
            0,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        // Action 1: Toggle Stealth
        val stealthIntent = Intent(this, NotificationActionReceiver::class.java).apply {
            action = NotificationActionReceiver.ACTION_TOGGLE_STEALTH
        }
        val stealthPending = PendingIntent.getBroadcast(
            this, 1, stealthIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        // Action 2: Kill Throttling
        val boostIntent = Intent(this, NotificationActionReceiver::class.java).apply {
            action = NotificationActionReceiver.ACTION_KILL_THROTTLING
        }
        val boostPending = PendingIntent.getBroadcast(
            this, 2, boostIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        // Action 3: Stop AP / Toggle Hotspot
        val hotspotIntent = Intent(this, NotificationActionReceiver::class.java).apply {
            action = NotificationActionReceiver.ACTION_TOGGLE_HOTSPOT
        }
        val hotspotPending = PendingIntent.getBroadcast(
            this, 3, hotspotIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        // Action 4: Stop Service
        val stopIntent = Intent(this, MasterForegroundService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPending = PendingIntent.getService(
            this, 4, stopIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_galaxy)
            .setContentTitle(title)
            .setContentText(content)
            .setContentIntent(contentPendingIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setStyle(NotificationCompat.BigTextStyle().bigText(content))
            .addAction(
                R.drawable.ic_shield_tile,
                if (isStealthActive) "Stealth ON" else "Cloak Now",
                stealthPending
            )
            .addAction(
                R.drawable.ic_bolt_tile,
                "Thermal Boost",
                boostPending
            )
            .addAction(
                R.drawable.ic_usb_tile,
                "Hotspot",
                hotspotPending
            )
            .addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                "Dismiss",
                stopPending
            )

        if (!subText.isNullOrBlank()) {
            builder.setSubText(subText)
        }

        return builder.build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Galaxy Net Master Background Monitor",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Silent, opt-in background status monitor."
                setShowBadge(false)
                setSound(null, null)
                enableVibration(false)
                enableLights(false)
            }
            val nm = getSystemService(NotificationManager::class.java)
            nm?.createNotificationChannel(channel)
        }
    }

    override fun onDestroy() {
        isRunning = false
        monitorJob?.cancel()
        try { unregisterReceiver(screenReceiver) } catch (_: IllegalArgumentException) {}
        stopForeground(STOP_FOREGROUND_REMOVE)
        serviceJob.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
