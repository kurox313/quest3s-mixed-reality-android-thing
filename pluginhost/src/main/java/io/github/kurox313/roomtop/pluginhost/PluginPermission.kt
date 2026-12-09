// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.kurox313.roomtop.pluginhost

/**
 * Permission strings, as written in manifest.json:
 *   notifications, clipboard.write, media.control, apps, network:<host> or network:*.<host>
 * Plain-language text for each lives in plugins/system/plugin-browser/permissions.js.
 */
object PluginPermission {
    const val NOTIFICATIONS = "notifications"
    const val CLIPBOARD_WRITE = "clipboard.write"
    const val MEDIA_CONTROL = "media.control"
    const val APPS = "apps"
    const val NETWORK_PREFIX = "network:"

    val SIMPLE = setOf(NOTIFICATIONS, CLIPBOARD_WRITE, MEDIA_CONTROL, APPS)
    private val HOST_PATTERN = Regex("""^(\*\.)?[a-z0-9-]+(\.[a-z0-9-]+)+$""")

    fun isValid(p: String): Boolean = p in SIMPLE ||
        (p.startsWith(NETWORK_PREFIX) && p.length - NETWORK_PREFIX.length <= 253 && HOST_PATTERN.matches(p.removePrefix(NETWORK_PREFIX)))

    /** A short title and one sentence for permission prompts. Same words as plugins/system/plugin-browser/permissions.js. */
    fun describe(p: String): Pair<String, String> = when {
        p.startsWith(NETWORK_PREFIX) -> {
            val host = p.removePrefix(NETWORK_PREFIX)
            val what = if (host.startsWith("*.")) "any address ending in ${host.substring(1)}" else host
            "Connect to $what" to "It can send and receive data from this site. It cannot reach any other site."
        }
        p == NOTIFICATIONS -> "Show notifications" to "Pop-up messages and alarms, even while its widget is closed."
        p == CLIPBOARD_WRITE -> "Copy to your clipboard" to "It can replace what you copied. It can never read your clipboard."
        p == MEDIA_CONTROL -> "Control music and video" to "See what is playing and play, pause or skip it."
        p == APPS -> "See and open your apps" to "Lists the apps on your headset and can start them."
        else -> p to "Unknown permission."
    }

    /** Host patterns from granted network:* permissions. */
    fun networkHosts(granted: Collection<String>): List<String> =
        granted.filter { it.startsWith(NETWORK_PREFIX) }.map { it.removePrefix(NETWORK_PREFIX) }

    /** True if [host] is allowed by any pattern. "*.example.com" matches sub-domains, not example.com itself. */
    fun hostAllowed(host: String, patterns: Collection<String>): Boolean {
        val h = host.lowercase().trimEnd('.')
        return patterns.any { p ->
            if (p.startsWith("*.")) h.endsWith(p.substring(1)) && h.length > p.length - 1 else h == p
        }
    }
}
