package com.autopilot.pro.core.network

import android.content.Context
import androidx.webkit.ProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.WebViewFeature
import com.autopilot.pro.core.privilege.PrivilegeManager
import com.autopilot.pro.core.privilege.PrivilegeMode
import com.autopilot.pro.data.local.ActivityLogEntity
import com.autopilot.pro.data.local.AppDatabase
import com.autopilot.pro.data.local.ProxyProfile
import com.autopilot.pro.data.local.ProxyProtocol
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.Executors

class ProxyManager(private val context: Context) {

    private val db = AppDatabase.getInstance(context.applicationContext)
    private val executor = Executors.newSingleThreadExecutor()

    @Volatile
    var activeProxy: ProxyProfile? = null
        private set

    /**
     * Picks the lowest-latency active proxy, verifies connectivity, and applies it.
     */
    suspend fun rotateAndApplyProxy(): ProxyProfile? = withContext(Dispatchers.IO) {
        val candidates = db.appDao().getActiveProxies()
        for (proxy in candidates) {
            val latency = measureLatency(proxy.host, proxy.port)
            if (latency > 0) {
                val updated = proxy.copy(
                    latencyMs = latency,
                    lastVerifiedAt = System.currentTimeMillis()
                )
                db.appDao().upsertProxy(updated)
                val applied = applyProxy(updated)
                if (applied) {
                    activeProxy = updated
                    log("INFO", "Proxy active: ${updated.name} (${updated.host}:${updated.port}) | ${latency}ms")
                    return@withContext updated
                }
            } else {
                db.appDao().markProxyBlocked(proxy.id, true)
                log("WARN", "Proxy unreachable, marked blocked: ${proxy.name}")
            }
        }
        activeProxy = null
        log("ERROR", "No working proxy available.")
        null
    }

    suspend fun applyProxy(proxy: ProxyProfile): Boolean = withContext(Dispatchers.IO) {
        val scheme = when (proxy.protocol) {
            ProxyProtocol.SOCKS5 -> "socks5"
            else -> "http"
        }
        val proxyUrl = "$scheme://${proxy.host}:${proxy.port}"

        // 1. Apply to WebView via AndroidX ProxyController if supported
        if (WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) {
            val config = ProxyConfig.Builder()
                .addProxyRule(proxyUrl)
                .addDirect()
                .build()
            ProxyController.getInstance().setProxyOverride(config, executor) {}
        }

        // 2. If Root or Shizuku is available, also set system-level HTTP proxy
        if (PrivilegeManager.currentMode != PrivilegeMode.STANDARD &&
            proxy.protocol == ProxyProtocol.RESIDENTIAL_HTTP
        ) {
            PrivilegeManager.executeCommand("settings put global http_proxy ${proxy.host}:${proxy.port}")
        }
        true
    }

    suspend fun clearProxy() = withContext(Dispatchers.IO) {
        if (WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) {
            ProxyController.getInstance().clearProxyOverride(executor) {}
        }
        if (PrivilegeManager.currentMode != PrivilegeMode.STANDARD) {
            PrivilegeManager.executeCommand("settings put global http_proxy :0")
        }
        activeProxy = null
        log("INFO", "Proxy cleared.")
    }

    private fun measureLatency(host: String, port: Int, timeoutMs: Int = 3500): Int {
        val start = System.currentTimeMillis()
        return try {
            Socket().use { socket ->
                socket.connect(InetSocketAddress(host, port), timeoutMs)
            }
            (System.currentTimeMillis() - start).toInt().coerceAtLeast(1)
        } catch (_: Exception) {
            -1
        }
    }

    private suspend fun log(level: String, message: String) {
        try {
            db.appDao().insertLog(ActivityLogEntity(level = level, message = message))
        } catch (_: Exception) {
        }
    }
}
