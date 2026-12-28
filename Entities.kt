package com.autopilot.pro.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

enum class ProxyProtocol { RESIDENTIAL_HTTP, SOCKS5, WARP, OPENVPN }
enum class AgentMode { POPUP_AGENT, WEBSITE_VISIT, SMART_BROWSER, SCROLL_REFRESH, DEEP_RENDER, WORKFLOW, CUSTOM_JS }
enum class EnvMode { MOBILE, DESKTOP, AUTO_MIX }

@Entity(tableName = "proxy_profiles")
data class ProxyProfile(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val protocol: ProxyProtocol,
    val host: String,
    val port: Int,
    val username: String = "",
    val password: String = "",
    val countryCode: String = "US",
    val isPrivate: Boolean = true,
    val latencyMs: Int = -1,
    val isBlocked: Boolean = false,
    val lastVerifiedAt: Long = 0L
)

@Entity(tableName = "automation_tasks")
data class AutomationTask(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val urlsSerialized: String,
    val mode: AgentMode = AgentMode.WEBSITE_VISIT,
    val envMode: EnvMode = EnvMode.AUTO_MIX,
    val tabCount: Int = 2,
    val scrollIntervalSec: Int = 15,
    val refreshIntervalSec: Int = 60,
    val sessionResetMin: Int = 2,
    val deviceSpoofing: Boolean = true,
    val autoRotateIpOnBlock: Boolean = true,
    val killSwitchEnabled: Boolean = true,
    val rootDeepCleanEnabled: Boolean = true,
    val autoDownloadClean: Boolean = true,
    val unlimitedOvernightLoop: Boolean = true,
    val customJsScript: String = "",
    val workflowJson: String = ""
)

@Entity(tableName = "schedules")
data class ScheduleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val taskId: Long,
    val hourOfDay: Int,
    val minute: Int,
    val repeatDaily: Boolean = false,
    val isEnabled: Boolean = true
)

@Entity(tableName = "activity_logs")
data class ActivityLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestamp: Long = System.currentTimeMillis(),
    val tabIndex: Int = 0,
    val level: String = "INFO",
    val message: String
)
