package com.jft.id

import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

/**
 * Terima push FCM. Pesan dikirim sebagai data message, jadi tetap diproses walau app ditutup.
 */
class AppMessagingService : FirebaseMessagingService() {

    override fun onNewToken(token: String) {
        NotifHelper.saveToken(this, token)
        MainActivity.pushTokenToWeb(token)
    }

    override fun onMessageReceived(message: RemoteMessage) {
        // Notif sekarang hanya ditampilkan oleh ChatPoller (native), supaya tidak dobel.
        // FCM tetap dipakai untuk menerima token; pesan push tidak ditampilkan lagi di sini.
    }
}
