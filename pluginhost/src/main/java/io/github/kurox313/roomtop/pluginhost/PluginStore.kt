// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.kurox313.roomtop.pluginhost

import org.json.JSONObject
import java.io.File

/**
 * Everything the launcher remembers about plugins, under one folder:
 *
 *   installed/<id>/     unpacked community plugins
 *   staging/<token>/    downloads waiting for the user's yes
 *   data/<id>.json      each plugin's own storage (PluginStorage)
 *   state.json          on/off, granted permissions, chosen theme and mood, settings
 *   alarms.json         pending plugin alarms
 *   catalog.json        last community list, for offline browsing
 *
 * Saved on every change: "settings not saved" was a top complaint about the app we are replacing.
 */
class PluginStore(val root: File) {
    data class Record(val enabled: Boolean, val granted: Set<String>, val denied: Set<String>, val source: String)

    val installedDir = File(root, "installed")
    val stagingDir = File(root, "staging")
    val dataDir = File(root, "data")
    private val stateFile = File(root, "state.json")
    val alarmsFile = File(root, "alarms.json")
    val catalogFile = File(root, "catalog.json")

    private val lock = Any()
    private var state: JSONObject = JsonFiles.read(stateFile) ?: JSONObject()

    init {
        installedDir.mkdirs(); dataDir.mkdirs()
        // Leftover downloads from a crash or a cancelled install.
        stagingDir.deleteRecursively(); stagingDir.mkdirs()
    }

    private fun plugins(): JSONObject = state.optJSONObject("plugins") ?: JSONObject().also { state.put("plugins", it) }
    private fun save() = JsonFiles.write(stateFile, state)

    fun record(id: String): Record? = synchronized(lock) {
        val o = plugins().optJSONObject(id) ?: return null
        Record(
            enabled = o.optBoolean("enabled", true),
            granted = JsonFiles.stringList(o.optJSONArray("granted")).toSet(),
            denied = JsonFiles.stringList(o.optJSONArray("denied")).toSet(),
            source = o.optString("source", "builtin"),
        )
    }

    fun put(id: String, r: Record) = synchronized(lock) {
        plugins().put(
            id,
            JSONObject().put("enabled", r.enabled).put("granted", JsonFiles.array(r.granted.sorted()))
                .put("denied", JsonFiles.array(r.denied.sorted())).put("source", r.source),
        )
        save()
    }

    fun remove(id: String) = synchronized(lock) { plugins().remove(id); save() }

    fun knownIds(): Set<String> = synchronized(lock) { plugins().keys().asSequence().toSet() }

    fun getString(key: String): String? = synchronized(lock) { state.opt(key) as? String }
    fun setString(key: String, value: String?) = synchronized(lock) { if (value == null) state.remove(key) else state.put(key, value); save() }
    fun getBool(key: String, default: Boolean) = synchronized(lock) { state.optBoolean(key, default) }
    fun setBool(key: String, value: Boolean) = synchronized(lock) { state.put(key, value); save() }

    fun pluginDir(id: String) = File(installedDir, id)
    fun dataFile(id: String) = File(dataDir, "$id.json")
}
