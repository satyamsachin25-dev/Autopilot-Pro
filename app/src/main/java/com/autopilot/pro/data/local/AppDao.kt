package com.autopilot.pro.data.local

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Dao
interface AppDao {
    // Proxies
    @Query("SELECT * FROM proxy_profiles ORDER BY isBlocked ASC, latencyMs ASC")
    fun observeProxies(): Flow<List<ProxyProfile>>

    @Query("SELECT * FROM proxy_profiles WHERE isBlocked = 0 ORDER BY latencyMs ASC")
    suspend fun getActiveProxies(): List<ProxyProfile>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProxy(proxy: ProxyProfile): Long

    @Query("UPDATE proxy_profiles SET isBlocked = :blocked WHERE id = :id")
    suspend fun markProxyBlocked(id: Long, blocked: Boolean)

    @Delete
    suspend fun deleteProxy(proxy: ProxyProfile)

    // Tasks
    @Query("SELECT * FROM automation_tasks ORDER BY id DESC")
    fun observeTasks(): Flow<List<AutomationTask>>

    @Query("SELECT * FROM automation_tasks WHERE id = :id")
    suspend fun getTaskById(id: Long): AutomationTask?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTask(task: AutomationTask): Long

    @Delete
    suspend fun deleteTask(task: AutomationTask)

    // Schedules
    @Query("SELECT * FROM schedules ORDER BY hourOfDay ASC, minute ASC")
    fun observeSchedules(): Flow<List<ScheduleEntity>>

    @Query("SELECT * FROM schedules WHERE isEnabled = 1")
    suspend fun getEnabledSchedules(): List<ScheduleEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSchedule(schedule: ScheduleEntity): Long

    @Query("UPDATE schedules SET isEnabled = :enabled WHERE id = :id")
    suspend fun setScheduleEnabled(id: Long, enabled: Boolean)

    @Delete
    suspend fun deleteSchedule(schedule: ScheduleEntity)

    // Activity Logs
    @Query("SELECT * FROM activity_logs ORDER BY timestamp DESC LIMIT :limit")
    fun observeRecentLogs(limit: Int = 200): Flow<List<ActivityLogEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLog(log: ActivityLogEntity): Long

    @Query("DELETE FROM activity_logs")
    suspend fun clearLogs()
}
