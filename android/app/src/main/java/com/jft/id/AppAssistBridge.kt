package com.jft.id

import android.content.Intent
import android.provider.Settings
import android.webkit.JavascriptInterface
import org.json.JSONObject

/**
 * Jembatan Smooth AI floating: window.AppAssist
 *  state() -> JSON {enabled, shown}
 *  show(), hide(), openAccessibility()
 */
class AppAssistBridge(private val act: MainActivity) {

    init {
        AssistService.onChange = { act.refreshWebPerm() }
    }

    @JavascriptInterface
    fun state(): String {
        val s = AssistService.instance
        val o = JSONObject()
        o.put("enabled", s != null)
        o.put("shown", s?.isBubbleShown() ?: false)
        return o.toString()
    }

    @JavascriptInterface
    fun show() {
        act.runOnUiThread { AssistService.instance?.showBubble() }
    }

    @JavascriptInterface
    fun hide() {
        act.runOnUiThread { AssistService.instance?.hideBubble() }
    }

    @JavascriptInterface
    fun openAccessibility() {
        act.runOnUiThread {
            try {
                act.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (_: Exception) {
                act.openAppSettings()
            }
        }
    }
}
