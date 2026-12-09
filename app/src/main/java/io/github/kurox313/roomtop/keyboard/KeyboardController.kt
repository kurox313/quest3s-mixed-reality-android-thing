package io.github.kurox313.roomtop.keyboard

import com.meta.spatial.core.Pose
import com.meta.spatial.core.Quaternion
import com.meta.spatial.core.Vector3
import com.meta.spatial.toolkit.Transform
import io.github.kurox313.roomtop.data.KeyboardMode
import io.github.kurox313.roomtop.panels.PanelKinds
import io.github.kurox313.roomtop.panels.PanelManager
import io.github.kurox313.roomtop.panels.PanelSpec
import io.github.kurox313.roomtop.spatial.SpatialMath
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Something the keyboard can type into: a web page field, a search box, the URL bar. */
interface KeyTarget {
    fun insert(text: String)
    fun backspace()
    fun enter()
    /** Called when the keyboard closes or moves to another field. */
    fun onKeyboardDetached() {}
}

/**
 * Roomtop's own keyboard. It floats just below and in front of the window you are typing in,
 * tilted like a real keyboard, and is dark glass (no white flash). Every key goes straight to the
 * focused field, so it cannot get stuck "typing into nothing".
 */
class KeyboardController(
    private val panels: () -> PanelManager,
    private val mode: () -> KeyboardMode,
) {
    private val _target = MutableStateFlow<KeyTarget?>(null)
    val target: StateFlow<KeyTarget?> = _target

    private var panelId: String? = null

    val usesBuiltIn get() = mode() == KeyboardMode.BUILT_IN

    /** Shows the keyboard for [target], placed under the window [windowId] if given. */
    fun show(target: KeyTarget, windowId: String?) {
        if (!usesBuiltIn) return
        if (_target.value !== target) _target.value?.onKeyboardDetached()
        _target.value = target
        val manager = panels()
        val existing = panelId?.let { manager.find(it) }
        val pose = windowId?.let { placementUnder(manager, it) }
        if (existing == null) {
            val spec = PanelSpec(
                kind = PanelKinds.KEYBOARD,
                title = "Keyboard",
                widthMeters = 0.9f,
                heightMeters = 0.32f,
                persistent = false,
                reuseKey = "keyboard",
                movable = false,
                resizable = false,
            )
            panelId = if (pose != null) manager.openAt(spec, pose).id else manager.openPanel(spec).id
        } else if (pose != null) {
            manager.moveTo(existing.id, pose)
        }
    }

    fun hide() {
        _target.value?.onKeyboardDetached()
        _target.value = null
        panelId?.let { panels().closePanel(it) }
        panelId = null
    }

    /** The keyboard window itself was closed some other way. */
    fun onPanelGone() {
        _target.value?.onKeyboardDetached()
        _target.value = null
        panelId = null
    }

    fun type(text: String) = _target.value?.insert(text)
    fun backspace() = _target.value?.backspace()
    fun enter() = _target.value?.enter()

    private fun placementUnder(manager: PanelManager, windowId: String): Pose? {
        val inst = manager.find(windowId) ?: return null
        val pose = inst.entity.tryGetComponent<Transform>()?.transform ?: return null
        val towardViewer = -Vector3(pose.forward().x, 0f, pose.forward().z).normalize()
        val pos = pose.t - SpatialMath.UP * (inst.heightMeters / 2f + 0.25f) + towardViewer * 0.2f
        val facing = SpatialMath.facingViewer(pos, pos + towardViewer)
        // Tilt the top edge away, like a keyboard on a desk.
        return Pose(pos, facing * Quaternion(25f, 0f, 0f))
    }
}
