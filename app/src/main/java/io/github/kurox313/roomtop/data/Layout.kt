package io.github.kurox313.roomtop.data

import kotlinx.serialization.Serializable

/** A saved window. [pose] is relative to the room it was placed in, so it comes back in the same spot. */
@Serializable
data class SavedPanel(
    val id: String,
    /** What the window shows, such as "home", "web", "settings" or a plugin's kind. */
    val kind: String,
    /** Kind-specific data: a URL for web windows, a plugin id for plugin windows. */
    val payload: String = "",
    val title: String = "",
    val pose: SavedPose,
    val widthMeters: Float,
    val heightMeters: Float,
)

@Serializable
data class SavedPose(
    val x: Float, val y: Float, val z: Float,
    val qx: Float, val qy: Float, val qz: Float, val qw: Float,
)

/**
 * A named arrangement of windows. Each scanned room gets one automatically; you can make more
 * (for example "Desk" and "Bed" in the same room) and switch between them.
 */
@Serializable
data class RoomProfile(
    val id: String,
    val name: String,
    /** The room scan this profile is tied to. Null means the fallback layout used before any room scan. */
    val roomUuid: String? = null,
    val panels: List<SavedPanel> = emptyList(),
)

@Serializable
data class LayoutFile(
    val version: Int = 1,
    val profiles: List<RoomProfile> = emptyList(),
    /** Which profile is active for each room uuid ("none" for no scan). */
    val activeProfileByRoom: Map<String, String> = emptyMap(),
)
