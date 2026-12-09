package io.github.kurox313.roomtop.spatial

import android.util.Log
import com.meta.spatial.core.Pose
import com.meta.spatial.core.Vector3
import com.meta.spatial.mruk.MRUKFeature
import com.meta.spatial.mruk.MRUKLoadDeviceResult
import com.meta.spatial.mruk.MRUKRoom
import com.meta.spatial.mruk.MRUKSceneEventListener
import com.meta.spatial.mruk.SceneModel
import com.meta.spatial.mruk.SurfaceType
import com.meta.spatial.toolkit.getAbsoluteTransform
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Ties window positions to the room scan the headset already keeps (Meta's Scene / MR Utility Kit).
 *
 * The room's own anchor is a spatial anchor the system persists and relocalizes, so storing every
 * window relative to it means windows come back in the same physical spot after a reboot, a
 * recenter or a guardian reset. Without a scan we fall back to tracking space and say so in the UI.
 */
class RoomAnchors(private val mruk: MRUKFeature) {

    sealed interface Status {
        data object Loading : Status
        data object NoPermission : Status
        data object NoScan : Status
        data class Ready(val roomUuid: String) : Status
        data class Failed(val reason: String) : Status
    }

    private val _status = MutableStateFlow<Status>(Status.Loading)
    val status: StateFlow<Status> = _status

    /** Called when the room you are in changes (or first loads), with its uuid or null. */
    var onRoomChanged: ((String?) -> Unit)? = null

    private var lastRoom: String? = null

    init {
        mruk.addSceneEventListener(object : MRUKSceneEventListener {
            override fun onRoomAdded(room: MRUKRoom) = refreshCurrentRoom()
            override fun onRoomRemoved(room: MRUKRoom) = refreshCurrentRoom()
            override fun onRoomUpdated(room: MRUKRoom) = refreshCurrentRoom()
        })
    }

    fun permissionDenied() {
        _status.value = Status.NoPermission
        onRoomChanged?.invoke(null)
    }

    /** Loads the room scan. Call once the scene permission is granted. */
    fun load() {
        _status.value = Status.Loading
        try {
            mruk.setWorldLockingEnabled(true)
        } catch (e: Throwable) {
            Log.w(TAG, "World locking unavailable", e)
        }
        mruk.loadSceneFromDevice(false, true, SceneModel.V2_FALLBACK_V1).whenComplete { result, error ->
            when {
                error != null -> {
                    Log.e(TAG, "Room scan failed to load", error)
                    _status.value = Status.Failed(error.message ?: "unknown error")
                    onRoomChanged?.invoke(null)
                }
                result == MRUKLoadDeviceResult.SUCCESS -> refreshCurrentRoom()
                result == MRUKLoadDeviceResult.ERROR_NO_ROOMS_FOUND -> {
                    _status.value = Status.NoScan
                    onRoomChanged?.invoke(null)
                }
                else -> {
                    _status.value = Status.Failed(result.toString())
                    onRoomChanged?.invoke(null)
                }
            }
        }
    }

    /** Opens the headset's room setup so the user can scan. Windows then stay put across sessions. */
    fun requestScan() {
        mruk.requestSceneCapture().whenComplete { _, _ -> load() }
    }

    fun currentRoom(): MRUKRoom? = try {
        mruk.getCurrentRoom() ?: mruk.rooms.firstOrNull()
    } catch (e: Throwable) {
        null
    }

    fun currentRoomUuid(): String? = currentRoom()?.anchor?.uuid?.toString()

    private fun refreshCurrentRoom() {
        val uuid = currentRoomUuid()
        _status.value = if (uuid != null) Status.Ready(uuid) else Status.NoScan
        if (uuid != lastRoom) {
            lastRoom = uuid
            onRoomChanged?.invoke(uuid)
        }
    }

    /** The room anchor's pose in the world, or identity when there is no scan. */
    private fun roomPose(): Pose {
        val room = currentRoom() ?: return Pose()
        return try {
            getAbsoluteTransform(room.entity ?: return Pose())
        } catch (e: Throwable) {
            Pose()
        }
    }

    fun worldToRoom(world: Pose): Pose = roomPose().inverse() * world
    fun roomToWorld(local: Pose): Pose = roomPose() * local

    /**
     * Snaps a window that was just let go: flat against a wall right behind it, or standing on a
     * desk right below it. Returns null when nothing is close enough.
     */
    fun snap(world: Pose, heightMeters: Float): Pose? {
        val room = currentRoom() ?: return null
        val roomId = room.anchor.uuid

        // Wall behind the window (the window's forward points away from the viewer, toward the wall).
        val fwd = world.forward()
        val wallHit = try {
            mruk.raycastRoom(roomId, world.t, fwd, WALL_SNAP_METERS, SurfaceType.PLANE)
        } catch (e: Throwable) {
            null
        }
        if (wallHit != null && SpatialMath.isMostlyHorizontal(wallHit.hitNormal)) {
            val normal = wallHit.hitNormal.normalize()
            val pos = wallHit.hitPosition + normal * 0.015f
            val viewerSide = pos + normal
            return Pose(pos, SpatialMath.facingViewer(pos, viewerSide))
        }

        // Desk or table below the window's bottom edge.
        val bottom = world.t - world.up() * (heightMeters / 2f)
        val deskHit = try {
            mruk.raycastRoom(roomId, bottom + Vector3(0f, 0.05f, 0f), Vector3(0f, -1f, 0f), DESK_SNAP_METERS, SurfaceType.PLANE_VOLUME)
        } catch (e: Throwable) {
            null
        }
        if (deskHit != null && SpatialMath.isMostlyVertical(deskHit.hitNormal)) {
            val lift = deskHit.hitPosition.y + 0.02f - bottom.y
            val pos = world.t + Vector3(0f, lift, 0f)
            return Pose(pos, world.q.removePitchAndRoll())
        }
        return null
    }

    companion object {
        private const val TAG = "Roomtop"
        const val WALL_SNAP_METERS = 0.3f
        const val DESK_SNAP_METERS = 0.25f
        const val SCENE_PERMISSION = "com.oculus.permission.USE_SCENE"
    }
}
