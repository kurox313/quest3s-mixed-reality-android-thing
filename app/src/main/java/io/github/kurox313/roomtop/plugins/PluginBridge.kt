package io.github.kurox313.roomtop.plugins

import android.app.Activity
import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.meta.spatial.toolkit.AppSystemActivity
import io.github.kurox313.roomtop.BuildConfig
import io.github.kurox313.roomtop.Roomtop
import io.github.kurox313.roomtop.keyboard.KeyTarget
import io.github.kurox313.roomtop.panels.PanelHost
import io.github.kurox313.roomtop.panels.PanelManager
import io.github.kurox313.roomtop.panels.PanelSpec
import io.github.kurox313.roomtop.panels.SleepAware
import io.github.kurox313.roomtop.pluginhost.AppInfo
import io.github.kurox313.roomtop.pluginhost.PermissionRequest
import io.github.kurox313.roomtop.pluginhost.PluginEnvironment
import io.github.kurox313.roomtop.pluginhost.PluginHostBridge
import io.github.kurox313.roomtop.pluginhost.PluginKeyTarget
import io.github.kurox313.roomtop.pluginhost.PluginPalmAction
import io.github.kurox313.roomtop.pluginhost.PluginPanelSpec
import io.github.kurox313.roomtop.pluginhost.PluginPanelView
import io.github.kurox313.roomtop.pluginhost.PluginRuntime
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID

/**
 * Where the community plugin runtime (the :pluginhost module) plugs into the launcher.
 *
 * Plugin windows go through [PanelHost] like every built-in window, so they get handles,
 * resizing, the close bar, room-anchored saving, sleep-when-unseen and room profiles.
 * Launcher UI uses [runtime], [palmActions], [widgets] and [environment] from here.
 */
object PluginBridge {
    @Volatile
    var host: PanelHost? = null
        private set

    @Volatile
    var roomtop: Roomtop? = null
        private set

    /** The plugin system, once [attach] ran. */
    var runtime: PluginRuntime? = null
        private set

    private val _palmActions = MutableStateFlow<List<PluginPalmAction>>(emptyList())
    /** Palm menu buttons added by plugins (the Plugins button among them). Call [triggerPalmAction] on tap. */
    val palmActions: StateFlow<List<PluginPalmAction>> = _palmActions.asStateFlow()

    private val _widgets = MutableStateFlow<List<PluginRuntime.WidgetInfo>>(emptyList())
    /** Widgets the user can add, from every enabled plugin. Call [addWidget] to place one. */
    val widgets: StateFlow<List<PluginRuntime.WidgetInfo>> = _widgets.asStateFlow()

    private val _environment = MutableStateFlow<PluginEnvironment?>(null)
    /** The room mood picked in the plugin browser (a tint over passthrough), or null. */
    val environment: StateFlow<PluginEnvironment?> = _environment.asStateFlow()

    fun attach(activity: AppSystemActivity, host: PanelHost, roomtop: Roomtop) {
        this.host = host
        this.roomtop = roomtop
        val rt = PluginRuntime(activity, HostBridge(activity, host, roomtop))
        runtime = rt
        LauncherExtensions.setBrowse { rt.openPluginBrowser() }
        rt.start()
        activity.application.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityResumed(a: Activity) { if (a === activity) rt.onResume() }
            override fun onActivityDestroyed(a: Activity) {
                if (a !== activity) return
                rt.destroy()
                if (runtime === rt) {
                    runtime = null
                    LauncherExtensions.setBrowse(null)
                    LauncherExtensions.setPalmActions(emptyList())
                    LauncherExtensions.setWidgets(emptyList())
                    LauncherExtensions.setRoomMood(null)
                }
                activity.application.unregisterActivityLifecycleCallbacks(this)
            }
            override fun onActivityCreated(a: Activity, b: Bundle?) {}
            override fun onActivityStarted(a: Activity) {}
            override fun onActivityPaused(a: Activity) {}
            override fun onActivityStopped(a: Activity) {}
            override fun onActivitySaveInstanceState(a: Activity, b: Bundle) {}
        })
    }

    fun openPluginBrowser() { runtime?.openPluginBrowser() }
    fun addWidget(pluginId: String, widgetId: String) { runtime?.openWidget(pluginId, widgetId) }
    fun triggerPalmAction(action: PluginPalmAction) { runtime?.triggerPalmAction(action.pluginId, action.actionId) }

    /** The launcher's side of the plugin runtime. Everything here runs on the main thread. */
    private class HostBridge(
        private val activity: AppSystemActivity,
        private val host: PanelHost,
        private val roomtop: Roomtop,
    ) : PluginHostBridge {
        private val main = Handler(Looper.getMainLooper())
        private val panels get() = host as? PanelManager
        private val prompts = HashMap<String, Prompt>()
        private val keyTargets = HashMap<String, KeyTarget>()
        private val tone by lazy { runCatching { ToneGenerator(AudioManager.STREAM_NOTIFICATION, 70) }.getOrNull() }

        override val hostVersion: String = BuildConfig.VERSION_NAME

        init {
            host.registerContent(PROMPT_KIND) { ctx, panel -> promptView(ctx, panel.spec.payload) }
            host.registerContent(NOTICE_KIND) { ctx, panel -> noticeView(ctx, panel.id, panel.spec.payload, panel.spec.title) }
        }

        // ---- windows

        override fun registerContent(kind: String, factory: (context: Context, panelId: String, payload: String) -> View) {
            host.registerContent(kind) { ctx, panel -> PluginWindow(ctx, factory(ctx, panel.id, panel.spec.payload)) }
        }

        override fun openPanel(spec: PluginPanelSpec): String = host.openPanel(
            PanelSpec(
                kind = spec.kind,
                payload = spec.payload,
                title = spec.title,
                widthMeters = spec.widthMeters,
                heightMeters = spec.heightMeters,
                persistent = spec.persistent,
                reuseKey = spec.reuseKey,
                resizable = spec.resizable,
            ),
        ).id

        override fun closePanel(panelId: String) = host.closePanel(panelId)

        override fun setPanelTitle(panelId: String, title: String) {
            val pm = panels ?: return
            val inst = pm.find(panelId) ?: return
            pm.updatePayload(panelId, inst.spec.payload, title)
        }

        override fun resizePanel(panelId: String, widthMeters: Float, heightMeters: Float): Boolean =
            host.resizePanel(panelId, widthMeters, heightMeters)

        override fun panelSize(panelId: String): Pair<Float, Float>? = panels?.find(panelId)?.let { it.widthMeters to it.heightMeters }

        // ---- look

        override fun applyEnvironment(environment: PluginEnvironment?) {
            _environment.value = environment
            LauncherExtensions.setRoomMood(
                environment?.let { LauncherExtensions.RoomMood(it.tintArgb ?: 0, it.passthrough) },
            )
        }

        override fun onPalmActionsChanged(actions: List<PluginPalmAction>) {
            _palmActions.value = actions
            LauncherExtensions.setPalmActions(
                actions.map { a ->
                    LauncherExtensions.PalmAction(
                        id = "${a.pluginId}/${a.actionId}",
                        label = a.label,
                        icon = a.iconPath?.let { path -> { icon(a.pluginId, path) } },
                        onTap = { main.post { triggerPalmAction(a); roomtop.actions.hidePalmMenu() } },
                    )
                },
            )
        }

        override fun onWidgetsChanged() {
            val list = runtime?.widgets() ?: emptyList()
            _widgets.value = list
            LauncherExtensions.setWidgets(
                list.map { w ->
                    LauncherExtensions.Widget(
                        id = "${w.pluginId}/${w.widgetId}",
                        title = w.name,
                        subtitle = if (w.name == w.pluginName) "" else w.pluginName,
                        icon = w.iconPath?.let { path -> { icon(w.pluginId, path) } },
                        onAdd = { main.post { addWidget(w.pluginId, w.widgetId) } },
                    )
                },
            )
        }

        /** PNG and WebP icons decode here; SVG icons fall back to the launcher's generic icon. */
        private fun icon(pluginId: String, path: String): Bitmap? =
            if (path.endsWith(".svg")) null
            else runCatching { runtime?.openFile(pluginId, path)?.use { BitmapFactory.decodeStream(it) } }.getOrNull()

        // ---- asking the user

        private class Prompt(val request: PermissionRequest, val answer: (Boolean) -> Unit) {
            var panelId: String? = null
            var answered = false
        }

        override fun askPermission(request: PermissionRequest, answer: (Boolean) -> Unit) {
            val key = UUID.randomUUID().toString()
            val prompt = Prompt(request, answer)
            prompts[key] = prompt
            prompt.panelId = host.openPanel(
                PanelSpec(PROMPT_KIND, payload = key, title = request.pluginName, widthMeters = 0.75f, heightMeters = 0.42f, persistent = false, resizable = false),
            ).id
        }

        private fun finish(key: String, yes: Boolean) {
            val p = prompts.remove(key) ?: return
            if (!p.answered) { p.answered = true; p.answer(yes) }
            p.panelId?.let { host.closePanel(it) }
        }

        private fun promptView(ctx: Context, key: String): View {
            val p = prompts[key]
            val box = card(ctx)
            if (p == null) {
                box.addView(text(ctx, "This request expired.", 18f, bold = false))
                return PromptWindow(ctx, box) {}
            }
            box.addView(text(ctx, "${p.request.pluginName} would like to:", 16f, bold = false, muted = true))
            box.addView(text(ctx, p.request.title, 22f, bold = true))
            box.addView(text(ctx, p.request.detail, 15f, bold = false, muted = true))
            val row = LinearLayout(ctx).apply { gravity = Gravity.END; setPadding(0, dp(ctx, 18f), 0, 0) }
            row.addView(button(ctx, "Don't allow", false) { finish(key, false) })
            row.addView(button(ctx, "Allow", true) { finish(key, true) })
            box.addView(row)
            // Closing the window with its ✕ counts as "no".
            return PromptWindow(ctx, box) { main.post { finish(key, false) } }
        }

        override fun openUrl(pluginName: String, url: String, done: (Boolean) -> Unit) {
            roomtop.actions.openWebsite(url, url)
            done(true)
        }

        override fun showNotification(pluginName: String, title: String, body: String) {
            runCatching { tone?.startTone(ToneGenerator.TONE_PROP_BEEP2, 400) }
            host.openPanel(
                PanelSpec(NOTICE_KIND, payload = body, title = "$pluginName: $title", widthMeters = 0.6f, heightMeters = 0.24f, persistent = false, resizable = false),
            )
        }

        private fun noticeView(ctx: Context, panelId: String, body: String, title: String): View {
            val box = card(ctx)
            box.addView(text(ctx, title, 20f, bold = true))
            if (body.isNotBlank()) box.addView(text(ctx, body, 16f, bold = false, muted = true))
            box.setOnClickListener { host.closePanel(panelId) }
            main.postDelayed({ host.closePanel(panelId) }, 10_000)
            return box
        }

        // ---- keyboard

        override val usesBuiltInKeyboard: Boolean get() = roomtop.keyboard.usesBuiltIn

        override fun onTextInputFocus(panelId: String, editing: Boolean, target: PluginKeyTarget) {
            val keyboard = roomtop.keyboard
            if (!keyboard.usesBuiltIn) return
            val adapter = keyTargets.getOrPut(panelId) {
                object : KeyTarget {
                    override fun insert(text: String) = target.insert(text)
                    override fun backspace() = target.backspace()
                    override fun enter() = target.enter()
                }
            }
            if (editing) keyboard.show(adapter, panelId)
            else if (keyboard.target.value === adapter) keyboard.hide()
        }

        // ---- system

        override fun listApps(): List<AppInfo> = roomtop.apps.load().map { AppInfo(it.packageName, it.label) }
        override fun launchApp(packageName: String) = roomtop.actions.launchApp(packageName)

        /** Plugin content inside a launcher window: forwards the window's sleep and close to the plugin page. */
        private inner class PluginWindow(ctx: Context, private val content: View) : FrameLayout(ctx), SleepAware, PanelManager.Closeable {
            init { addView(content, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)) }
            override fun onPanelSleep() { (content as? PluginPanelView)?.onSleep() }
            override fun onPanelWake() { (content as? PluginPanelView)?.onWake() }
            override fun onPanelClosed() {
                keyTargets.entries.removeAll { (id, t) -> panels?.find(id) == null && roomtop.keyboard.target.value !== t }
                (content as? PluginPanelView)?.onClosed()
            }
        }

        private class PromptWindow(ctx: Context, content: View, private val onClosed: () -> Unit) : FrameLayout(ctx), PanelManager.Closeable {
            init { addView(content, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)) }
            override fun onPanelClosed() = onClosed()
        }

        // ---- tiny view helpers (dark glass, like the rest of Roomtop)

        private fun dp(ctx: Context, v: Float) = (v * ctx.resources.displayMetrics.density).toInt()

        private fun card(ctx: Context) = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(ctx, 28f), dp(ctx, 22f), dp(ctx, 28f), dp(ctx, 22f))
            background = GradientDrawable().apply { cornerRadius = dp(ctx, 28f).toFloat(); setColor(Color.argb(235, 28, 30, 38)) }
        }

        private fun text(ctx: Context, s: String, size: Float, bold: Boolean, muted: Boolean = false) = TextView(ctx).apply {
            text = s
            textSize = size
            setTextColor(if (muted) Color.argb(170, 255, 255, 255) else Color.WHITE)
            if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
            setPadding(0, dp(ctx, 4f), 0, dp(ctx, 4f))
        }

        private fun button(ctx: Context, label: String, primary: Boolean, onClick: () -> Unit) = TextView(ctx).apply {
            text = label
            textSize = 17f
            gravity = Gravity.CENTER
            setTextColor(if (primary) Color.rgb(11, 18, 32) else Color.WHITE)
            setPadding(dp(ctx, 26f), dp(ctx, 14f), dp(ctx, 26f), dp(ctx, 14f))
            background = GradientDrawable().apply {
                cornerRadius = dp(ctx, 30f).toFloat()
                setColor(if (primary) Color.rgb(106, 169, 255) else Color.argb(60, 255, 255, 255))
            }
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(ctx, 12f) }
            isClickable = true
            setOnClickListener { onClick() }
        }
    }

    private const val PROMPT_KIND = "plugin-prompt"
    private const val NOTICE_KIND = "plugin-notice"
}
