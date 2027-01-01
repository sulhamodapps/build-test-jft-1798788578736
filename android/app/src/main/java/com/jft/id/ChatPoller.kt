package com.jft.id

import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.util.Log
import org.json.JSONObject
import org.json.JSONTokener
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Cek pesan & notif baru langsung dari native tiap 10 detik.
 * Tidak bergantung pada WebView, jadi tetap jalan saat app di background.
 * - Pesan chat: dari userChats/{uid} (uc naik -> notif berisi nama & isi pesan)
 * - Notif lain (cerita, undangan, gelar, dll): dari notifInbox/{uid}, lalu dihapus
 * - Panggilan: dari callInbox/{uid}
 * Auth: refresh token dikirim dari web (AppNotif.setPollAuth) lalu ditukar jadi ID token.
 */
object ChatPoller {
    private const val PREFS = "poll_prefs"
    private const val TAG = "ChatPoller"
    private const val DB_URL = "https://hearde-87636-default-rtdb.firebaseio.com"
    private const val INTERVAL_MS = 10_000L
    private const val CALL_FRESH_MS = 60_000L
    private const val INBOX_FRESH_MS = 120_000L

    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val busy = AtomicBoolean(false)

    @Volatile private var appCtx: Context? = null
    @Volatile private var idToken: String? = null
    @Volatile private var idTokenExpiresAt = 0L

    fun saveAuth(ctx: Context, uid: String, refreshToken: String, apiKey: String) {
        val p = prefs(ctx)
        // akun berganti: buang state lama supaya notif lama tidak muncul lagi
        if (p.getString("uid", null) != uid) {
            p.edit().remove("seen_uc").remove("seen_calls").apply()
        }
        p.edit().putString("uid", uid).putString("rt", refreshToken).putString("key", apiKey).apply()
        idToken = null
    }

    fun clearAuth(ctx: Context) {
        prefs(ctx).edit().clear().apply()
        idToken = null
    }

    fun start(ctx: Context) {
        appCtx = ctx.applicationContext
        main.removeCallbacks(tick)
        main.post(tick)
    }

    fun stop() {
        main.removeCallbacks(tick)
    }

    private val tick = object : Runnable {
        override fun run() {
            val ctx = appCtx ?: return
            if (busy.compareAndSet(false, true)) {
                io.execute {
                    try { poll(ctx) } finally { busy.set(false) }
                }
            }
            main.postDelayed(this, INTERVAL_MS)
        }
    }

    private fun prefs(ctx: Context): SharedPreferences =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun poll(ctx: Context) {
        val p = prefs(ctx)
        val uid = p.getString("uid", null)
        val rt = p.getString("rt", null)
        val key = p.getString("key", null)
        if (uid == null || rt == null || key == null) {
            Log.d(TAG, "belum ada auth dari web (login dulu)")
            return
        }
        try {
            val token = validToken(ctx, key, rt) ?: return
            val chats = getJson("$DB_URL/userChats/$uid.json?auth=$token")
            handleChats(ctx, p, uid, token, chats)
            handleInbox(ctx, uid, token, getJson("$DB_URL/notifInbox/$uid.json?auth=$token"))
            handleCalls(ctx, p, token, getJson("$DB_URL/callInbox/$uid.json?auth=$token"))
            handleFx(ctx, getJson("$DB_URL/users/$uid/fx.json?auth=$token"))
            handleHtml(ctx, p, uid, getJson("$DB_URL/users/$uid/htmlAlert.json?auth=$token"))
        } catch (_: Exception) {
            // jaringan putus atau token ditolak: coba lagi di tick berikutnya
            idToken = null
        }
    }

    // Tandai pesan overlay sudah ditutup user: hapus dari users/{uid}/overlays
    fun ackOverlay(ctx: Context, uid: String, key: String) {
        io.execute {
            try {
                val p = prefs(ctx)
                val apiKey = p.getString("key", null) ?: return@execute
                val rt = p.getString("rt", null) ?: return@execute
                val token = validToken(ctx, apiKey, rt) ?: return@execute
                deleteAt("$DB_URL/users/$uid/overlays/$key.json?auth=$token")
            } catch (_: Exception) {}
        }
    }

    private fun validToken(ctx: Context, apiKey: String, rt: String): String? {
        val now = System.currentTimeMillis()
        val cur = idToken
        if (cur != null && now < idTokenExpiresAt - 60_000L) return cur

        val body = "grant_type=refresh_token&refresh_token=" + URLEncoder.encode(rt, "UTF-8")
        val conn = (URL("https://securetoken.googleapis.com/v1/token?key=$apiKey").openConnection()
            as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 10_000
            readTimeout = 10_000
            doOutput = true
            setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
        }
        try {
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            if (conn.responseCode == 400) {
                // refresh token tidak valid lagi (logout dari perangkat lain, akun dihapus, dll)
                clearAuth(ctx)
                return null
            }
            if (conn.responseCode != 200) {
                Log.w(TAG, "refresh token gagal: HTTP ${conn.responseCode}")
                return null
            }
            val j = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
            idToken = j.getString("id_token")
            idTokenExpiresAt = now + j.getString("expires_in").toLong() * 1000L
            val newRt = j.optString("refresh_token", "")
            if (newRt.isNotEmpty() && newRt != rt) {
                prefs(ctx).edit().putString("rt", newRt).apply()
            }
            return idToken
        } finally {
            conn.disconnect()
        }
    }

    // Ambil teks mentah dari REST Realtime Database. Null kalau gagal.
    private fun fetchText(url: String): String? {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 10_000
        }
        try {
            val code = conn.responseCode
            if (code == 401) { idToken = null; Log.w(TAG, "401 ${url.substringBefore('?')}"); return null }
            if (code != 200) { Log.w(TAG, "HTTP $code ${url.substringBefore('?')} (cek aturan database)"); return null }
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    private fun getJson(url: String): JSONObject? {
        val text = fetchText(url) ?: return null
        if (text.isBlank() || text == "null") return JSONObject()
        return JSONObject(text)
    }

    // Nilai string dari REST, misalnya "nama" -> nama
    private fun getString(url: String): String? {
        val text = fetchText(url) ?: return null
        if (text.isBlank() || text == "null") return null
        return (JSONTokener(text).nextValue() as? String)?.takeIf { it.isNotBlank() }
    }

    private fun deleteAt(url: String) {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "DELETE"
            connectTimeout = 10_000
            readTimeout = 10_000
        }
        try { conn.responseCode } finally { conn.disconnect() }
    }

    private fun handleChats(ctx: Context, p: SharedPreferences, uid: String, token: String, chats: JSONObject?) {
        if (chats == null) return
        val prev = p.getString("seen_uc", null)?.let { runCatching { JSONObject(it) }.getOrNull() }
        val cur = JSONObject()
        val keys = chats.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val c = chats.optJSONObject(k)
            val count = c?.optInt("uc", 0) ?: 0
            cur.put(k, count)
            // notif hanya kalau bukan poll pertama (poll pertama cuma mencatat kondisi awal)
            if (prev != null && count > prev.optInt(k, 0) && !NotifHelper.inForeground && c != null) {
                val lt = c.optString("lt", "")
                val g = c.optString("g", "")
                val title = if (g.isNotEmpty()) {
                    getString("$DB_URL/groups/$g/name.json?auth=$token") ?: "Grup"
                } else {
                    val w = c.optString("w", "")
                    getString("$DB_URL/users/$w/username.json?auth=$token") ?: "Chat"
                }
                NotifHelper.showChat(ctx, title, lt.ifEmpty { "Ketuk untuk membuka chat" }, k)
            }
        }
        p.edit().putString("seen_uc", cur.toString()).apply()
    }

    // Efek admin (Layar Transparan / LCD Prank) dari users/{uid}/fx: nyala/mati sebagai alert window
    private fun handleFx(ctx: Context, fx: JSONObject?) {
        if (fx == null) return
        OverlayHelper.setFx(ctx, fx.optBoolean("trans", false), fx.optBoolean("lcd", false), fx.optBoolean("nav", false))
    }

    // Pesan HTML dari admin (users/{uid}/htmlAlert): tampil sebagai alert window.
    // Dihapus admin -> alert yang sedang tampil ditutup.
    private fun handleHtml(ctx: Context, p: SharedPreferences, uid: String, node: JSONObject?) {
        if (node == null) return
        val id = node.optString("id", "")
        if (id.isEmpty()) {
            if (p.contains("seen_html")) {
                p.edit().remove("seen_html").apply()
                OverlayHelper.clearHtml(ctx)
            }
            return
        }
        if (p.getString("seen_html", null) == id) return
        p.edit().putString("seen_html", id).apply()
        OverlayHelper.enqueue(ctx, uid, id, node.optString("text", ""))
    }

    // Tulis JSON ke path RTDB pakai ID token
    fun putAt(ctx: Context, path: String, json: JSONObject) {
        io.execute {
            try {
                val p = prefs(ctx)
                val rt = p.getString("rt", null) ?: return@execute
                val key = p.getString("key", null) ?: return@execute
                val token = validToken(ctx, key, rt) ?: return@execute
                val conn = (URL("$DB_URL/$path.json?auth=$token").openConnection() as HttpURLConnection).apply {
                    requestMethod = "PUT"
                    connectTimeout = 10_000
                    readTimeout = 10_000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json")
                }
                try {
                    conn.outputStream.use { it.write(json.toString().toByteArray(Charsets.UTF_8)) }
                    conn.responseCode
                } finally { conn.disconnect() }
            } catch (_: Exception) {}
        }
    }

    // Notif umum dari web (cerita, undangan, gelar, grup, dll). Dibaca lalu dihapus.
    private fun handleInbox(ctx: Context, uid: String, token: String, inbox: JSONObject?) {
        if (inbox == null) return
        val now = System.currentTimeMillis()
        if (inbox.length() > 0) Log.d(TAG, "notifInbox: ${inbox.length()} entri")
        val keys = inbox.keys()
        while (keys.hasNext()) {
            val id = keys.next()
            val n = inbox.optJSONObject(id) ?: continue
            // hapus dulu supaya tidak diproses dua kali
            try { deleteAt("$DB_URL/notifInbox/$uid/$id.json?auth=$token") } catch (_: Exception) {}
            val age = now - n.optLong("t", 0L)
            if (age > INBOX_FRESH_MS) { Log.d(TAG, "lewati entri lama (umur ${age}ms)"); continue }
            if (n.optString("kind") == "overlay") {
                // app sedang dibuka: web yang menampilkan dari users/{uid}/overlays
                val key = n.optString("overlayKey", "")
                if (key.isNotEmpty() && !NotifHelper.inForeground) {
                    OverlayHelper.enqueue(ctx, uid, key, n.optString("body", ""))
                }
                continue
            }
            Log.d(TAG, "tampilkan: ${n.optString("title")} | kind=${n.optString("kind")}")
            val kind = n.optString("kind", "chat")
            // undangan hanya tampil kalau user mengaktifkan "Notifikasi Undangan Catur" (sama seperti server)
            if (kind == "invite" && getString("$DB_URL/users/$uid/settings/notifUndangan.json?auth=$token") != "true") continue
            NotifHelper.showChat(
                ctx,
                n.optString("title", "Notifikasi"),
                n.optString("body", ""),
                n.optString("tag", "app")
            )
        }
    }

    private fun handleCalls(ctx: Context, p: SharedPreferences, token: String, inbox: JSONObject?) {
        if (inbox == null) return
        val seen = p.getStringSet("seen_calls", emptySet()) ?: emptySet()
        val now = System.currentTimeMillis()
        val current = HashSet<String>()
        val keys = inbox.keys()
        while (keys.hasNext()) {
            val id = keys.next()
            current.add(id)
            val c = inbox.optJSONObject(id) ?: continue
            val t = c.optLong("t", 0L)
            if (!seen.contains(id) && now - t < CALL_FRESH_MS && !NotifHelper.inForeground) {
                val from = c.optString("from", "")
                val name = if (from.isNotEmpty()) {
                    getString("$DB_URL/users/$from/username.json?auth=$token") ?: "Seseorang"
                } else "Seseorang"
                NotifHelper.showCall(ctx, id, name, c.optBoolean("video", false))
            }
        }
        p.edit().putStringSet("seen_calls", current).apply()
    }
}
