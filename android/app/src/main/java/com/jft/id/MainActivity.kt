package com.jft.id

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.app.DownloadManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.ConnectivityManager
import android.net.Network                          // <<< TAMBAH
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.PowerManager                      // <<< TAMBAH
import android.provider.MediaStore
import android.provider.Settings
import android.util.Base64
import android.view.View
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.DownloadListener
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail       // <<< TAMBAH
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.webkit.WebViewAssetLoader
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import org.json.JSONObject

class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView

    private val PERM_STORAGE = 200
    private val PERM_CAMERA = 201
    private val FILE_CHOOSER_REQUEST = 300

    private val PREFS_NAME = "app_prefs"
    private val KEY_FOLLOW_SHOWN = "follow_dialog_shown"
    private val FOLLOW_CHANNEL_URL = "https://t.me/XBhigh"

    private val DETECT_KEYWORDS = arrayOf("OPLAN")

    private var appUrl: String = "https://google.com"

    private var uploadMessage: ValueCallback<Array<Uri>>? = null
    private var uploadMessageLegacy: ValueCallback<Uri>? = null
    private var cameraImageUri: Uri? = null

    private val PERM_NOTIF = 203
    private val PERM_QUEUE = 206
    private var launchNotifAsked = false

    private var speech: SpeechRecognizer? = null
    private var voiceWanted = false
    private val mainHandler = Handler(Looper.getMainLooper())

    private val assetLoader by lazy {
        WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this))
            .build()
    }

    // <<< TAMBAH: network callback untuk reconnect otomatis
    private val netCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            runOnUiThread {
                try {
                    webView.evaluateJavascript(
                        "if(typeof window.__netResume==='function') window.__netResume()", null
                    )
                } catch (_: Exception) {}
            }
        }
    }

    companion object {
        const val ASSET_URL = "https://appassets.androidplatform.net/assets/html/index.html"
        const val ASSET_ORIGIN = "https://appassets.androidplatform.net/"

        @Volatile
        var instance: MainActivity? = null

        fun pushTokenToWeb(token: String) {
            val act = instance ?: return
            act.runOnUiThread {
                try {
                    act.webView.evaluateJavascript("if(typeof onFcmToken==='function') onFcmToken('$token')", null)
                } catch (_: UninitializedPropertyAccessException) {}
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        instance = this
        NotifHelper.createChannels(this)
        if (intent?.hasExtra(NotifHelper.EXTRA_CALL) == true) showOverLockscreen()
        appUrl = ASSET_URL
        setupWebView()

        // <<< TAMBAH: nyalakan foreground service + watchdog untuk 25 jam
        try { KeepAliveService.start(this) } catch (_: Exception) {}
        try { WatchdogReceiver.schedule(this) } catch (_: Exception) {}
        registerNetworkCallback()                         // <<< TAMBAH

        if (isNetworkAvailable()) {
            webView.loadUrl(appUrl)
        } else {
            showOffline("nonet", "Tidak Ada Koneksi Internet", "Aktifkan data seluler atau Wi-Fi untuk melanjutkan", "")
        }
    }

    // <<< TAMBAH
    private fun registerNetworkCallback() {
        try {
            val cm = getSystemService(CONNECTIVITY_SERVICE) as ConnectivityManager
            val req = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            cm.registerNetworkCallback(req, netCallback)
        } catch (_: Exception) {}
    }

    private fun decodeUrl(raw: String): String {
        val t = raw.trim()
        val matchesBase64 = t.matches(Regex("^[A-Za-z0-9+/]+={0,2}$"))
        return try {
            if (matchesBase64 && t.contains("=")) {
                String(Base64.decode(t, Base64.DEFAULT)).trim()
            } else {
                t
            }
        } catch (_: Exception) { t }
    }

    private fun isNetworkAvailable(): Boolean {
        val cm = getSystemService(CONNECTIVITY_SERVICE) as ConnectivityManager
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                val caps = cm.getNetworkCapabilities(cm.activeNetwork)
                caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            } else {
                @Suppress("DEPRECATION")
                cm.activeNetworkInfo?.isConnectedOrConnecting == true
            }
        } catch (_: Exception) { true }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupWebView() {
        webView = findViewById(R.id.mainWebView)

        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            loadsImagesAutomatically = true
            allowFileAccess = true
            allowContentAccess = true
            mediaPlaybackRequiresUserGesture = false
            cacheMode = WebSettings.LOAD_DEFAULT
            databaseEnabled = true
            loadWithOverviewMode = true
            useWideViewPort = true
            builtInZoomControls = true
            displayZoomControls = false
            setSupportZoom(true)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                javaScriptCanOpenWindowsAutomatically = true
            }
        }

        CookieManager.getInstance().setAcceptCookie(true)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true)
        }

        webView.addJavascriptInterface(StorageBridge(this), "Storage")
        webView.addJavascriptInterface(ReloadBridge(this), "AppReload")
        webView.addJavascriptInterface(AppNotifBridge(this), "AppNotif")
        webView.addJavascriptInterface(AppPermsBridge(this), "AppPerms")
        webView.addJavascriptInterface(AppVoiceBridge(this), "AppVoice")
        webView.addJavascriptInterface(AppBgBridge(this), "AppBg")
        webView.addJavascriptInterface(AppAssistBridge(this), "AppAssist")

        webView.setDownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
            downloadFile(url, userAgent, contentDisposition, mimeType)
        }

        webView.webChromeClient = object : WebChromeClient() {

            override fun onPermissionRequest(request: android.webkit.PermissionRequest) {
                val need = request.resources.mapNotNull { webResourceToAndroid(it) }.distinct().toTypedArray()
                askPerms(need) { res ->
                    val ok = request.resources.filter { r ->
                        val p = webResourceToAndroid(r)
                        p == null || res[p] == true
                    }
                    if (ok.isEmpty()) request.deny() else request.grant(ok.toTypedArray())
                }
            }

            override fun onShowFileChooser(
                webView: WebView,
                filePathCallback: ValueCallback<Array<Uri>>,
                fileChooserParams: FileChooserParams
            ): Boolean {
                uploadMessage = filePathCallback
                openFileChooser(fileChooserParams.acceptTypes, fileChooserParams.isCaptureEnabled)
                return true
            }

            private var customView: View? = null
            private var customViewCallback: CustomViewCallback? = null

            override fun onShowCustomView(view: View, callback: CustomViewCallback) {
                if (customView != null) { callback.onCustomViewHidden(); return }
                customView = view
                customViewCallback = callback
                (window.decorView as android.widget.FrameLayout).addView(
                    view, android.widget.FrameLayout.LayoutParams(
                        android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                        android.widget.FrameLayout.LayoutParams.MATCH_PARENT
                    )
                )
                window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN
            }

            override fun onHideCustomView() {
                if (customView != null) {
                    (window.decorView as android.widget.FrameLayout).removeView(customView)
                    customView = null
                    customViewCallback?.onCustomViewHidden()
                    customViewCallback = null
                }
                window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_VISIBLE
            }
        }

        webView.webViewClient = object : WebViewClient() {

            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                return assetLoader.shouldInterceptRequest(request.url)
            }

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val url = request.url.toString()
                return handleExternalUrl(view, url)
            }

            override fun shouldOverrideUrlLoading(view: WebView, url: String): Boolean {
                return handleExternalUrl(view, url)
            }

            override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                super.onPageStarted(view, url, favicon)
                webView.visibility = View.VISIBLE
            }

            override fun onPageFinished(view: WebView, url: String) {
                super.onPageFinished(view, url)
                if (url.startsWith(ASSET_ORIGIN)) injectCall(this@MainActivity.intent)
                if (url.startsWith(ASSET_ORIGIN) && !launchNotifAsked) {
                    launchNotifAsked = true
                    requestNotifPermission()
                }
                if (DETECT_KEYWORDS.isNotEmpty()) {
                    view.evaluateJavascript(
                        "(function() { return document.body ? document.body.innerText : ''; })();"
                    ) { value ->
                        if (value != null) {
                            val clean = value.replace("\"", "")
                            val found = DETECT_KEYWORDS.firstOrNull { clean.contains(it, ignoreCase = true) }
                            if (found != null) {
                                Toast.makeText(this@MainActivity, "Server ini $found ⚠️", Toast.LENGTH_LONG).show()
                            }
                        }
                    }
                }
            }

            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (request.isForMainFrame) {
                    showOffline("offline", "Server Sedang Offline", "Server tidak merespons. Silakan coba lagi nanti.", "")
                }
            }

            override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, errorResponse: WebResourceResponse) {
                if (request.isForMainFrame) {
                    showOffline("error", "Terjadi Kesalahan", "Server tidak dapat diakses", errorResponse.statusCode.toString())
                }
            }

            // <<< TAMBAH: pemulihan otomatis saat renderer WebView dibunuh sistem
            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                try {
                    val parent = view.parent as? android.view.ViewGroup ?: return true
                    val params = view.layoutParams
                    val index = parent.indexOfChild(view)
                    parent.removeView(view)
                    view.destroy()

                    val newWeb = WebView(this@MainActivity).apply {
                        id = R.id.mainWebView
                        layoutParams = params
                    }
                    parent.addView(newWeb, index, params)

                    setupWebView()
                    if (isNetworkAvailable()) webView.loadUrl(appUrl)
                    else showOffline("nonet", "Tidak Ada Koneksi Internet", "Aktifkan data seluler atau Wi-Fi untuk melanjutkan", "")
                } catch (_: Exception) {}
                return true
            }
        }
    }

    private fun handleExternalUrl(view: WebView, url: String): Boolean {
        if (url.startsWith(ASSET_ORIGIN)) return false
        if (url.startsWith("http://") || url.startsWith("https://")) {
            return try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                true
            } catch (_: ActivityNotFoundException) { false }
        }
        return try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(intent)
            true
        } catch (e: ActivityNotFoundException) {
            if (url.startsWith("intent://")) {
                try {
                    val fallback = Intent.parseUri(url, Intent.URI_INTENT_SCHEME)
                    val url2 = fallback.getStringExtra("browser_fallback_url")
                    if (url2 != null) { view.loadUrl(url2); return true }
                } catch (_: Exception) {}
            }
            Toast.makeText(this, "Tidak ada aplikasi untuk membuka link ini", Toast.LENGTH_SHORT).show()
            true
        }
    }

    private fun downloadFile(url: String, userAgent: String, contentDisposition: String, mimeType: String) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val request = DownloadManager.Request(Uri.parse(url))
                request.setMimeType(mimeType)
                request.addRequestHeader("User-Agent", userAgent)
                request.addRequestHeader("Cookie", CookieManager.getInstance().getCookie(url))
                request.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                request.setTitle(URLUtil.guessFileName(url, contentDisposition, mimeType))
                val dm = getSystemService(DOWNLOAD_SERVICE) as DownloadManager
                dm.enqueue(request)
                Toast.makeText(this, "Mengunduh...", Toast.LENGTH_SHORT).show()
            } else {
                if (ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
                    ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE), PERM_STORAGE)
                    return
                }
                val request = DownloadManager.Request(Uri.parse(url))
                request.setMimeType(mimeType)
                request.addRequestHeader("User-Agent", userAgent)
                request.addRequestHeader("Cookie", CookieManager.getInstance().getCookie(url))
                request.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                request.setTitle(URLUtil.guessFileName(url, contentDisposition, mimeType))
                request.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, URLUtil.guessFileName(url, contentDisposition, mimeType))
                val dm = getSystemService(DOWNLOAD_SERVICE) as DownloadManager
                dm.enqueue(request)
                Toast.makeText(this, "Mengunduh...", Toast.LENGTH_SHORT).show()
            }
        } catch (e: Exception) {
            Toast.makeText(this, "Gagal mengunduh", Toast.LENGTH_SHORT).show()
        }
    }

    private fun openFileChooser(acceptTypes: Array<String>, capture: Boolean) {
        // Ubah token accept (".html", "text/html", "image/*", dst) menjadi MIME yang valid
        val mimes = LinkedHashSet<String>()
        acceptTypes.forEach { raw ->
            raw.split(",").map { it.trim() }.filter { it.isNotEmpty() }.forEach { t ->
                if (t.startsWith(".")) mimes.addAll(extToMimes(t.lowercase()))
                else mimes.add(t.lowercase())
            }
        }

        // Kamera hanya ditampilkan jika user memang minta gambar (atau tidak membatasi tipe)
        val wantsCamera = mimes.isEmpty() || mimes.any { it.startsWith("image/") || it == "*/*" }

        val intent = Intent(Intent.ACTION_GET_CONTENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            if (mimes.size == 1 && !mimes.first().contains("*")) {
                type = mimes.first()
            } else {
                type = "*/*"
                if (mimes.isNotEmpty() && !mimes.contains("*/*")) {
                    putExtra(Intent.EXTRA_MIME_TYPES, mimes.toTypedArray())
                }
            }
        }

        val chooser = Intent.createChooser(intent, "Pilih File")
        if (wantsCamera) {
            val camIntent = Intent(MediaStore.ACTION_IMAGE_CAPTURE)
            cameraImageUri = createImageUri()
            if (cameraImageUri != null) camIntent.putExtra(MediaStore.EXTRA_OUTPUT, cameraImageUri)
            chooser.putExtra(Intent.EXTRA_INITIAL_INTENTS, arrayOf(camIntent))
        } else {
            cameraImageUri = null
        }
        startActivityForResult(chooser, FILE_CHOOSER_REQUEST)
    }

    private fun extToMimes(ext: String): List<String> = when (ext) {
        ".html", ".htm" -> listOf("text/html")
        ".txt" -> listOf("text/plain")
        ".zip" -> listOf("application/zip", "application/x-zip-compressed")
        ".json" -> listOf("application/json")
        ".jpg", ".jpeg" -> listOf("image/jpeg")
        ".png" -> listOf("image/png")
        ".gif" -> listOf("image/gif")
        ".webp" -> listOf("image/webp")
        ".mp3" -> listOf("audio/mpeg")
        ".mp4" -> listOf("video/mp4")
        else -> listOfNotNull(
            android.webkit.MimeTypeMap.getSingleton()
                .getMimeTypeFromExtension(ext.removePrefix("."))
        )
    }

    private fun createImageUri(): Uri? {
        return try {
            val values = android.content.ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, "IMG_${System.currentTimeMillis()}.jpg")
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            }
            contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
        } catch (_: Exception) {
            try {
                val file = java.io.File(cacheDir, "upload_${System.currentTimeMillis()}.jpg")
                FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
            } catch (_: Exception) { null }
        }
    }

    @Deprecated("Deprecated")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == FILE_CHOOSER_REQUEST) {
            if (uploadMessage == null && uploadMessageLegacy == null) return
            val result = if (resultCode == Activity.RESULT_OK) {
                if (data != null && data.data != null) arrayOf(data.data!!)
                else if (cameraImageUri != null) arrayOf(cameraImageUri!!)
                else null
            } else null
            uploadMessage?.onReceiveValue(result)
            uploadMessage = null
            uploadMessageLegacy = null
            cameraImageUri = null
        }
    }

    private fun showFollowDialogIfNeeded() {
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (prefs.getBoolean(KEY_FOLLOW_SHOWN, false)) return
        followShowing = true
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Light_Dialog_Alert)
            .setTitle("Follow channel")
            .setMessage("Silakan follower channel ya broo")
            .setCancelable(false)
            .setPositiveButton("Follow") { dialog, _ ->
                try {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(FOLLOW_CHANNEL_URL)))
                } catch (_: ActivityNotFoundException) {
                    Toast.makeText(this, "Tidak dapat membuka link", Toast.LENGTH_SHORT).show()
                }
                dialog.dismiss()
            }
            .setOnDismissListener {
                followShowing = false
                pumpPerms()
            }
            .show()
        prefs.edit().putBoolean(KEY_FOLLOW_SHOWN, true).apply()
    }

    private fun showOffline(type: String, title: String, msg: String, code: String) {
        val path = "file:///android_asset/offline.html" +
            "?type=" + Uri.encode(type) +
            "&title=" + Uri.encode(title) +
            "&msg=" + Uri.encode(msg) +
            "&code=" + Uri.encode(code)
        webView.loadUrl(path)
    }

    fun reloadApp() {
        runOnUiThread {
            if (isNetworkAvailable()) webView.loadUrl(appUrl)
            else showOffline("nonet", "Tidak Ada Koneksi Internet", "Aktifkan data seluler atau Wi-Fi untuk melanjutkan", "")
        }
    }

    fun hasStoragePermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            android.os.Environment.isExternalStorageManager()
        } else {
            ContextCompat.checkSelfPermission(this, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
        }
    }

    fun requestStoragePermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                    data = Uri.parse("package:$packageName")
                })
            } catch (_: Exception) {
                startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
            }
        } else {
            ActivityCompat.requestPermissions(
                this,
                arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE),
                PERM_STORAGE
            )
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        refreshWebPerm()
        when (requestCode) {
            PERM_QUEUE -> {
                permCurrent?.let { finishPerm(it) }
                permCurrent = null
                pumpPerms()
            }
            PERM_STORAGE -> webView.evaluateJavascript("if(typeof onStorageGranted==='function') onStorageGranted()", null)
            PERM_NOTIF -> NotifHelper.requestFullScreenIfNeeded(this)
            PERM_CAMERA -> webView.evaluateJavascript("if(typeof onStorageGranted==='function') onStorageGranted()", null)
        }
    }

    // <<< TAMBAH: saat app di background, bangunkan koneksi Firebase tiap 10 detik tanpa reload halaman
    private val bgPing = object : Runnable {
        override fun run() {
            try {
                webView.evaluateJavascript(
                    "if(typeof window.__netResume==='function') window.__netResume()", null
                )
            } catch (_: Exception) {}
            mainHandler.postDelayed(this, 10_000L)
        }
    }

    private fun startBgPing() {
        mainHandler.removeCallbacks(bgPing)
        mainHandler.postDelayed(bgPing, 10_000L)
    }

    private fun stopBgPing() {
        mainHandler.removeCallbacks(bgPing)
    }

    override fun onResume() {
        super.onResume()
        stopBgPing()
        NotifHelper.inForeground = true
        NotifHelper.cancelCall(this)
        if (voiceWanted) listenOnce()
        webView.evaluateJavascript("if(typeof window.__netResume==='function') window.__netResume()", null)
        refreshWebPerm()
        webView.evaluateJavascript("if(typeof onStorageGranted==='function' && Storage.hasStoragePermission()) onStorageGranted()", null)
    }

    private fun webResourceToAndroid(res: String): String? = when (res) {
        android.webkit.PermissionRequest.RESOURCE_AUDIO_CAPTURE -> Manifest.permission.RECORD_AUDIO
        android.webkit.PermissionRequest.RESOURCE_VIDEO_CAPTURE -> Manifest.permission.CAMERA
        else -> null
    }

    fun requestPerm(name: String) {
        when (name) {
            "mic" -> askPerms(arrayOf(Manifest.permission.RECORD_AUDIO))
            "camera" -> askPerms(arrayOf(Manifest.permission.CAMERA))
            "notif" -> requestNotifPermission()
            "storage" -> requestStoragePermission()
            "overlay" -> requestOverlayPerm()
            "fullscreen" -> {
                if (Build.VERSION.SDK_INT >= 34) {
                    try { startActivity(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:$packageName"))) }
                    catch (_: Exception) { openAppSettings() }
                }
            }
        }
    }

    private class PermJob(val all: Array<String>, val done: (Map<String, Boolean>) -> Unit)
    private val permQueue = ArrayDeque<PermJob>()
    private var permCurrent: PermJob? = null

    private fun isGranted(p: String) =
        ContextCompat.checkSelfPermission(this, p) == PackageManager.PERMISSION_GRANTED

    fun askPerms(perms: Array<String>, done: (Map<String, Boolean>) -> Unit = {}) {
        runOnUiThread {
            if (perms.all { isGranted(it) }) {
                done(perms.associateWith { true })
                return@runOnUiThread
            }
            permQueue.addLast(PermJob(perms, done))
            pumpPerms()
        }
    }

    private var followShowing = false

    private fun pumpPerms() {
        if (followShowing || permCurrent != null) return
        val job = permQueue.removeFirstOrNull() ?: return
        val missing = job.all.filter { !isGranted(it) }
        if (missing.isEmpty()) {
            finishPerm(job)
            pumpPerms()
            return
        }
        permCurrent = job
        ActivityCompat.requestPermissions(this, missing.toTypedArray(), PERM_QUEUE)
    }

    private fun finishPerm(job: PermJob) {
        job.done(job.all.associateWith { isGranted(it) })
        refreshWebPerm()
    }

    fun refreshWebPerm() {
        runOnUiThread {
            webView.evaluateJavascript("if(typeof onPermChanged==='function') onPermChanged()", null)
        }
    }

    fun requestOverlayPerm() {
        try {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        } catch (_: Exception) { openAppSettings() }
    }

    fun openAppSettings() {
        try { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))) }
        catch (_: Exception) {}
    }

    override fun onPause() {
        super.onPause()
        NotifHelper.inForeground = false
        startBgPing()                                       // <<< TAMBAH
        speech?.stopListening()
        try { CookieManager.getInstance().flush() } catch (_: Exception) {}   // <<< TAMBAH
    }

    // <<< TAMBAH: flush cookie juga saat onStop
    override fun onStop() {
        super.onStop()
        try { CookieManager.getInstance().flush() } catch (_: Exception) {}
    }

    override fun onDestroy() {
        super.onDestroy()
        if (instance === this) instance = null
        stopBgPing()                                        // <<< TAMBAH
        speech?.destroy()
        // <<< TAMBAH: lepas network callback
        try {
            (getSystemService(CONNECTIVITY_SERVICE) as ConnectivityManager)
                .unregisterNetworkCallback(netCallback)
        } catch (_: Exception) {}
    }

    fun requestNotifPermission() {
        val perms = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
            arrayOf(Manifest.permission.POST_NOTIFICATIONS) else arrayOf<String>()
        askPerms(perms) { NotifHelper.requestFullScreenIfNeeded(this) }
    }

    fun injectCall(i: Intent?) {
        if (i == null) return
        val id = i.getStringExtra(NotifHelper.EXTRA_CALL) ?: return
        val answer = i.getBooleanExtra(NotifHelper.EXTRA_ANSWER, false)
        i.removeExtra(NotifHelper.EXTRA_CALL)
        i.removeExtra(NotifHelper.EXTRA_ANSWER)
        webView.evaluateJavascript(
            "window.__pendingCall=${JSONObject.quote(id)}; window.__pendingAnswer=$answer; " +
                "if(typeof onOpenCall==='function') onOpenCall(window.__pendingCall, $answer)", null
        )
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        injectCall(intent)
    }

    fun openBatterySettings() {
        try { startActivity(Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
        catch (_: Exception) { openAppSettings() }
    }

    // <<< TAMBAH: minta pengecualian Doze langsung untuk app ini (lebih ampuh)
    fun requestIgnoreBatteryOptimizations() {
        try {
            val pm = getSystemService(POWER_SERVICE) as PowerManager
            if (!pm.isIgnoringBatteryOptimizations(packageName)) {
                startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                    data = Uri.parse("package:$packageName")
                })
            }
        } catch (_: Exception) {
            openAppSettings()
        }
    }

    private val speechIntent: Intent by lazy {
        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "id-ID")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, packageName)
        }
    }

    private fun jsCall(code: String) { webView.evaluateJavascript(code, null) }

    fun voiceStart() {
        askPerms(arrayOf(Manifest.permission.RECORD_AUDIO)) { res ->
            if (res[Manifest.permission.RECORD_AUDIO] != true) {
                jsCall("if(typeof onNativeVoiceError==='function') onNativeVoiceError('not-allowed')")
                return@askPerms
            }
            voiceWanted = true
            listenOnce()
        }
    }

    fun voiceStop() {
        voiceWanted = false
        speech?.stopListening()
        speech?.cancel()
    }

    private fun listenOnce() {
        if (!voiceWanted) return
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            voiceWanted = false
            jsCall("if(typeof onNativeVoiceError==='function') onNativeVoiceError('unavailable')")
            return
        }
        val sr = speech ?: SpeechRecognizer.createSpeechRecognizer(this).also {
            it.setRecognitionListener(voiceListener)
            speech = it
        }
        sr.startListening(speechIntent)
    }

    private fun voiceRetry(delayMs: Long) {
        if (!NotifHelper.inForeground) return
        mainHandler.postDelayed({ listenOnce() }, delayMs)
    }

    private fun firstSpeechText(b: android.os.Bundle?): String? =
        b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()

    private val voiceListener = object : RecognitionListener {
        override fun onReadyForSpeech(params: android.os.Bundle?) {}
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) {}
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {}
        override fun onEvent(eventType: Int, params: android.os.Bundle?) {}

        override fun onPartialResults(partialResults: android.os.Bundle?) {
            val t = firstSpeechText(partialResults) ?: return
            jsCall("if(typeof onNativeVoice==='function') onNativeVoice(${JSONObject.quote(t)}, false)")
        }

        override fun onResults(results: android.os.Bundle?) {
            val t = firstSpeechText(results) ?: ""
            jsCall("if(typeof onNativeVoice==='function') onNativeVoice(${JSONObject.quote(t)}, true)")
            voiceRetry(200)
        }

        override fun onError(error: Int) {
            when (error) {
                SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> voiceRetry(200)
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> voiceRetry(1000)
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                    voiceWanted = false
                    jsCall("if(typeof onNativeVoiceError==='function') onNativeVoiceError('not-allowed')")
                }
                else -> {
                    jsCall("if(typeof onNativeVoiceError==='function') onNativeVoiceError('err-$error')")
                    voiceRetry(1500)
                }
            }
        }
    }

    fun requestBatteryExemption() {
        try { startActivity(Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName"))) }
        catch (_: Exception) { openAppSettings() }
    }

    private var bundleAskedThisRun = false

    fun askAllOnce() {
        if (bundleAskedThisRun) return
        bundleAskedThisRun = true
        val list = arrayOf(
            Manifest.permission.RECORD_AUDIO
        )
        askPerms(list) {
            NotifHelper.requestFullScreenIfNeeded(this)
            requestIgnoreBatteryOptimizations()   // <<< TAMBAH
        }
    }

    private fun showOverLockscreen() {
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        }
    }

    override fun onBackPressed() {
        if (webView.canGoBack()) webView.goBack() else super.onBackPressed()
    }
}

class StorageBridge(private val ctx: Context) {
    @JavascriptInterface
    fun hasStoragePermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            android.os.Environment.isExternalStorageManager()
        } else {
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
        }
    }

    @JavascriptInterface
    fun requestStoragePermission() {
        val act = ctx as? MainActivity ?: return
        act.runOnUiThread { act.requestStoragePermission() }
    }
}

class ReloadBridge(private val ctx: Context) {
    @JavascriptInterface
    fun reload() {
        val act = ctx as? MainActivity ?: return
        act.reloadApp()
    }
}