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
import androidx.webkit.WebViewCompat
import androidx.webkit.WebMessageCompat
import org.json.JSONArray
import org.json.JSONObject

/**
 * Local ORION web shell served from AndroidX's HTTPS app-assets origin.
 * A narrowly allowlisted WebMessage bridge exposes only CORE status and the
 * existing conversation pipeline; no parallel memory or arbitrary native calls exist.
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
        webView?.let { localWebView ->
            installCoreBridge(localWebView)
        }
        setContentView(webView)
        webView?.loadUrl("$APP_ASSET_ORIGIN/assets/orion-ui.html")
    }

    private fun installCoreBridge(target: WebView) {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) return

        val requestTimes = ArrayDeque<Long>()
        WebViewCompat.addWebMessageListener(
            target,
            BRIDGE_NAME,
            setOf(APP_ASSET_ORIGIN),
            object : WebViewCompat.WebMessageListener {
                override fun onPostMessage(
                    view: WebView,
                    message: WebMessageCompat,
                    sourceOrigin: android.net.Uri,
                    isMainFrame: Boolean,
                    replyProxy: androidx.webkit.JavaScriptReplyProxy
                ) {
                    if (!isMainFrame || sourceOrigin.scheme != "https" ||
                        sourceOrigin.host != APP_ASSET_HOST) return

                    val now = android.os.SystemClock.elapsedRealtime()
                    synchronized(requestTimes) {
                        while (requestTimes.isNotEmpty() && now - requestTimes.first() > RATE_WINDOW_MS) {
                            requestTimes.removeFirst()
                        }
                        if (requestTimes.size >= MAX_REQUESTS_PER_WINDOW) {
                            replyProxy.postMessage(errorResponse("rate_limited"))
                            return
                        }
                        requestTimes.addLast(now)
                    }

                    if (message.type != WebMessageCompat.TYPE_STRING) {
                        replyProxy.postMessage(errorResponse("string_payload_required"))
                        return
                    }
                    val rawMessage = message.data ?: run {
                        replyProxy.postMessage(errorResponse("empty_payload"))
                        return
                    }
                    if (rawMessage.length > MAX_BRIDGE_PAYLOAD_CHARS) {
                        replyProxy.postMessage(errorResponse("payload_too_large"))
                        return
                    }
                    val payload = runCatching {
                        JSONObject(rawMessage)
                    }.getOrNull() ?: run {
                        replyProxy.postMessage(errorResponse("invalid_json"))
                        return
                    }
                    val requestId = payload.optString("id").take(64)
                    val action = payload.optString("action")
                    val services = com.orion.assistant.ui.design.OrionServiceLocator.snapshot()
                    val response = when (action) {
                        "core.status" -> JSONObject()
                            .put("ok", true)
                            .put("id", requestId)
                            .put("ready", services != null)
                            .put("core", if (services != null) "available" else "unavailable")
                        "conversation.history" -> {
                            if (services == null) {
                                errorObject(requestId, "core_unavailable")
                            } else {
                                val items = JSONArray()
                                services.conversationHistory.takeLast(MAX_HISTORY_ITEMS).forEach { item -> items.put(item) }
                                JSONObject().put("ok", true).put("id", requestId)
                                    .put("conversationId", services.activeConversationId)
                                    .put("history", items)
                            }
                        }
                        "conversation.send" -> {
                            val text = payload.optString("text").trim()
                            when {
                                services == null -> errorObject(requestId, "core_unavailable")
                                text.isEmpty() -> errorObject(requestId, "empty_message")
                                text.length > MAX_MESSAGE_CHARS -> errorObject(requestId, "message_too_long")
                                else -> {
                                    // The registered callback is MainActivity's existing processMessage()
                                    // pipeline; it persists into the existing encrypted conversation store.
                                    view.post {
                                        runCatching { services.sendMessage(text) }
                                            .onSuccess {
                                                replyProxy.postMessage(
                                                    JSONObject().put("ok", true).put("id", requestId)
                                                        .put("accepted", true).toString()
                                                )
                                            }
                                            .onFailure {
                                                replyProxy.postMessage(errorResponse("send_failed", requestId))
                                            }
                                    }
                                    null
                                }
                            }
                        }
                        else -> errorObject(requestId, "action_not_allowed")
                    }
                    response?.let { replyProxy.postMessage(it.toString()) }
                }
            }
        )
    }

    private fun errorObject(id: String, code: String): JSONObject =
        JSONObject().put("ok", false).put("id", id).put("error", code)

    private fun errorResponse(code: String, id: String = ""): String =
        errorObject(id, code).toString()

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
        const val APP_ASSET_HOST = "appassets.androidplatform.net"
        const val APP_ASSET_ORIGIN = "https://$APP_ASSET_HOST"
    }
}
