// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.kurox313.roomtop.pluginhost

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Pending plugin alarms, saved so they survive a launcher restart. The runtime does the timing. */
class AlarmBook(private val file: File) {
    data class Alarm(val pluginId: String, val id: String, val at: Long, val title: String, val body: String)

    companion object { const val MAX_PER_PLUGIN = 20 }

    private val alarms = mutableListOf<Alarm>()

    init {
        val arr = JsonFiles.read(file)?.optJSONArray("alarms") ?: JSONArray()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            alarms += Alarm(o.optString("pluginId"), o.optString("id"), o.optLong("at"), o.optString("title"), o.optString("body"))
        }
    }

    private fun save() {
        val arr = JSONArray()
        alarms.forEach { arr.put(JSONObject().put("pluginId", it.pluginId).put("id", it.id).put("at", it.at).put("title", it.title).put("body", it.body)) }
        JsonFiles.write(file, JSONObject().put("alarms", arr))
    }

    @Synchronized fun set(a: Alarm) {
        require(a.id.isNotEmpty() && a.id.length <= 100) { "alarm id must be 1 to 100 characters" }
        val replacing = alarms.removeAll { it.pluginId == a.pluginId && it.id == a.id }
        if (!replacing && alarms.count { it.pluginId == a.pluginId } >= MAX_PER_PLUGIN) {
            throw BridgeError("quota_exceeded", "At most $MAX_PER_PLUGIN alarms per plugin")
        }
        alarms += a.copy(title = a.title.take(100), body = a.body.take(300))
        save()
    }

    @Synchronized fun cancel(pluginId: String, id: String) { if (alarms.removeAll { it.pluginId == pluginId && it.id == id }) save() }
    @Synchronized fun cancelAll(pluginId: String) { if (alarms.removeAll { it.pluginId == pluginId }) save() }
    @Synchronized fun list(pluginId: String) = alarms.filter { it.pluginId == pluginId }
    @Synchronized fun all() = alarms.toList()
    @Synchronized fun next(): Alarm? = alarms.minByOrNull { it.at }

    /** Removes and returns alarms due at [now]. */
    @Synchronized fun takeDue(now: Long): List<Alarm> {
        val due = alarms.filter { it.at <= now }
        if (due.isNotEmpty()) { alarms.removeAll(due); save() }
        return due
    }
}
