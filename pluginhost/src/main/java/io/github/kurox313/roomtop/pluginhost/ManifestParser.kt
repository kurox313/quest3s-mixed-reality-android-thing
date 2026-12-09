// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.kurox313.roomtop.pluginhost

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * Parses and validates manifest.json. The rules match plugins/tools/lib/manifest.mjs
 * one for one, so a plugin that passes `spk validate` installs here.
 */
object ManifestParser {
    const val MANIFEST_VERSION = 1
    const val RESERVED_PREFIX = "launcher."
    val ID_RE = Regex("""^[a-z][a-z0-9]*(\.[a-z][a-z0-9]*)+$""")
    private val CONTRIB_ID_RE = Regex("""^[a-z][a-z0-9-]{0,31}$""")
    private val COLOR_RE = Regex("""^(#[0-9a-fA-F]{3}|#[0-9a-fA-F]{6}|#[0-9a-fA-F]{8}|rgba?\([0-9., %]+\))$""")
    val TOKEN_RULES: Map<String, Regex> = mapOf(
        "background" to COLOR_RE, "surface" to COLOR_RE, "surfaceStrong" to COLOR_RE, "text" to COLOR_RE,
        "textMuted" to COLOR_RE, "accent" to COLOR_RE, "accentText" to COLOR_RE, "danger" to COLOR_RE,
        "radius" to Regex("""^[0-9]{1,3}px$"""), "font" to Regex("""^[A-Za-z0-9 ,'"-]{1,100}$"""),
    )
    private val TOP_KEYS = setOf(
        "\$schema", "manifestVersion", "id", "name", "version", "description", "author", "license", "homepage", "icon",
        "minHostVersion", "permissions", "optionalPermissions", "background", "contributes",
    )
    private val VIEW_KEYS = setOf("id", "name", "description", "entry", "size", "minSize", "maxSize", "resizable", "placement", "transparent")
    private val KINDS = listOf("widgets", "panels", "themes", "environments", "palmActions")
    private val IMAGE = Regex("""\.(png|svg|webp)$""")
    private val HTML = Regex("""\.html?$""")

    sealed class Result {
        data class Ok(val manifest: PluginManifest) : Result()
        data class Invalid(val errors: List<String>) : Result()
    }

    fun isSafePath(p: String): Boolean =
        p.isNotEmpty() && p.length <= 200 && !p.startsWith("/") && !p.contains('\\') &&
            p.split('/').none { it.isEmpty() || it == "." || it == ".." } && p.matches(Regex("""^[A-Za-z0-9._/-]+$"""))

    /**
     * @param fileExists checks that referenced files are in the package; null skips the check.
     * @param allowReserved true only for the launcher's own bundled plugins.
     */
    fun parse(json: String, fileExists: ((String) -> Boolean)? = null, allowReserved: Boolean = false): Result {
        val root = try {
            JSONObject(json)
        } catch (e: JSONException) {
            return Result.Invalid(listOf("manifest.json is not valid JSON: ${e.message}"))
        }
        return Parser(root, fileExists, allowReserved).run()
    }

    private class Parser(val m: JSONObject, val fileExists: ((String) -> Boolean)?, val allowReserved: Boolean) {
        val errors = mutableListOf<String>()
        fun err(msg: String) { errors += msg }

        fun str(obj: JSONObject, key: String, max: Int, field: String, required: Boolean = false): String? {
            if (!obj.has(key) || obj.isNull(key)) { if (required) err("$field is required"); return null }
            val v = obj.get(key)
            if (v !is String || v.isBlank()) { err("$field must be a non-empty string"); return null }
            if (v.length > max) { err("$field must be at most $max characters"); return null }
            return v
        }

        fun path(obj: JSONObject, key: String, field: String, re: Regex?, what: String): String? {
            if (!obj.has(key)) return null
            val v = obj.opt(key) as? String
            if (v == null || !isSafePath(v)) { err("$field must be a relative path inside the plugin folder"); return null }
            if (re != null && !re.containsMatchIn(v)) { err("$field must be $what"); return null }
            if (fileExists != null && !fileExists.invoke(v)) { err("$field points to \"$v\", which is not in the plugin folder"); return null }
            return v
        }

        fun bool(obj: JSONObject, key: String, field: String, default: Boolean): Boolean {
            if (!obj.has(key)) return default
            return obj.opt(key) as? Boolean ?: default.also { err("$field must be true or false") }
        }

        fun permList(key: String): List<String> {
            if (!m.has(key)) return emptyList()
            val arr = m.opt(key) as? JSONArray ?: return emptyList<String>().also { err("$key must be an array") }
            val out = mutableListOf<String>()
            for (i in 0 until arr.length()) {
                val p = arr.opt(i) as? String
                when {
                    p == null || !PluginPermission.isValid(p) -> err("$key: unknown permission ${arr.opt(i)}")
                    p in out -> err("$key: $p is listed twice")
                    else -> out += p
                }
            }
            return out
        }

        fun size(obj: JSONObject, key: String, field: String, required: Boolean): Size? {
            if (!obj.has(key)) { if (required) err("$field is required"); return null }
            val s = obj.opt(key) as? JSONObject
            val w = (s?.opt("width") as? Number)?.toDouble()
            val h = (s?.opt("height") as? Number)?.toDouble()
            if (s == null || w == null || h == null) { err("$field must be { \"width\": meters, \"height\": meters }"); return null }
            if (w !in 0.1..3.0) err("$field.width must be between 0.1 and 3 meters")
            if (h !in 0.1..3.0) err("$field.height must be between 0.1 and 3 meters")
            if (s.keys().asSequence().any { it != "width" && it != "height" }) err("$field has unknown fields")
            return Size(w.toFloat(), h.toFloat())
        }

        fun unknownKeys(obj: JSONObject, allowed: Set<String>, at: String) {
            obj.keys().forEach { if (it !in allowed) err("$at: unknown field \"$it\"") }
        }

        fun run(): Result {
            m.keys().forEach { if (it !in TOP_KEYS) err("unknown field \"$it\"") }
            if (m.opt("manifestVersion") != MANIFEST_VERSION) err("manifestVersion must be $MANIFEST_VERSION")

            val id = m.opt("id") as? String
            if (id == null || !ID_RE.matches(id) || id.length > 63) {
                err("id must look like io.github.yourname.myplugin: lowercase letters and digits, at least two parts separated by dots, at most 63 characters")
            } else if (id.startsWith(RESERVED_PREFIX) && !allowReserved) {
                err("ids starting with \"$RESERVED_PREFIX\" are reserved for the launcher")
            }
            val name = str(m, "name", 40, "name", required = true)
            val version = (m.opt("version") as? String)?.let(Semver::parse)
            if (version == null) err("version must be MAJOR.MINOR.PATCH, for example 1.0.0")
            val description = str(m, "description", 300, "description") ?: ""

            var author = "unknown"
            var authorUrl: String? = null
            when (val a = m.opt("author")) {
                null -> {}
                is String -> author = str(m, "author", 80, "author") ?: author
                is JSONObject -> {
                    author = str(a, "name", 80, "author.name", required = true) ?: author
                    authorUrl = a.opt("url") as? String
                    if (a.has("url") && authorUrl?.startsWith("https://") != true) err("author.url must start with https://")
                }
                else -> err("author must be a string or { \"name\", \"url\" }")
            }
            val license = str(m, "license", 60, "license")
            val homepage = m.opt("homepage") as? String
            if (m.has("homepage") && homepage?.startsWith("https://") != true) err("homepage must start with https://")
            val icon = path(m, "icon", "icon", IMAGE, "a .png, .svg or .webp file")
            var minHost: Semver? = null
            if (m.has("minHostVersion")) {
                minHost = (m.opt("minHostVersion") as? String)?.let(Semver::parse)
                if (minHost == null) err("minHostVersion must be MAJOR.MINOR.PATCH")
            }
            val required = permList("permissions")
            val optional = permList("optionalPermissions")
            required.intersect(optional.toSet()).forEach { err("$it is in both permissions and optionalPermissions") }
            val background = path(m, "background", "background", HTML, "an .html file")

            val widgets = mutableListOf<ViewContribution>()
            val panels = mutableListOf<ViewContribution>()
            val themes = mutableListOf<ThemeContribution>()
            val envs = mutableListOf<EnvironmentContribution>()
            val actions = mutableListOf<PalmActionContribution>()
            val c = m.opt("contributes") as? JSONObject
            if (c == null) {
                err("contributes must be an object with at least one of: ${KINDS.joinToString()}")
            } else {
                c.keys().forEach { if (it !in KINDS) err("contributes: unknown kind \"$it\"") }
                for (kind in KINDS) {
                    if (!c.has(kind)) continue
                    val arr = c.opt(kind) as? JSONArray
                    if (arr == null) { err("contributes.$kind must be an array"); continue }
                    val seen = mutableSetOf<String>()
                    for (i in 0 until arr.length()) {
                        val at = "contributes.$kind[$i]"
                        val item = arr.opt(i) as? JSONObject
                        if (item == null) { err("$at must be an object"); continue }
                        val cid = item.opt("id") as? String
                        if (cid == null || !CONTRIB_ID_RE.matches(cid)) { err("$at.id must be lowercase letters, digits or dashes, starting with a letter, max 32"); continue }
                        if (!seen.add(cid)) { err("$at.id \"$cid\" is used twice"); continue }
                        when (kind) {
                            "widgets" -> view(item, cid, at)?.let { widgets += it }
                            "panels" -> view(item, cid, at)?.let { panels += it }
                            "themes" -> theme(item, cid, at)?.let { themes += it }
                            "environments" -> environment(item, cid, at)?.let { envs += it }
                            else -> palmAction(item, cid, at, background != null || m.has("background"))?.let { actions += it }
                        }
                    }
                }
                if (widgets.size + panels.size + themes.size + envs.size + actions.size == 0 && errors.isEmpty()) {
                    err("contributes must contain at least one widget, panel, theme, environment or palm action")
                }
                actions.forEachIndexed { i, a ->
                    if (a.opens != null && panels.none { it.id == a.opens }) {
                        err("contributes.palmActions[$i].opens refers to panel \"${a.opens}\", which is not in contributes.panels")
                    }
                }
            }

            if (errors.isNotEmpty()) return Result.Invalid(errors.toList())
            return Result.Ok(
                PluginManifest(
                    id = id!!, name = name!!, version = version!!, description = description, author = author,
                    authorUrl = authorUrl, license = license, homepage = homepage, icon = icon, minHostVersion = minHost,
                    permissions = required, optionalPermissions = optional, background = background,
                    widgets = widgets, panels = panels, themes = themes, environments = envs, palmActions = actions,
                ),
            )
        }

        fun view(o: JSONObject, id: String, at: String): ViewContribution? {
            unknownKeys(o, VIEW_KEYS, at)
            val before = errors.size
            val name = str(o, "name", 40, "$at.name", required = true)
            val description = str(o, "description", 200, "$at.description")
            if (!o.has("entry")) err("$at.entry is required")
            val entry = path(o, "entry", "$at.entry", HTML, "an .html file")
            val size = size(o, "size", "$at.size", true)
            val min = size(o, "minSize", "$at.minSize", false)
            val max = size(o, "maxSize", "$at.maxSize", false)
            if (size != null && min != null && (min.width > size.width || min.height > size.height)) err("$at.minSize is bigger than size")
            if (size != null && max != null && (max.width < size.width || max.height < size.height)) err("$at.maxSize is smaller than size")
            val resizable = bool(o, "resizable", "$at.resizable", true)
            val transparent = bool(o, "transparent", "$at.transparent", false)
            val placement = if (!o.has("placement")) Placement.FLOAT else
                Placement.entries.firstOrNull { it.wire == o.opt("placement") } ?: Placement.FLOAT.also { err("$at.placement must be float, wall or table") }
            if (errors.size != before) return null
            return ViewContribution(id, name!!, description, entry!!, size!!, min, max, resizable, placement, transparent)
        }

        fun theme(o: JSONObject, id: String, at: String): ThemeContribution? {
            unknownKeys(o, setOf("id", "name", "mode", "tokens"), at)
            val before = errors.size
            val name = str(o, "name", 40, "$at.name", required = true)
            val mode = o.opt("mode")
            if (o.has("mode") && mode != "dark" && mode != "light") err("$at.mode must be dark or light")
            val t = o.opt("tokens") as? JSONObject
            val tokens = mutableMapOf<String, String>()
            if (t == null || t.length() == 0) {
                err("$at.tokens must be an object with at least one token")
            } else {
                t.keys().forEach { k ->
                    val rule = TOKEN_RULES[k]
                    val v = t.opt(k) as? String
                    when {
                        rule == null -> err("$at.tokens: unknown token \"$k\"")
                        v == null || !rule.matches(v) -> err("$at.tokens.$k has an invalid value")
                        else -> tokens[k] = v
                    }
                }
            }
            if (errors.size != before) return null
            return ThemeContribution(id, name!!, mode != "light", tokens)
        }

        fun environment(o: JSONObject, id: String, at: String): EnvironmentContribution? {
            unknownKeys(o, setOf("id", "name", "skybox", "model", "ambientSound", "tint", "passthrough"), at)
            val before = errors.size
            val name = str(o, "name", 40, "$at.name", required = true)
            val skybox = path(o, "skybox", "$at.skybox", Regex("""\.(jpg|jpeg|png|webp)$"""), "a .jpg, .png or .webp image")
            val model = path(o, "model", "$at.model", Regex("""\.glb$"""), "a .glb model")
            val sound = path(o, "ambientSound", "$at.ambientSound", Regex("""\.(ogg|mp3)$"""), "an .ogg or .mp3 file")
            val tint = o.opt("tint") as? String
            if (o.has("tint") && (tint == null || !Regex("^#[0-9a-fA-F]{8}$").matches(tint))) err("$at.tint must be #RRGGBBAA")
            var passthrough = 1f
            if (o.has("passthrough")) {
                val p = (o.opt("passthrough") as? Number)?.toDouble()
                if (p == null || p !in 0.0..1.0) err("$at.passthrough must be a number from 0 to 1") else passthrough = p.toFloat()
            }
            if (!o.has("skybox") && !o.has("model") && !o.has("tint")) err("$at needs at least one of skybox, model or tint")
            if (errors.size != before) return null
            return EnvironmentContribution(id, name!!, skybox, model, sound, tint, passthrough)
        }

        fun palmAction(o: JSONObject, id: String, at: String, hasBackground: Boolean): PalmActionContribution? {
            unknownKeys(o, setOf("id", "label", "icon", "opens", "command"), at)
            val before = errors.size
            val label = str(o, "label", 24, "$at.label", required = true)
            val icon = path(o, "icon", "$at.icon", IMAGE, "a .png, .svg or .webp file")
            val opens = o.opt("opens") as? String
            val command = o.opt("command") as? String
            if (o.has("opens") == o.has("command")) err("$at needs exactly one of \"opens\" (a panel id) or \"command\"")
            if (o.has("command") && (command == null || !CONTRIB_ID_RE.matches(command))) err("$at.command must be lowercase letters, digits or dashes")
            if (o.has("command") && !hasBackground) err("$at uses \"command\", so the plugin needs a \"background\" page to receive it")
            if (errors.size != before) return null
            return PalmActionContribution(id, label!!, icon, opens, command)
        }
    }
}
