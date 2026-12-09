package io.github.kurox313.roomtop.panels

import android.content.Context
import android.view.View
import kotlinx.coroutines.flow.StateFlow

/**
 * The stable surface other modules (the plugin runtime first) use to put things in the room.
 *
 * Everything opened through here gets the same treatment as built-in windows: grab to move,
 * corner handles to resize, a close button, a saved spot in the current room profile, and it
 * stops drawing while you are not looking at it.
 */
interface PanelHost {
    /** Opens a window. If [PanelSpec.reuseKey] matches an open window, that one is brought to you instead. */
    fun openPanel(spec: PanelSpec): PanelHandle

    fun closePanel(id: String)

    /** Moves a window back in front of you. */
    fun recallPanel(id: String)

    /** Changes a window's size in meters. Content is laid out again at [DP_PER_METER]. Returns false if the window is gone. */
    fun resizePanel(id: String, widthMeters: Float, heightMeters: Float): Boolean

    /** Windows currently open, for window lists and plugins that need to know. */
    val openPanels: StateFlow<List<PanelHandle>>

    /**
     * Teaches the host how to build the content for windows of [kind]. Register before any
     * window of that kind is opened or restored from a saved layout. Kinds are plain strings;
     * plugins should namespace theirs, for example "plugin:clock".
     */
    fun registerContent(kind: String, factory: PanelContentFactory)
}

/**
 * Window content is laid out at this many dp per meter, so a 1.0 m wide window is 1000 dp wide.
 * This is a promise to plugin authors; do not change it without a migration.
 */
const val DP_PER_METER = 1000f

/** Builds the Android View shown inside a window. Called on the main thread. */
fun interface PanelContentFactory {
    fun create(context: Context, panel: PanelHandle): View
}

/** Called when a window is put to sleep (not looked at) or woken, so content can pause work. */
interface SleepAware {
    fun onPanelSleep()
    fun onPanelWake()
}

data class PanelSpec(
    val kind: String,
    /** Kind-specific data saved with the layout, such as a URL or a plugin id. */
    val payload: String = "",
    val title: String = "",
    val widthMeters: Float = 1.0f,
    val heightMeters: Float = 0.7f,
    /** Saved in the room profile and reopened next time. */
    val persistent: Boolean = true,
    /** If set, opening the same key again focuses the existing window instead of opening a second one. */
    val reuseKey: String? = null,
    /** Show grab and resize handles. Off for things like the palm menu and keyboard. */
    val movable: Boolean = true,
    val resizable: Boolean = true,
)

interface PanelHandle {
    val id: String
    val spec: PanelSpec
    val isAsleep: Boolean
    fun close()
}
