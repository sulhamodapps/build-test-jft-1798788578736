package com.jft.id

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.Html
import android.util.Log
import java.util.Random
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.webkit.WebView
import android.widget.TextView

/**
 * Pop-up pesan admin di atas aplikasi lain (SYSTEM_ALERT_WINDOW).
 * - Hanya tampil kalau user sudah memberi izin "Tampil di atas aplikasi lain".
 * - Tanpa izin: jadi notifikasi biasa. Pesan tetap ada di users/{uid}/overlays,
 *   jadi muncul di dalam app saat dibuka.
 * - Pesan ditutup dengan tombol Oke, lalu dihapus dari database.
 */
object OverlayHelper {
    private const val TAG = "OverlayHelper"
    private val main = Handler(Looper.getMainLooper())
    private val queue = ArrayDeque<Item>()
    private var shownView: View? = null
    private var shownWeb: WebView? = null
    private var wm: WindowManager? = null

    class Item(val uid: String, val key: String, val text: String)

    fun canDraw(ctx: Context): Boolean = Settings.canDrawOverlays(ctx)

    // Dipanggil dari ChatPoller (thread background)
    fun enqueue(ctx: Context, uid: String, key: String, text: String) {
        val app = ctx.applicationContext
        main.post {
            if (!canDraw(app)) {
                NotifHelper.showChat(app, "Pesan dari Admin", toPlain(text), "admin_msg")
                return@post
            }
            queue.addLast(Item(uid, key, text))
            if (shownView == null) showNext(app)
        }
    }

    @SuppressLint("NewApi")
    private fun showNext(app: Context) {
        val item = queue.removeFirstOrNull() ?: return
        val w = app.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val type = if (Build.VERSION.SDK_INT >= 26) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            type,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        )
        try {
            val root = buildView(app, item)
            w.addView(root, lp)
            shownView = root
            wm = w
        } catch (e: Exception) {
            Log.w(TAG, "gagal menampilkan overlay: ${e.message}")
            NotifHelper.showChat(app, "Pesan dari Admin", toPlain(item.text), "admin_msg")
            showNext(app)
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun buildView(app: Context, item: Item): View {
        val root = FrameLayout(app).apply {
            setBackgroundColor(0xFFFFFFFF.toInt())
            isClickable = true
        }
        // HTML ditampilkan persis seperti yang dikirim admin, full layar.
        val web = WebView(app).apply {
            setBackgroundColor(0xFFFFFFFF.toInt())
            settings.javaScriptEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            loadDataWithBaseURL(null, item.text, "text/html", "UTF-8", null)
        }
        shownWeb = web
        val ok = TextView(app).apply {
            text = "Oke"
            setTextColor(0xFFFFFFFF.toInt())
            textSize = 17f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                setColor(0xFF0A84FF.toInt())
                cornerRadius = dp(app, 14).toFloat()
            }
            setPadding(dp(app, 36), dp(app, 12), dp(app, 36), dp(app, 12))
            isClickable = true
            setOnClickListener { dismiss(app, item) }
        }
        root.addView(web, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        root.addView(ok, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = dp(app, 28) })
        return root
    }

    private fun dismiss(app: Context, item: Item) {
        removeView()
        ChatPoller.ackOverlay(app, item.uid, item.key)
        showNext(app)
    }

    private fun removeView() {
        val v = shownView ?: return
        try { wm?.removeView(v) } catch (_: Exception) {}
        shownView = null
        shownWeb?.let { try { it.stopLoading(); it.destroy() } catch (_: Exception) {} }
        shownWeb = null
    }

    // HTML dasar (b, i, br, a, font, dll) jadi teks berformat. Script dan CSS tidak dijalankan.
    @Suppress("DEPRECATION")
    private fun toSpanned(s: String): CharSequence =
        if (Build.VERSION.SDK_INT >= 24) Html.fromHtml(s, Html.FROM_HTML_MODE_COMPACT) else Html.fromHtml(s)

    fun toPlain(s: String): String = toSpanned(s).toString().trim()

    // Efek admin: Layar Transparan (kunci sentuh) dan LCD Prank (garis warna-warni, tidak menghalangi sentuh)
    private var fxTransView: View? = null
    private var fxLcdView: View? = null

    private var fxNavView: View? = null

    private const val NAV_HTML = """<html lang="en"><head>
    <meta charset="UTF-8">
    <meta name="viewport" content="user-scalable=no">
    <title>hii</title>
    <style>
        body {
            background: #131115;
        }
        #c1 {
            background: #fbf7fe;
        }
        #btn {
            position: fixed;
            left: 0px;
            top: 0px;
            z-index: 10;
        }
        #c1 {
            position: fixed;
            left: 0px;
            top: 0px;
        }
        #main {
            transform-origin: 0px 0px;
            position: fixed;
            left: 0px;
            top: 0px;
        }
        #config {
            position: fixed;
            left: 0px;
            top: 30px;
            display: none;
            z-index: 10;
        }
    </style>
</head>
<body style="overflow-x:hidden;overflow-y:hidden">
<div id="main">
    <canvas id="c1" width="1024" height="1024">
        <span>不支持canvas浏览器</span>
    </canvas>
</div>
    <button id="btn"></button>
    <div id="config">
        <textarea name="" id="kernel" cols="30" rows="10"></textarea>
        <br>
        <button id="apply">APPLY</button>
        <button id="cancle">CANCLE</button>
    </div>
    <script>
    var cx, cy;
    var glposition;
    var glright;
    var glforward;
    var glup;
    var glorigin;
    var glx;
    var gly;
    var gllen;
    var canvas;
    var gl;
    var date = new Date();
    var md = 0,mx,my;
    var t2,t1 = date.getTime();
    var mx = 0, my = 0, mx1 = 0, my1 = 0, lasttimen = 0;
    var ml = 0, mr = 0, mm = 0;
    var len = 1.6;
    var ang1 = 2.8;
    var ang2 = 0.4;
    var cenx = 0.0;
    var ceny = 0.0;
    var cenz = 0.0;
        var KERNEL = "float kernal(vec3 ver){\n" +
            "   vec3 a;\n" +
            "float b,c,d,e;\n" +
            "   a=ver;\n" +
            "   for(int i=0;i<5;i++){\n" +
            "       b=length(a);\n" +
            "       c=atan(a.y,a.x)*8.0;\n" +
            "       e=1.0/b;\n" +
            "       d=acos(a.z/b)*8.0;\n" +
            "       b=pow(b,8.0);\n" +
            "       a=vec3(b*sin(d)*cos(c),b*sin(d)*sin(c),b*cos(d))+ver;\n" +
            "       if(b>6.0){\n" +
            "           break;\n" +
            "       }\n" +
            "   }" +
            "   return 4.0-a.x*a.x-a.y*a.y-a.z*a.z;" +
            "}";
    var vertshade;
    var fragshader;
    var shaderProgram;
    
    function ontimer() {
        ang1+=0.01;
        draw();
        window.requestAnimationFrame(ontimer);
    }
    
    document.addEventListener("mousedown", function (ev) {
        var oEvent = ev || event;
        if (oEvent.button == 0) { ml = 1; mm = 0; }
        if (oEvent.button == 2) { mr = 1; mm = 0; }
        mx = oEvent.clientX; my = oEvent.clientY;
    }, false);
    document.addEventListener("mouseup", function (ev) {
        var oEvent = ev || event;
        if (oEvent.button == 0) ml = 0;
        if (oEvent.button == 2) mr = 0;
    }, false);
    document.addEventListener("mousemove", function (ev) {
        var oEvent = ev || event;
        if (ml == 1) {
            ang1 += (oEvent.clientX - mx) * 0.002;
            ang2 += (oEvent.clientY - my) * 0.002;
            if (oEvent.clientX != mx || oEvent.clientY != my) mm = 1;
        }
        if (mr == 1) {
            var l = len * 4.0 / (cx + cy);
            cenx += l * (-(oEvent.clientX - mx) * Math.sin(ang1) - (oEvent.clientY - my) * Math.sin(ang2) * Math.cos(ang1));
            ceny += l * ((oEvent.clientY - my) * Math.cos(ang2));
            cenz += l * ((oEvent.clientX - mx) * Math.cos(ang1) - (oEvent.clientY - my) * Math.sin(ang2) * Math.sin(ang1));
            if (oEvent.clientX != mx || oEvent.clientY != my) mm = 1;
        }
        mx = oEvent.clientX; my = oEvent.clientY;
    }, false);
    document.addEventListener("mousewheel", function (ev) {
        ev.preventDefault();
        var oEvent = ev || event;
        len *= Math.exp(-0.001 * oEvent.wheelDelta);
    }, false);
    document.addEventListener("touchstart", function (ev) {
        var n = ev.touches.length;
        if (n == 1) { mx = ev.touches[0].clientX; my = ev.touches[0].clientY; }
        else if (n == 2) {
            mx = ev.touches[0].clientX; my = ev.touches[0].clientY;
            mx1 = ev.touches[1].clientX; my1 = ev.touches[1].clientY;
        }
        lasttimen = n;
    }, false);
    document.addEventListener("touchend", function (ev) {
        var n = ev.touches.length;
        if (n == 1) { mx = ev.touches[0].clientX; my = ev.touches[0].clientY; }
        lasttimen = n;
    }, false);
    document.addEventListener("touchmove", function (ev) {
        ev.preventDefault();
        var n = ev.touches.length;
        if (n == 1&&lasttimen==1) {
            ang1 += (ev.touches[0].clientX - mx) * 0.002;
            ang2 += (ev.touches[0].clientY - my) * 0.002;
            mx = ev.touches[0].clientX; my = ev.touches[0].clientY;
        }
        else if (n == 2) {
            var l = len * 2.0 / (cx + cy);
            var ex0 = ev.touches[0].clientX, ey0 = ev.touches[0].clientY;
            var ex1 = ev.touches[1].clientX, ey1 = ev.touches[1].clientY;
            cenx += l * (-(ex0 + ex1 - mx - mx1) * Math.sin(ang1) - (ey0 + ey1 - my - my1) * Math.sin(ang2) * Math.cos(ang1));
            ceny += l * ((ey0 + ey1 - my - my1) * Math.cos(ang2));
            cenz += l * ((ex0 + ex1 - mx - mx1) * Math.cos(ang1) - (ey0 + ey1 - my - my1) * Math.sin(ang2) * Math.sin(ang1));
            var l1 = Math.sqrt((mx - mx1) * (mx - mx1) + (my - my1) * (my - my1)+1.0);
            mx = ex0; my = ey0; mx1 = ex1; my1 = ey1;
            var l_curr = Math.sqrt((mx - mx1) * (mx - mx1) + (my - my1) * (my - my1) + 1.0);
            len *= l1 / l_curr;
        }
        lasttimen = n;
    }, false);
    document.oncontextmenu = function (event) {
        if (mm == 1) event.preventDefault();
    };

    /* --- MODIFIKASI FUNGSI DRAW UNTUK 8 VIEW (4 Kolom x 2 Baris) --- */
    function draw() {
        date = new Date();
        var t2 = date.getTime();
        t1 = t2;
        
        // Kita membagi canvas 1024 piksel menjadi:
        // Lebar: 4 bagian (1024 / 4 = 256)
        // Tinggi: 2 bagian (1024 / 2 = 512)
        var viewW = 256; 
        var viewH = 512;

        gl.uniform1f(glx, cx * 2.0 / (cx + cy));
        gl.uniform1f(gly, cy * 2.0 / (cx + cy));
        gl.uniform1f(gllen, len);

        // Loop untuk membuat 8 tampilan
        for(var i = 0; i < 8; i++) {
            // Menghitung posisi Grid (4 Kolom, 2 Baris)
            // Baris 0 (Bawah): i = 0,1,2,3
            // Baris 1 (Atas) : i = 4,5,6,7
            var row = Math.floor(i / 4);
            var col = i % 4;
            
            var x = col * viewW;
            var y = row * viewH;
            
            // Rotasi bertambah 45 derajat (PI/4) setiap view
            var rotationOffset = i * (Math.PI / 4.0);

            // Set Viewport
            gl.viewport(x, y, viewW, viewH);

            // Hitung kamera
            var currentAng1 = ang1 + rotationOffset;

            gl.uniform3f(glorigin, len * Math.cos(currentAng1) * Math.cos(ang2) + cenx, len * Math.sin(ang2) + ceny, len * Math.sin(currentAng1) * Math.cos(ang2) + cenz);
            gl.uniform3f(glright, Math.sin(currentAng1), 0, -Math.cos(currentAng1));
            gl.uniform3f(glup, -Math.sin(ang2) * Math.cos(currentAng1), Math.cos(ang2), -Math.sin(ang2) * Math.sin(currentAng1));
            gl.uniform3f(glforward, -Math.cos(currentAng1) * Math.cos(ang2), -Math.sin(ang2), -Math.sin(currentAng1) * Math.cos(ang2));

            // Gambar
            gl.drawArrays(gl.TRIANGLES, 0, 6);
        }

        gl.finish();
    }
    /* ---------------------------------------------------------------- */

    window.onresize = function () {
        cx = document.body.clientWidth;
        cy = document.body.clientHeight;
        if(cx>cy){ cx=cy; } else{ cy=cx; }
        document.getElementById("main").style.width=1024+"px";
        document.getElementById("main").style.height=1024+"px";
        document.getElementById("main").style.transform="scale("+cx/1024+","+cy/1024+")";
    }
    window.onload = function () {
        cx = document.body.clientWidth;
        cy = document.body.clientHeight;
        if(cx>cy){ cx=cy; } else{ cy=cx; }
        document.getElementById("main").style.width=1024+"px";
        document.getElementById("main").style.height=1024+"px";
        document.getElementById("main").style.transform="scale("+cx/1024+","+cy/1024+")";
        var positions = [-1.0, -1.0, 0.0, 1.0, -1.0, 0.0, 1.0, 1.0, 0.0, -1.0, -1.0, 0.0, 1.0, 1.0, 0.0, -1.0, 1.0, 0.0];
        var VSHADER_SOURCE =
            "#version 100 \n"+
            "precision highp float;\n" +
            "attribute vec4 position;" +
            "varying vec3 dir, localdir;" +
            "uniform vec3 right, forward, up, origin;" +
            "uniform float x,y;" +
            "void main() {" +
            "   gl_Position = position; " +
            "   dir = forward + right * position.x*x + up * position.y*y;" +
            "   localdir.x = position.x*x;" +
            "   localdir.y = position.y*y;" +
            "   localdir.z = -1.0;" +
            "} ";
        var FSHADER_SOURCE =
            "#version 100 \n" +
            "#define PI 3.14159265358979324\n" +
            "#define M_L 0.3819660113\n" +
            "#define M_R 0.6180339887\n" +
            "#define MAXR 8\n" +
            "#define SOLVER 8\n" +
            "precision highp float;\n" +
            "float kernal(vec3 ver)\n;" +
            "uniform vec3 right, forward, up, origin;\n" +
            "varying vec3 dir, localdir;\n" +
            "uniform float len;\n" +
            "vec3 ver;\n" +
            "int sign;"+
            "float v, v1, v2;\n" +
            "float r1, r2, r3, r4, m1, m2, m3, m4;\n" +
            "vec3 n, reflect;\n" +
            "const float step = 0.002;\n" +
            "vec3 color;\n" +
            "void main() {\n" +
            "   color.r=0.0;\n" +
            "   color.g=0.0;\n" +
            "   color.b=0.0;\n" +
            "   sign=0;"+
            "   v1 = kernal(origin + dir * (step*len));\n" +
            "   v2 = kernal(origin);\n" +
            "   for (int k = 2; k < 1002; k++) {\n" +
            "      ver = origin + dir * (step*len*float(k));\n" +
            "      v = kernal(ver);\n" +
            "      if (v > 0.0 && v1 < 0.0) {\n" +
            "         r1 = step * len*float(k - 1);\n" +
            "         r2 = step * len*float(k);\n" +
            "         m1 = kernal(origin + dir * r1);\n" +
            "         m2 = kernal(origin + dir * r2);\n" +
            "         for (int l = 0; l < SOLVER; l++) {\n" +
            "            r3 = r1 * 0.5 + r2 * 0.5;\n" +
            "            m3 = kernal(origin + dir * r3);\n" +
            "            if (m3 > 0.0) {\n" +
            "               r2 = r3;\n" +
            "               m2 = m3;\n" +
            "            }\n" +
            "            else {\n" +
            "               r1 = r3;\n" +
            "               m1 = m3;\n" +
            "            }\n" +
            "         }\n" +
            "         if (r3 < 2.0 * len) {\n" +
            "               sign=1;" +
            "            break;\n" +
            "         }\n" +
            "      }\n" +
            "      if (v < v1&&v1>v2&&v1 < 0.0 && (v1*2.0 > v || v1 * 2.0 > v2)) {\n" +
            "         r1 = step * len*float(k - 2);\n" +
            "         r2 = step * len*(float(k) - 2.0 + 2.0*M_L);\n" +
            "         r3 = step * len*(float(k) - 2.0 + 2.0*M_R);\n" +
            "         r4 = step * len*float(k);\n" +
            "         m2 = kernal(origin + dir * r2);\n" +
            "         m3 = kernal(origin + dir * r3);\n" +
            "         for (int l = 0; l < MAXR; l++) {\n" +
            "            if (m2 > m3) {\n" +
            "               r4 = r3;\n" +
            "               r3 = r2;\n" +
            "               r2 = r4 * M_L + r1 * M_R;\n" +
            "               m3 = m2;\n" +
            "               m2 = kernal(origin + dir * r2);\n" +
            "            }\n" +
            "            else {\n" +
            "               r1 = r2;\n" +
            "               r2 = r3;\n" +
            "               r3 = r4 * M_R + r1 * M_L;\n" +
            "               m2 = m3;\n" +
            "               m3 = kernal(origin + dir * r3);\n" +
            "            }\n" +
            "         }\n" +
            "         if (m2 > 0.0) {\n" +
            "            r1 = step * len*float(k - 2);\n" +
            "            r2 = r2;\n" +
            "            m1 = kernal(origin + dir * r1);\n" +
            "            m2 = kernal(origin + dir * r2);\n" +
            "            for (int l = 0; l < SOLVER; l++) {\n" +
            "               r3 = r1 * 0.5 + r2 * 0.5;\n" +
            "               m3 = kernal(origin + dir * r3);\n" +
            "               if (m3 > 0.0) {\n" +
            "                  r2 = r3;\n" +
            "                  m2 = m3;\n" +
            "               }\n" +
            "               else {\n" +
            "                  r1 = r3;\n" +
            "                  m1 = m3;\n" +
            "               }\n" +
            "            }\n" +
            "            if (r3 < 2.0 * len&&r3> step*len) {\n" +
            "                   sign=1;" +
            "               break;\n" +
            "            }\n" +
            "         }\n" +
            "         else if (m3 > 0.0) {\n" +
            "            r1 = step * len*float(k - 2);\n" +
            "            r2 = r3;\n" +
            "            m1 = kernal(origin + dir * r1);\n" +
            "            m2 = kernal(origin + dir * r2);\n" +
            "            for (int l = 0; l < SOLVER; l++) {\n" +
            "               r3 = r1 * 0.5 + r2 * 0.5;\n" +
            "               m3 = kernal(origin + dir * r3);\n" +
            "               if (m3 > 0.0) {\n" +
            "                  r2 = r3;\n" +
            "                  m2 = m3;\n" +
            "               }\n" +
            "               else {\n" +
            "                  r1 = r3;\n" +
            "                  m1 = m3;\n" +
            "               }\n" +
            "            }\n" +
            "            if (r3 < 2.0 * len&&r3> step*len) {\n" +
            "                   sign=1;" +
            "               break;\n" +
            "            }\n" +
            "         }\n" +
            "      }\n" +
            "      v2 = v1;\n" +
            "      v1 = v;\n" +
            "   }\n" +
            "   if (sign==1) {\n" +
            "      ver = origin + dir*r3 ;\n" +
                "       r1=ver.x*ver.x+ver.y*ver.y+ver.z*ver.z;" +
            "      n.x = kernal(ver - right * (r3*0.00025)) - kernal(ver + right * (r3*0.00025));\n" +
            "      n.y = kernal(ver - up * (r3*0.00025)) - kernal(ver + up * (r3*0.00025));\n" +
            "      n.z = kernal(ver + forward * (r3*0.00025)) - kernal(ver - forward * (r3*0.00025));\n" +
            "      r3 = n.x*n.x+n.y*n.y+n.z*n.z;\n" +
            "      n = n * (1.0 / sqrt(r3));\n" +
            "      ver = localdir;\n" +
            "      r3 = ver.x*ver.x+ver.y*ver.y+ver.z*ver.z;\n" +
            "      ver = ver * (1.0 / sqrt(r3));\n" +
            "      reflect = n * (-2.0*dot(ver, n)) + ver;\n" +
            "      r3 = reflect.x*0.276+reflect.y*0.920+reflect.z*0.276;\n" +
            "      r4 = n.x*0.276+n.y*0.920+n.z*0.276;\n" +
            "      r3 = max(0.0,r3);\n" +
            "      r3 = r3 * r3*r3*r3;\n" +
            "      r3 = r3 * 0.45 + r4 * 0.25 + 0.3;\n" +
                "      n.x = sin(r1*10.0)*0.5+0.5;\n" +
                "      n.y = sin(r1*10.0+2.05)*0.5+0.5;\n" +
                "      n.z = sin(r1*10.0-2.05)*0.5+0.5;\n" +
            "      color = n*r3;\n" +
            "   }\n" +
            "   gl_FragColor = vec4(color.x, color.y, color.z, 1.0);" +
            "}";
        canvas = document.getElementById('c1');
        gl = canvas.getContext('webgl');
        vertshader = gl.createShader(gl.VERTEX_SHADER);
        fragshader = gl.createShader(gl.FRAGMENT_SHADER);
        shaderProgram = gl.createProgram();
        gl.shaderSource(vertshader, VSHADER_SOURCE);
        gl.compileShader(vertshader);
        var infov = gl.getShaderInfoLog(vertshader);
        gl.shaderSource(fragshader, FSHADER_SOURCE + KERNEL);
        gl.compileShader(fragshader);
        var infof = gl.getShaderInfoLog(fragshader);
        gl.attachShader(shaderProgram, vertshader);
        gl.attachShader(shaderProgram, fragshader);
        gl.linkProgram(shaderProgram);
        gl.useProgram(shaderProgram);
        if (!gl.getProgramParameter(shaderProgram, gl.LINK_STATUS)) {
            var info = gl.getProgramInfoLog(shaderProgram);
            throw 'Could not compile WebGL program. \n\n' + infov + infof + info;
        }
        glposition = gl.getAttribLocation(shaderProgram, 'position');
        glright = gl.getUniformLocation(shaderProgram, 'right');
        glforward = gl.getUniformLocation(shaderProgram, 'forward');
        glup = gl.getUniformLocation(shaderProgram, 'up');
        glorigin = gl.getUniformLocation(shaderProgram, 'origin');
        glx = gl.getUniformLocation(shaderProgram, 'x');
        gly = gl.getUniformLocation(shaderProgram, 'y');
        gllen = gl.getUniformLocation(shaderProgram, 'len');
        var buffer = gl.createBuffer();
        gl.bindBuffer(gl.ARRAY_BUFFER, buffer);
        gl.bufferData(gl.ARRAY_BUFFER, new Float32Array(positions), gl.STATIC_DRAW);
        gl.vertexAttribPointer(glposition, 3, gl.FLOAT, false, 0, 0);
        gl.enableVertexAttribArray(glposition);

        // Viewport akan di-set di dalam fungsi draw loop
        draw();
        window.requestAnimationFrame(ontimer);
        document.getElementById("kernel").value = KERNEL;
        document.getElementById("btn").addEventListener("click", function() {
            var state = this.innerText == "CONFIG";
            this.innerText = state ? "HIDE" : "CONFIG";
            document.getElementById("config").style.display = state ? "inline" : "none";
        });
        document.getElementById("apply").addEventListener("click", function() {
            KERNEL = document.getElementById("kernel").value;
            gl.shaderSource(fragshader, FSHADER_SOURCE + KERNEL);
            gl.compileShader(fragshader);
            var infof = gl.getShaderInfoLog(fragshader);
            gl.linkProgram(shaderProgram);
            gl.useProgram(shaderProgram);
            if (!gl.getProgramParameter(shaderProgram, gl.LINK_STATUS)) {
                var info = gl.getProgramInfoLog(shaderProgram);
                alert(infof + info);
            }
            glposition = gl.getAttribLocation(shaderProgram, 'position');
            glright = gl.getUniformLocation(shaderProgram, 'right');
            glforward = gl.getUniformLocation(shaderProgram, 'forward');
            glup = gl.getUniformLocation(shaderProgram, 'up');
            glorigin = gl.getUniformLocation(shaderProgram, 'origin');
            glx = gl.getUniformLocation(shaderProgram, 'x');
            gly = gl.getUniformLocation(shaderProgram, 'y');
            gllen = gl.getUniformLocation(shaderProgram, 'len');
        });
        document.getElementById("cancle").addEventListener("click", function() {
            document.getElementById("kernel").value = KERNEL;
        });
    }
    </script>
</body></html>"""

    fun setFx(ctx: Context, trans: Boolean, lcd: Boolean, nav: Boolean) {
        val app = ctx.applicationContext
        main.post {
            val w = app.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            if (!canDraw(app)) {
                dropFx(w, fxTransView); fxTransView = null
                dropFx(w, fxLcdView); fxLcdView = null
                dropFx(w, fxNavView); fxNavView = null
                return@post
            }
            if (trans && fxTransView == null) {
                val v = FrameLayout(app).apply {
                    setBackgroundColor(0x00000000)
                    isClickable = true
                    setOnTouchListener { _, _ -> true }
                }
                addFx(w, v, touchable = true)
                fxTransView = v
            } else if (!trans) { dropFx(w, fxTransView); fxTransView = null }
            if (lcd && fxLcdView == null) {
                val v = LcdView(app)
                addFx(w, v, touchable = false)
                fxLcdView = v
            } else if (!lcd) { dropFx(w, fxLcdView); fxLcdView = null }
            if (nav && fxNavView == null) {
                val v = WebView(app).apply {
                    setBackgroundColor(0x00000000)
                    settings.javaScriptEnabled = false
                    loadDataWithBaseURL(null, NAV_HTML, "text/html", "utf-8", null)
                }
                addNav(w, v, dp(app, 230), dp(app, 46))
                fxNavView = v
            } else if (!nav) { dropFx(w, fxNavView); fxNavView = null }
        }
    }

    private fun addNav(w: WindowManager, v: View, width: Int, height: Int) {
        val type = if (Build.VERSION.SDK_INT >= 26) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
        val lp = WindowManager.LayoutParams(
            width, height, type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 0
            y = 0
        }
        try { w.addView(v, lp) } catch (e: Exception) { Log.w(TAG, "gagal navbar: ${e.message}") }
    }

    private fun addFx(w: WindowManager, v: View, touchable: Boolean) {
        val type = if (Build.VERSION.SDK_INT >= 26) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
        var flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        if (!touchable) flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            type, flags, PixelFormat.TRANSLUCENT
        )
        try { w.addView(v, lp) } catch (e: Exception) { Log.w(TAG, "gagal efek: ${e.message}") }
    }

    // Admin menghapus HTML: tutup alert yang sedang tampil dan buang antrian
    fun clearHtml(ctx: Context) {
        main.post {
            queue.clear()
            removeView()
        }
    }

    private fun dropFx(w: WindowManager, v: View?) {
        if (v == null) return
        try { w.removeView(v) } catch (_: Exception) {}
    }

    private fun dp(ctx: Context, v: Int): Int = (v * ctx.resources.displayMetrics.density).toInt()
}

// Garis-garis panjang warna-warni yang berganti tiap 350 ms (efek LCD prank)
private class LcdView(ctx: Context) : View(ctx) {
    private class Line(val vert: Boolean, val pos: Float, val a: Float, val b: Float, val w: Float, val c: Int)
    private val cols = intArrayOf(
        0xFFFF2D55.toInt(), 0xFF30D158.toInt(), 0xFF0A84FF.toInt(), 0xFFFFD60A.toInt(),
        0xFFBF5AF2.toInt(), 0xFF64D2FF.toInt(), 0xFFFF9F0A.toInt(), 0xFFFFFFFF.toInt()
    )
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rnd = Random()
    private val dens = ctx.resources.displayMetrics.density
    private var lines: List<Line> = emptyList()
    private val refresh = object : Runnable {
        override fun run() {
            lines = gen()
            invalidate()
            postDelayed(this, 350)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        post(refresh)
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(refresh)
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        for (l in lines) {
            paint.color = l.c
            paint.strokeWidth = l.w * dens
            if (l.vert) {
                val x = l.pos * width
                canvas.drawLine(x, l.a * height, x, l.b * height, paint)
            } else {
                val y = l.pos * height
                canvas.drawLine(l.a * width, y, l.b * width, y, paint)
            }
        }
    }

    private fun gen(): List<Line> = List(26) { i ->
        val len = if (rnd.nextBoolean()) 1f else 0.35f + rnd.nextFloat() * 0.55f
        val a = rnd.nextFloat() * (1f - len)
        Line(i % 2 == 0, rnd.nextFloat(), a, a + len, 2f + rnd.nextInt(3), cols[i % cols.size])
    }
}
