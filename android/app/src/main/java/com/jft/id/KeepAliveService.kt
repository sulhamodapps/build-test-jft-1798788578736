package com.jft.id

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import androidx.core.app.NotificationCompat

/**
 * Foreground service agar app tetap hidup di latar belakang.
 * Mode "sticky": tidak pernah lepas. Mode "25h": berhenti otomatis setelah 25 jam.
 */
class KeepAliveService : Service() {

    private val handler = Handler(Looper.getMainLooper())
    private val autoStop = Runnable { shutDown() }
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onCreate() {
        super.onCreate()
        val pm = getSystemService(POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "SyncXxx:KeepAliveLock"
        ).apply {
            setReferenceCounted(false)
            acquire() // CPU tetap hidup walau layar mati
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            shutDown()
            return START_NOT_STICKY
        }

        createChannel()
        val stopPi = PendingIntent.getService(
            this, 1,
            Intent(this, KeepAliveService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val openPi = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val n = NotificationCompat.Builder(this, CH_BG)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Test JFT aktif di latar belakang")
            .setContentText(
                when (mode(this)) {
                    MODE_25H -> "Berhenti otomatis setelah 25 jam"
                    MODE_24H -> "Berhenti otomatis setelah 24 jam"
                    else -> "Pesan dan panggilan tetap masuk"
                }
            )
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(openPi)
            .addAction(0, "Hentikan", stopPi)
            .build()

        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIF_ID, n)
        }
        running = true
        ChatPoller.start(this)                       // <<< TAMBAH: cek pesan tiap 10 detik
        handler.removeCallbacks(autoStop)
        autoStopDelayMs(mode(this))?.let { handler.postDelayed(autoStop, it) }
        return START_STICKY
    }

    private fun shutDown() {
        handler.removeCallbacks(autoStop)
        running = false
        @Suppress("DEPRECATION")
        stopForeground(true)
        stopSelf()
    }

    override fun onDestroy() {
        ChatPoller.stop()                            // <<< TAMBAH
        handler.removeCallbacks(autoStop)
        running = false
        wakeLock?.let { if (it.isHeld) it.release() }
        super.onDestroy()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(
            NotificationChannel(CH_BG, "Latar belakang", NotificationManager.IMPORTANCE_LOW)
                .apply { description = "Status app berjalan di latar belakang" }
        )
    }

    companion object {
        const val ACTION_STOP = "com.jft.id.STOP_BG"
        const val CH_BG = "background_run"
        const val NOTIF_ID = 3001
        const val MODE_STICKY = "sticky"
        const val MODE_24H = "24h"   // legacy, tetap didukung
        const val MODE_25H = "25h"   // mode untuk target 25 jam

        @Volatile
        var running = false

        fun mode(ctx: Context): String =
            ctx.getSharedPreferences("bg_prefs", Context.MODE_PRIVATE)
                .getString("mode", MODE_STICKY) ?: MODE_STICKY

        fun setMode(ctx: Context, m: String) {
            ctx.getSharedPreferences("bg_prefs", Context.MODE_PRIVATE)
                .edit().putString("mode", m).apply()
            start(ctx)
        }

        fun start(ctx: Context) {
            val i = Intent(ctx, KeepAliveService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) ctx.startForegroundService(i)
            else ctx.startService(i)
        }

        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, KeepAliveService::class.java))
            running = false
        }

        private fun autoStopDelayMs(m: String): Long? = when (m) {
            MODE_25H -> 25L * 60 * 60 * 1000
            MODE_24H -> 24L * 60 * 60 * 1000
            else -> null
        }
    }
}