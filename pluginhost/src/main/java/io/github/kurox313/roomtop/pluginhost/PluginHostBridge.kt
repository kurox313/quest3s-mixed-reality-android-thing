// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.kurox313.roomtop.pluginhost

import android.content.Context
import android.view.View

/**
 * What the launcher app provides to the plugin runtime. The app implements this once
 * (app/.../plugins/PluginBridge.kt) on top of its window manager; the runtime never touches
 * Spatial SDK types directly, so either side can change without breaking the other.
 *
 * Every method is called on the main thread.
 */
interface PluginHostBridge {
    /** The launcher's version, MAJOR.MINOR.PATCH. Plugins can require a minimum. */
    val hostVersion: String

    /** Shown to plugins in hello() and in the browser. */
    val hostName: String get() = "Roomtop"

    // ---- windows ----

    /**
     * Teach the window manager to build windows of [kind] ("plugin:<id>"). The factory gets the
     * window id and the payload given to [openPanel] (also when a saved layout is restored) and
     * returns a [PluginPanelView]. Wire its onSleep/onWake/onClosed to the window's lifecycle.
     */
    fun registerContent(kind: String, factory: (context: Context, panelId: String, payload: String) -> View)

    /** Open a window and return its id. */
    fun openPanel(spec: PluginPanelSpec): String

    fun closePanel(panelId: String)

    fun setPanelTitle(panelId: String, title: String) {}

    /** Resize a window, in meters. Return false if the launcher cannot do it. */
    fun resizePanel(panelId: String, widthMeters: Float, heightMeters: Float): Boolean = false

    /** Current size in meters, if known (users can resize windows themselves). */
    fun panelSize(panelId: String): Pair<Float, Float>? = null

    // ---- look ----

    /** The user picked a theme (or its plugin went away). Apply it to launcher UI if you like; plugin pages are updated by the runtime. */
    fun applyTheme(theme: ResolvedTheme) {}

    /** The user picked a room mood, or null for plain passthrough. Open its files with [PluginRuntime.openFile]. */
    fun applyEnvironment(environment: PluginEnvironment?) {}

    /** Palm menu buttons added by plugins. Call [PluginRuntime.triggerPalmAction] when one is pressed. */
    fun onPalmActionsChanged(actions: List<PluginPalmAction>) {}

    /** Plugins were installed, removed, turned on or off: refresh any "add widget" list ([PluginRuntime.widgets]). */
    fun onWidgetsChanged() {}

    // ---- asking the user ----

    /** Ask the user, in the headset, whether [request] may be allowed. Must call [answer] exactly once. */
    fun askPermission(request: PermissionRequest, answer: (Boolean) -> Unit)

    /** A plugin wants to open [url] (always https). Confirm with the user and open it, then call [done] with whether it opened. */
    fun openUrl(pluginName: String, url: String, done: (Boolean) -> Unit)

    /** A plugin notification or alarm. Show it in the room (toast, sound, whatever the launcher does). */
    fun showNotification(pluginName: String, title: String, body: String)

    // ---- text input ----

    /** True when the launcher's own keyboard is used, so plugin pages must not open the system keyboard. */
    val usesBuiltInKeyboard: Boolean get() = false

    /** A text field in a plugin window got focus (editing = true) or lost it. Send typed keys to [target]. */
    fun onTextInputFocus(panelId: String, editing: Boolean, target: PluginKeyTarget) {}

    // ---- system ----

    fun mediaState(): MediaState = MediaState(available = false)
    fun mediaCommand(command: String) {}
    /** Start (non-null) or stop (null) telling the runtime when playback changes. */
    fun observeMedia(listener: ((MediaState) -> Unit)?) {}

    fun listApps(): List<AppInfo> = emptyList()
    fun launchApp(packageName: String) {}
}

data class PluginPanelSpec(
    /** "plugin:<id>", as registered with [PluginHostBridge.registerContent]. */
    val kind: String,
    /** Saved with the layout and handed back to the factory. */
    val payload: String,
    val title: String,
    val widthMeters: Float,
    val heightMeters: Float,
    val minSize: Size?,
    val maxSize: Size?,
    val resizable: Boolean,
    val placement: Placement,
    /** Widgets the user placed are saved in the room layout; panels a plugin opens on its own are too. */
    val persistent: Boolean = true,
    /** Opening the same key again should focus the existing window. */
    val reuseKey: String? = null,
)

data class PluginEnvironment(
    val key: String,
    val pluginId: String,
    val name: String,
    /** ARGB color laid over passthrough, or null. */
    val tintArgb: Int?,
    /** 1 = full passthrough, 0 = none (skybox/model fills the view). */
    val passthrough: Float,
    val skyboxPath: String?,
    val modelPath: String?,
    val ambientSoundPath: String?,
)

data class PluginPalmAction(val pluginId: String, val actionId: String, val label: String, val iconPath: String?)

data class PermissionRequest(val pluginId: String, val pluginName: String, val permission: String, val title: String, val detail: String)

/** Lets the launcher's keyboard type into a plugin page. */
interface PluginKeyTarget {
    fun insert(text: String)
    fun backspace()
    fun enter()
}
