package com.jft.id

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.math.abs

/** Ikon vektor sederhana yang digambar di Canvas. */
object AssistIco {
    fun draw(c: Canvas, name: String, cx: Float, cy: Float, size: Float, color: Int) {
        val k = size / 24f
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            style = Paint.Style.STROKE
            strokeWidth = 2.2f * k
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        fun sx(x: Float) = cx + (x - 12f) * k
        fun sy(y: Float) = cy + (y - 12f) * k
        when (name) {
            "close" -> {
                c.drawLine(sx(6f), sy(6f), sx(18f), sy(18f), p)
                c.drawLine(sx(18f), sy(6f), sx(6f), sy(18f), p)
            }
            "eye" -> {
                val pa = Path().apply {
                    moveTo(sx(2f), cy)
                    quadTo(cx, sy(4f), sx(22f), cy)
                    quadTo(cx, sy(20f), sx(2f), cy)
                }
                c.drawPath(pa, p)
                p.style = Paint.Style.FILL
                c.drawCircle(cx, cy, 2.8f * k, p)
            }
            "send" -> {
                p.style = Paint.Style.FILL
                val pa = Path().apply {
                    moveTo(sx(3f), sy(4f)); lineTo(sx(21f), sy(12f)); lineTo(sx(3f), sy(20f)); lineTo(sx(6f), sy(12f)); close()
                }
                c.drawPath(pa, p)
            }
            "spark" -> {
                p.style = Paint.Style.FILL
                val pa = Path().apply {
                    moveTo(cx, sy(3f))
                    quadTo(cx, cy, sx(21f), cy)
                    quadTo(cx, cy, cx, sy(21f))
                    quadTo(cx, cy, sx(3f), cy)
                    quadTo(cx, cy, cx, sy(3f))
                    close()
                }
                c.drawPath(pa, p)
            }
        }
    }
}

/**
 * Smooth AI versi floating.
 *  - Bulat bisa digeser. Ketuk = buka panel chat.
 *  - Panel: chat dengan Smooth AI (API yang sama, tanpa kuota).
 *  - Tombol "Baca layar": membaca teks yang tampil di layar (lewat Aksesibilitas) dan
 *    mengirimkannya sebagai konteks. Hanya berjalan saat user menekan tombolnya.
 */
class AssistService : AccessibilityService() {

    private val main = Handler(Looper.getMainLooper())
    private var wm: WindowManager? = null
    private var bubble: View? = null
    private var bubbleLp: WindowManager.LayoutParams? = null
    private var panel: View? = null
    private var panelLp: WindowManager.LayoutParams? = null
    private var msgBox: LinearLayout? = null
    private var msgScroll: ScrollView? = null
    private var input: EditText? = null
    private val history = ArrayList<Pair<String, String>>() // role: me, ai, sys, typing
    private var busy = false

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        onChange?.invoke()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}

    override fun onInterrupt() {}

    override fun onUnbind(intent: Intent?): Boolean {
        hideAll()
        instance = null
        onChange?.invoke()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        hideAll()
        instance = null
        super.onDestroy()
    }

    // ---------- tampilkan / sembunyikan ----------

    fun isBubbleShown(): Boolean = bubble != null

    fun showBubble() {
        if (bubble != null) return
        buildBubble()
        onChange?.invoke()
    }

    fun hideBubble() {
        hideAll()
        onChange?.invoke()
    }

    private fun hideAll() {
        closePanel()
        removeView(bubble)
        bubble = null
        bubbleLp = null
    }

    private fun removeView(v: View?) {
        if (v == null) return
        try { wm?.removeViewImmediate(v) } catch (_: Exception) {}
    }

    // ---------- helper tampilan ----------

    private val white = 0xFFFFFFFF.toInt()
    private val muted = 0x99EBEBF5.toInt()
    private val accent = 0xFF0A84FF.toInt()
    private val bubbleGray = 0xFF2C2C2E.toInt()
    private val base = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN

    private fun dp(v: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics)

    private fun dpi(v: Float): Int = dp(v).toInt()

    private fun overlayLp(w: Int, h: Int, flags: Int) = WindowManager.LayoutParams(
        w, h, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, flags, PixelFormat.TRANSLUCENT
    )

    private fun rounded(r: Float, fill: Int, stroke: Int, sw: Int) = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = r
        setColor(fill)
        if (sw > 0) setStroke(sw, stroke)
    }

    private fun oval(fill: Int) = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(fill)
    }

    private fun tv(t: String, sp: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        text = t
        setTextColor(color)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        if (bold) typeface = Typeface.DEFAULT_BOLD
    }

    private inner class IconView(ctx: Context, private val name: String, private val colorFn: () -> Int) : View(ctx) {
        init { setWillNotDraw(false) }
        override fun onDraw(c: Canvas) {
            super.onDraw(c)
            AssistIco.draw(c, name, width / 2f, height / 2f, minOf(width, height).toFloat(), colorFn())
        }
    }

    private fun lpWrap(w: Int = LinearLayout.LayoutParams.WRAP_CONTENT, weight: Float = 0f) =
        LinearLayout.LayoutParams(w, LinearLayout.LayoutParams.WRAP_CONTENT, weight)

    // ---------- bulat ----------

    private fun buildBubble() {
        val w = wm ?: return
        val size = dpi(56f)
        val box = FrameLayout(this)
        val circle = FrameLayout(this).apply {
            background = oval(accent)
            addView(IconView(this@AssistService, "spark") { white }, FrameLayout.LayoutParams(dpi(26f), dpi(26f), Gravity.CENTER))
        }
        box.addView(circle, FrameLayout.LayoutParams(size, size))

        val badge = FrameLayout(this).apply {
            background = oval(0xFFFF3B30.toInt())
            addView(IconView(this@AssistService, "close") { white }, FrameLayout.LayoutParams(dpi(9f), dpi(9f), Gravity.CENTER))
            setOnClickListener { hideBubble() }
        }
        box.addView(badge, FrameLayout.LayoutParams(dpi(20f), dpi(20f), Gravity.TOP or Gravity.END))

        val prefs = getSharedPreferences("assist_prefs", Context.MODE_PRIVATE)
        val lp = overlayLp(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT, base).apply {
            gravity = Gravity.TOP or Gravity.START
            x = prefs.getInt("bx", dpi(16f))
            y = prefs.getInt("by", dpi(220f))
        }

        val slop = ViewConfiguration.get(this).scaledTouchSlop
        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        var dragged = false
        circle.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX; downY = e.rawY
                    startX = lp.x; startY = lp.y
                    dragged = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX
                    val dy = e.rawY - downY
                    if (!dragged && (abs(dx) > slop || abs(dy) > slop)) {
                        dragged = true
                        closePanel()
                    }
                    if (dragged) {
                        lp.x = (startX + dx).toInt()
                        lp.y = (startY + dy).toInt()
                        bubble?.let { try { w.updateViewLayout(it, lp) } catch (_: Exception) {} }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (dragged) {
                        getSharedPreferences("assist_prefs", Context.MODE_PRIVATE).edit()
                            .putInt("bx", lp.x).putInt("by", lp.y).apply()
                    } else {
                        togglePanel()
                    }
                    true
                }
                else -> true
            }
        }

        try {
            w.addView(box, lp)
            bubble = box
            bubbleLp = lp
        } catch (_: Exception) {}
    }

    // ---------- panel chat ----------

    private fun togglePanel() {
        if (panel != null) closePanel() else openPanel()
    }

    private fun openPanel() {
        val w = wm ?: return
        val b = bubbleLp ?: return
        if (panel != null) return
        val root = buildPanel()
        val lp = overlayLp(dpi(310f), WindowManager.LayoutParams.WRAP_CONTENT, base).apply {
            gravity = Gravity.TOP or Gravity.START
        }
        val dm = resources.displayMetrics
        val margin = dpi(10f)
        root.measure(
            View.MeasureSpec.makeMeasureSpec(dpi(310f), View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        val ph = root.measuredHeight
        lp.x = b.x.coerceIn(margin, (dm.widthPixels - dpi(310f) - margin).coerceAtLeast(margin))
        var y = b.y + dpi(64f) + margin
        if (y + ph > dm.heightPixels - margin) y = b.y - ph - margin
        lp.y = y.coerceAtLeast(margin)

        panelLp = lp
        try {
            w.addView(root, lp)
            panel = root
            renderMsgs()
        } catch (_: Exception) {
            panelLp = null
        }
    }

    private fun closePanel() {
        removeView(panel)
        panel = null
        panelLp = null
        msgBox = null
        msgScroll = null
        input = null
    }

    /** Kotak input butuh fokus agar keyboard muncul. Saat tidak diketik, panel dikembalikan jadi tidak fokus. */
    private fun setPanelFocusable(on: Boolean) {
        val lp = panelLp ?: return
        val v = panel ?: return
        lp.flags = if (on) base and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv()
        else base
        try { wm?.updateViewLayout(v, lp) } catch (_: Exception) {}
    }

    private fun buildPanel(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(dp(22f), 0xF5121214.toInt(), 0x26FFFFFF, dpi(1f))
            setPadding(dpi(14f), dpi(12f), dpi(14f), dpi(12f))
        }

        // Header
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(FrameLayout(this).apply {
            background = oval(accent)
            addView(IconView(this@AssistService, "spark") { white }, FrameLayout.LayoutParams(dpi(16f), dpi(16f), Gravity.CENTER))
        }, LinearLayout.LayoutParams(dpi(30f), dpi(30f)).apply { setMargins(0, 0, dpi(10f), 0) })
        val titles = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        titles.addView(tv("Smooth AI", 15f, white, bold = true))
        titles.addView(tv("Tanya apa saja, atau baca layar", 11f, muted))
        header.addView(titles, lpWrap(weight = 1f))
        header.addView(FrameLayout(this).apply {
            background = rounded(dp(15f), 0x1AFFFFFF, 0, 0)
            addView(IconView(this@AssistService, "close") { white }, FrameLayout.LayoutParams(dpi(12f), dpi(12f), Gravity.CENTER))
            setOnClickListener { closePanel() }
        }, LinearLayout.LayoutParams(dpi(30f), dpi(30f)))
        root.addView(header)
        attachDrag(header)

        // Riwayat chat
        val scroll = ScrollView(this)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dpi(10f), 0, dpi(6f))
        }
        msgScroll = scroll
        msgBox = box
        scroll.addView(box)
        root.addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dpi(300f)))

        // Baris bawah: baca layar, input, kirim
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dpi(6f), 0, 0)
        }
        row.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = rounded(dp(14f), 0x1AFFFFFF, 0, 0)
            setPadding(dpi(8f), dpi(6f), dpi(8f), dpi(6f))
            addView(IconView(this@AssistService, "eye") { white }, LinearLayout.LayoutParams(dpi(18f), dpi(18f)))
            addView(tv("Layar", 10f, white, bold = true).apply { gravity = Gravity.CENTER })
            setOnClickListener { readScreenAndAsk() }
        }, LinearLayout.LayoutParams(dpi(52f), dpi(50f)).apply { setMargins(0, 0, dpi(6f), 0) })

        val et = EditText(this).apply {
            hint = "Tulis pertanyaan…"
            setHintTextColor(muted)
            setTextColor(white)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            background = rounded(dp(14f), 0x1AFFFFFF, 0, 0)
            setPadding(dpi(12f), dpi(10f), dpi(12f), dpi(10f))
            maxLines = 3
            setOnFocusChangeListener { _, f -> setPanelFocusable(f) }
        }
        input = et
        row.addView(et, lpWrap(weight = 1f))

        row.addView(FrameLayout(this).apply {
            background = oval(accent)
            addView(IconView(this@AssistService, "send") { white }, FrameLayout.LayoutParams(dpi(16f), dpi(16f), Gravity.CENTER))
            setOnClickListener {
                val q = et.text.toString().trim()
                if (q.isNotEmpty()) {
                    et.setText("")
                    submit(q, false)
                }
            }
        }, LinearLayout.LayoutParams(dpi(44f), dpi(44f)).apply { setMargins(dpi(6f), 0, 0, 0) })
        root.addView(row)
        return root
    }

    /** Pesan chat: user di kanan (biru), AI di kiri (abu), info sistem di tengah. */
    private fun renderMsgs() {
        val box = msgBox ?: return
        box.removeAllViews()
        for ((role, text) in history) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = when (role) {
                    "me" -> Gravity.END
                    "sys" -> Gravity.CENTER
                    else -> Gravity.START
                }
                setPadding(0, dpi(4f), 0, dpi(4f))
            }
            val bubble = when (role) {
                "sys" -> tv(text, 11f, muted).apply { gravity = Gravity.CENTER }
                "typing" -> tv("Smooth AI sedang mengetik…", 12f, muted)
                else -> tv(text, 13f, white).apply {
                    setPadding(dpi(12f), dpi(8f), dpi(12f), dpi(8f))
                    setTextIsSelectable(true)
                    background = rounded(dp(14f), if (role == "me") accent else bubbleGray, 0, 0)
                    maxWidth = dpi(230f)
                }
            }
            row.addView(bubble, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            box.addView(row)
        }
        msgScroll?.post { msgScroll?.fullScroll(View.FOCUS_DOWN) }
    }

    /** Geser panel dengan memegang headernya. */
    private fun attachDrag(handle: View) {
        var dx = 0f
        var dy = 0f
        var sx = 0
        var sy = 0
        handle.setOnTouchListener { _, e ->
            val lp = panelLp ?: return@setOnTouchListener false
            val v = panel ?: return@setOnTouchListener false
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    dx = e.rawX; dy = e.rawY
                    sx = lp.x; sy = lp.y
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    lp.x = sx + (e.rawX - dx).toInt()
                    lp.y = sy + (e.rawY - dy).toInt()
                    try { wm?.updateViewLayout(v, lp) } catch (_: Exception) {}
                    true
                }
                else -> true
            }
        }
    }

    // ---------- kirim & baca layar ----------

    private fun submit(question: String, withScreen: Boolean) {
        if (busy) return
        busy = true
        history.add("me" to question)
        renderMsgs()
        if (!withScreen) {
            send(question, null)
            return
        }
        // Panel disembunyikan sebentar supaya tidak ikut terbaca
        panel?.visibility = View.INVISIBLE
        main.postDelayed({
            val screen = readScreenText()
            panel?.visibility = View.VISIBLE
            history.add("sys" to if (screen.isBlank()) "Tidak ada teks yang terbaca di layar" else "Layar dibaca · ${screen.length} karakter")
            send(question, screen.ifBlank { null })
        }, 250)
    }

    private fun readScreenAndAsk() {
        val typed = input?.text?.toString()?.trim().orEmpty()
        input?.setText("")
        submit(if (typed.isEmpty()) "Jelaskan apa yang ada di layar ini" else typed, true)
    }

    private fun send(question: String, screen: String?) {
        val prompt = if (screen == null) question
        else "Teks yang terlihat di layar pengguna:\n$screen\n\nPertanyaan: $question"
        history.add("typing" to "")
        renderMsgs()
        askAi(prompt) { ans ->
            history.removeAll { it.first == "typing" }
            history.add("ai" to ans)
            busy = false
            renderMsgs()
        }
    }

    /** Teks yang terlihat di layar, dibatasi supaya URL API tidak terlalu panjang. */
    private fun readScreenText(): String {
        val root = rootInActiveWindow ?: return ""
        val out = LinkedHashSet<String>()
        var total = 0
        fun walk(n: AccessibilityNodeInfo?, depth: Int) {
            if (n == null || depth > 60 || total > MAX_SCREEN) return
            val t = n.text?.toString()?.trim()
            val s = if (!t.isNullOrEmpty()) t else n.contentDescription?.toString()?.trim()
            if (!s.isNullOrEmpty() && out.add(s)) total += s.length + 1
            for (i in 0 until n.childCount) {
                if (total > MAX_SCREEN) break
                walk(n.getChild(i), depth + 1)
            }
        }
        walk(root, 0)
        return out.joinToString("\n").take(MAX_SCREEN)
    }

    /** Panggil API Smooth AI di thread terpisah, balas ke main thread. */
    private fun askAi(prompt: String, cb: (String) -> Unit) {
        Thread {
            val reply = try {
                val url = URL(AI_API + URLEncoder.encode(prompt, "UTF-8"))
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    connectTimeout = 15000
                    readTimeout = 60000
                    requestMethod = "GET"
                }
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                conn.disconnect()
                pickAnswer(body)
            } catch (_: Exception) {
                ""
            }
            main.post { cb(reply.ifBlank { "Maaf, AI sedang tidak bisa menjawab. Coba lagi nanti." }) }
        }.start()
    }

    /** Ambil jawaban dari JSON (result/response/…), atau teks mentah kalau bukan JSON. */
    private fun pickAnswer(raw: String): String {
        val t = raw.trim()
        if (t.isEmpty()) return ""
        return try {
            val o = JSONObject(t)
            listOf("result", "response", "answer", "message", "text", "content", "reply", "output")
                .firstNotNullOfOrNull { k -> o.optString(k, "").takeIf { it.isNotBlank() } } ?: t
        } catch (_: Exception) {
            t
        }
    }

    companion object {
        private const val AI_API = "https://bintangapi.my.id/api/aichat/qwen-coder?text="
        private const val MAX_SCREEN = 1500

        @Volatile
        var instance: AssistService? = null

        /** Dipasang bridge agar web tahu saat status berubah. */
        @Volatile
        var onChange: (() -> Unit)? = null
    }
}
