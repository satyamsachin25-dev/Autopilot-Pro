package com.autopilot.pro.core.scheduler

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.content.ContextCompat
import com.autopilot.pro.core.service.AutomationService
import com.autopilot.pro.data.local.AppDatabase
import com.autopilot.pro.data.local.ScheduleEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.Calendar

object TaskScheduler {

    const val ACTION_TRIGGER_SCHEDULE = "com.autopilot.pro.ACTION_TRIGGER_SCHEDULE"
    const val EXTRA_SCHEDULE_ID = "extra_schedule_id"
    const val EXTRA_TASK_ID = "extra_task_id"
    const val EXTRA_REPEAT_DAILY = "extra_repeat_daily"

    fun scheduleAlarm(context: Context, schedule: ScheduleEntity) {
        if (!schedule.isEnabled) {
            cancelAlarm(context, schedule.id)
            return
        }

        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val triggerAtMillis = computeNextTriggerMillis(schedule.hourOfDay, schedule.minute)

        val intent = Intent(context, ScheduleReceiver::class.java).apply {
            action = ACTION_TRIGGER_SCHEDULE
            putExtra(EXTRA_SCHEDULE_ID, schedule.id)
            putExtra(EXTRA_TASK_ID, schedule.taskId)
            putExtra(EXTRA_REPEAT_DAILY, schedule.repeatDaily)
        }

        val pendingIntent = PendingIntent.getBroadcast(
            context,
            schedule.id.toInt(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !alarmManager.canScheduleExactAlarms()) {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pendingIntent)
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pendingIntent)
            } else {
                alarmManager.setExact(AlarmManager.RTC_WAKEUP, triggerAtMillis, pendingIntent)
            }
        } catch (_: SecurityException) {
            alarmManager.set(AlarmManager.RTC_WAKEUP, triggerAtMillis, pendingIntent)
        }
    }

    fun cancelAlarm(context: Context, scheduleId: Long) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, ScheduleReceiver::class.java).apply {
            action = ACTION_TRIGGER_SCHEDULE
        }
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            scheduleId.toInt(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        alarmManager.cancel(pendingIntent)
    }

    fun rescheduleAllEnabled(context: Context) {
        CoroutineScope(Dispatchers.IO).launch {
            val db = AppDatabase.getInstance(context.applicationContext)
            val schedules = db.appDao().getEnabledSchedules()
            schedules.forEach { scheduleAlarm(context.applicationContext, it) }
        }
    }

    private fun computeNextTriggerMillis(hour: Int, minute: Int): Long {
        val now = Calendar.getInstance()
        val target = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (target.timeInMillis <= now.timeInMillis) {
            target.add(Calendar.DAY_OF_YEAR, 1)
        }
        return target.timeInMillis
    }
}

class ScheduleReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        when (intent?.action) {
            Intent.ACTION_BOOT_COMPLETED -> {
                TaskScheduler.rescheduleAllEnabled(context)
            }
            TaskScheduler.ACTION_TRIGGER_SCHEDULE -> {
                val taskId = intent.getLongExtra(TaskScheduler.EXTRA_TASK_ID, -1L)
                val repeatDaily = intent.getBooleanExtra(TaskScheduler.EXTRA_REPEAT_DAILY, false)

                if (taskId > 0L) {
                    val serviceIntent = Intent(context, AutomationService::class.java).apply {
                        action = AutomationService.ACTION_START
                        putExtra(AutomationService.EXTRA_TASK_ID, taskId)
                    }
                    ContextCompat.startForegroundService(context, serviceIntent)
                }

                if (repeatDaily) {
                    TaskScheduler.rescheduleAllEnabled(context)
                }
            }
        }
    }
}
