package com.autopilot.pro.ui

import android.app.Application
import android.content.Intent
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.autopilot.pro.core.scheduler.TaskScheduler
import com.autopilot.pro.core.service.AutomationService
import com.autopilot.pro.core.service.ServiceHealthState
import com.autopilot.pro.data.local.ActivityLogEntity
import com.autopilot.pro.data.local.AgentMode
import com.autopilot.pro.data.local.AppDatabase
import com.autopilot.pro.data.local.AutomationTask
import com.autopilot.pro.data.local.EnvMode
import com.autopilot.pro.data.local.ProxyProfile
import com.autopilot.pro.data.local.ProxyProtocol
import com.autopilot.pro.data.local.ScheduleEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val dao = AppDatabase.getInstance(application).appDao()

    val healthState: StateFlow<ServiceHealthState> = AutomationService.healthState

    val tasks: StateFlow<List<AutomationTask>> = dao.observeTasks()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val proxies: StateFlow<List<ProxyProfile>> = dao.observeProxies()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val schedules: StateFlow<List<ScheduleEntity>> = dao.observeSchedules()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val logs: StateFlow<List<ActivityLogEntity>> = dao.observeRecentLogs(200)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun startTask(taskId: Long) {
        val ctx = getApplication<Application>()
        val intent = Intent(ctx, AutomationService::class.java).apply {
            action = AutomationService.ACTION_START
            putExtra(AutomationService.EXTRA_TASK_ID, taskId)
        }
        ContextCompat.startForegroundService(ctx, intent)
    }

    fun stopService() {
        val ctx = getApplication<Application>()
        val intent = Intent(ctx, AutomationService::class.java).apply {
            action = AutomationService.ACTION_STOP
        }
        ctx.startService(intent)
    }

    fun addTask(
        title: String,
        urls: String,
        mode: AgentMode = AgentMode.WEBSITE_VISIT,
        envMode: EnvMode = EnvMode.AUTO_MIX,
        tabCount: Int = 2
    ) {
        if (title.isBlank() || urls.isBlank()) return
        viewModelScope.launch(Dispatchers.IO) {
            dao.upsertTask(
                AutomationTask(
                    title = title.trim(),
                    urlsSerialized = urls.trim(),
                    mode = mode,
                    envMode = envMode,
                    tabCount = tabCount.coerceIn(1, 6)
                )
            )
        }
    }

    fun deleteTask(task: AutomationTask) {
        viewModelScope.launch(Dispatchers.IO) {
            dao.deleteTask(task)
        }
    }

    fun addProxy(
        name: String,
        host: String,
        port: Int,
        protocol: ProxyProtocol = ProxyProtocol.RESIDENTIAL_HTTP,
        countryCode: String = "US"
    ) {
        if (name.isBlank() || host.isBlank() || port <= 0) return
        viewModelScope.launch(Dispatchers.IO) {
            dao.upsertProxy(
                ProxyProfile(
                    name = name.trim(),
                    host = host.trim(),
                    port = port,
                    protocol = protocol,
                    countryCode = countryCode.trim().uppercase()
                )
            )
        }
    }

    fun deleteProxy(proxy: ProxyProfile) {
        viewModelScope.launch(Dispatchers.IO) {
            dao.deleteProxy(proxy)
        }
    }

    fun addSchedule(taskId: Long, hour: Int, minute: Int, repeatDaily: Boolean) {
        val ctx = getApplication<Application>()
        viewModelScope.launch(Dispatchers.IO) {
            val id = dao.upsertSchedule(
                ScheduleEntity(
                    taskId = taskId,
                    hourOfDay = hour.coerceIn(0, 23),
                    minute = minute.coerceIn(0, 59),
                    repeatDaily = repeatDaily,
                    isEnabled = true
                )
            )
            TaskScheduler.scheduleAlarm(
                ctx,
                ScheduleEntity(
                    id = id,
                    taskId = taskId,
                    hourOfDay = hour.coerceIn(0, 23),
                    minute = minute.coerceIn(0, 59),
                    repeatDaily = repeatDaily,
                    isEnabled = true
                )
            )
        }
    }

    fun toggleSchedule(schedule: ScheduleEntity, enabled: Boolean) {
        val ctx = getApplication<Application>()
        viewModelScope.launch(Dispatchers.IO) {
            dao.setScheduleEnabled(schedule.id, enabled)
            val updated = schedule.copy(isEnabled = enabled)
            if (enabled) {
                TaskScheduler.scheduleAlarm(ctx, updated)
            } else {
                TaskScheduler.cancelAlarm(ctx, schedule.id)
            }
        }
    }

    fun clearLogs() {
        viewModelScope.launch(Dispatchers.IO) {
            dao.clearLogs()
        }
    }
}
