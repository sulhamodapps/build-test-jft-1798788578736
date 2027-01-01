package com.jft.id

import android.speech.SpeechRecognizer
import android.webkit.JavascriptInterface

/**
 * Jembatan deteksi suara native: window.AppVoice
 * WebView Android tidak punya Web Speech API, jadi pengenalan suara pakai SpeechRecognizer.
 */
class AppVoiceBridge(private val act: MainActivity) {

    @JavascriptInterface
    fun available(): Boolean = SpeechRecognizer.isRecognitionAvailable(act)

    @JavascriptInterface
    fun start() {
        act.runOnUiThread { act.voiceStart() }
    }

    @JavascriptInterface
    fun stop() {
        act.runOnUiThread { act.voiceStop() }
    }
}
