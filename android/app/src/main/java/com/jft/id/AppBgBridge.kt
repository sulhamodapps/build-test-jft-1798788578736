package com.jft.id

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.webkit.JavascriptInterface

/**
 * Jembatan fitur latar belakang: window.AppBg
 */
class AppBgBridge(private val act: MainActivity) {

    private fun refreshSoon() {
        Handler(Looper.getMainLooper()).postDelayed({ act.refreshWebPerm() }, 600)
    }

    @JavascriptInterface
    fun isRunning(): Boolean = KeepAliveService.running

    @JavascriptInterface
    fun mode(): String = KeepAliveService.mode(act)

    @JavascriptInterface
    fun start(m: String) {
        act.runOnUiThread { KeepAliveService.setMode(act, m); refreshSoon() }
    }

    @JavascriptInterface
    fun setMode(m: String) {
        act.runOnUiThread { KeepAliveService.setMode(act, m); refreshSoon() }
    }

    @JavascriptInterface
    fun stop() {
        act.runOnUiThread { KeepAliveService.stop(act); refreshSoon() }
    }

    @JavascriptInterface
    fun batteryOk(): Boolean {
        val pm = act.getSystemService(Context.POWER_SERVICE) as PowerManager
        return pm.isIgnoringBatteryOptimizations(act.packageName)
    }

    @JavascriptInterface
    fun requestBattery() {
        act.runOnUiThread { act.requestBatteryExemption() }
    }

    @JavascriptInterface
    fun openBatterySettings() {
        act.runOnUiThread { act.openBatterySettings() }
    }
}
