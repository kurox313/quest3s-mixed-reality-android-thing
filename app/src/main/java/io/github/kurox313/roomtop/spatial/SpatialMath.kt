package io.github.kurox313.roomtop.spatial

import com.meta.spatial.core.Pose
import com.meta.spatial.core.Quaternion
import com.meta.spatial.core.Vector3
import io.github.kurox313.roomtop.data.SavedPose
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.sqrt

/**
 * Small helpers on top of the Spatial SDK math types.
 *
 * Conventions (checked against SDK 0.15): +Z is forward, +Y is up, and
 * Quaternion.lookRotation(d) turns +Z toward d. A window faces you when its forward points
 * away from you, the same way the SDK's own grab and follow systems orient panels.
 */
object SpatialMath {
    val UP = Vector3(0f, 1f, 0f)

    /** Rotation for a window at [position] so it faces someone standing at [viewer], kept upright. */
    fun facingViewer(position: Vector3, viewer: Vector3): Quaternion {
        val away = position - viewer
        val flat = Vector3(away.x, 0f, away.z)
        if (flat.length() < 1e-4f) return Quaternion()
        return Quaternion.lookRotationAroundY(flat.normalize())
    }

    /** A spot [distance] meters in front of the viewer at eye height, facing them. */
    fun inFrontOf(head: Pose, distance: Float, dropMeters: Float = 0.1f, sideMeters: Float = 0f): Pose {
        val fwd = head.forward()
        val flat = Vector3(fwd.x, 0f, fwd.z).let { if (it.length() < 1e-4f) Vector3(0f, 0f, 1f) else it.normalize() }
        val right = Vector3(flat.z, 0f, -flat.x)
        val pos = head.t + flat * distance + right * sideMeters - UP * dropMeters
        return Pose(pos, facingViewer(pos, head.t))
    }

    /** Angle in degrees between where the viewer looks and the direction to [point]. */
    fun angleFromGaze(head: Pose, point: Vector3): Float {
        val to = point - head.t
        val len = to.length()
        if (len < 1e-4f) return 0f
        val d = (head.forward().dot(to) / len).coerceIn(-1f, 1f)
        return Math.toDegrees(acos(d).toDouble()).toFloat()
    }

    fun isMostlyVertical(normal: Vector3) = abs(normal.normalize().y) > 0.8f
    fun isMostlyHorizontal(normal: Vector3) = abs(normal.normalize().y) < 0.3f

    fun distance(a: Vector3, b: Vector3): Float {
        val d = a - b
        return sqrt(d.dot(d))
    }

    fun Pose.toSaved() = SavedPose(t.x, t.y, t.z, q.x, q.y, q.z, q.w)
    fun SavedPose.toPose() = Pose(Vector3(x, y, z), Quaternion(qw, qx, qy, qz))
}
