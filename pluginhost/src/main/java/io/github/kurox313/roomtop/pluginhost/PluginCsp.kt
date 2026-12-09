// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.kurox313.roomtop.pluginhost

/**
 * The Content-Security-Policy header sent with every plugin page. It is the second
 * wall around network access (the first is request interception in PluginWebViews),
 * and the one that also covers WebSockets. Mirrors plugins/tools/lib/csp.mjs.
 */
object PluginCsp {
    fun build(granted: Collection<String>): String {
        val hosts = PluginPermission.networkHosts(granted)
        val https = hosts.map { "https://$it" }
        val wss = hosts.map { "wss://$it" }
        val remote = https.joinToString(" ")
        return listOf(
            "default-src 'self'",
            "script-src 'self' 'unsafe-inline'",
            "style-src 'self' 'unsafe-inline'",
            "img-src 'self' data: blob: $remote".trim(),
            "media-src 'self' data: blob: $remote".trim(),
            "font-src 'self' data:",
            "connect-src 'self' ${(https + wss).joinToString(" ")}".trim(),
            "frame-src 'none'",
            "worker-src 'self' blob:",
            "object-src 'none'",
            "base-uri 'none'",
            "form-action 'none'",
        ).joinToString("; ")
    }
}

/**
 * Every plugin gets its own web origin, so plugins cannot read each other's pages,
 * cookies or storage. ".invalid" is reserved and never resolves on a real network.
 * Plugin ids are lowercase letters, digits and dots only, so swapping dots for
 * dashes can never make two ids collide.
 */
object PluginOrigins {
    const val DOMAIN = "plugins.invalid"

    fun host(pluginId: String) = pluginId.replace('.', '-') + "." + DOMAIN
    fun origin(pluginId: String) = "https://" + host(pluginId)
    fun url(pluginId: String, path: String) = origin(pluginId) + "/" + path.trimStart('/')

    /** The plugin id for a host we serve, or null for any other host. */
    fun pluginIdForHost(host: String?): String? {
        if (host == null || !host.endsWith(".$DOMAIN")) return null
        val label = host.removeSuffix(".$DOMAIN")
        if (label.contains('.')) return null
        return label.replace('-', '.').takeIf { ManifestParser.ID_RE.matches(it) }
    }
}
