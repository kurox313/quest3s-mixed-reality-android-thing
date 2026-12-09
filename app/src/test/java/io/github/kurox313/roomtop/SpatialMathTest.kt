package io.github.kurox313.roomtop

import com.meta.spatial.core.Pose
import com.meta.spatial.core.Quaternion
import com.meta.spatial.core.Vector3
import io.github.kurox313.roomtop.spatial.SpatialMath
import io.github.kurox313.roomtop.spatial.SpatialMath.toPose
import io.github.kurox313.roomtop.spatial.SpatialMath.toSaved
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SpatialMathTest {

    @Test
    fun windowInFrontFacesTheViewer() {
        val head = Pose(Vector3(0f, 1.6f, 0f), Quaternion())
        val pose = SpatialMath.inFrontOf(head, 1f, dropMeters = 0f)
        assertEquals(1f, pose.t.z, 1e-3f)
        // Forward points away from the viewer, the convention the SDK's grab system uses for panels.
        assertTrue(pose.forward().dot(Vector3(0f, 0f, 1f)) > 0.99f)
    }

    @Test
    fun windowsStayUprightWhenViewerLooksDown() {
        val head = Pose(Vector3(0f, 1.6f, 0f), Quaternion(40f, 0f, 0f))
        val pose = SpatialMath.inFrontOf(head, 1f)
        assertEquals(1f, pose.up().y, 1e-3f)
    }

    @Test
    fun gazeAngle() {
        val head = Pose(Vector3(0f, 0f, 0f), Quaternion())
        assertEquals(0f, SpatialMath.angleFromGaze(head, Vector3(0f, 0f, 2f)), 0.5f)
        assertEquals(90f, SpatialMath.angleFromGaze(head, Vector3(2f, 0f, 0f)), 0.5f)
        assertEquals(180f, SpatialMath.angleFromGaze(head, Vector3(0f, 0f, -2f)), 0.5f)
    }

    @Test
    fun savedPoseRoundTrips() {
        val pose = Pose(Vector3(1f, 2f, 3f), Quaternion(10f, 20f, 30f))
        val back = pose.toSaved().toPose()
        assertEquals(pose.t.x, back.t.x, 1e-5f)
        assertEquals(pose.t.y, back.t.y, 1e-5f)
        assertEquals(pose.t.z, back.t.z, 1e-5f)
        assertEquals(pose.q.w, back.q.w, 1e-5f)
        assertEquals(pose.q.x, back.q.x, 1e-5f)
        assertEquals(pose.q.y, back.q.y, 1e-5f)
        assertEquals(pose.q.z, back.q.z, 1e-5f)
    }
}
