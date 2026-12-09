package io.github.kurox313.roomtop.plugins

import android.graphics.Bitmap
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * What extensions (the plugin runtime first) add to the launcher's own UI. The launcher only
 * reads these; whoever provides extensions fills them in. Keeping these types inside the app
 * module means the launcher builds and runs with or without the plugin runtime.
 */
object LauncherExtensions {

    /** A button in the palm menu. */
    data class PalmAction(
        val id: String,
        val label: String,
        /** Loaded off the main thread; null shows a generic icon. */
        val icon: (() -> Bitmap?)? = null,
        val onTap: () -> Unit,
    )

    /** Something the user can place from the Home window's Widgets tab. */
    data class Widget(
        val id: String,
        val title: String,
        val subtitle: String = "",
        val icon: (() -> Bitmap?)? = null,
        val onAdd: () -> Unit,
    )

    /**
     * A mood for the room: the passthrough feed is dimmed to [passthroughLevel] (1 = untouched)
     * and blended toward [tintArgb] by the tint's alpha. Cinema mode takes priority while it is on.
     */
    data class RoomMood(val tintArgb: Int, val passthroughLevel: Float)

    private val _palmActions = MutableStateFlow<List<PalmAction>>(emptyList())
    val palmActions: StateFlow<List<PalmAction>> = _palmActions.asStateFlow()

    private val _widgets = MutableStateFlow<List<Widget>>(emptyList())
    val widgets: StateFlow<List<Widget>> = _widgets.asStateFlow()

    private val _browse = MutableStateFlow<(() -> Unit)?>(null)
    /** Opens a place to find more widgets and plugins. The Widgets tab shows a button when set. */
    val browse: StateFlow<(() -> Unit)?> = _browse.asStateFlow()

    private val _roomMood = MutableStateFlow<RoomMood?>(null)
    val roomMood: StateFlow<RoomMood?> = _roomMood.asStateFlow()

    fun setPalmActions(actions: List<PalmAction>) {
        _palmActions.value = actions
    }

    fun setWidgets(widgets: List<Widget>) {
        _widgets.value = widgets
    }

    fun setBrowse(action: (() -> Unit)?) {
        _browse.value = action
    }

    fun setRoomMood(mood: RoomMood?) {
        _roomMood.value = mood
    }
}
