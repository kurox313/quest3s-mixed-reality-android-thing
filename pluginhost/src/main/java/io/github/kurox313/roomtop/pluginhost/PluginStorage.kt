// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.kurox313.roomtop.pluginhost

import org.json.JSONObject
import java.io.File

/** One plugin's key/value storage: a JSON file, at most [QUOTA_BYTES], shared by all its views. */
class PluginStorage(private val file: File) {
    companion object {
        const val QUOTA_BYTES = 1024 * 1024
        const val MAX_KEY = 200
    }

    private var data: JSONObject = JsonFiles.read(file) ?: JSONObject()

    @Synchronized fun get(key: String): Pair<Boolean, Any?> = if (data.has(key)) true to data.opt(key) else false to null

    @Synchronized fun set(key: String, value: Any?) {
        checkKey(key)
        val previous = data.opt(key)
        data.put(key, value ?: JSONObject.NULL)
        val text = data.toString()
        if (text.length > QUOTA_BYTES) {
            if (previous == null) data.remove(key) else data.put(key, previous)
            throw BridgeError("quota_exceeded", "Plugin storage is limited to 1 MB")
        }
        JsonFiles.writeText(file, text)
    }

    @Synchronized fun remove(key: String) { if (data.remove(key) != null) JsonFiles.write(file, data) }
    @Synchronized fun keys(): List<String> = data.keys().asSequence().toList()
    @Synchronized fun clear() { data = JSONObject(); file.delete() }

    private fun checkKey(key: String) {
        if (key.isEmpty() || key.length > MAX_KEY) throw BridgeError("bad_request", "storage keys are strings of 1 to $MAX_KEY characters")
    }
}
