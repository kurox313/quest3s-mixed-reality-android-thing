// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.kurox313.roomtop.pluginhost

/** A parsed, validated manifest.json. See docs/plugins/manifest.md. */
data class PluginManifest(
    val id: String,
    val name: String,
    val version: Semver,
    val description: String,
    val author: String,
    val authorUrl: String?,
    val license: String?,
    val homepage: String?,
    val icon: String?,
    val minHostVersion: Semver?,
    val permissions: List<String>,
    val optionalPermissions: List<String>,
    val background: String?,
    val widgets: List<ViewContribution>,
    val panels: List<ViewContribution>,
    val themes: List<ThemeContribution>,
    val environments: List<EnvironmentContribution>,
    val palmActions: List<PalmActionContribution>,
) {
    fun view(kind: ViewKind, id: String): ViewContribution? = when (kind) {
        ViewKind.WIDGET -> widgets.firstOrNull { it.id == id }
        ViewKind.PANEL -> panels.firstOrNull { it.id == id }
        ViewKind.BACKGROUND -> background?.let {
            ViewContribution("background", name, null, it, Size(0.4f, 0.3f), null, null, false, Placement.FLOAT, true)
        }
    }

    val kinds: List<String>
        get() = buildList {
            if (widgets.isNotEmpty()) add("widgets")
            if (panels.isNotEmpty()) add("panels")
            if (themes.isNotEmpty()) add("themes")
            if (environments.isNotEmpty()) add("environments")
            if (palmActions.isNotEmpty()) add("palmActions")
        }
}

enum class ViewKind(val wire: String) {
    WIDGET("widget"), PANEL("panel"), BACKGROUND("background");

    companion object {
        fun fromWire(s: String) = entries.firstOrNull { it.wire == s }
    }
}

enum class Placement(val wire: String) { FLOAT("float"), WALL("wall"), TABLE("table") }

/** Meters in the room. */
data class Size(val width: Float, val height: Float)

data class ViewContribution(
    val id: String,
    val name: String,
    val description: String?,
    val entry: String,
    val size: Size,
    val minSize: Size?,
    val maxSize: Size?,
    val resizable: Boolean,
    val placement: Placement,
    val transparent: Boolean,
) {
    fun clamp(w: Float, h: Float): Size {
        val min = minSize ?: Size(0.1f, 0.1f)
        val max = maxSize ?: Size(3f, 3f)
        return Size(w.coerceIn(min.width, max.width), h.coerceIn(min.height, max.height))
    }
}

data class ThemeContribution(val id: String, val name: String, val dark: Boolean, val tokens: Map<String, String>)

data class EnvironmentContribution(
    val id: String,
    val name: String,
    val skybox: String?,
    val model: String?,
    val ambientSound: String?,
    /** #RRGGBBAA overlay on passthrough. */
    val tint: String?,
    /** 1 = full passthrough, 0 = none. */
    val passthrough: Float,
)

data class PalmActionContribution(val id: String, val label: String, val icon: String?, val opens: String?, val command: String?)
