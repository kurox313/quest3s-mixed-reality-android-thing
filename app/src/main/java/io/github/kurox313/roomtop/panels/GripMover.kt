package io.github.kurox313.roomtop.panels

import com.meta.spatial.core.Entity
import com.meta.spatial.core.Pose
import com.meta.spatial.core.Query
import com.meta.spatial.core.Vector3
import com.meta.spatial.runtime.ButtonBits
import com.meta.spatial.toolkit.AvatarBody
import com.meta.spatial.toolkit.Controller
import com.meta.spatial.toolkit.Scale
import com.meta.spatial.toolkit.Transform
import com.meta.spatial.toolkit.Visible
import io.github.kurox313.roomtop.spatial.SpatialMath
import kotlin.math.abs
import kotlin.math.exp

/**
 * Point at a window and hold the grip button: the window sticks to the end of your controller's
 * ray and follows it, turning to face you, like the Quest home screen. Let go and it stays there.
 *
 * While holding, the thumbstick pushes the window away (up) or pulls it closer (down), and makes it
 * bigger (right) or smaller (left). There is no grab bar or frame to aim for: the whole window is
 * the handle.
 */
class GripMover(
    private val windows: () -> Collection<PanelManager.Instance>,
    private val headPose: () -> Pose,
    private val resize: (id: String, widthMeters: Float, heightMeters: Float) -> Unit,
    private val onReleased: (PanelManager.Instance) -> Unit,
) {
    private class Drag(
        val window: PanelManager.Instance,
        var distance: Float,
        /** From the grabbed point to the window center, in the window's own frame. */
        val offsetLocal: Vector3,
    )

    private val drags = arrayOfNulls<Drag>(2)
    private var lastNs = 0L

    fun isDragging(window: PanelManager.Instance) = drags.any { it?.window === window }

    fun update(nowNs: Long) {
        val dt = if (lastNs == 0L) 0f else ((nowNs - lastNs) / 1e9f).coerceIn(0f, 0.1f)
        lastNs = nowNs
        val body = playerBody() ?: return
        handle(0, body.leftHand, ButtonBits.ButtonSqueezeL, ButtonBits.ButtonThumbLU, ButtonBits.ButtonThumbLD, ButtonBits.ButtonThumbLL, ButtonBits.ButtonThumbLR, dt)
        handle(1, body.rightHand, ButtonBits.ButtonSqueezeR, ButtonBits.ButtonThumbRU, ButtonBits.ButtonThumbRD, ButtonBits.ButtonThumbRL, ButtonBits.ButtonThumbRR, dt)
    }

    /** Lets go of a window that was closed or replaced while held. */
    fun forget(window: PanelManager.Instance) {
        for (i in drags.indices) if (drags[i]?.window?.id == window.id) drags[i] = null
    }

    private fun handle(slot: Int, hand: Entity, squeeze: Int, up: Int, down: Int, left: Int, right: Int, dt: Float) {
        val controller = hand.tryGetComponent<Controller>()
        val aim = hand.tryGetComponent<Transform>()?.transform
        val held = controller != null && controller.isActive && (controller.buttonState and squeeze) != 0
        val drag = drags[slot]

        if (!held || aim == null) {
            if (drag != null) {
                drags[slot] = null
                onReleased(drag.window)
            }
            return
        }

        val origin = aim.t
        val dir = aim.forward().normalize()

        if (drag == null) {
            // Only start a drag on the frame the grip goes down, so sweeping a held grip across
            // windows does not pick them up.
            if ((controller!!.changedButtons and squeeze) == 0) return
            val hit = pick(origin, dir) ?: return
            if (drags.any { it?.window === hit.first }) return
            val (window, distance, point) = hit
            val pose = window.entity.tryGetComponent<Transform>()?.transform ?: return
            val local = pose.q.inverse().times(pose.t - point)
            drags[slot] = Drag(window, distance, local)
            return
        }

        val window = drag.window
        val buttons = controller!!.buttonState
        if (buttons and up != 0) drag.distance += PUSH_SPEED * dt
        if (buttons and down != 0) drag.distance -= PUSH_SPEED * dt
        drag.distance = drag.distance.coerceIn(MIN_DISTANCE, MAX_DISTANCE)

        val grow = (if (buttons and right != 0) 1f else 0f) - (if (buttons and left != 0) 1f else 0f)
        if (grow != 0f) {
            val factor = 1f + grow * GROW_SPEED * dt
            resize(window.id, window.widthMeters * factor, window.heightMeters * factor)
        }

        val target = origin + dir * drag.distance
        val head = headPose()
        val rotation = SpatialMath.facingViewer(target, head.t)
        val wantCenter = target + rotation.times(drag.offsetLocal)
        val current = window.entity.tryGetComponent<Transform>()?.transform ?: return
        // Light smoothing takes the shake out of the ray without feeling laggy.
        val k = if (dt == 0f) 1f else 1f - exp(-SMOOTHING * dt)
        val center = current.t + (wantCenter - current.t) * k
        window.entity.setComponent(Transform(Pose(center, SpatialMath.facingViewer(center, head.t))))
    }

    /** The nearest visible window under the ray, with the distance along the ray and the hit point. */
    private fun pick(origin: Vector3, dir: Vector3): Triple<PanelManager.Instance, Float, Vector3>? {
        var best: Triple<PanelManager.Instance, Float, Vector3>? = null
        for (window in windows()) {
            if (!window.spec.movable) continue
            if (window.entity.tryGetComponent<Visible>()?.isVisible == false) continue
            val pose = window.entity.tryGetComponent<Transform>()?.transform ?: continue
            val scale = window.entity.tryGetComponent<Scale>()?.scale?.x ?: 1f
            val normal = pose.forward().normalize()
            val denom = normal.dot(dir)
            if (abs(denom) < 1e-3f) continue
            val s = normal.dot(pose.t - origin) / denom
            if (s <= 0f || s > MAX_DISTANCE * 1.5f) continue
            val point = origin + dir * s
            val local = pose.q.inverse().times(point - pose.t)
            val halfW = window.widthMeters * scale / 2f + EDGE_MARGIN
            val halfH = window.heightMeters * scale / 2f + EDGE_MARGIN
            if (abs(local.x) > halfW || abs(local.y) > halfH) continue
            if (best == null || s < best.second) best = Triple(window, s, point)
        }
        return best
    }

    private fun playerBody(): AvatarBody? =
        Query.where { has(AvatarBody.id) }
            .eval()
            .firstOrNull { it.isLocal() && it.tryGetComponent<AvatarBody>()?.isPlayerControlled == true }
            ?.tryGetComponent<AvatarBody>()

    companion object {
        private const val EDGE_MARGIN = 0.06f
        private const val MIN_DISTANCE = 0.35f
        private const val MAX_DISTANCE = 6f
        private const val PUSH_SPEED = 1.5f
        private const val GROW_SPEED = 0.8f
        private const val SMOOTHING = 25f
    }
}
