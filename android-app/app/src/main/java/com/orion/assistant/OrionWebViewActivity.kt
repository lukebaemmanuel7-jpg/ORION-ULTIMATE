package com.orion.assistant

import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.LinearLayout
import android.widget.TextView
import androidx.webkit.ServiceWorkerClientCompat
import androidx.webkit.ServiceWorkerControllerCompat
import androidx.webkit.WebViewAssetLoader
import androidx.webkit.WebViewFeature

/**
 * Local ORION web shell served from AndroidX's HTTPS app-assets origin.
 * No JavaScript bridge is exposed: business operations remain in the single
 * native CORE until a reviewed, permissioned bridge contract exists.
 */
class OrionWebViewActivity : Activity() {
    private var webView: WebView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val htmlAvailable = runCatching {
            assets.open("orion-ui.html").use { it.readBytes().isNotEmpty() }
        }.getOrDefault(false)

        if (!htmlAvailable) {
            showMissingAsset()
            return
        }

        val assetLoader = WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this))
            .build()

        // Service Worker requests do not pass through WebViewClient. Route them
        // through the same local asset loader or offline/PWA fetches cannot resolve
        // Android assets on the appassets HTTPS origin.
        if (WebViewFeature.isFeatureSupported(WebViewFeature.SERVICE_WORKER_BASIC_USAGE)) {
            ServiceWorkerControllerCompat.getInstance().setServiceWorkerClient(
                object : ServiceWorkerClientCompat() {
                    override fun shouldInterceptRequest(
                        request: WebResourceRequest
                    ): WebResourceResponse? =
                        assetLoader.shouldInterceptRequest(request.url)
                }
            )
        }

        webView = WebView(this).apply {
            setBackgroundColor(android.graphics.Color.rgb(5, 5, 5))
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                allowFileAccess = false
                allowContentAccess = false
                allowFileAccessFromFileURLs = false
                allowUniversalAccessFromFileURLs = false
                javaScriptCanOpenWindowsAutomatically = false
                setSupportMultipleWindows(false)
                mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
                safeBrowsingEnabled = true
            }
            webViewClient = object : WebViewClient() {
                // The shell is a packaged local app. Never let links or script
                // navigation turn this preview into a general-purpose browser.
                override fun shouldOverrideUrlLoading(
                    view: WebView?,
                    request: WebResourceRequest
                ): Boolean {
                    val uri = request.url
                    return uri.scheme != "https" || uri.host != APP_ASSET_HOST
                }

                override fun shouldInterceptRequest(
                    view: WebView?,
                    request: WebResourceRequest
                ): WebResourceResponse? =
                    assetLoader.shouldInterceptRequest(request.url)
            }
        }
        setContentView(webView)
        webView?.loadUrl("$APP_ASSET_ORIGIN/assets/orion-ui.html")
    }

    private fun showMissingAsset() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(32, 32, 32, 32)
            setBackgroundColor(android.graphics.Color.rgb(5, 5, 5))
        }
        root.addView(TextView(this).apply {
            text = "ORION — INTERFACE WEB\\n\\nLe fichier orion-ui.html n'est pas intégré. L'interface native et le CORE restent disponibles."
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
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if (webView?.canGoBack() == true) webView?.goBack() else super.onBackPressed()
    }

    override fun onDestroy() {
        webView?.apply {
            stopLoading()
            loadUrl("about:blank")
            destroy()
        }
        webView = null
        super.onDestroy()
    }

    private companion object {
        const val APP_ASSET_HOST = "appassets.androidplatform.net"\n        const val APP_ASSET_ORIGIN = "https://$APP_ASSET_HOST"
    }
}
