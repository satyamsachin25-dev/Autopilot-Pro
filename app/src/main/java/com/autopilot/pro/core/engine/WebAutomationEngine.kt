package com.autopilot.pro.core.engine

import android.content.Context
import android.graphics.Bitmap
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import com.autopilot.pro.core.network.ProxyManager
import com.autopilot.pro.core.stealth.DeviceSpoofer
import com.autopilot.pro.data.local.ActivityLogEntity
import com.autopilot.pro.data.local.AgentMode
import com.autopilot.pro.data.local.AppDatabase
import com.autopilot.pro.data.local.AutomationTask
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.random.Random

class WebAutomationEngine(private val context: Context) {

    private val db = AppDatabase.getInstance(context.applicationContext)
    private val proxyManager = ProxyManager(context.applicationContext)
    private val engineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val activeJobs = mutableListOf<Job>()
    private val activeWebViews = mutableListOf<WebView>()

    @Volatile
    var isRunning: Boolean = false
        private set

    fun startTask(task: AutomationTask) {
        stopAll()
        isRunning = true

        val urls = parseUrls(task.urlsSerialized)
        if (urls.isEmpty()) {
            engineScope.launch {
                log(0, "ERROR", "Task '${task.title}' has no valid URLs.")
            }
            isRunning = false
            return
        }

        val tabs = task.tabCount.coerceIn(1, 6)
        engineScope.launch {
            log(0, "INFO", "Starting task '${task.title}' | Mode: ${task.mode.name} | Tabs: $tabs")
            if (task.autoRotateIpOnBlock) {
                proxyManager.rotateAndApplyProxy()
            }

            for (tabIndex in 1..tabs) {
                val job = launch {
                    runTabLoop(tabIndex, task, urls)
                }
                activeJobs.add(job)
            }
        }
    }

    private suspend fun runTabLoop(
        tabIndex: Int,
        task: AutomationTask,
        urls: List<String>
    ) {
        val webView = createConfiguredWebView(tabIndex, task)
        synchronized(activeWebViews) {
            activeWebViews.add(webView)
        }

        var sessionStartTime = System.currentTimeMillis()
        val sessionResetMs = (task.sessionResetMin.coerceAtLeast(1) * 60_000L)

        try {
            do {
                for (url in urls) {
                    if (!engineScope.isActive || !isRunning) break

                    // Check if session reset interval elapsed
                    if (System.currentTimeMillis() - sessionStartTime >= sessionResetMs) {
                        log(tabIndex, "INFO", "Session reset triggered. Cleaning cache & cookies.")
                        DeviceSpoofer.deepCleanSession(context, webView, task.rootDeepCleanEnabled)
                        withContext(Dispatchers.Main) {
                            DeviceSpoofer.configureStealthWebView(webView, task.envMode, task.deviceSpoofing)
                        }
                        if (task.autoRotateIpOnBlock) {
                            proxyManager.rotateAndApplyProxy()
                        }
                        sessionStartTime = System.currentTimeMillis()
                    }

                    // Load target URL
                    log(tabIndex, "INFO", "Loading: $url")
                    withContext(Dispatchers.Main) {
                        webView.loadUrl(url)
                    }

                    // Execute mode-specific behavior
                    executeModeActions(tabIndex, webView, task)

                    // Wait for refresh interval with slight human jitter
                    val jitterMs = Random.nextLong(500L, 2500L)
                    delay(task.refreshIntervalSec.coerceAtLeast(5) * 1000L + jitterMs)
                }
            } while (task.unlimitedOvernightLoop && engineScope.isActive && isRunning)
        } finally {
            withContext(Dispatchers.Main) {
                webView.stopLoading()
                webView.destroy()
            }
            synchronized(activeWebViews) {
                activeWebViews.remove(webView)
            }
        }
    }

    private suspend fun executeModeActions(
        tabIndex: Int,
        webView: WebView,
        task: AutomationTask
    ) {
        val scrollIntervalMs = task.scrollIntervalSec.coerceAtLeast(3) * 1000L
        delay(3000L) // initial page render wait

        when (task.mode) {
            AgentMode.SCROLL_REFRESH, AgentMode.WEBSITE_VISIT, AgentMode.SMART_BROWSER -> {
                repeat(3) {
                    if (!isRunning) return
                    val scrollPx = Random.nextInt(250, 750)
                    evalJs(webView, "window.scrollBy({ top: $scrollPx, behavior: 'smooth' });")
                    delay(scrollIntervalMs / 3)
                }
            }
            AgentMode.DEEP_RENDER -> {
                evalJs(webView, "window.scrollTo({ top: document.body.scrollHeight, behavior: 'smooth' });")
                delay(scrollIntervalMs)
                evalJs(webView, "window.scrollTo({ top: 0, behavior: 'smooth' });")
            }
            AgentMode.POPUP_AGENT -> {
                val clickScript = """
                    (function() {
                        var links = document.querySelectorAll('a[href]');
                        if (links.length > 0) {
                            var idx = Math.floor(Math.random() * Math.min(links.length, 10));
                            links[idx].click();
                        }
                    })();
                """.trimIndent()
                evalJs(webView, clickScript)
                delay(scrollIntervalMs)
            }
            AgentMode.CUSTOM_JS -> {
                if (task.customJsScript.isNotBlank()) {
                    log(tabIndex, "INFO", "Injecting custom JS script.")
                    evalJs(webView, task.customJsScript)
                }
                delay(scrollIntervalMs)
            }
            AgentMode.WORKFLOW -> {
                evalJs(webView, "window.scrollBy({ top: 400, behavior: 'smooth' });")
                delay(scrollIntervalMs)
            }
        }
    }

    private suspend fun createConfiguredWebView(
        tabIndex: Int,
        task: AutomationTask
    ): WebView = withContext(Dispatchers.Main) {
        WebView(context.applicationContext).apply {
            DeviceSpoofer.configureStealthWebView(this, task.envMode, task.deviceSpoofing)
            webViewClient = object : WebViewClient() {
                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                    super.onPageStarted(view, url, favicon)
                    if (task.deviceSpoofing) {
                        view?.evaluateJavascript(DeviceSpoofer.getAntiFingerprintScript(), null)
                    }
                }

                override fun onReceivedError(
                    view: WebView?,
                    request: WebResourceRequest?,
                    error: WebResourceError?
                ) {
                    super.onReceivedError(view, request, error)
                    if (request?.isForMainFrame == true) {
                        engineScope.launch {
                            log(tabIndex, "WARN", "Load error on ${request.url}: ${error?.description}")
                            if (task.autoRotateIpOnBlock) {
                                proxyManager.rotateAndApplyProxy()
                            }
                        }
                    }
                }
            }
        }
    }

    private suspend fun evalJs(webView: WebView, script: String) {
        withContext(Dispatchers.Main) {
            try {
                webView.evaluateJavascript(script, null)
            } catch (_: Exception) {
            }
        }
    }

    private fun parseUrls(serialized: String): List<String> {
        return serialized
            .split("\n", ",")
            .map { it.trim() }
            .filter { it.startsWith("http://") || it.startsWith("https://") }
    }

    fun stopAll() {
        isRunning = false
        activeJobs.forEach { it.cancel() }
        activeJobs.clear()
        engineScope.launch(Dispatchers.Main) {
            synchronized(activeWebViews) {
                activeWebViews.forEach {
                    it.stopLoading()
                    it.destroy()
                }
                activeWebViews.clear()
            }
        }
    }

    fun release() {
        stopAll()
        engineScope.cancel()
    }

    private suspend fun log(tabIndex: Int, level: String, message: String) {
        try {
            db.appDao().insertLog(
                ActivityLogEntity(tabIndex = tabIndex, level = level, message = message)
            )
        } catch (_: Exception) {
        }
    }
}
