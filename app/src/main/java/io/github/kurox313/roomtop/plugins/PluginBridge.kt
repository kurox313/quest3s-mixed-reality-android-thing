package io.github.kurox313.roomtop.plugins

import io.github.kurox313.roomtop.Roomtop
import io.github.kurox313.roomtop.panels.PanelHost
import com.meta.spatial.toolkit.AppSystemActivity

/**
 * Where the community plugin runtime (the :pluginhost module) plugs into the launcher.
 *
 * The launcher exposes [PanelHost]: open, close and recall windows, and register content for a
 * window kind such as "plugin:clock". Windows opened that way get handles, resizing, the close
 * bar, room-anchored saving, sleep-when-unseen and room profiles like any built-in window.
 *
 * When :pluginhost lands, this is the one place to connect it: implement its PluginHostBridge
 * on top of [PanelHost] here and start the plugin runtime.
 */
object PluginBridge {
    @Volatile
    var host: PanelHost? = null
        private set

    @Volatile
    var roomtop: Roomtop? = null
        private set

    fun attach(@Suppress("UNUSED_PARAMETER") activity: AppSystemActivity, host: PanelHost, roomtop: Roomtop) {
        this.host = host
        this.roomtop = roomtop
    }
}
