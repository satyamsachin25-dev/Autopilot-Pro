package com.autopilot.pro.core.service

import android.app.ActivityManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import com.autopilot.pro.core.privilege.PrivilegeManager
import com.autopilot.pro.core.privilege.PrivilegeMode
import com.autopilot.pro.data.local.ActivityLogEntity
import com.autopilot.pro.data.local.AppDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class ServiceHealthState(
    val isRunning: Boolean = false,
    val privilegeMode: PrivilegeMode = PrivilegeMode.STANDARD,
    val batteryPercent: Int = 100,
    val ramUsagePercent: Int = 0,
    val activeTaskId: Long = -1L,
    val statusMessage: String = "Idle"
)

class AutomationService : Service() {

    companion object {
        const val CHANNEL_ID = "autopilot_pro_v6_channel"
        const val NOTIFICATION_ID = 6001
        const val ACTION_START = "com.autopilot.pro.ACTION_START"
        const val ACTION_STOP = "com.autopilot.pro.ACTION_STOP"
        const val EXTRA_TASK_ID = "extra_task_id"

        private const val BATTERY_CUTOFF_PERCENT = 15
        private const val RAM_WATCHDOG_PERCENT = 88
        private const val WATCHDOG_INTERVAL_MS = 15_000L

        private val _healthState = MutableStateFlow(ServiceHealthState())
        val healthState: StateFlow<ServiceHealthState> = _healthState
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var wakeLock: PowerManager.WakeLock? = null
    private var watchdogJob: Job? = null
    private lateinit var db: AppDatabase

    override fun onCreate() {
        super.onCreate()
        db = AppDatabase.getInstance(applicationContext)
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopAutomation("Stopped by user")
                return START_NOT_STICKY
            }
            else -> {
                val taskId = intent?.getLongExtra(EXTRA_TASK_ID, -1L) ?: -1L
                startForeground(NOTIFICATION_ID, buildNotification("Initializing AutoPilot Pro V6..."))
                acquireWakeLock()
                startWatchdogAndEngine(taskId)
                return START_STICKY
            }
        }
    }

    private fun startWatchdogAndEngine(taskId: Long) {
        watchdogJob?.cancel()
        watchdogJob = serviceScope.launch {
            val mode = PrivilegeManager.detectPrivilegeMode()
            logEvent("INFO", "Service started | Privilege: ${mode.name} | Task ID: $taskId")

            while (isActive) {
                val battery = getBatteryPercentage()
                val ram = getRamUsagePercentage()
                val status = "Running (${mode.name}) | Bat: $battery% | RAM: $ram%"

                _healthState.value = ServiceHealthState(
                    isRunning = true,
                    privilegeMode = mode,
                    batteryPercent = battery,
                    ramUsagePercent = ram,
                    activeTaskId = taskId,
                    statusMessage = status
                )
                updateNotification(status)

                if (battery in 1..BATTERY_CUTOFF_PERCENT && !isCharging()) {
                    logEvent("WARN", "Battery dropped to $battery% (<= $BATTERY_CUTOFF_PERCENT%). Auto-stopping.")
                    stopAutomation("Battery safety cutoff ($battery%)")
                    break
                }

                if (ram >= RAM_WATCHDOG_PERCENT) {
                    logEvent("WARN", "RAM usage high ($ram% >= $RAM_WATCHDOG_PERCENT%). Triggering GC & trim.")
                    System.gc()
                    if (mode == PrivilegeMode.ROOT_MAGISK) {
                        PrivilegeManager.executeCommand("am kill-all")
                    }
                }

                delay(WATCHDOG_INTERVAL_MS)
            }
        }
    }

    private fun stopAutomation(reason: String) {
        watchdogJob?.cancel()
        serviceScope.launch {
            logEvent("INFO", "Service stopping: $reason")
        }
        _healthState.value = _healthState.value.copy(
            isRunning = false,
            statusMessage = reason
        )
        releaseWakeLock()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "AutoPilotProV6::AutomationWakeLock"
        ).apply {
            setReferenceCounted(false)
            acquire(12 * 60 * 60 * 1000L) // 12-hour max safety lease
        }
    }

    private fun releaseWakeLock() {
        try {
            if (wakeLock?.isHeld == true) {
                wakeLock?.release()
            }
        } catch (_: Exception) {
        }
        wakeLock = null
    }

    private fun getBatteryPercentage(): Int {
        val intent = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        return if (level >= 0 && scale > 0) (level * 100) / scale else 100
    }

    private fun isCharging(): Boolean {
        val intent = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        return status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
    }

    private fun getRamUsagePercentage(): Int {
        val am = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        am.getMemoryInfo(memInfo)
        if (memInfo.totalMem <= 0L) return 0
        val used = memInfo.totalMem - memInfo.availMem
        return ((used * 100) / memInfo.totalMem).toInt()
    }

    private suspend fun logEvent(level: String, message: String) {
        try {
            db.appDao().insertLog(
                ActivityLogEntity(
                    level = level,
                    message = message
                )
            )
        } catch (_: Exception) {
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "AutoPilot Pro V6 Engine",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "24/7 automation service & health watchdog"
            }
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(contentText: String): Notification {
        val stopIntent = Intent(this, AutomationService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPendingIntent = PendingIntent.getService(
            this,
            0,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("AutoPilot Pro V6")
            .setContentText(contentText)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setOngoing(true)
            .addAction(android.R.drawable.ic_media_pause, "Stop", stopPendingIntent)
            .build()
    }

    private fun updateNotification(contentText: String) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIFICATION_ID, buildNotification(contentText))
    }

    override fun onDestroy() {
        watchdogJob?.cancel()
        releaseWakeLock()
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
