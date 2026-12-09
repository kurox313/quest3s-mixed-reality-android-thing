package io.github.kurox313.roomtop.systems

import com.meta.spatial.core.Entity
import com.meta.spatial.core.Pose
import com.meta.spatial.core.Query
import com.meta.spatial.core.Vector3
import com.meta.spatial.runtime.ButtonBits
import com.meta.spatial.toolkit.AvatarBody
import com.meta.spatial.toolkit.Controller
import com.meta.spatial.toolkit.ControllerType
import com.meta.spatial.toolkit.Transform
import io.github.kurox313.roomtop.data.Hand

/**
 * Decides when the palm menu should show.
 *
 * Hands: open your hand with the palm toward your face, at chest height or above, and hold it for
 * a moment. The menu hides when you turn the palm away. Both directions use a short hold and a
 * wider "stay open" angle than "open" angle, so it neither flickers nor misses.
 * Controllers: press the menu button on the left controller (the right one belongs to the system).
 */
class PalmMenuDetector(
    private val onShow: (anchor: Pose) -> Unit,
    private val onHide: () -> Unit,
    private val onToggleFromButton: (anchor: Pose) -> Unit,
) {
    var enabled = true
    var hand = Hand.LEFT
    var flipped = false

    private var candidateSinceNs = 0L
    private var awaySinceNs = 0L
    var isShowing = false
        private set

    fun forceHidden() {
        isShowing = false
        candidateSinceNs = 0
        awaySinceNs = 0
    }

    fun update(nowNs: Long, head: Pose) {
        val body = playerBody() ?: return
        val handEntity = if (hand == Hand.LEFT) body.leftHand else body.rightHand
        val leftController = body.leftHand

        // Controller menu button toggles the menu, whatever hand setting is chosen.
        leftController.tryGetComponent<Controller>()?.let { c ->
            if (c.type == ControllerType.CONTROLLER && c.isActive) {
                val menu = ButtonBits.ButtonMenu
                if ((c.changedButtons and menu) != 0 && (c.buttonState and menu) != 0) {
                    val pose = leftController.tryGetComponent<Transform>()?.transform ?: return@let
                    onToggleFromButton(pose)
                }
            }
        }

        if (!enabled) {
            if (isShowing) hide()
            return
        }
        val controller = handEntity.tryGetComponent<Controller>() ?: return
        if (controller.type != ControllerType.HAND || !controller.isActive) {
            candidateSinceNs = 0
            return
        }
        val palm = handEntity.tryGetComponent<Transform>()?.transform ?: return
        val facing = palmFacing(palm, head)
        val raised = palm.t.y > head.t.y - 0.55f && palm.t.y < head.t.y + 0.15f
        val near = (palm.t - head.t).length() < 0.75f

        if (!isShowing) {
            if (facing > OPEN_DOT && raised && near) {
                if (candidateSinceNs == 0L) candidateSinceNs = nowNs
                if (nowNs - candidateSinceNs > OPEN_HOLD_NS) {
                    isShowing = true
                    awaySinceNs = 0
                    onShow(palm)
                }
            } else {
                candidateSinceNs = 0
            }
        } else {
            if (facing < STAY_DOT || !near) {
                if (awaySinceNs == 0L) awaySinceNs = nowNs
                if (nowNs - awaySinceNs > CLOSE_HOLD_NS) hide()
            } else {
                awaySinceNs = 0
            }
        }
    }

    private fun hide() {
        isShowing = false
        candidateSinceNs = 0
        onHide()
    }

    /**
     * How much the palm faces the eyes, from -1 (away) to 1 (straight at them). The palm normal is
     * the hand pose's side axis; it points opposite ways on the two hands, and the setting can flip
     * it in case a runtime update changes the convention.
     */
    private fun palmFacing(palm: Pose, head: Pose): Float {
        var normal = palm.right()
        if (hand == Hand.RIGHT) normal = -normal
        if (flipped) normal = -normal
        val toEyes = (head.t - palm.t).normalize()
        return normal.normalize().dot(toEyes)
    }

    private fun playerBody(): AvatarBody? =
        Query.where { has(AvatarBody.id) }
            .eval()
            .firstOrNull { it.isLocal() && it.tryGetComponent<AvatarBody>()?.isPlayerControlled == true }
            ?.tryGetComponent<AvatarBody>()

    companion object {
        private const val OPEN_DOT = 0.7f
        private const val STAY_DOT = 0.35f
        private const val OPEN_HOLD_NS = 250_000_000L
        private const val CLOSE_HOLD_NS = 600_000_000L

        @Suppress("unused")
        private fun Entity.position(): Vector3? = tryGetComponent<Transform>()?.transform?.t
    }
}
