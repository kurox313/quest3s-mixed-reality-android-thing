// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.kurox313.roomtop.pluginhost

import org.json.JSONArray
import org.json.JSONObject
import java.util.Base64
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Launcher look that applies when no theme plugin is chosen. Same values as the dev harness. */
object DefaultThemes {
    val DARK = mapOf(
        "background" to "rgba(28, 28, 34, 0.55)", "surface" to "rgba(255, 255, 255, 0.08)", "surfaceStrong" to "rgba(255, 255, 255, 0.16)",
        "text" to "#f5f5f7", "textMuted" to "rgba(245, 245, 247, 0.62)", "accent" to "#6aa9ff", "accentText" to "#0b1220",
        "danger" to "#ff6b6b", "radius" to "28px", "font" to "system-ui, sans-serif",
    )
    val LIGHT = mapOf(
        "background" to "rgba(246, 246, 250, 0.72)", "surface" to "rgba(0, 0, 0, 0.05)", "surfaceStrong" to "rgba(0, 0, 0, 0.10)",
        "text" to "#16161a", "textMuted" to "rgba(22, 22, 26, 0.6)", "accent" to "#2f6fe0", "accentText" to "#ffffff",
        "danger" to "#d93636", "radius" to "28px", "font" to "system-ui, sans-serif",
    )
    const val DARK_KEY = "launcher:dark"
    const val LIGHT_KEY = "launcher:light"
}

/** A theme ready to apply: defaults for its mode, overlaid with the plugin's tokens. */
data class ResolvedTheme(val key: String, val name: String, val dark: Boolean, val tokens: Map<String, String>) {
    fun toJson(): JSONObject = JSONObject().put("id", key).put("mode", if (dark) "dark" else "light").put("tokens", JSONObject(tokens as Map<*, *>))
}

data class ResolvedEnvironment(val key: String, val pluginId: String, val contribution: EnvironmentContribution)

/** Things only the Android side can do, called by the plugin browser's actions. */
interface ManagerActions {
    fun addWidget(pluginId: String, widgetId: String): String
    fun openPanel(pluginId: String, panelId: String): String
    fun closeViewsOf(pluginId: String)
    /** Wipe the plugin's storage (and anything cached in memory) and its alarms. */
    fun clearData(pluginId: String)
    fun appearanceChanged()
    fun pluginsChanged()
}

/**
 * The privileged plugins.* bridge methods behind the plugin browser.
 * Network work runs on the dispatcher's worker thread, never the UI thread.
 */
class PluginManagerService(
    private val store: PluginStore,
    private val registry: PluginRegistry,
    private val installer: PluginInstaller,
    private val fetcher: HttpFetcher,
    private val actions: ManagerActions,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    companion object {
        const val CATALOG_MAX_AGE_MS = 6 * 60 * 60 * 1000L
        const val ICON_MAX_BYTES = 64 * 1024L
    }

    // ---- appearance ----

    fun themes(): List<ResolvedTheme> = buildList {
        add(ResolvedTheme(DefaultThemes.DARK_KEY, "Default dark", true, DefaultThemes.DARK))
        add(ResolvedTheme(DefaultThemes.LIGHT_KEY, "Default light", false, DefaultThemes.LIGHT))
        registry.enabled().forEach { p ->
            p.manifest.themes.forEach { t ->
                add(ResolvedTheme("${p.id}:${t.id}", t.name, t.dark, (if (t.dark) DefaultThemes.DARK else DefaultThemes.LIGHT) + t.tokens))
            }
        }
    }

    /** The chosen theme, falling back to default dark if its plugin was turned off or removed. */
    fun currentTheme(): ResolvedTheme {
        val all = themes()
        return all.firstOrNull { it.key == store.getString("theme") } ?: all.first()
    }

    fun environments(): List<ResolvedEnvironment> = registry.enabled().flatMap { p ->
        p.manifest.environments.map { ResolvedEnvironment("${p.id}:${it.id}", p.id, it) }
    }

    fun currentEnvironment(): ResolvedEnvironment? = store.getString("environment")?.let { k -> environments().firstOrNull { it.key == k } }

    // ---- catalog ----

    fun indexUrl() = store.getString("indexUrl") ?: CommunityIndex.DEFAULT_URL

    /** Returns the index and, if the network failed, why (the cached copy is used then). */
    fun catalog(refresh: Boolean): Triple<CommunityIndex?, Long, String?> {
        val cached = JsonFiles.read(store.catalogFile)
        val cachedAt = cached?.optLong("fetchedAt") ?: 0L
        if (!refresh && cached != null && clock() - cachedAt < CATALOG_MAX_AGE_MS) {
            return Triple(runCatching { CommunityIndex.parse(cached.getString("body")) }.getOrNull(), cachedAt, null)
        }
        return try {
            val body = fetcher.get(indexUrl(), 2L * 1024 * 1024).toString(Charsets.UTF_8)
            val index = CommunityIndex.parse(body)
            val now = clock()
            JsonFiles.write(store.catalogFile, JSONObject().put("fetchedAt", now).put("body", body))
            Triple(index, now, null)
        } catch (e: Exception) {
            val old = cached?.let { runCatching { CommunityIndex.parse(it.getString("body")) }.getOrNull() }
            if (old == null) throw BridgeError("offline", "Could not load the community list: ${e.message}")
            Triple(old, cachedAt, e.message ?: "network error")
        }
    }

    private val iconPool = Executors.newFixedThreadPool(4)

    /** Icons are fetched here, not by the browser page, so the page needs no network access. */
    private fun remoteIcons(entries: List<IndexEntry>): Map<String, String> {
        val dir = java.io.File(store.root, "icons").apply { mkdirs() }
        val futures = entries.filter { it.icon != null }.associate { e ->
            e.id to iconPool.submit<String?> {
                val f = java.io.File(dir, "${e.id}-${e.version}")
                val bytes = if (f.isFile) f.readBytes() else runCatching { fetcher.get(e.icon!!, ICON_MAX_BYTES) }.getOrNull()?.also { f.writeBytes(it) }
                bytes?.let { dataUrl(e.icon!!, it) }
            }
        }
        return futures.mapNotNull { (id, fut) -> runCatching { fut.get(8, TimeUnit.SECONDS) }.getOrNull()?.let { id to it } }.toMap()
    }

    fun dataUrl(path: String, bytes: ByteArray): String? {
        val mime = when {
            path.endsWith(".svg") -> "image/svg+xml"
            path.endsWith(".png") -> "image/png"
            path.endsWith(".webp") -> "image/webp"
            path.endsWith(".jpg") || path.endsWith(".jpeg") -> "image/jpeg"
            else -> return null
        }
        if (bytes.size > ICON_MAX_BYTES) return null
        return "data:$mime;base64," + Base64.getEncoder().encodeToString(bytes)
    }

    private fun localIcon(p: LoadedPlugin): String? {
        val path = p.manifest.icon ?: return null
        val bytes = p.source.open(path)?.use { it.readBytes() } ?: return null
        return dataUrl(path, bytes)
    }

    // ---- bridge ----

    fun handle(method: String, p: JSONObject, done: (Any?) -> Unit, fail: (BridgeError) -> Unit) {
        fun id() = (p.opt("id") as? String)?.takeIf { registry.get(it) != null } ?: throw BridgeError("not_found", "No such plugin")
        when (method) {
            "plugins.installed" -> done(JSONObject().put("plugins", installedJson()))

            "plugins.catalog" -> {
                val (index, at, error) = catalog(p.optBoolean("refresh"))
                val entries = index?.entries ?: emptyList()
                val icons = remoteIcons(entries)
                val arr = JSONArray()
                entries.forEach { e ->
                    val installed = registry.get(e.id)
                    arr.put(
                        JSONObject().put("id", e.id).put("name", e.name).put("version", e.version.toString())
                            .put("description", e.description).put("author", e.author).put("kinds", JsonFiles.array(e.kinds))
                            .put("permissions", JsonFiles.array(e.permissions)).put("tags", JsonFiles.array(e.tags))
                            .putOpt("source", e.source).putOpt("homepage", e.homepage).putOpt("iconDataUrl", icons[e.id])
                            .putOpt("minHostVersion", e.minHostVersion?.toString())
                            .put("compatible", registry.compatible(e.minHostVersion))
                            .putOpt("installedVersion", installed?.manifest?.version?.toString())
                            .put("updateAvailable", installed != null && !installed.builtin && e.version > installed.manifest.version),
                    )
                }
                done(JSONObject().put("plugins", arr).put("fetchedAt", at).putOpt("error", error))
            }

            "plugins.prepare" -> {
                val devMode = store.getBool("developerMode", false)
                val source = when {
                    p.has("catalogId") -> {
                        val (index, _, _) = catalog(false)
                        val entry = index?.find(p.getString("catalogId")) ?: throw BridgeError("not_found", "Not in the community list")
                        PluginInstaller.Source.Catalog(entry)
                    }
                    p.has("url") -> PluginInstaller.Source.Url(p.getString("url"))
                    else -> throw BridgeError("bad_request", "catalogId or url is required")
                }
                val prep = installer.prepare(source, devMode)
                val m = prep.manifest
                done(
                    JSONObject().put("token", prep.token)
                        .put("plugin", JSONObject().put("id", m.id).put("name", m.name).put("version", m.version.toString())
                            .put("author", m.author).put("description", m.description)
                            .putOpt("iconDataUrl", m.icon?.let { path -> DirectorySource(prep.root).open(path)?.use { dataUrl(path, it.readBytes()) } }))
                        .put("permissions", JsonFiles.array(m.permissions))
                        .put("optionalPermissions", JsonFiles.array(m.optionalPermissions))
                        .put("newPermissions", JsonFiles.array(prep.newPermissions))
                        .putOpt("installedVersion", prep.installedVersion?.toString())
                        .put("warnings", JsonFiles.array(prep.warnings)),
                )
            }

            "plugins.commit" -> {
                val accept = JsonFiles.stringList(p.optJSONArray("accept"))
                val token = p.optString("token")
                val m = installer.commit(token, accept)
                // An update replaces the files under open views, so reload them.
                actions.closeViewsOf(m.id)
                actions.pluginsChanged()
                actions.appearanceChanged()
                done(JSONObject().put("id", m.id))
            }
            "plugins.discard" -> { installer.discard(p.optString("token")); done(null) }

            "plugins.uninstall" -> {
                val raw = p.optString("id")
                if (registry.get(raw) == null && registry.problems.containsKey(raw)) {
                    // A broken download: just remove its folder.
                    store.pluginDir(raw).deleteRecursively(); registry.remove(raw); store.remove(raw)
                    actions.pluginsChanged(); done(null); return
                }
                val id = id()
                actions.closeViewsOf(id)
                actions.clearData(id)
                installer.uninstall(id)
                actions.pluginsChanged(); actions.appearanceChanged()
                done(null)
            }
            "plugins.setEnabled" -> {
                val id = id()
                if (registry.isPrivileged(id)) throw BridgeError("not_allowed", "The plugin browser cannot be turned off")
                val enabled = p.optBoolean("enabled", true)
                if (!enabled) actions.closeViewsOf(id)
                registry.setEnabled(id, enabled)
                actions.pluginsChanged(); actions.appearanceChanged()
                done(null)
            }
            "plugins.setPermission" -> {
                val id = id()
                val perm = p.optString("permission")
                val m = registry.get(id)!!.manifest
                if (perm !in m.permissions && perm !in m.optionalPermissions) throw BridgeError("bad_request", "$id does not declare $perm")
                registry.setGranted(id, perm, p.optBoolean("granted"))
                // Network rules are baked into open pages (CSP), so reopen them.
                if (perm.startsWith(PluginPermission.NETWORK_PREFIX)) actions.closeViewsOf(id)
                actions.pluginsChanged()
                done(null)
            }
            "plugins.clearData" -> { val id = id(); actions.closeViewsOf(id); actions.clearData(id); done(null) }
            "plugins.addWidget" -> done(JSONObject().put("viewId", actions.addWidget(id(), p.optString("widget"))))
            "plugins.openPanel" -> done(JSONObject().put("viewId", actions.openPanel(id(), p.optString("panel"))))

            "plugins.appearance" -> {
                val themes = JSONArray()
                themes().forEach { t -> themes.put(t.toJson().put("key", t.key).put("name", t.name)) }
                val envs = JSONArray()
                environments().forEach { e -> envs.put(JSONObject().put("key", e.key).put("name", e.contribution.name).putOpt("tint", e.contribution.tint)) }
                done(JSONObject().put("themes", themes).put("theme", currentTheme().key).put("environments", envs).putOpt("environment", currentEnvironment()?.key))
            }
            "plugins.setTheme" -> {
                val key = p.optString("key")
                if (themes().none { it.key == key }) throw BridgeError("not_found", "No such theme")
                store.setString("theme", key)
                actions.appearanceChanged()
                done(null)
            }
            "plugins.setEnvironment" -> {
                val key = p.opt("key") as? String
                if (key != null && environments().none { it.key == key }) throw BridgeError("not_found", "No such room mood")
                store.setString("environment", key)
                actions.appearanceChanged()
                done(null)
            }

            "plugins.settings" -> done(
                JSONObject().put("developerMode", store.getBool("developerMode", false))
                    .put("hostVersion", registry.hostVersion.toString()).put("indexUrl", indexUrl()),
            )
            "plugins.setSettings" -> {
                if (p.has("developerMode")) store.setBool("developerMode", p.optBoolean("developerMode"))
                actions.pluginsChanged()
                done(null)
            }

            else -> fail(BridgeError("unknown_method", "No method $method"))
        }
    }

    private fun installedJson(): JSONArray {
        val arr = JSONArray()
        registry.all().sortedWith(compareBy({ !it.builtin }, { it.manifest.name.lowercase() })).forEach { pl ->
            val m = pl.manifest
            fun views(list: List<ViewContribution>) = JSONArray().also { a -> list.forEach { a.put(JSONObject().put("id", it.id).put("name", it.name)) } }
            arr.put(
                JSONObject().put("id", m.id).put("name", m.name).put("version", m.version.toString()).put("description", m.description)
                    .put("author", m.author).put("builtin", pl.builtin).put("enabled", registry.isEnabled(m.id))
                    .putOpt("iconDataUrl", localIcon(pl))
                    .put("granted", JsonFiles.array(registry.granted(m.id).sorted()))
                    .put("required", JsonFiles.array(m.permissions)).put("optional", JsonFiles.array(m.optionalPermissions))
                    .put("widgets", views(m.widgets)).put("panels", views(m.panels.filter { !registry.isPrivileged(m.id) }))
                    .put("themes", m.themes.size).put("environments", m.environments.size).put("palmActions", m.palmActions.size),
            )
        }
        registry.problems.forEach { (id, problem) ->
            arr.put(JSONObject().put("id", id).put("name", id).put("version", "?").put("author", "").put("builtin", false).put("enabled", false)
                .put("problem", problem).put("granted", JSONArray()).put("required", JSONArray()).put("optional", JSONArray()))
        }
        return arr
    }
}
