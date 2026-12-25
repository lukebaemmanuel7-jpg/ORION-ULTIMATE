package com.orion.assistant

import android.app.Activity
import android.os.Bundle
import android.view.GestureDetector
import android.view.MotionEvent
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.WebResourceRequest
import android.net.Uri
import android.widget.Toast
import kotlin.math.abs

/**
 * Isolated native shell for the existing local-first ORION Web CORE.
 * No camera or microphone permissions are requested. Gestures are touch
 * navigation only; camera-based hand recognition is deliberately not enabled.
 */
class MainActivity : Activity() {
    private lateinit var webView: WebView
    private lateinit var gestures: GestureDetector

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        webView = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    val uri: Uri = request.url
                    val host = uri.host?.lowercase() ?: return true
                    val loopback = host == "127.0.0.1" || host == "localhost" || host == "::1"
                    return !(loopback && uri.scheme == "http" || uri.scheme == "https")
                }
            }
            webChromeClient = WebChromeClient()
            loadUrl("http://127.0.0.1:3000")
        }
        gestures = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onFling(e1: MotionEvent?, e2: MotionEvent, velocityX: Float, velocityY: Float): Boolean {
                if (e1 == null) return false
                val dx = e2.x - e1.x
                val dy = e2.y - e1.y
                if (abs(dx) < 120 || abs(dx) < abs(dy) * 1.3f) return false
                if (dx > 0 && webView.canGoBack()) webView.goBack()
                else if (dx < 0 && webView.canGoForward()) webView.goForward()
                else Toast.makeText(this@MainActivity, "Navigation ORION", Toast.LENGTH_SHORT).show()
                return true
            }
        })
        setContentView(webView)
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        gestures.onTouchEvent(event)
        return super.dispatchTouchEvent(event)
    }

    override fun onDestroy() {
        webView.stopLoading()
        webView.destroy()
        super.onDestroy()
    }
}
