package io.github.kurox313.roomtop

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import android.widget.Toast
import androidx.compose.ui.platform.ComposeView
import com.meta.spatial.compose.ComposeFeature
import com.meta.spatial.core.Lut
import com.meta.spatial.core.Pose
import com.meta.spatial.core.SpatialFeature
import com.meta.spatial.core.Vector3
import com.meta.spatial.mruk.MRUKFeature
import com.meta.spatial.runtime.ReferenceSpace
import com.meta.spatial.toolkit.AppSystemActivity
import com.meta.spatial.vr.VRFeature
import io.github.kurox313.roomtop.apps.AppRepository
import io.github.kurox313.roomtop.data.JsonStore
import io.github.kurox313.roomtop.data.LayoutFile
import io.github.kurox313.roomtop.data.Layouts
import io.github.kurox313.roomtop.data.Settings
import io.github.kurox313.roomtop.keyboard.KeyboardController
import io.github.kurox313.roomtop.keyboard.KeyboardView
import io.github.kurox313.roomtop.panels.PanelContentFactory
import io.github.kurox313.roomtop.panels.PanelHandle
import io.github.kurox313.roomtop.panels.PanelKinds
import io.github.kurox313.roomtop.panels.PanelManager
import io.github.kurox313.roomtop.panels.PanelSpec
import io.github.kurox313.roomtop.plugins.LauncherExtensions
import io.github.kurox313.roomtop.plugins.PluginBridge
import io.github.kurox313.roomtop.spatial.RoomAnchors
import io.github.kurox313.roomtop.spatial.SpatialMath
import io.github.kurox313.roomtop.systems.PalmMenuDetector
import io.github.kurox313.roomtop.systems.RoomtopSystem
import io.github.kurox313.roomtop.ui.HomeScreen
import io.github.kurox313.roomtop.ui.PalmMenu
import io.github.kurox313.roomtop.ui.SettingsScreen
import io.github.kurox313.roomtop.web.WebPanelView
import java.io.File
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Roomtop: a mixed reality home for Quest. Your room stays visible (passthrough), and apps,
 * websites and widgets float in it as windows you can grab, resize and leave where you want them.
 */
class RoomtopActivity : AppSystemActivity(), Roomtop.Actions {

    private lateinit var settings: JsonStore<Settings>
    private lateinit var layouts: Layouts
    private lateinit var apps: AppRepository
    private lateinit var rooms: RoomAnchors
    private lateinit var panels: PanelManager
    private lateinit var keyboard: KeyboardController
    private lateinit var palm: PalmMenuDetector
    private lateinit var roomtop: Roomtop

    private val scope = MainScope()
    private val main = Handler(Looper.getMainLooper())
    private var sceneReady = false
    private var layoutLoaded = false
    private var palmMenuId: String? = null

    private val mruk by lazy { MRUKFeature(this, systemManager) }

    override fun registerFeatures(): List<SpatialFeature> = listOf(
        // Hands and controllers through Meta's Interaction SDK (poke, pinch, grab, resize handles).
        VRFeature(this),
        ComposeFeature(),
        mruk,
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        settings = JsonStore(File(filesDir, "settings.json"), Settings.serializer()) { Settings() }
        layouts = Layouts(JsonStore(File(filesDir, "layouts.json"), LayoutFile.serializer()) { LayoutFile() })
        apps = AppRepository(this)
        rooms = RoomAnchors(mruk)
        keyboard = KeyboardController({ panels }, { settings.value.keyboardMode })
        panels = PanelManager(
            activity = this,
            rooms = rooms,
            layouts = layouts,
            settings = { settings.value },
            headPose = ::headPose,
            setPassthroughDim = ::setPassthroughDim,
        )
        roomtop = Roomtop(settings, layouts, apps, panels, rooms, keyboard, this)

        registerBuiltInContent()
        PluginBridge.attach(this, panels, roomtop)

        palm = PalmMenuDetector(
            onShow = ::showPalmMenu,
            onHide = ::hidePalmMenu,
            onToggleFromButton = { pose -> if (palmMenuId != null) hidePalmMenu() else showPalmMenu(pose) },
        )

        rooms.onRoomChanged = { uuid -> runOnUiThread { onRoomChanged(uuid) } }
        panels.onLayoutLoaded = {
            if (panels.findByKind(PanelKinds.HOME).isEmpty() && panels.openPanels.value.none { it.spec.movable }) openHome()
        }

        scope.launch {
            settings.flow.map { Triple(it.palmMenuEnabled, it.palmMenuHand, it.palmMenuFlipped) }.distinctUntilChanged().collect { (on, hand, flip) ->
                palm.enabled = on
                palm.hand = hand
                palm.flipped = flip
            }
        }
        scope.launch {
            LauncherExtensions.roomMood.collect { applyPassthroughLook() }
        }
        scope.launch {
            settings.flow.map { it.refreshRate }.distinctUntilChanged().collect { applyRefreshRate(it) }
        }
    }

    override fun onSceneReady() {
        super.onSceneReady()
        sceneReady = true
        scene.enablePassthrough(true)
        scene.setReferenceSpace(ReferenceSpace.LOCAL_FLOOR)
        scene.setLightingEnvironment(Vector3(2.5f), Vector3(1.8f), Vector3(-1f, -3f, -1f), 0.3f)
        applyRefreshRate(settings.value.refreshRate)
        applyPassthroughLook()

        systemManager.registerSystem(RoomtopSystem { now ->
            panels.tick(now)
            palm.update(now, headPose())
        })

        if (checkSelfPermission(RoomAnchors.SCENE_PERMISSION) == PackageManager.PERMISSION_GRANTED) {
            rooms.load()
        } else {
            requestPermissions(arrayOf(RoomAnchors.SCENE_PERMISSION), REQUEST_SCENE)
        }
        // If the room never answers, still give the user their windows.
        main.postDelayed({ if (!layoutLoaded) onRoomChanged(null) }, ROOM_TIMEOUT_MS)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQUEST_SCENE) return
        if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) rooms.load() else rooms.permissionDenied()
    }

    private fun onRoomChanged(uuid: String?) {
        if (layoutLoaded && uuid == panels.currentRoomUuid) return
        // Do not throw away a real room's layout for the no-room fallback after a brief tracking loss.
        if (layoutLoaded && uuid == null && panels.currentRoomUuid != null) return
        layoutLoaded = true
        palmMenuId = null
        palm.forceHidden()
        keyboard.onPanelGone()
        panels.loadRoom(uuid)
    }

    override fun onPause() {
        // Make sure everything is on disk before the headset sleeps or the app is closed.
        if (::panels.isInitialized) panels.saveNow()
        if (::layouts.isInitialized) layouts.flush()
        if (::settings.isInitialized) settings.flush()
        super.onPause()
    }

    override fun onDestroy() {
        scope.cancel()
        main.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    // ------------------------------------------------------------ content

    private fun registerBuiltInContent() {
        panels.registerContent(PanelKinds.HOME, compose { handle -> HomeScreen(roomtop) { handle.id } })
        panels.registerContent(PanelKinds.SETTINGS, compose { handle -> SettingsScreen(roomtop) { handle.id } })
        panels.registerContent(PanelKinds.PALM_MENU, compose { _ -> PalmMenu(roomtop) })
        panels.registerContent(PanelKinds.KEYBOARD) { ctx, _ -> KeyboardView(ctx, keyboard, settings.value.accentArgb.toInt()) }
        panels.registerContent(PanelKinds.WEB) { ctx, handle ->
            val id = handle.id
            WebPanelView(
                context = ctx,
                panelId = { id },
                startUrl = handle.spec.payload.ifBlank { "about:blank" },
                desktopMode = settings.value.desktopWebsites,
                keyboard = keyboard,
                onNavigated = { url, title -> if (url.isNotBlank()) panels.updatePayload(id, url, title) },
                onFullscreen = { full -> if (full) panels.enterCinema(id) else panels.exitCinema() },
            )
        }

        panels.specOverrides[PanelKinds.HOME] = { saved -> homeSpec().copy(payload = saved.payload) }
        panels.specOverrides[PanelKinds.SETTINGS] = { _ -> settingsSpec() }
        panels.specOverrides[PanelKinds.WEB] = { saved -> webSpec(saved.payload, saved.title) }
    }

    private fun compose(content: @androidx.compose.runtime.Composable (PanelHandle) -> Unit) =
        PanelContentFactory { ctx: Context, handle: PanelHandle ->
            ComposeView(ctx).apply { setContent { content(handle) } } as View
        }

    private fun homeSpec() = PanelSpec(PanelKinds.HOME, title = "Home", widthMeters = 1.5f, heightMeters = 0.95f, reuseKey = "home")
    private fun settingsSpec() = PanelSpec(PanelKinds.SETTINGS, title = "Settings", widthMeters = 1.1f, heightMeters = 0.9f, reuseKey = "settings")
    private fun webSpec(url: String, title: String) = PanelSpec(PanelKinds.WEB, payload = url, title = title.ifBlank { url }, widthMeters = 1.4f, heightMeters = 0.9f)

    // ------------------------------------------------------------ actions

    override fun openHome() {
        panels.openPanel(homeSpec())
    }

    override fun openSettings() {
        panels.openPanel(settingsSpec())
    }

    override fun openWebsite(url: String, title: String) {
        panels.openPanel(webSpec(WebPanelView.toUrl(url), title))
    }

    /** Debug builds only: `adb shell am start -n <roomtop>/.RoomtopActivity --es debug_launch <package>` tests app launching without the headset on. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (BuildConfig.DEBUG) intent.getStringExtra("debug_launch")?.let { launchApp(it) }
    }

    override fun launchApp(packageName: String) {
        panels.saveNow()
        if (!apps.launch(packageName)) Toast.makeText(this, "Could not open that app", Toast.LENGTH_SHORT).show()
    }

    override fun hidePalmMenu() {
        palmMenuId?.let { panels.closePanel(it) }
        palmMenuId = null
        palm.forceHidden()
    }

    private fun showPalmMenu(handPose: Pose) {
        val head = headPose()
        val pos = handPose.t + SpatialMath.UP * 0.14f + (head.t - handPose.t).normalize() * 0.06f
        val pose = Pose(pos, SpatialMath.facingViewer(pos, head.t))
        val existing = palmMenuId?.let { panels.find(it) }
        if (existing != null) {
            panels.moveTo(existing.id, pose)
            return
        }
        palmMenuId = panels.openAt(
            PanelSpec(
                kind = PanelKinds.PALM_MENU,
                title = "Menu",
                widthMeters = 0.56f,
                heightMeters = 0.17f,
                persistent = false,
                movable = false,
                resizable = false,
            ),
            pose,
        ).id
    }

    // ------------------------------------------------------------ headset

    private fun headPose(): Pose = try {
        if (sceneReady) scene.getViewerPose() else Pose(Vector3(0f, 1.6f, 0f))
    } catch (e: Throwable) {
        Pose(Vector3(0f, 1.6f, 0f))
    }

    private var cinemaDim = 0f

    /** Cinema mode dims the room; otherwise a plugin's room mood (if any) applies. */
    private fun setPassthroughDim(amount: Float) {
        cinemaDim = amount
        applyPassthroughLook()
    }

    private fun applyPassthroughLook() {
        if (!sceneReady) return
        val mood = LauncherExtensions.roomMood.value
        val lut = when {
            cinemaDim > 0f -> passthroughLut(1f - cinemaDim, 0, 0f)
            mood != null -> passthroughLut(
                mood.passthroughLevel,
                mood.tintArgb,
                android.graphics.Color.alpha(mood.tintArgb) / 255f,
            )
            else -> passthroughLut(1f, 0, 0f)
        }
        try {
            scene.setPassthroughLUT(lut)
        } catch (e: Throwable) {
            Log.w(TAG, "Passthrough color change is not available", e)
        }
    }

    /** Each passthrough color is scaled by [level] and then blended toward [tint] by [tintAmount]. */
    private fun passthroughLut(level: Float, tint: Int, tintAmount: Float): Lut {
        val keep = level.coerceIn(0.05f, 1f)
        val mix = tintAmount.coerceIn(0f, 1f)
        val tr = android.graphics.Color.red(tint)
        val tg = android.graphics.Color.green(tint)
        val tb = android.graphics.Color.blue(tint)
        val lut = Lut(LUT_SIZE)
        fun v(i: Int, t: Int) = ((i * 255f / (LUT_SIZE - 1) * keep) * (1f - mix) + t * mix).toInt().coerceIn(0, 255)
        for (r in 0 until LUT_SIZE) for (g in 0 until LUT_SIZE) for (b in 0 until LUT_SIZE) {
            lut.setMapping(r, g, b, v(r, tr), v(g, tg), v(b, tb))
        }
        return lut
    }

    private fun applyRefreshRate(hz: Int) {
        if (!sceneReady) return
        try {
            scene.setPreferredDisplayRate(hz.toFloat())
        } catch (e: Throwable) {
            Log.w(TAG, "Could not set refresh rate to $hz", e)
        }
    }

    companion object {
        private const val TAG = "Roomtop"
        private const val REQUEST_SCENE = 4021
        private const val ROOM_TIMEOUT_MS = 6000L
        private const val LUT_SIZE = 16
    }
}
