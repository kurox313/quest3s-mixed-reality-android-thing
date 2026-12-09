// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.kurox313.roomtop.pluginhost

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.KeyEvent
import android.view.View
import android.webkit.WebResourceResponse
import android.webkit.WebView
import androidx.webkit.JavaScriptReplyProxy
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * The plugin system, as the launcher sees it. Create one per activity, call [start], and use
 * [widgets], [openWidget], [openPluginBrowser] and [triggerPalmAction] from launcher UI.
 *
 * Threading: public methods are called on the main thread. Bridge calls from pages run on
 * background threads (file and network work) and hop back to the main thread for UI.
 */
class PluginRuntime(
    private val context: Context,
    private val bridge: PluginHostBridge,
    rootDir: File = File(context.filesDir, "plugins"),
) {
    companion object {
        private const val TAG = "PluginHost"
        const val KIND_PREFIX = "plugin:"
        const val BROWSER_ID = "launcher.plugins"
        private const val BACKGROUND_IDLE_MS = 60_000L
        private const val JS_OBJECT = "__spatialHost"
    }

    private val main = Handler(Looper.getMainLooper())
    private val audio by lazy { context.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager }
    val store = PluginStore(rootDir)
    val hostVersion: Semver = Semver.parse(bridge.hostVersion.substringBefore('+')) ?: Semver(0, 1, 0, null)
    val registry = PluginRegistry(store, hostVersion)
    private val fetcher = UrlConnectionFetcher("${bridge.hostName}/${bridge.hostVersion} (plugin browser)")
    private val installer = PluginInstaller(store, registry, fetcher)
    private val alarms = AlarmBook(store.alarmsFile)

    /** Ordinary bridge calls: one thread, so calls from a page are handled in the order they were made. */
    private val serial: Executor = Executors.newSingleThreadExecutor { r -> Thread(r, "plugin-bridge").apply { isDaemon = true } }
    /** The plugin browser's downloads must not hold up other plugins' storage calls. */
    private val pool: Executor = Executors.newCachedThreadPool { r -> Thread(r, "plugin-manager").apply { isDaemon = true } }

    private val views = ConcurrentHashMap<String, ViewHandle>()
    private val storages = ConcurrentHashMap<String, PluginStorage>()
    private val registeredKinds = HashSet<String>()
    private var started = false

    private val actions = object : ManagerActions {
        override fun addWidget(pluginId: String, widgetId: String): String =
            onMain { openView(pluginId, ViewKind.WIDGET, widgetId, null, null) } ?: throw BridgeError("not_found", "No such widget, or the plugin is off")
        override fun openPanel(pluginId: String, panelId: String): String =
            onMain { openView(pluginId, ViewKind.PANEL, panelId, null, null) } ?: throw BridgeError("not_found", "No such panel, or the plugin is off")
        override fun closeViewsOf(pluginId: String) = onMain { closeViewsOfNow(pluginId) }
        override fun clearData(pluginId: String) {
            (storages.remove(pluginId) ?: PluginStorage(store.dataFile(pluginId))).clear()
            alarms.cancelAll(pluginId)
            main.post { scheduleAlarms() }
        }
        override fun appearanceChanged() { main.post { applyAppearance() } }
        override fun pluginsChanged() { main.post { onPluginsChanged() } }
    }

    val manager = PluginManagerService(store, registry, installer, fetcher, actions)

    private val services = Services()
    private val dispatcher = BridgeDispatcher(services, serial)
    private val managerDispatcher = BridgeDispatcher(services, pool)

    // ------------------------------------------------------------------ public API

    /** Loads plugins, registers their window kinds (restoring saved widgets), applies the theme. */
    fun start() {
        check(Looper.myLooper() == Looper.getMainLooper()) { "start() must run on the main thread" }
        if (started) return
        started = true
        AssetSource.builtins(context.assets).forEach { (label, src) -> registry.addBuiltin(src, label) }
        registry.loadInstalled()
        registry.problems.forEach { (id, p) -> Log.w(TAG, "plugin $id not loaded: $p") }
        if (store.getBool("developerMode", false)) WebView.setWebContentsDebuggingEnabled(true)
        onPluginsChanged()
        applyAppearance()
        scheduleAlarms()
        bridge.observeMedia { state ->
            views.values.filter { PluginPermission.MEDIA_CONTROL in registry.granted(it.ctx.pluginId) }.forEach { it.event("media", state.toJson()) }
        }
    }

    /** Call from the activity's onResume: catches up on alarms that came due while the headset slept. */
    fun onResume() = scheduleAlarms()

    fun destroy() {
        bridge.observeMedia(null)
        main.removeCallbacksAndMessages(null)
        views.values.toList().forEach { it.destroy(closedByHost = false) }
    }

    data class WidgetInfo(
        val pluginId: String,
        val pluginName: String,
        val widgetId: String,
        val name: String,
        val description: String?,
        val size: Size,
        val placement: Placement,
        val iconPath: String?,
    )

    /** Widgets from enabled plugins, for the launcher's "add widget" list. */
    fun widgets(): List<WidgetInfo> = registry.enabled().flatMap { p ->
        p.manifest.widgets.map { WidgetInfo(p.id, p.manifest.name, it.id, it.name, it.description, it.size, it.placement, p.manifest.icon) }
    }

    /** Puts a new widget in the room. Returns the window id, or null if the plugin is gone or off. */
    fun openWidget(pluginId: String, widgetId: String): String? = openView(pluginId, ViewKind.WIDGET, widgetId, null, null)

    fun openPanel(pluginId: String, panelId: String, launchData: Any? = null): String? = openView(pluginId, ViewKind.PANEL, panelId, launchData, null)

    fun openPluginBrowser(): String? = openPanel(BROWSER_ID, "browser")

    fun palmActions(): List<PluginPalmAction> = registry.enabled().flatMap { p ->
        p.manifest.palmActions.map { PluginPalmAction(p.id, it.id, it.label, it.icon ?: p.manifest.icon) }
    }

    fun triggerPalmAction(pluginId: String, actionId: String) {
        val p = registry.get(pluginId)?.takeIf { registry.isEnabled(pluginId) } ?: return
        val action = p.manifest.palmActions.firstOrNull { it.id == actionId } ?: return
        when {
            action.opens != null -> openView(pluginId, ViewKind.PANEL, action.opens, null, null)
            action.command != null -> {
                val bg = views.values.firstOrNull { it.ctx.pluginId == pluginId && it.ctx.kind == ViewKind.BACKGROUND } ?: startBackground(p)
                bg?.event("command", JSONObject().put("id", action.command).put("args", JSONObject.NULL))
            }
        }
    }

    /** A file from a plugin's folder (icons, skyboxes, models, sounds). Caller closes it. */
    fun openFile(pluginId: String, path: String): InputStream? = registry.get(pluginId)?.source?.open(path)

    fun currentTheme(): ResolvedTheme = manager.currentTheme()

    // ------------------------------------------------------------------ views

    /** One open plugin page. Panel-backed views have [panelId]; the background page does not. */
    inner class ViewHandle(val ctx: ViewContext, val contribution: ViewContribution) {
        val panelId: String? get() = if (ctx.kind == ViewKind.BACKGROUND) null else ctx.viewId
        var container: PluginPanelView? = null
        internal var web: PluginWebView? = null
        @Volatile var proxy: JavaScriptReplyProxy? = null
        @Volatile var visible = true
        @Volatile var lastActivity = System.currentTimeMillis()
        @Volatile var destroyed = false
        private val queued = ArrayList<String>()
        val dispatcherFor get() = if (registry.isPrivileged(ctx.pluginId)) managerDispatcher else dispatcher

        fun onMessage(json: String, reply: JavaScriptReplyProxy) {
            lastActivity = System.currentTimeMillis()
            if (proxy == null) {
                proxy = reply
                main.post { synchronized(queued) { queued.forEach { post(it) }; queued.clear() } }
            }
            dispatcherFor.handle(ctx, json) { out -> main.post { post(out) } }
        }

        private fun post(json: String) {
            if (destroyed) return
            try { proxy?.postMessage(json) } catch (e: Exception) { Log.w(TAG, "${ctx.pluginId}: could not deliver message", e) }
        }

        /** Sends an event; held until the page has said hello so nothing is lost while it loads. */
        fun event(name: String, data: Any?) {
            val json = JSONObject().put("v", 1).put("type", "event").put("name", name).put("data", data ?: JSONObject.NULL).toString()
            main.post {
                if (destroyed) return@post
                if (proxy == null) synchronized(queued) { queued += json } else post(json)
            }
            lastActivity = System.currentTimeMillis()
        }

        fun changeVisibility(v: Boolean) {
            if (destroyed || visible == v) return
            visible = v
            event("visibility", JSONObject().put("visible", v))
            // Let the page hear the event before its timers and drawing are paused.
            if (v) web?.onResume() else main.postDelayed({ if (!visible) web?.onPause() }, 300)
        }

        fun destroy(closedByHost: Boolean) {
            if (destroyed) return
            destroyed = true
            views.remove(ctx.viewId)
            if (!closedByHost) panelId?.let { id -> runCatching { bridge.closePanel(id) } }
            web?.let { w ->
                w.stopLoading()
                (w.parent as? android.view.ViewGroup)?.removeView(w)
                w.destroy()
            }
            web = null
            proxy = null
        }

        internal val keyTarget = object : PluginKeyTarget {
            override fun insert(text: String) {
                web?.evaluateJavascript("document.execCommand('insertText', false, ${JSONObject.quote(text)});", null)
            }
            override fun backspace() { web?.sendKey(KeyEvent.KEYCODE_DEL) }
            override fun enter() { web?.sendKey(KeyEvent.KEYCODE_ENTER) }
        }
    }

    private fun payloadFor(kind: ViewKind, contributionId: String, instanceId: String, launchData: Any?) =
        JSONObject().put("kind", kind.wire).put("contribution", contributionId).put("instance", instanceId)
            .put("data", launchData ?: JSONObject.NULL).toString()

    private fun openView(pluginId: String, kind: ViewKind, contributionId: String, launchData: Any?, instanceId: String?): String? {
        val p = registry.get(pluginId)?.takeIf { registry.isEnabled(pluginId) } ?: return null
        val c = p.manifest.view(kind, contributionId) ?: return null
        ensureKind(p.id)
        val instance = instanceId ?: UUID.randomUUID().toString()
        return bridge.openPanel(
            PluginPanelSpec(
                kind = KIND_PREFIX + p.id,
                payload = payloadFor(kind, c.id, instance, launchData),
                title = c.name,
                widthMeters = c.size.width,
                heightMeters = c.size.height,
                minSize = c.minSize,
                maxSize = c.maxSize,
                resizable = c.resizable,
                placement = c.placement,
                // The plugin browser is a singleton window.
                reuseKey = if (registry.isPrivileged(p.id)) "plugin-browser" else null,
            ),
        )
    }

    /** Registers the window kind for a plugin once; saved windows of that kind are restored by the launcher then. */
    private fun ensureKind(pluginId: String) {
        if (!registeredKinds.add(pluginId)) return
        bridge.registerContent(KIND_PREFIX + pluginId) { ctx, panelId, payload -> createPanelContent(ctx, pluginId, panelId, payload) }
    }

    private fun createPanelContent(viewContext: Context, pluginId: String, panelId: String, payload: String): View {
        val json = runCatching { JSONObject(payload) }.getOrNull()
        val kind = json?.optString("kind")?.let(ViewKind::fromWire) ?: ViewKind.WIDGET
        val contributionId = json?.optString("contribution").orEmpty()
        val p = registry.get(pluginId)
        val c = p?.manifest?.view(kind, contributionId)
        val ctx = ViewContext(
            viewId = panelId, pluginId = pluginId, kind = kind, contributionId = contributionId,
            instanceId = json?.optString("instance")?.takeIf { it.isNotEmpty() } ?: panelId,
            launchData = json?.opt("data")?.takeUnless { it == JSONObject.NULL },
        )
        if (p == null || c == null || !registry.isEnabled(pluginId)) {
            val handle = ViewHandle(ctx, c ?: ViewContribution(contributionId, pluginId, null, "index.html", Size(0.4f, 0.3f), null, null, true, Placement.FLOAT, false))
            return PluginPanelView(viewContext, handle).apply { showMessage("This plugin is turned off or no longer installed.", null) }
        }
        val handle = ViewHandle(ctx, c)
        val container = PluginPanelView(viewContext, handle)
        handle.container = container
        views[panelId] = handle
        loadPage(viewContext, handle, p)
        return container
    }

    @SuppressLint("RequiresFeature")
    private fun loadPage(viewContext: Context, handle: ViewHandle, p: LoadedPlugin) {
        val container = handle.container
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
            container?.showMessage("Plugins need a newer Android System WebView. Update it from the Quest store.", null)
            return
        }
        val web = PluginWebView(viewContext) { bridge.usesBuiltInKeyboard }
        handle.web = web
        PluginWebViews.configure(web)
        web.webViewClient = PluginWebViews.Client(this, handle)
        web.webChromeClient = PluginWebViews.Chrome(p.id)
        val origin = PluginOrigins.origin(p.id)
        WebViewCompat.addWebMessageListener(web, JS_OBJECT, setOf(origin)) { _, message, sourceOrigin, isMainFrame, reply ->
            // Only the plugin's own top-level page may talk to the host.
            if (!isMainFrame || sourceOrigin.scheme != "https" || sourceOrigin.host != PluginOrigins.host(p.id)) return@addWebMessageListener
            message.data?.let { handle.onMessage(it, reply) }
        }
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            WebViewCompat.addDocumentStartJavaScript(web, PluginWebViews.HARDENING_JS, setOf(origin))
        }
        container?.removeAllViews()
        container?.addView(web, android.widget.FrameLayout.LayoutParams(android.widget.FrameLayout.LayoutParams.MATCH_PARENT, android.widget.FrameLayout.LayoutParams.MATCH_PARENT))
        web.loadUrl(PluginOrigins.url(p.id, handle.contribution.entry))
    }

    private fun startBackground(p: LoadedPlugin): ViewHandle? {
        val c = p.manifest.view(ViewKind.BACKGROUND, "background") ?: return null
        val ctx = ViewContext("bg-" + UUID.randomUUID(), p.id, ViewKind.BACKGROUND, "background", "background", null)
        val handle = ViewHandle(ctx, c)
        views[ctx.viewId] = handle
        // A hidden page with no window. Stopped after a minute without activity.
        loadPage(context, handle, p)
        handle.web?.setBackgroundColor(Color.TRANSPARENT)
        scheduleBackgroundCheck(handle)
        return handle
    }

    private fun scheduleBackgroundCheck(h: ViewHandle) {
        main.postDelayed({
            if (h.destroyed) return@postDelayed
            if (System.currentTimeMillis() - h.lastActivity > BACKGROUND_IDLE_MS) h.destroy(closedByHost = true) else scheduleBackgroundCheck(h)
        }, BACKGROUND_IDLE_MS / 2)
    }

    private fun closeViewsOfNow(pluginId: String) {
        views.values.filter { it.ctx.pluginId == pluginId }.forEach { it.destroy(closedByHost = false) }
    }

    internal fun onRenderProcessGone(h: ViewHandle) {
        val p = registry.get(h.ctx.pluginId)
        h.web?.let { (it.parent as? android.view.ViewGroup)?.removeView(it); it.destroy() }
        h.web = null
        h.proxy = null
        val container = h.container ?: run { h.destroy(closedByHost = true); return }
        container.showMessage("${p?.manifest?.name ?: "This plugin"} stopped. Tap to restart it.") {
            if (p != null && !h.destroyed) loadPage(container.context, h, p)
        }
    }

    // ------------------------------------------------------------------ files

    internal fun granted(pluginId: String) = registry.granted(pluginId)

    /** Serves a plugin's own file, or the shared SDK under /__host/, with the sandbox headers. */
    internal fun serve(pluginId: String, rawPath: String): WebResourceResponse {
        val path = rawPath.trimStart('/').ifEmpty { "index.html" }
        val stream = if (path.startsWith("__host/")) AssetSource.sdkFile(context.assets, path.removePrefix("__host/"))
        else registry.get(pluginId)?.source?.open(path)
        stream ?: return PluginWebViews.notFound()
        val mime = PluginWebViews.mimeType(path)
        val headers = mapOf(
            // On every response, not just HTML: workers take their rules from their own script.
            "Content-Security-Policy" to PluginCsp.build(granted(pluginId)),
            "X-Content-Type-Options" to "nosniff",
            "Cache-Control" to "no-cache",
            "Referrer-Policy" to "no-referrer",
        )
        val encoding = if (mime.startsWith("text/") || mime == "application/json" || mime == "image/svg+xml") "utf-8" else null
        return WebResourceResponse(mime, encoding, 200, "OK", headers, stream)
    }

    // ------------------------------------------------------------------ appearance and catalog

    private fun applyAppearance() {
        val theme = manager.currentTheme()
        bridge.applyTheme(theme)
        val themeJson = theme.toJson()
        views.values.forEach { it.event("theme", themeJson) }
        bridge.applyEnvironment(
            manager.currentEnvironment()?.let { e ->
                val c = e.contribution
                PluginEnvironment(
                    e.key, e.pluginId, c.name, c.tint?.let(::parseArgb), c.passthrough, c.skybox, c.model, c.ambientSound,
                )
            },
        )
    }

    /** "#RRGGBBAA" to Android's ARGB int. */
    private fun parseArgb(hex: String): Int? {
        if (hex.length != 9) return null
        val rgb = hex.substring(1, 7).toLongOrNull(16) ?: return null
        val a = hex.substring(7, 9).toLongOrNull(16) ?: return null
        return ((a shl 24) or rgb).toInt()
    }

    private fun onPluginsChanged() {
        registry.enabled().forEach { ensureKind(it.id) }
        bridge.onPalmActionsChanged(palmActions())
        bridge.onWidgetsChanged()
        WebView.setWebContentsDebuggingEnabled(store.getBool("developerMode", false))
        views.values.filter { registry.isPrivileged(it.ctx.pluginId) }.forEach { it.event("plugins", null) }
    }

    // ------------------------------------------------------------------ alarms

    private val alarmTick = Runnable { fireDueAlarms() }

    private fun scheduleAlarms() {
        main.removeCallbacks(alarmTick)
        val next = alarms.next() ?: return
        main.postDelayed(alarmTick, (next.at - System.currentTimeMillis()).coerceIn(0L, 60_000L))
    }

    private fun fireDueAlarms() {
        for (a in alarms.takeDue(System.currentTimeMillis())) {
            val p = registry.get(a.pluginId) ?: continue
            if (!registry.isEnabled(a.pluginId) || PluginPermission.NOTIFICATIONS !in registry.granted(a.pluginId)) continue
            bridge.showNotification(p.manifest.name, a.title, a.body)
            views.values.filter { it.ctx.pluginId == a.pluginId }.forEach { it.event("alarm", JSONObject().put("id", a.id)) }
        }
        scheduleAlarms()
    }

    // ------------------------------------------------------------------ helpers

    /** Runs [block] on the main thread and waits for it (bridge calls run on worker threads). */
    private fun <T> onMain(block: () -> T): T {
        if (Looper.myLooper() == Looper.getMainLooper()) return block()
        val latch = CountDownLatch(1)
        var result: Result<T>? = null
        main.post { result = runCatching(block); latch.countDown() }
        if (!latch.await(5, TimeUnit.SECONDS)) throw BridgeError("timeout", "The launcher did not answer in time")
        return result!!.getOrThrow()
    }

    private fun handleOf(view: ViewContext) = views[view.viewId] ?: throw BridgeError("closed", "This view was closed")

    private fun pluginName(id: String) = registry.get(id)?.manifest?.name ?: id

    // ------------------------------------------------------------------ bridge services

    private inner class Services : BridgeServices {
        override fun hello(view: ViewContext): JSONObject {
            val m = registry.get(view.pluginId)?.manifest ?: throw BridgeError("not_found", "plugin not loaded")
            return JSONObject()
                .put("protocol", 1)
                .put("host", JSONObject().put("name", bridge.hostName).put("version", hostVersion.toString()).put("platform", "quest"))
                .put("plugin", JSONObject().put("id", m.id).put("name", m.name).put("version", m.version.toString()))
                .put("contribution", JSONObject().put("kind", view.kind.wire).put("id", view.contributionId))
                .put("instanceId", view.instanceId)
                .put("launchData", view.launchData ?: JSONObject.NULL)
                .put("theme", manager.currentTheme().toJson())
                .put("permissions", JSONObject().put("granted", JsonFiles.array(granted(m.id).sorted())).put("optional", JsonFiles.array(m.optionalPermissions)))
                .put("locale", Locale.getDefault().toLanguageTag())
        }

        override fun storage(pluginId: String) = storages.getOrPut(pluginId) { PluginStorage(store.dataFile(pluginId)) }

        override fun broadcast(pluginId: String, event: String, data: Any?, exceptViewId: String?) {
            views.values.filter { it.ctx.pluginId == pluginId && it.ctx.viewId != exceptViewId }.forEach { it.event(event, data) }
        }

        override fun granted(pluginId: String) = registry.granted(pluginId)
        override fun optionalPermissions(pluginId: String) = registry.get(pluginId)?.manifest?.optionalPermissions ?: emptyList()

        override fun viewInfo(view: ViewContext): JSONObject {
            val h = handleOf(view)
            val size = h.panelId?.let { id -> onMain { bridge.panelSize(id) } } ?: (h.contribution.size.width to h.contribution.size.height)
            return JSONObject().put("viewId", view.viewId).put("instanceId", view.instanceId)
                .put("width", size.first.toDouble()).put("height", size.second.toDouble()).put("visible", h.visible)
        }

        override fun setTitle(view: ViewContext, title: String) {
            val id = handleOf(view).panelId ?: return
            main.post { bridge.setPanelTitle(id, title) }
        }

        override fun resize(view: ViewContext, width: Float, height: Float) {
            val h = handleOf(view)
            if (!h.contribution.resizable) throw BridgeError("not_resizable", "This view has \"resizable\": false")
            val id = h.panelId ?: throw BridgeError("not_supported", "The background page has no window")
            val s = h.contribution.clamp(width, height)
            if (!onMain { bridge.resizePanel(id, s.width, s.height) }) throw BridgeError("not_supported", "This launcher cannot resize windows from plugins yet")
        }

        override fun closeView(view: ViewContext) {
            val h = handleOf(view)
            main.post { h.destroy(closedByHost = false) }
        }

        override fun openPanel(view: ViewContext, panelId: String, data: Any?): String {
            if (data != null && data.toString().length > 10_000) throw BridgeError("bad_request", "data is limited to 10 KB")
            return onMain { openView(view.pluginId, ViewKind.PANEL, panelId, data, null) }
                ?: throw BridgeError("not_found", "No panel \"$panelId\" in contributes.panels")
        }

        override fun requestPermission(view: ViewContext, permission: String, done: (Boolean) -> Unit) {
            val (title, detail) = PluginPermission.describe(permission)
            main.post {
                var answered = false
                bridge.askPermission(PermissionRequest(view.pluginId, pluginName(view.pluginId), permission, title, detail)) { yes ->
                    if (answered) return@askPermission
                    answered = true
                    if (yes) registry.setGranted(view.pluginId, permission, true)
                    done(yes)
                }
            }
        }

        override fun notify(view: ViewContext, title: String, body: String) {
            main.post { bridge.showNotification(pluginName(view.pluginId), title, body) }
        }

        override val alarms: AlarmBook get() = this@PluginRuntime.alarms
        override fun alarmsChanged() { main.post { scheduleAlarms() } }

        override fun clipboardWrite(text: String) {
            main.post {
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("text", text))
            }
        }

        override fun mediaState() = onMain {
            val s = bridge.mediaState()
            // Without a richer source from the launcher, media keys still work for whatever app is playing.
            if (s.available) s else MediaState(available = true, playing = audio.isMusicActive)
        }

        override fun mediaCommand(command: String) {
            main.post {
                if (bridge.mediaState().available) { bridge.mediaCommand(command); return@post }
                val code = when (command) {
                    "play" -> KeyEvent.KEYCODE_MEDIA_PLAY
                    "pause" -> KeyEvent.KEYCODE_MEDIA_PAUSE
                    "next" -> KeyEvent.KEYCODE_MEDIA_NEXT
                    "previous" -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
                    else -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
                }
                audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
                audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
            }
        }
        override fun listApps() = onMain { bridge.listApps() }
        override fun launchApp(packageName: String) { main.post { bridge.launchApp(packageName) } }

        override fun openUrl(view: ViewContext, url: String, done: (Boolean) -> Unit) {
            main.post { bridge.openUrl(pluginName(view.pluginId), url, done) }
        }

        override fun inputFocus(view: ViewContext, editing: Boolean) {
            val h = views[view.viewId] ?: return
            val id = h.panelId ?: return
            main.post { bridge.onTextInputFocus(id, editing, h.keyTarget) }
        }

        override fun manager(view: ViewContext) = if (registry.isPrivileged(view.pluginId)) manager else null
    }
}
