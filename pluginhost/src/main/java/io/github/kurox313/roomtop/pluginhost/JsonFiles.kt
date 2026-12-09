// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.kurox313.roomtop.pluginhost

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File

/** Small helpers for crash-safe JSON files: write to a temp file, then rename over the old one. */
internal object JsonFiles {
    fun read(file: File): JSONObject? = try {
        if (file.isFile) JSONObject(file.readText()) else null
    } catch (e: JSONException) {
        // A corrupt file must not brick the launcher; keep a copy for bug reports and start fresh.
        file.renameTo(File(file.path + ".corrupt"))
        null
    }

    fun write(file: File, json: JSONObject) = writeText(file, json.toString())

    fun writeText(file: File, text: String) {
        file.parentFile?.mkdirs()
        val tmp = File(file.path + ".tmp")
        tmp.writeText(text)
        if (!tmp.renameTo(file)) {
            file.delete()
            if (!tmp.renameTo(file)) throw java.io.IOException("could not save ${file.name}")
        }
    }

    fun stringList(a: JSONArray?): List<String> = if (a == null) emptyList() else (0 until a.length()).mapNotNull { a.opt(it) as? String }
    fun array(items: Collection<String>) = JSONArray().also { a -> items.forEach { a.put(it) } }
}
