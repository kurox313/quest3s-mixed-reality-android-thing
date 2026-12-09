package io.github.kurox313.roomtop

import io.github.kurox313.roomtop.apps.AppRepository
import io.github.kurox313.roomtop.data.JsonStore
import io.github.kurox313.roomtop.data.Layouts
import io.github.kurox313.roomtop.data.Settings
import io.github.kurox313.roomtop.keyboard.KeyboardController
import io.github.kurox313.roomtop.panels.PanelManager
import io.github.kurox313.roomtop.spatial.RoomAnchors

/** Everything the windows' UI needs, handed to each screen. */
class Roomtop(
    val settings: JsonStore<Settings>,
    val layouts: Layouts,
    val apps: AppRepository,
    val panels: PanelManager,
    val rooms: RoomAnchors,
    val keyboard: KeyboardController,
    val actions: Actions,
) {
    /** Things the UI can ask the launcher to do. */
    interface Actions {
        fun openHome()
        fun openSettings()
        fun openWebsite(url: String, title: String)
        fun launchApp(packageName: String)
        fun hidePalmMenu()
    }
}
