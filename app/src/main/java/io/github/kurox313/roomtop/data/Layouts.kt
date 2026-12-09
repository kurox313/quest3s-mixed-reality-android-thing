package io.github.kurox313.roomtop.data

import java.util.UUID

/**
 * Room profiles: named window arrangements. Every scanned room gets a profile the first time you
 * use Roomtop in it, so walking between rooms swaps your windows automatically.
 */
class Layouts(private val store: JsonStore<LayoutFile>) {

    val flow get() = store.flow

    private fun key(roomUuid: String?) = roomUuid ?: NO_ROOM

    fun profilesFor(roomUuid: String?): List<RoomProfile> =
        store.value.profiles.filter { it.roomUuid == roomUuid }

    /** The active profile for a room, creating one the first time the room is seen. */
    fun activeProfile(roomUuid: String?): RoomProfile {
        val file = store.value
        val activeId = file.activeProfileByRoom[key(roomUuid)]
        file.profiles.firstOrNull { it.id == activeId && it.roomUuid == roomUuid }?.let { return it }
        profilesFor(roomUuid).firstOrNull()?.let {
            setActive(roomUuid, it.id)
            return it
        }
        val name = if (roomUuid == null) "Default" else "Room ${file.profiles.count { it.roomUuid != null } + 1}"
        return create(roomUuid, name, copyFrom = null)
    }

    fun create(roomUuid: String?, name: String, copyFrom: String?): RoomProfile {
        val source = copyFrom?.let { id -> store.value.profiles.firstOrNull { it.id == id } }
        val profile = RoomProfile(
            id = UUID.randomUUID().toString(),
            name = name.ifBlank { "Layout" },
            roomUuid = roomUuid,
            panels = source?.panels.orEmpty(),
        )
        store.update {
            it.copy(
                profiles = it.profiles + profile,
                activeProfileByRoom = it.activeProfileByRoom + (key(roomUuid) to profile.id),
            )
        }
        return profile
    }

    fun setActive(roomUuid: String?, profileId: String) {
        store.update { it.copy(activeProfileByRoom = it.activeProfileByRoom + (key(roomUuid) to profileId)) }
    }

    fun rename(profileId: String, name: String) {
        if (name.isBlank()) return
        store.update { f -> f.copy(profiles = f.profiles.map { if (it.id == profileId) it.copy(name = name) else it }) }
    }

    /** Deletes a profile. The last profile of a room cannot be deleted; it is emptied instead. */
    fun delete(profileId: String) {
        store.update { f ->
            val target = f.profiles.firstOrNull { it.id == profileId } ?: return@update f
            val siblings = f.profiles.filter { it.roomUuid == target.roomUuid && it.id != profileId }
            if (siblings.isEmpty()) {
                f.copy(profiles = f.profiles.map { if (it.id == profileId) it.copy(panels = emptyList()) else it })
            } else {
                f.copy(
                    profiles = f.profiles.filter { it.id != profileId },
                    activeProfileByRoom = f.activeProfileByRoom.mapValues { (_, v) -> if (v == profileId) siblings.first().id else v },
                )
            }
        }
    }

    fun savePanels(profileId: String, panels: List<SavedPanel>) {
        store.update { f -> f.copy(profiles = f.profiles.map { if (it.id == profileId) it.copy(panels = panels) else it }) }
    }

    fun flush() = store.flush()

    companion object {
        const val NO_ROOM = "none"
    }
}
