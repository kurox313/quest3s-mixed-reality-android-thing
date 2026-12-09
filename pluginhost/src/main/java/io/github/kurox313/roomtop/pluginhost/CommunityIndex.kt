// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.kurox313.roomtop.pluginhost

import org.json.JSONArray
import org.json.JSONObject

/** One plugin in community/index.json. Rules match plugins/tools/lib/index.mjs. */
data class IndexEntry(
    val id: String,
    val name: String,
    val version: Semver,
    val description: String,
    val author: String,
    val icon: String?,
    val download: String,
    val sha256: String,
    val size: Long,
    val permissions: List<String>,
    val kinds: List<String>,
    val minHostVersion: Semver?,
    val homepage: String?,
    val source: String?,
    val tags: List<String>,
    val screenshots: List<String>,
    val license: String?,
)

data class CommunityIndex(val entries: List<IndexEntry>, val skipped: List<String>) {
    fun find(id: String) = entries.firstOrNull { it.id == id }

    companion object {
        const val INDEX_VERSION = 1
        /** Where the launcher reads the list. Changing it is a settings option for forks. */
        const val DEFAULT_URL = "https://raw.githubusercontent.com/kurox313/quest3s-mixed-reality-android-thing/main/community/index.json"
        private val HTTPS = Regex("""^https://\S+$""")
        private val SHA = Regex("^[0-9a-f]{64}$")
        private val KINDS = setOf("widgets", "panels", "themes", "environments", "palmActions")

        /** Bad entries are skipped (and named in [skipped]) so one mistake cannot hide the whole list. */
        fun parse(json: String): CommunityIndex {
            val root = JSONObject(json)
            require(root.optInt("indexVersion") == INDEX_VERSION) { "unsupported index version ${root.opt("indexVersion")}" }
            val arr = root.optJSONArray("plugins") ?: JSONArray()
            val out = mutableListOf<IndexEntry>()
            val skipped = mutableListOf<String>()
            val seen = mutableSetOf<String>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i)
                val entry = o?.let(::entry)
                if (entry == null || !seen.add(entry.id)) skipped += (o?.optString("id")?.takeIf { it.isNotEmpty() } ?: "#$i") else out += entry
            }
            return CommunityIndex(out, skipped)
        }

        private fun strings(o: JSONObject, key: String): List<String>? {
            if (!o.has(key)) return emptyList()
            val a = o.optJSONArray(key) ?: return null
            return (0 until a.length()).map { a.opt(it) as? String ?: return null }
        }

        private fun https(o: JSONObject, key: String): String? = (o.opt(key) as? String)?.takeIf { HTTPS.matches(it) }

        private fun entry(o: JSONObject): IndexEntry? {
            val id = (o.opt("id") as? String)?.takeIf { ManifestParser.ID_RE.matches(it) && it.length <= 63 && !it.startsWith(ManifestParser.RESERVED_PREFIX) } ?: return null
            val name = (o.opt("name") as? String)?.takeIf { it.isNotBlank() && it.length <= 40 } ?: return null
            val version = (o.opt("version") as? String)?.let(Semver::parse) ?: return null
            val author = (o.opt("author") as? String)?.takeIf { it.isNotBlank() } ?: return null
            val download = https(o, "download") ?: return null
            val sha = (o.opt("sha256") as? String)?.takeIf { SHA.matches(it) } ?: return null
            val size = (o.opt("size") as? Number)?.toLong()?.takeIf { it in 1..PackageExtractor.MAX_DOWNLOAD_BYTES } ?: return null
            val perms = strings(o, "permissions")?.takeIf { l -> l.all(PluginPermission::isValid) } ?: return null
            val kinds = strings(o, "kinds")?.takeIf { l -> l.isNotEmpty() && l.all { it in KINDS } } ?: return null
            val minHost = if (o.has("minHostVersion")) (o.opt("minHostVersion") as? String)?.let(Semver::parse) ?: return null else null
            return IndexEntry(
                id, name, version, (o.opt("description") as? String)?.take(300) ?: "", author, https(o, "icon"), download, sha, size,
                perms, kinds, minHost, https(o, "homepage"), https(o, "source"),
                strings(o, "tags")?.take(5) ?: emptyList(), strings(o, "screenshots")?.filter { HTTPS.matches(it) }?.take(4) ?: emptyList(),
                o.opt("license") as? String,
            )
        }
    }
}
