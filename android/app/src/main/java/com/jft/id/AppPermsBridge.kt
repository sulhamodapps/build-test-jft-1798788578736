package com.jft.id

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.webkit.JavascriptInterface
import androidx.core.content.ContextCompat
import org.json.JSONObject

/**
 * Jembatan izin native: window.AppPerms
 * status() -> JSON {mic, camera, notif, fullscreen, storage}
 * request(nama), openSettings()
 */
class AppPermsBridge(private val act: MainActivity) {

    private fun granted(p: String) =
        ContextCompat.checkSelfPermission(act, p) == PackageManager.PERMISSION_GRANTED

    @JavascriptInterface
    fun status(): String {
        val o = JSONObject()
        o.put("mic", granted(Manifest.permission.RECORD_AUDIO))
        o.put("camera", granted(Manifest.permission.CAMERA))
        o.put("notif", NotifHelper.canPost(act))
        o.put("fullscreen", fullScreenOk())
        o.put("storage", act.hasStoragePermission())
        o.put("overlay", OverlayHelper.canDraw(act))
        return o.toString()
    }

    private fun fullScreenOk(): Boolean {
        if (Build.VERSION.SDK_INT < 34) return true
        val nm = act.getSystemService(android.app.NotificationManager::class.java) ?: return false
        return nm.canUseFullScreenIntent()
    }

    @JavascriptInterface
    fun request(name: String) {
        act.runOnUiThread { act.requestPerm(name) }
    }

    @JavascriptInterface
    fun openSettings() {
        act.runOnUiThread { act.openAppSettings() }
    }
}
