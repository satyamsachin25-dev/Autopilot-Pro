package com.autopilot.pro.core.stealth

import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView
import com.autopilot.pro.core.privilege.PrivilegeManager
import com.autopilot.pro.core.privilege.PrivilegeMode
import com.autopilot.pro.data.local.EnvMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.random.Random

object DeviceSpoofer {

    private val mobileUserAgents = listOf(
        "Mozilla/5.0 (Linux; Android 14; Pixel 8 Pro) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Mobile Safari/537.36",
        "Mozilla/5.0 (Linux; Android 13; SM-S918B) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/127.0.0.0 Mobile Safari/537.36",
        "Mozilla/5.0 (Linux; Android 14; OnePlus 12) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/129.0.0.0 Mobile Safari/537.36",
        "Mozilla/5.0 (iPhone; CPU iPhone OS 17_6 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.6 Mobile/15E148 Safari/604.1"
    )

    private val desktopUserAgents = listOf(
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Safari/537.36",
        "Mozilla/5.0 (Macintosh; Intel Mac OS X 14_6_1) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Safari/537.36",
        "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/127.0.0.0 Safari/537.36"
    )

    fun pickUserAgent(envMode: EnvMode): String {
        return when (envMode) {
            EnvMode.MOBILE -> mobileUserAgents.random()
            EnvMode.DESKTOP -> desktopUserAgents.random()
            EnvMode.AUTO_MIX -> if (Random.nextBoolean()) mobileUserAgents.random() else desktopUserAgents.random()
        }
    }

    /**
     * JavaScript payload injected on page start to mask automation signals.
     */
    fun getAntiFingerprintScript(): String = """
        (function() {
            try {
                Object.defineProperty(navigator, 'webdriver', { get: () => undefined });
                Object.defineProperty(navigator, 'languages', { get: () => ['en-US', 'en'] });
                Object.defineProperty(navigator, 'hardwareConcurrency', { get: () => ${listOf(4, 6, 8).random()} });
                window.chrome = window.chrome || { runtime: {} };
            } catch (e) {}
        })();
    """.trimIndent()

    /**
     * Applies stealth settings and random User-Agent to a WebView instance.
     */
    fun configureStealthWebView(webView: WebView, envMode: EnvMode, enableSpoofing: Boolean) {
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            useWideViewPort = true
            loadWithOverviewMode = true
            mediaPlaybackRequiresUserGesture = false
            if (enableSpoofing) {
                userAgentString = pickUserAgent(envMode)
            }
        }
    }

    /**
     * Clears WebView cookies, storage, and cache. Uses Root deep clean when enabled.
     */
    suspend fun deepCleanSession(context: Context, webView: WebView?, rootDeepClean: Boolean) {
        withContext(Dispatchers.Main) {
            CookieManager.getInstance().removeAllCookies(null)
            CookieManager.getInstance().flush()
            WebStorage.getInstance().deleteAllData()
            webView?.clearCache(true)
            webView?.clearHistory()
            webView?.clearFormData()
        }

        if (rootDeepClean && PrivilegeManager.currentMode == PrivilegeMode.ROOT_MAGISK) {
            val pkg = context.packageName
            PrivilegeManager.executeCommand("rm -rf /data/data/$pkg/cache/* /data/data/$pkg/app_webview/Cache/*")
        }
    }
}
