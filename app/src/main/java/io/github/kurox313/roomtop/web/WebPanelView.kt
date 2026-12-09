package io.github.kurox313.roomtop.web

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.text.InputType
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import io.github.kurox313.roomtop.keyboard.KeyTarget
import io.github.kurox313.roomtop.keyboard.KeyboardController
import io.github.kurox313.roomtop.panels.PanelManager
import io.github.kurox313.roomtop.panels.SleepAware
import org.json.JSONObject

/**
 * A browser window. Plays protected video (Widevine) where the headset supports it, goes
 * fullscreen into cinema mode, stops drawing when you look away (unless audio or video is
 * playing), and works with Roomtop's own keyboard.
 */
@SuppressLint("ViewConstructor", "SetJavaScriptEnabled")
class WebPanelView(
    context: Context,
    private val panelId: () -> String,
    startUrl: String,
    private val desktopMode: Boolean,
    private val keyboard: KeyboardController,
    private val onNavigated: (url: String, title: String) -> Unit,
    private val onFullscreen: (Boolean) -> Unit,
) : LinearLayout(context), SleepAware, PanelManager.Closeable {

    private val urlField: EditText
    private val webView: RoomtopWebView
    private val content = FrameLayout(context)
    private var customView: View? = null
    private var customCallback: WebChromeClient.CustomViewCallback? = null

    init {
        orientation = VERTICAL

        val toolbar = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14f), dp(10f), dp(14f), dp(8f))
        }
        webView = RoomtopWebView(context) { keyboard.usesBuiltIn }
        toolbar.addView(toolButton("‹", "Back") { if (webView.canGoBack()) webView.goBack() })
        toolbar.addView(toolButton("›", "Forward") { if (webView.canGoForward()) webView.goForward() })
        toolbar.addView(toolButton("⟳", "Reload") { webView.reload() })
        urlField = EditText(context).apply {
            setSingleLine(true)
            inputType = InputType.TYPE_TEXT_VARIATION_URI
            imeOptions = EditorInfo.IME_ACTION_GO
            setTextColor(Color.WHITE)
            setHintTextColor(Color.argb(140, 255, 255, 255))
            hint = "Search or type an address"
            textSize = 16f
            setPadding(dp(18f), dp(8f), dp(18f), dp(8f))
            background = GradientDrawable().apply {
                cornerRadius = dp(22f).toFloat()
                setColor(Color.argb(90, 255, 255, 255))
            }
            showSoftInputOnFocus = !keyboard.usesBuiltIn
            setOnEditorActionListener { _, _, _ ->
                go(text.toString())
                true
            }
            setOnFocusChangeListener { _, hasFocus ->
                if (hasFocus && keyboard.usesBuiltIn) keyboard.show(urlTarget, panelId())
            }
            setOnClickListener { if (keyboard.usesBuiltIn) keyboard.show(urlTarget, panelId()) }
        }
        toolbar.addView(urlField, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(8f) })
        addView(toolbar, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        content.addView(webView, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        addView(content, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))

        setUpWebView()
        go(startUrl)
    }

    private fun setUpWebView() {
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true)
        webView.setBackgroundColor(Color.WHITE)
        with(webView.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            mediaPlaybackRequiresUserGesture = false
            loadWithOverviewMode = true
            useWideViewPort = true
            builtInZoomControls = true
            displayZoomControls = false
            setSupportMultipleWindows(false)
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            if (desktopMode) userAgentString = DESKTOP_UA
        }
        webView.addJavascriptInterface(Bridge(), "RoomtopKeys")
        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val scheme = request.url.scheme ?: return false
                return scheme != "http" && scheme != "https" && scheme != "about" && scheme != "data" && scheme != "blob"
            }

            override fun onPageFinished(view: WebView, url: String) {
                if (!urlField.hasFocus()) urlField.setText(url)
                view.evaluateJavascript(FOCUS_WATCHER_JS, null)
                onNavigated(url, view.title ?: url)
            }
        }
        webView.webChromeClient = object : WebChromeClient() {
            override fun onPermissionRequest(request: PermissionRequest) {
                // Only protected media (DRM video) is granted. Camera and microphone stay off.
                val allowed = request.resources.filter { it == PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID }
                if (allowed.isEmpty()) request.deny() else request.grant(allowed.toTypedArray())
            }

            override fun onReceivedTitle(view: WebView, title: String?) {
                onNavigated(view.url ?: "", title ?: view.url ?: "")
            }

            override fun onShowCustomView(view: View, callback: CustomViewCallback) {
                customView?.let { content.removeView(it) }
                customView = view
                customCallback = callback
                content.addView(view, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
                onFullscreen(true)
            }

            override fun onHideCustomView() {
                customView?.let { content.removeView(it) }
                customView = null
                customCallback = null
                onFullscreen(false)
            }
        }
    }

    fun go(input: String) {
        val url = toUrl(input)
        urlField.clearFocus()
        webView.loadUrl(url)
    }

    // ------------------------------------------------------------ keyboard

    private val urlTarget = object : KeyTarget {
        override fun insert(text: String) {
            urlField.requestFocus()
            urlField.text.replace(urlField.selectionStart.coerceAtLeast(0), urlField.selectionEnd.coerceAtLeast(0), text)
        }

        override fun backspace() {
            val start = urlField.selectionStart
            val end = urlField.selectionEnd
            if (start < 0) return
            if (start != end) urlField.text.delete(start, end) else if (start > 0) urlField.text.delete(start - 1, start)
        }

        override fun enter() {
            keyboard.hide()
            go(urlField.text.toString())
        }

        override fun onKeyboardDetached() {
            urlField.clearFocus()
        }
    }

    private val pageTarget = object : KeyTarget {
        override fun insert(text: String) {
            webView.evaluateJavascript("document.execCommand('insertText', false, ${JSONObject.quote(text)});", null)
        }

        override fun backspace() = sendKey(KeyEvent.KEYCODE_DEL)

        override fun enter() = sendKey(KeyEvent.KEYCODE_ENTER)

        private fun sendKey(code: Int) {
            webView.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
            webView.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
        }
    }

    private inner class Bridge {
        @JavascriptInterface
        fun focus(editing: Boolean) {
            post {
                if (!keyboard.usesBuiltIn) return@post
                if (editing) keyboard.show(pageTarget, panelId())
                else if (keyboard.target.value === pageTarget) keyboard.hide()
            }
        }
    }

    // ------------------------------------------------------------ sleep and lifecycle

    override fun onPanelSleep() {
        // Keep playing audio or video in the background; only pause silent pages.
        webView.evaluateJavascript(MEDIA_PLAYING_JS) { playing ->
            if (playing != "true") webView.onPause()
        }
    }

    override fun onPanelWake() {
        webView.onResume()
    }

    override fun onPanelClosed() {
        if (keyboard.target.value === pageTarget || keyboard.target.value === urlTarget) keyboard.hide()
        customCallback?.onCustomViewHidden()
        webView.stopLoading()
        webView.destroy()
    }

    private fun toolButton(label: String, description: String, action: () -> Unit) = TextView(context).apply {
        text = label
        contentDescription = description
        setTextColor(Color.WHITE)
        textSize = 22f
        gravity = Gravity.CENTER
        val size = dp(46f)
        layoutParams = LayoutParams(size, size).apply { marginEnd = dp(4f) }
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.argb(50, 255, 255, 255))
        }
        isClickable = true
        setOnClickListener { action() }
    }

    private fun dp(v: Float) = (v * resources.displayMetrics.density).toInt()

    /** A WebView that keeps the system keyboard away when Roomtop's own keyboard is in use. */
    private class RoomtopWebView(context: Context, private val builtInKeyboard: () -> Boolean) : WebView(context) {
        override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection? =
            if (builtInKeyboard()) null else super.onCreateInputConnection(outAttrs)
    }

    companion object {
        const val SEARCH_URL = "https://duckduckgo.com/?q="
        private const val DESKTOP_UA =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

        private const val FOCUS_WATCHER_JS = """
            (function(){
              if (window.__roomtopKeys) return; window.__roomtopKeys = true;
              function editable(el){ if(!el) return false; var t=(el.tagName||'').toLowerCase();
                if(t==='textarea') return true;
                if(t==='input'){ var ty=(el.type||'text').toLowerCase();
                  return ['text','search','email','url','tel','password','number',''].indexOf(ty)>=0; }
                return el.isContentEditable; }
              document.addEventListener('focusin', function(e){ if(editable(e.target)) RoomtopKeys.focus(true); }, true);
              document.addEventListener('focusout', function(e){ if(editable(e.target)) setTimeout(function(){
                if(!editable(document.activeElement)) RoomtopKeys.focus(false); }, 150); }, true);
            })();
        """

        private const val MEDIA_PLAYING_JS =
            "Array.prototype.some.call(document.querySelectorAll('video,audio'), function(m){return !m.paused && !m.ended;})"

        fun toUrl(input: String): String {
            val text = input.trim()
            if (text.isEmpty()) return "about:blank"
            if (text.startsWith("http://") || text.startsWith("https://") || text.startsWith("about:")) return text
            return if (!text.contains(' ') && text.contains('.')) "https://$text" else SEARCH_URL + Uri.encode(text)
        }
    }
}
