package com.jft.id

import android.webkit.JavascriptInterface
import com.google.firebase.messaging.FirebaseMessaging

/**
 * Jembatan dari index.html ke native: window.AppNotif
 */
class AppNotifBridge(private val act: MainActivity) {

    @JavascriptInterface
    fun getToken(): String = NotifHelper.savedToken(act) ?: ""

    @JavascriptInterface
    fun requestToken() {
        try {
            FirebaseMessaging.getInstance().token.addOnSuccessListener { t ->
                NotifHelper.saveToken(act, t)
                MainActivity.pushTokenToWeb(t)
            }
        } catch (_: Exception) {
            // google-services.json belum ada: FCM dilewati
        }
    }

    @JavascriptInterface
    fun canNotify(): Boolean = NotifHelper.canPost(act)

    @JavascriptInterface
    fun requestPermission() {
        act.runOnUiThread { act.requestNotifPermission() }
    }

    // Dipanggil web saat chat dibuka/ditutup
    @JavascriptInterface
    fun setActiveChat(key: String) {
        NotifHelper.activeChat = key
    }

    // Notif pesan dari web (fallback saat FCM belum aktif, dan tetap dipakai saat app hidup di background)
    @JavascriptInterface
    fun showLocalChat(title: String, body: String, tag: String) {
        NotifHelper.showChat(act, title, body, tag)
    }

    @JavascriptInterface
    fun showLocalCall(callId: String, name: String, video: Boolean) {
        NotifHelper.showCall(act, callId, name, video)
    }

    // Dipanggil web setelah login: kirim refresh token supaya native bisa cek pesan tiap 10 detik
    @JavascriptInterface
    fun setPollAuth(uid: String, refreshToken: String, apiKey: String) {
        ChatPoller.saveAuth(act, uid, refreshToken, apiKey)
    }

    // Dipanggil web saat logout
    @JavascriptInterface
    fun clearPollAuth() {
        ChatPoller.clearAuth(act)
    }

    @JavascriptInterface
    fun askNotifOnce() {
        act.runOnUiThread { act.askAllOnce() }
    }
}
