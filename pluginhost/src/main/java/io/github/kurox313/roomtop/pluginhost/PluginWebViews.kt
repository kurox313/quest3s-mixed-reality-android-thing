// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.kurox313.roomtop.pluginhost

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.util.Log
import android.view.Gravity
import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.webkit.ConsoleMessage
import android.webkit.GeolocationPermissions
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.TextView
import java.io.ByteArrayInputStream

/**
 * The window content for one plugin page. The launcher wires its window lifecycle to
 * [onSleep], [onWake] and [onClosed].
 */
class PluginPanelView internal constructor(context: Context, internal val handle: PluginRuntime.ViewHandle) : FrameLayout(context) {
    init {
        setBackgroundColor(Color.TRANSPARENT)
    }

    /** The window is out of sight: the page is told, and the WebView stops drawing. */
    fun onSleep() = handle.changeVisibility(false)

    fun onWake() = handle.changeVisibility(true)

    /** The window was closed for good: the WebView is destroyed. */
    fun onClosed() = handle.destroy(closedByHost = true)

    internal fun showMessage(text: String, onTap: (() -> Unit)?) {
        removeAllViews()
        addView(
            TextView(context).apply {
                this.text = text
                setTextColor(Color.WHITE)
                textSize = 18f
                gravity = Gravity.CENTER
                setPadding(32, 32, 32, 32)
                setBackgroundColor(Color.argb(160, 20, 20, 26))
                if (onTap != null) setOnClickListener { onTap() }
            },
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT),
        )
    }
}

/** A WebView that keeps the system keyboard away when the launcher's own keyboard is in use. */
@SuppressLint("ViewConstructor")
internal class PluginWebView(context: Context, private val builtInKeyboard: () -> Boolean) : WebView(context) {
    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection? =
        if (builtInKeyboard()) null else super.onCreateInputConnection(outAttrs)

    fun sendKey(code: Int) {
        dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
        dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
    }
}

/** Sandbox settings and request filtering for plugin pages. See docs/plugins/architecture.md. */
internal object PluginWebViews {
    private const val TAG = "PluginHost"

    @SuppressLint("SetJavaScriptEnabled")
    fun configure(web: WebView) {
        web.setBackgroundColor(Color.TRANSPARENT)
        with(web.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            setGeolocationEnabled(false)
            setSupportMultipleWindows(false)
            javaScriptCanOpenWindowsAutomatically = false
            // Timers and alarms play a chime without a tap first.
            mediaPlaybackRequiresUserGesture = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            builtInZoomControls = false
            setSupportZoom(false)
            cacheMode = WebSettings.LOAD_NO_CACHE
        }
        web.isVerticalScrollBarEnabled = false
        web.isHorizontalScrollBarEnabled = false
    }

    fun forbidden(): WebResourceResponse =
        WebResourceResponse("text/plain", "utf-8", 403, "Forbidden", mapOf("Cache-Control" to "no-store"), ByteArrayInputStream(ByteArray(0)))

    fun notFound(): WebResourceResponse =
        WebResourceResponse("text/plain", "utf-8", 404, "Not Found", mapOf("Cache-Control" to "no-store"), ByteArrayInputStream(ByteArray(0)))

    private val TYPES = mapOf(
        "html" to "text/html", "htm" to "text/html", "js" to "text/javascript", "mjs" to "text/javascript", "css" to "text/css",
        "json" to "application/json", "svg" to "image/svg+xml", "png" to "image/png", "jpg" to "image/jpeg", "jpeg" to "image/jpeg",
        "webp" to "image/webp", "gif" to "image/gif", "woff2" to "font/woff2", "woff" to "font/woff", "ttf" to "font/ttf",
        "mp3" to "audio/mpeg", "ogg" to "audio/ogg", "wav" to "audio/wav", "glb" to "model/gltf-binary", "txt" to "text/plain",
        "wasm" to "application/wasm",
    )

    fun mimeType(path: String) = TYPES[path.substringAfterLast('.', "").lowercase()] ?: "application/octet-stream"

    class Client(private val runtime: PluginRuntime, private val handle: PluginRuntime.ViewHandle) : WebViewClient() {
        private val pluginId = handle.ctx.pluginId

        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
            val url = request.url
            val scheme = url.scheme ?: return forbidden()
            val host = url.host
            val target = PluginOrigins.pluginIdForHost(host)
            if (target != null) {
                // Our own files. Never another plugin's.
                if (target != pluginId || scheme != "https" || request.method != "GET") return forbidden()
                return runtime.serve(pluginId, url.path ?: "/")
            }
            if (scheme == "data" || scheme == "blob") return null
            if (scheme == "https" && host != null && PluginPermission.hostAllowed(host, PluginPermission.networkHosts(runtime.granted(pluginId)))) {
                return null // the WebView fetches it; CSP also allows exactly these hosts
            }
            Log.i(TAG, "$pluginId: blocked ${request.method} $scheme://$host (no network permission for it)")
            return forbidden()
        }

        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            // Pages may move around inside their own plugin; links elsewhere go through spatial.openUrl.
            return PluginOrigins.pluginIdForHost(request.url.host) != pluginId
        }

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            // A crashing or memory-hungry plugin must never take the launcher down with it.
            Log.w(TAG, "$pluginId: page process gone (crash=${detail.didCrash()})")
            runtime.onRenderProcessGone(handle)
            return true
        }
    }

    class Chrome(private val pluginId: String) : WebChromeClient() {
        override fun onPermissionRequest(request: PermissionRequest) = request.deny()

        override fun onGeolocationPermissionsShowPrompt(origin: String?, callback: GeolocationPermissions.Callback) =
            callback.invoke(origin, false, false)

        override fun onConsoleMessage(m: ConsoleMessage): Boolean {
            val line = "$pluginId: ${m.message()} (${m.sourceId()?.substringAfterLast('/')}:${m.lineNumber()})"
            when (m.messageLevel()) {
                ConsoleMessage.MessageLevel.ERROR -> Log.e(TAG, line)
                ConsoleMessage.MessageLevel.WARNING -> Log.w(TAG, line)
                else -> Log.d(TAG, line)
            }
            return true
        }
    }

    /** Best effort: plugins get no WebRTC, which could otherwise reach hosts outside their network permission. */
    const val HARDENING_JS = """
        (function(){ try {
          ['RTCPeerConnection','webkitRTCPeerConnection','RTCDataChannel'].forEach(function(n){
            try { Object.defineProperty(window, n, { value: undefined, writable: false, configurable: false }); } catch (e) {}
          });
        } catch (e) {} })();
    """
}
