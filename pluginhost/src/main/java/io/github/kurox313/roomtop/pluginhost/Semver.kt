// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.kurox313.roomtop.pluginhost

/** MAJOR.MINOR.PATCH with an optional -prerelease, compared like plugins/tools/lib/manifest.mjs. */
data class Semver(val major: Int, val minor: Int, val patch: Int, val pre: String?) : Comparable<Semver> {
    override fun compareTo(other: Semver): Int {
        compareValues(major, other.major).let { if (it != 0) return it }
        compareValues(minor, other.minor).let { if (it != 0) return it }
        compareValues(patch, other.patch).let { if (it != 0) return it }
        return when {
            pre == null && other.pre == null -> 0
            pre != null && other.pre == null -> -1
            pre == null -> 1
            else -> pre.compareTo(other.pre!!).coerceIn(-1, 1)
        }
    }

    override fun toString() = "$major.$minor.$patch" + (pre?.let { "-$it" } ?: "")

    companion object {
        private val RE = Regex("""^(0|[1-9]\d*)\.(0|[1-9]\d*)\.(0|[1-9]\d*)(?:-([0-9A-Za-z.-]+))?$""")

        fun parse(text: String): Semver? {
            val m = RE.matchEntire(text) ?: return null
            val (a, b, c) = listOf(1, 2, 3).map { m.groupValues[it].toIntOrNull() ?: return null }
            return Semver(a, b, c, m.groups[4]?.value)
        }
    }
}
