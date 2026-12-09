// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.kurox313.roomtop.pluginhost

import java.io.File
import java.io.InputStream

/** Where a plugin's files come from: app assets for built-ins, a folder for installed ones. */
interface PluginSource {
    fun open(path: String): InputStream?
    fun exists(path: String): Boolean
}

class DirectorySource(private val dir: File) : PluginSource {
    private val root = dir.canonicalFile

    private fun file(path: String): File? {
        if (!ManifestParser.isSafePath(path)) return null
        val f = File(root, path).canonicalFile
        return f.takeIf { it.path.startsWith(root.path + File.separator) && it.isFile }
    }

    override fun open(path: String): InputStream? = file(path)?.inputStream()
    override fun exists(path: String) = file(path) != null
}

class LoadedPlugin(val manifest: PluginManifest, val source: PluginSource, val builtin: Boolean) {
    val id get() = manifest.id
}

/** Plugins the launcher knows about right now, with their permission state. */
class PluginRegistry(private val store: PluginStore, val hostVersion: Semver) {
    private val plugins = linkedMapOf<String, LoadedPlugin>()
    /** Plugins that failed to load, with the reason, so the browser can show it. */
    val problems = linkedMapOf<String, String>()

    /** Ids of built-ins allowed to use plugins.* (the plugin browser). Never a downloaded plugin. */
    val privilegedIds = setOf("launcher.plugins")

    @Synchronized fun all(): List<LoadedPlugin> = plugins.values.toList()
    @Synchronized fun get(id: String): LoadedPlugin? = plugins[id]
    @Synchronized fun enabled(): List<LoadedPlugin> = plugins.values.filter { isEnabled(it.id) }

    fun isEnabled(id: String) = store.record(id)?.enabled ?: true
    fun isPrivileged(id: String) = id in privilegedIds && get(id)?.builtin == true

    fun readManifest(source: PluginSource, builtin: Boolean): ManifestParser.Result {
        val text = source.open("manifest.json")?.use { it.readBytes().toString(Charsets.UTF_8) }
            ?: return ManifestParser.Result.Invalid(listOf("no manifest.json"))
        return ManifestParser.parse(text, source::exists, allowReserved = builtin)
    }

    @Synchronized fun addBuiltin(source: PluginSource, label: String) {
        when (val r = readManifest(source, builtin = true)) {
            is ManifestParser.Result.Ok -> {
                val m = r.manifest
                plugins[m.id] = LoadedPlugin(m, source, builtin = true)
                // Built-ins ship with the app, so their declared permissions start granted.
                val rec = store.record(m.id)
                if (rec == null) store.put(m.id, PluginStore.Record(true, m.permissions.toSet(), emptySet(), "builtin"))
                else store.put(m.id, rec.copy(granted = rec.granted + (m.permissions.toSet() - rec.denied)))
            }
            is ManifestParser.Result.Invalid -> problems[label] = r.errors.joinToString("; ")
        }
    }

    /** Loads every folder under installed/. Broken plugins are listed in [problems], never crash the launcher. */
    @Synchronized fun loadInstalled() {
        store.installedDir.listFiles()?.filter { it.isDirectory }?.forEach { dir ->
            val src = DirectorySource(dir)
            when (val r = readManifest(src, builtin = false)) {
                is ManifestParser.Result.Ok -> {
                    val m = r.manifest
                    if (m.id != dir.name) problems[dir.name] = "folder name does not match plugin id"
                    else if (plugins[m.id]?.builtin == true) problems[dir.name] = "uses a built-in plugin's id"
                    else plugins[m.id] = LoadedPlugin(m, src, builtin = false)
                }
                is ManifestParser.Result.Invalid -> problems[dir.name] = r.errors.joinToString("; ")
            }
        }
    }

    @Synchronized fun put(p: LoadedPlugin) { plugins[p.id] = p; problems.remove(p.id) }
    @Synchronized fun remove(id: String) { plugins.remove(id); problems.remove(id) }

    /** Permissions in force: what the user granted, limited to what the manifest declares. */
    fun granted(id: String): Set<String> {
        val m = get(id)?.manifest ?: return emptySet()
        val rec = store.record(id) ?: return emptySet()
        return rec.granted.intersect((m.permissions + m.optionalPermissions).toSet())
    }

    fun setGranted(id: String, permission: String, granted: Boolean) {
        val rec = store.record(id) ?: PluginStore.Record(true, emptySet(), emptySet(), "unknown")
        store.put(
            id,
            if (granted) rec.copy(granted = rec.granted + permission, denied = rec.denied - permission)
            else rec.copy(granted = rec.granted - permission, denied = rec.denied + permission),
        )
    }

    fun setEnabled(id: String, enabled: Boolean) {
        val rec = store.record(id) ?: PluginStore.Record(true, emptySet(), emptySet(), "unknown")
        store.put(id, rec.copy(enabled = enabled))
    }

    fun compatible(min: Semver?) = min == null || min <= hostVersion
}
