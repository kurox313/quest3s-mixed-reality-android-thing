// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.kurox313.roomtop.pluginhost

import android.content.res.AssetManager
import java.io.FileNotFoundException
import java.io.InputStream

/** A built-in plugin packed into the APK under assets/spatial-plugins/. */
class AssetSource(private val assets: AssetManager, private val base: String) : PluginSource {
    override fun open(path: String): InputStream? {
        if (!ManifestParser.isSafePath(path)) return null
        return try {
            assets.open("$base/$path")
        } catch (e: FileNotFoundException) {
            null
        }
    }

    override fun exists(path: String): Boolean = open(path)?.use { true } ?: false

    companion object {
        const val ROOT = "spatial-plugins"

        /** Every built-in plugin folder: assets/spatial-plugins/builtin/<name> and system/<name>. */
        fun builtins(assets: AssetManager): List<Pair<String, AssetSource>> =
            listOf("system", "builtin").flatMap { group ->
                (assets.list("$ROOT/$group") ?: emptyArray()).sorted().map { name ->
                    "$group/$name" to AssetSource(assets, "$ROOT/$group/$name")
                }
            }

        fun sdkFile(assets: AssetManager, name: String): InputStream? =
            if (name == "spatial-plugin.js" || name == "spatial-ui.css") {
                try { assets.open("$ROOT/sdk/$name") } catch (e: FileNotFoundException) { null }
            } else null
    }
}
