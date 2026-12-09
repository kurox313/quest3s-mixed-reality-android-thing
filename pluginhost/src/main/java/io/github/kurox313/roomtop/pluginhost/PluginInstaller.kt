// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.kurox313.roomtop.pluginhost

import java.io.File
import java.net.URI
import java.security.MessageDigest
import java.util.UUID

/**
 * Two-step install, so the user always agrees to what is really inside the package:
 *  1. prepare: download, check the hash against the community list, unpack to staging, read the manifest.
 *  2. commit: after the user saw the permissions, move it into place and grant exactly those.
 */
class PluginInstaller(
    private val store: PluginStore,
    private val registry: PluginRegistry,
    private val fetcher: HttpFetcher,
) {
    sealed class Source {
        data class Catalog(val entry: IndexEntry) : Source()
        data class Url(val url: String) : Source()
    }

    class Prepared(
        val token: String,
        val manifest: PluginManifest,
        val root: File,
        val source: String,
        val installedVersion: Semver?,
        val newPermissions: List<String>,
        val warnings: List<String>,
    )

    private val staged = mutableMapOf<String, Prepared>()

    fun prepare(source: Source, developerMode: Boolean): Prepared {
        val url = when (source) {
            is Source.Catalog -> source.entry.download
            is Source.Url -> {
                if (!developerMode) throw BridgeError("permission_denied", "Turn on developer mode to install from a link")
                checkDevUrl(source.url)
                source.url
            }
        }
        val bytes = try {
            fetcher.get(url, PackageExtractor.MAX_DOWNLOAD_BYTES)
        } catch (e: java.io.IOException) {
            throw BridgeError("download_failed", "Download failed: ${e.message}")
        }
        if (source is Source.Catalog) {
            val hash = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
            if (hash != source.entry.sha256) throw BridgeError("bad_package", "The download does not match the community list (hash mismatch). It may have been changed; not installing.")
        }

        val token = UUID.randomUUID().toString()
        val dir = File(store.stagingDir, token)
        try {
            PackageExtractor.extract(bytes.inputStream(), dir)
        } catch (e: java.io.IOException) {
            dir.deleteRecursively()
            throw BridgeError("bad_package", "This package is broken or unsafe: ${e.message}")
        }
        val root = PackageExtractor.findRoot(dir) ?: run {
            dir.deleteRecursively(); throw BridgeError("bad_package", "No manifest.json in the package")
        }
        val m = when (val r = registry.readManifest(DirectorySource(root), builtin = false)) {
            is ManifestParser.Result.Ok -> r.manifest
            is ManifestParser.Result.Invalid -> { dir.deleteRecursively(); throw BridgeError("bad_package", "manifest.json has problems: " + r.errors.take(5).joinToString("; ")) }
        }
        val fail = { msg: String -> dir.deleteRecursively(); throw BridgeError("bad_package", msg) }

        if (source is Source.Catalog) {
            val e = source.entry
            if (m.id != e.id) fail("The package is ${m.id}, but the community list says ${e.id}")
            if (m.version != e.version) fail("The package is version ${m.version}, but the community list says ${e.version}")
            val undeclared = m.permissions.filter { it !in e.permissions }
            if (undeclared.isNotEmpty()) fail("The package asks for permissions the community list does not show: ${undeclared.joinToString()}")
        }
        if (!registry.compatible(m.minHostVersion)) fail("${m.name} needs launcher ${m.minHostVersion} or newer")
        val existing = registry.get(m.id)
        if (existing?.builtin == true) fail("${m.id} is a built-in plugin and cannot be replaced")
        val warnings = mutableListOf<String>()
        if (existing != null && m.version < existing.manifest.version) {
            if (!developerMode) fail("This is older than the installed version ${existing.manifest.version}")
            warnings += "This is older than the installed version ${existing.manifest.version}."
        }
        if (source is Source.Url) warnings += "Installed from a link: not reviewed by the community list."
        val granted = if (existing != null) registry.granted(m.id) else emptySet()
        val prepared = Prepared(
            token, m, root, if (source is Source.Catalog) "catalog" else "url",
            existing?.manifest?.version, m.permissions.filter { it !in granted }, warnings,
        )
        synchronized(staged) { staged[token] = prepared }
        return prepared
    }

    fun commit(token: String, accepted: Collection<String>): PluginManifest {
        val p = synchronized(staged) { staged.remove(token) } ?: throw BridgeError("not_found", "This install expired; start again")
        val m = p.manifest
        val missing = m.permissions.filter { it !in accepted }
        if (missing.isNotEmpty()) {
            discardDir(token)
            throw BridgeError("permission_denied", "Install needs: ${missing.joinToString()}")
        }
        val target = store.pluginDir(m.id)
        val old = File(store.installedDir, ".old-${m.id}")
        old.deleteRecursively()
        if (target.exists() && !target.renameTo(old)) throw BridgeError("internal", "Could not replace the old version")
        if (!p.root.renameTo(target)) {
            old.renameTo(target)
            throw BridgeError("internal", "Could not move the plugin into place")
        }
        old.deleteRecursively()
        discardDir(token)

        val prev = store.record(m.id)
        val declared = (m.permissions + m.optionalPermissions).toSet()
        // Keep optional permissions the user already allowed; drop anything the new version no longer declares.
        val granted = ((prev?.granted ?: emptySet()).intersect(declared)) + m.permissions
        store.put(m.id, PluginStore.Record(enabled = true, granted = granted, denied = emptySet(), source = p.source))
        registry.put(LoadedPlugin(m, DirectorySource(target), builtin = false))
        return m
    }

    fun discard(token: String) {
        synchronized(staged) { staged.remove(token) }
        discardDir(token)
    }

    private fun discardDir(token: String) = File(store.stagingDir, token).deleteRecursively()

    fun uninstall(id: String) {
        val p = registry.get(id) ?: throw BridgeError("not_found", "No plugin $id")
        if (p.builtin) throw BridgeError("not_allowed", "Built-in plugins can be turned off, not removed")
        registry.remove(id)
        store.pluginDir(id).deleteRecursively()
        store.dataFile(id).delete()
        store.remove(id)
    }

    companion object {
        /** Developer installs: https anywhere, plain http only on the local network (your own computer). */
        fun checkDevUrl(url: String) {
            val uri = try { URI(url) } catch (e: Exception) { throw BridgeError("bad_request", "That is not a valid link") }
            val host = uri.host ?: throw BridgeError("bad_request", "That is not a valid link")
            when (uri.scheme) {
                "https" -> {}
                "http" -> if (!isLocalNetwork(host)) throw BridgeError("bad_request", "Plain http links are only allowed on your home network; use https")
                else -> throw BridgeError("bad_request", "Use an http or https link")
            }
        }

        fun isLocalNetwork(host: String): Boolean {
            val parts = host.split('.').map { it.toIntOrNull() ?: return host.endsWith(".local") }
            if (parts.size != 4 || parts.any { it !in 0..255 }) return false
            return parts[0] == 10 || (parts[0] == 192 && parts[1] == 168) || (parts[0] == 172 && parts[1] in 16..31)
        }
    }
}
