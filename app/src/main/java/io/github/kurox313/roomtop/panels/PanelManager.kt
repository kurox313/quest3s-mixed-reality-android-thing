package io.github.kurox313.roomtop.panels

import android.content.Context
import android.util.Log
import android.view.View
import com.meta.spatial.compose.attachLifecycleToRootView
import com.meta.spatial.core.Entity
import com.meta.spatial.core.Pose
import com.meta.spatial.core.Vector2
import com.meta.spatial.core.Vector3
import com.meta.spatial.isdk.IsdkGrabState
import com.meta.spatial.isdk.IsdkGrabbable
import com.meta.spatial.isdk.IsdkPanelDimensions
import com.meta.spatial.isdk.IsdkPanelGrabHandle
import com.meta.spatial.isdk.IsdkPanelResize
import com.meta.spatial.isdk.ResizeMode
import com.meta.spatial.toolkit.AppSystemActivity
import com.meta.spatial.toolkit.DpPerMeterDisplayOptions
import com.meta.spatial.toolkit.Grabbable
import com.meta.spatial.toolkit.GrabbableType
import com.meta.spatial.toolkit.Panel
import com.meta.spatial.toolkit.PanelDimensions
import com.meta.spatial.toolkit.QuadShapeOptions
import com.meta.spatial.toolkit.Scale
import com.meta.spatial.toolkit.Transform
import com.meta.spatial.toolkit.UIPanelSettings
import com.meta.spatial.toolkit.ViewPanelRegistration
import com.meta.spatial.toolkit.Visible
import io.github.kurox313.roomtop.data.Layouts
import io.github.kurox313.roomtop.data.SavedPanel
import io.github.kurox313.roomtop.data.Settings
import io.github.kurox313.roomtop.spatial.RoomAnchors
import io.github.kurox313.roomtop.spatial.SpatialMath
import io.github.kurox313.roomtop.spatial.SpatialMath.toPose
import io.github.kurox313.roomtop.spatial.SpatialMath.toSaved
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Owns every window in the room: creates them, gives them handles and a close button, saves where
 * they are (relative to the room scan), puts unseen ones to sleep, and runs cinema mode.
 */
class PanelManager(
    private val activity: AppSystemActivity,
    private val rooms: RoomAnchors,
    private val layouts: Layouts,
    private val settings: () -> Settings,
    private val headPose: () -> Pose,
    private val setPassthroughDim: (Float) -> Unit,
) : PanelHost {

    private val factories = HashMap<String, PanelContentFactory>()
    private val registrationIds = HashMap<String, Int>()
    private var nextRegistrationId = 0x52_00_00_01

    private val instances = LinkedHashMap<String, Instance>()
    private val byEntity = HashMap<Long, Instance>()

    /** Saved windows whose kind has no content factory yet (a plugin that loads later). Kept, not dropped. */
    private val pending = ArrayList<SavedPanel>()

    private val _open = MutableStateFlow<List<PanelHandle>>(emptyList())
    override val openPanels: StateFlow<List<PanelHandle>> = _open.asStateFlow()

    private val _cinema = MutableStateFlow<String?>(null)
    val cinemaPanelId: StateFlow<String?> = _cinema.asStateFlow()

    private var activeProfileId: String? = null
    private var activeRoomUuid: String? = null
    private var dirty = false
    private var lastSaveNs = 0L
    private var lastTickNs = 0L

    /** Called for windows that were open before a room or profile switch. */
    var onLayoutLoaded: (() -> Unit)? = null

    inner class Instance(
        override val id: String,
        override val spec: PanelSpec,
        val entity: Entity,
        var widthMeters: Float,
        var heightMeters: Float,
    ) : PanelHandle {
        var content: View? = null
        var frame: ChromeFrame? = null
        override var isAsleep = false
        var outOfViewSinceNs = 0L
        var wasGrabbed = false
        var savedBeforeCinema: Pose? = null

        override fun close() = closePanel(id)
    }

    // ---------------------------------------------------------------- content registry

    override fun registerContent(kind: String, factory: PanelContentFactory) {
        factories[kind] = factory
        ensureRegistration(kind)
        // Restore saved windows of this kind that were waiting for it.
        val waiting = pending.filter { it.kind == kind }
        pending.removeAll(waiting.toSet())
        waiting.forEach { restore(it) }
    }

    private fun ensureRegistration(kind: String): Int {
        registrationIds[kind]?.let { return it }
        val id = nextRegistrationId++
        registrationIds[kind] = id
        activity.registerPanel(
            ViewPanelRegistration(
                id,
                { entity, ctx -> createView(entity, ctx) },
                { entity -> settingsFor(entity) },
            )
        )
        return id
    }

    private fun settingsFor(entity: Entity): UIPanelSettings {
        val inst = byEntity[entity.id]
        val w = inst?.widthMeters ?: 1f
        val h = inst?.heightMeters ?: 0.7f
        return UIPanelSettings(
            shape = QuadShapeOptions(w, h),
            display = DpPerMeterDisplayOptions(DP_PER_METER),
        )
    }

    private fun createView(entity: Entity, ctx: Context): View {
        val inst = byEntity[entity.id] ?: return View(ctx)
        val factory = factories[inst.spec.kind] ?: return View(ctx)
        val content = try {
            factory.create(ctx, inst)
        } catch (e: Exception) {
            Log.e(TAG, "Window content for ${inst.spec.kind} failed to load", e)
            android.widget.TextView(ctx).apply { text = "This window could not load: ${e.message}" }
        }
        inst.content = content
        val root: View = if (inst.spec.movable) {
            val s = settings()
            ChromeFrame(
                context = ctx,
                content = content,
                title = inst.spec.title,
                glassAlpha = s.glassOpacity,
                onClose = { closePanel(inst.id) },
                onRecenter = { recallPanel(inst.id) },
                onCinema = if (inst.spec.kind == PanelKinds.WEB) ({ toggleCinema(inst.id) }) else null,
            ).also { inst.frame = it }
        } else {
            content
        }
        try {
            activity.attachLifecycleToRootView(root)
        } catch (e: Throwable) {
            Log.w(TAG, "Could not attach lifecycle to window", e)
        }
        return root
    }

    // ---------------------------------------------------------------- open / close

    override fun openPanel(spec: PanelSpec): PanelHandle {
        spec.reuseKey?.let { key ->
            instances.values.firstOrNull { it.spec.reuseKey == key }?.let {
                recallPanel(it.id)
                return it
            }
        }
        return open(spec, null, UUID.randomUUID().toString())
    }

    fun openAt(spec: PanelSpec, worldPose: Pose): PanelHandle = open(spec, worldPose, UUID.randomUUID().toString())

    private fun open(spec: PanelSpec, worldPose: Pose?, id: String): Instance {
        val regId = ensureRegistration(spec.kind)
        val pose = worldPose ?: placementForNew(spec)
        val components = mutableListOf(
            Panel(regId),
            Transform(pose),
            Visible(true),
        )
        if (spec.movable) {
            components += Grabbable(true, GrabbableType.PIVOT_Y)
            // The Interaction SDK needs both of these: IsdkGrabbable makes the window grabbable,
            // IsdkPanelGrabHandle draws the bar you grab. Adding the handle alone leaves a bar that
            // does nothing, because the SDK then skips adding its own grab components.
            components += IsdkGrabbable()
            components += IsdkPanelGrabHandle()
            if (spec.resizable) {
                components += IsdkPanelResize(
                    true,
                    ResizeMode.Relayout,
                    Vector2(MIN_SIZE, MIN_SIZE * 0.6f),
                    Vector2(MAX_SIZE, MAX_SIZE * 0.75f),
                )
            }
        }
        // The instance must exist before the entity is created, because the SDK asks for its
        // size and content right away.
        val entity = Entity.create()
        val inst = Instance(id, spec, entity, spec.widthMeters, spec.heightMeters)
        instances[id] = inst
        byEntity[entity.id] = inst
        entity.setComponents(components)
        publish()
        markDirty()
        return inst
    }

    private fun restore(saved: SavedPanel) {
        if (factories[saved.kind] == null) {
            pending += saved
            return
        }
        val spec = specFor(saved)
        val world = rooms.roomToWorld(saved.pose.toPose())
        open(spec.copy(widthMeters = saved.widthMeters, heightMeters = saved.heightMeters), world, saved.id)
    }

    /** Rebuilds a spec from a saved window. Kinds can customize via [specOverrides]. */
    private fun specFor(saved: SavedPanel): PanelSpec =
        specOverrides[saved.kind]?.invoke(saved)
            ?: PanelSpec(kind = saved.kind, payload = saved.payload, title = saved.title)

    /** Lets built-in kinds say how a saved window should be reopened (reuse key, chrome and so on). */
    val specOverrides = HashMap<String, (SavedPanel) -> PanelSpec>()

    override fun closePanel(id: String) {
        val inst = instances.remove(id) ?: return
        if (_cinema.value == id) exitCinema()
        byEntity.remove(inst.entity.id)
        (inst.content as? SleepAware)?.onPanelSleep()
        (inst.content as? Closeable)?.onPanelClosed()
        inst.entity.destroy()
        publish()
        markDirty()
    }

    fun closeAll(keepState: Boolean) {
        val ids = instances.keys.toList()
        ids.forEach { id ->
            val inst = instances.remove(id) ?: return@forEach
            byEntity.remove(inst.entity.id)
            (inst.content as? Closeable)?.onPanelClosed()
            inst.entity.destroy()
        }
        _cinema.value = null
        setPassthroughDim(0f)
        publish()
        if (!keepState) markDirty()
    }

    override fun recallPanel(id: String) {
        val inst = instances[id] ?: return
        inst.entity.setComponent(Transform(placementForNew(inst.spec, ignore = inst)))
        wake(inst)
        markDirty()
    }

    /** Brings every window back in a fan in front of you. Handy after walking to another spot. */
    fun recallAll() {
        val list = instances.values.filter { it.spec.movable }
        val head = headPose()
        val spread = 1.15f
        list.forEachIndexed { i, inst ->
            val side = (i - (list.size - 1) / 2f) * spread
            val pose = SpatialMath.inFrontOf(head, settings().homeDistance + 0.4f, sideMeters = side)
            inst.entity.setComponent(Transform(pose))
            wake(inst)
        }
        markDirty()
    }

    override fun resizePanel(id: String, widthMeters: Float, heightMeters: Float): Boolean {
        val inst = instances[id] ?: return false
        val w = widthMeters.coerceIn(MIN_SIZE, MAX_SIZE)
        val h = heightMeters.coerceIn(MIN_SIZE * 0.6f, MAX_SIZE * 0.75f)
        inst.widthMeters = w
        inst.heightMeters = h
        inst.entity.setComponent(PanelDimensions(Vector2(w, h)))
        markDirty()
        return true
    }

    fun find(id: String): Instance? = instances[id]
    fun findByKind(kind: String): List<Instance> = instances.values.filter { it.spec.kind == kind }

    fun moveTo(id: String, worldPose: Pose) {
        instances[id]?.entity?.setComponent(Transform(worldPose))
    }

    private fun placementForNew(spec: PanelSpec, ignore: Instance? = null): Pose {
        val head = headPose()
        val distance = settings().homeDistance + if (spec.kind == PanelKinds.HOME) 0f else 0.25f
        // Fan new windows out so they do not open on top of each other.
        val others = instances.values.count { it !== ignore && it.spec.movable && it.spec.kind != PanelKinds.HOME }
        val side = if (spec.kind == PanelKinds.HOME || others == 0) 0f else ((others % 4) - 1.5f) * 0.35f
        return SpatialMath.inFrontOf(head, distance, sideMeters = side)
    }

    // ---------------------------------------------------------------- layouts and rooms

    /** Loads the active profile for [roomUuid], closing the previous room's windows (they stay saved). */
    fun loadRoom(roomUuid: String?) {
        saveNow()
        closeAll(keepState = true)
        pending.clear()
        activeRoomUuid = roomUuid
        val profile = layouts.activeProfile(roomUuid)
        activeProfileId = profile.id
        if (settings().reopenWindowsOnStart) profile.panels.forEach { restore(it) }
        onLayoutLoaded?.invoke()
    }

    fun switchProfile(profileId: String) {
        saveNow()
        layouts.setActive(activeRoomUuid, profileId)
        loadRoom(activeRoomUuid)
    }

    val currentRoomUuid get() = activeRoomUuid
    val currentProfileId get() = activeProfileId

    fun markDirty() {
        dirty = true
    }

    fun saveNow() {
        val profileId = activeProfileId ?: return
        val saved = instances.values.filter { it.spec.persistent }.map { inst ->
            val world = inst.entity.tryGetComponent<Transform>()?.transform ?: Pose()
            SavedPanel(
                id = inst.id,
                kind = inst.spec.kind,
                payload = inst.spec.payload,
                title = inst.spec.title,
                pose = rooms.worldToRoom(world).toSaved(),
                widthMeters = inst.widthMeters,
                heightMeters = inst.heightMeters,
            )
        } + pending
        layouts.savePanels(profileId, saved)
        dirty = false
        lastSaveNs = System.nanoTime()
    }

    fun updatePayload(id: String, payload: String, title: String) {
        val inst = instances[id] ?: return
        val updated = inst.spec.copy(payload = payload, title = title)
        val replacement = Instance(inst.id, updated, inst.entity, inst.widthMeters, inst.heightMeters).also {
            it.content = inst.content
            it.frame = inst.frame
            it.isAsleep = inst.isAsleep
        }
        instances[id] = replacement
        byEntity[inst.entity.id] = replacement
        inst.frame?.setTitle(title)
        publish()
        markDirty()
    }

    // ---------------------------------------------------------------- per-frame work

    /** Runs every frame from [io.github.kurox313.roomtop.systems.RoomtopSystem]; does real work ~8 times a second. */
    fun tick(nowNs: Long) {
        if (nowNs - lastTickNs < TICK_NS) return
        lastTickNs = nowNs
        val head = headPose()
        val sleepAfterNs = settings().sleepAfterSeconds * 1_000_000_000L

        for (inst in instances.values) {
            val grabbed = isGrabbed(inst.entity)
            if (inst.wasGrabbed && !grabbed) onReleased(inst)
            inst.wasGrabbed = grabbed

            readSize(inst)

            // Sleep windows you are not looking at. Grabbed and cinema windows never sleep.
            val pos = inst.entity.tryGetComponent<Transform>()?.transform?.t ?: continue
            val inView = SpatialMath.angleFromGaze(head, pos) < VIEW_HALF_ANGLE_DEG
            if (inView || grabbed || _cinema.value == inst.id || sleepAfterNs <= 0) {
                inst.outOfViewSinceNs = 0
                if (inst.isAsleep) wake(inst)
            } else {
                if (inst.outOfViewSinceNs == 0L) inst.outOfViewSinceNs = nowNs
                if (!inst.isAsleep && nowNs - inst.outOfViewSinceNs > sleepAfterNs) sleep(inst)
            }
        }

        if (dirty && nowNs - lastSaveNs > AUTOSAVE_NS) saveNow()
    }

    private fun isGrabbed(entity: Entity): Boolean {
        val isdk = entity.tryGetComponent<IsdkGrabbable>()
        if (isdk != null && isdk.grabState == IsdkGrabState.Grabbed) return true
        return entity.tryGetComponent<Grabbable>()?.isGrabbed == true
    }

    private fun readSize(inst: Instance) {
        val dims = inst.entity.tryGetComponent<IsdkPanelDimensions>()?.dimensions
            ?: inst.entity.tryGetComponent<PanelDimensions>()?.dimensions
            ?: return
        if (dims.x <= 0f || dims.y <= 0f) return
        if (kotlin.math.abs(dims.x - inst.widthMeters) > 0.005f || kotlin.math.abs(dims.y - inst.heightMeters) > 0.005f) {
            inst.widthMeters = dims.x
            inst.heightMeters = dims.y
            markDirty()
        }
    }

    private fun onReleased(inst: Instance) {
        if (settings().snapToSurfaces) {
            val world = inst.entity.tryGetComponent<Transform>()?.transform
            if (world != null) {
                rooms.snap(world, inst.heightMeters)?.let { inst.entity.setComponent(Transform(it)) }
            }
        }
        markDirty()
        saveNow()
    }

    private fun sleep(inst: Instance) {
        inst.isAsleep = true
        (inst.content as? SleepAware)?.onPanelSleep()
    }

    private fun wake(inst: Instance) {
        if (!inst.isAsleep) return
        inst.isAsleep = false
        (inst.content as? SleepAware)?.onPanelWake()
    }

    // ---------------------------------------------------------------- cinema mode

    fun toggleCinema(id: String) {
        if (_cinema.value == id) exitCinema() else enterCinema(id)
    }

    fun enterCinema(id: String) {
        if (_cinema.value != null) exitCinema()
        val target = instances[id] ?: return
        val head = headPose()
        target.savedBeforeCinema = target.entity.tryGetComponent<Transform>()?.transform
        instances.values.filter { it !== target }.forEach { it.entity.setComponent(Visible(false)) }
        target.entity.setComponent(Transform(SpatialMath.inFrontOf(head, CINEMA_DISTANCE, dropMeters = -0.15f)))
        target.entity.setComponent(Scale(Vector3(CINEMA_SCALE)))
        wake(target)
        setPassthroughDim(settings().cinemaDim)
        _cinema.value = id
    }

    fun exitCinema() {
        val id = _cinema.value ?: return
        _cinema.value = null
        instances[id]?.let { target ->
            target.savedBeforeCinema?.let { target.entity.setComponent(Transform(it)) }
            target.savedBeforeCinema = null
            target.entity.setComponent(Scale(Vector3(1f)))
        }
        instances.values.forEach { it.entity.setComponent(Visible(true)) }
        setPassthroughDim(0f)
    }

    private fun publish() {
        _open.value = instances.values.toList()
    }

    /** Content that wants to know when its window is closed for good (to release a WebView, for example). */
    interface Closeable {
        fun onPanelClosed()
    }

    companion object {
        private const val TAG = "Roomtop"
        private const val TICK_NS = 125_000_000L
        private const val AUTOSAVE_NS = 3_000_000_000L
        /** Roughly the Quest 3S field of view plus a margin, so windows wake before they come into sight. */
        private const val VIEW_HALF_ANGLE_DEG = 70f
        private const val MIN_SIZE = 0.3f
        private const val MAX_SIZE = 3.2f
        private const val CINEMA_DISTANCE = 2.4f
        private const val CINEMA_SCALE = 2.2f
    }
}
