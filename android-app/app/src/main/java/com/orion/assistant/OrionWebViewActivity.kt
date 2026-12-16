package com.orion.assistant

import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.webkit.WebView
import android.widget.LinearLayout
import android.widget.TextView
import com.orion.assistant.ui.design.OrionColors

/**
 * Local ORION web shell. It deliberately exposes no JavaScript bridge to native
 * services. The actual HTML asset is required before the web interface is opened.
 */
class OrionWebViewActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val htmlAvailable = runCatching { assets.open("orion-ui.html").use { it.read() >= 0 } }
            .getOrDefault(false)

        if (!htmlAvailable) {
            val root = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(32, 32, 32, 32)
                setBackgroundColor(android.graphics.Color.rgb(5, 5, 5))
            }
            root.addView(TextView(this).apply {
                text = "ORION — INTERFACE WEB\n\nLe fichier orion-ui.html n'est pas encore intégré aux assets Android. L'interface native et le CORE restent inchangés."
                setTextColor(android.graphics.Color.WHITE)
                textSize = 16f
                gravity = Gravity.CENTER
            })
            root.addView(TextView(this).apply {
                text = "FERMER"
                setTextColor(android.graphics.Color.rgb(0, 190, 255))
                textSize = 14f
                gravity = Gravity.CENTER
                setPadding(24, 28, 24, 12)
                setOnClickListener { finish() }
            })
            setContentView(root)
            return
        }

        val webView = WebView(this)
        webView.setBackgroundColor(android.graphics.Color.rgb(5, 5, 5))
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = true
            allowContentAccess = false
            allowFileAccessFromFileURLs = false
            allowUniversalAccessFromFileURLs = false
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(false)
        }
        webView.webViewClient = android.webkit.WebViewClient()
        setContentView(webView)
        webView.loadUrl("file:///android_asset/orion-ui.html")
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        val webView = (window.decorView.findViewById(android.R.id.content) as? android.view.ViewGroup)
            ?.getChildAt(0) as? WebView
        if (webView?.canGoBack() == true) webView.goBack() else super.onBackPressed()
    }
}
