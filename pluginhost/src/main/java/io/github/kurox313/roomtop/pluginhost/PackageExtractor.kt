// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.kurox313.roomtop.pluginhost

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.zip.ZipInputStream

/**
 * Unpacks a plugin .zip safely: no paths outside the target folder (zip-slip),
 * no symlinks, and hard limits on file count and unpacked size (zip bombs).
 * Limits match plugins/tools/lib/files.mjs.
 */
object PackageExtractor {
    const val MAX_FILES = 1000
    const val MAX_TOTAL_BYTES = 20L * 1024 * 1024
    const val MAX_DOWNLOAD_BYTES = 20L * 1024 * 1024

    class BadPackage(message: String) : IOException(message)

    fun extract(zip: InputStream, target: File) {
        if (target.exists() && (target.list()?.isNotEmpty() == true)) throw BadPackage("target folder is not empty")
        target.mkdirs()
        val root = target.canonicalFile
        var files = 0
        var total = 0L
        val buffer = ByteArray(16 * 1024)
        ZipInputStream(zip).use { zin ->
            while (true) {
                val entry = zin.nextEntry ?: break
                // Some zip tools put the plugin inside one top-level folder; that is handled by the caller via findRoot().
                val name = entry.name.replace('\\', '/')
                if (entry.isDirectory) continue
                if (name.startsWith("__MACOSX/") || name.substringAfterLast('/').startsWith(".")) continue
                if (!ManifestParser.isSafePath(name)) throw BadPackage("unsafe file name in package: $name")
                val out = File(root, name).canonicalFile
                if (!out.path.startsWith(root.path + File.separator)) throw BadPackage("file escapes the plugin folder: $name")
                if (++files > MAX_FILES) throw BadPackage("package has more than $MAX_FILES files")
                out.parentFile?.mkdirs()
                out.outputStream().use { o ->
                    while (true) {
                        val n = zin.read(buffer)
                        if (n < 0) break
                        total += n
                        if (total > MAX_TOTAL_BYTES) throw BadPackage("package unpacks to more than ${MAX_TOTAL_BYTES / 1048576} MB")
                        o.write(buffer, 0, n)
                    }
                }
            }
        }
        if (files == 0) throw BadPackage("package is empty")
    }

    /** The folder holding manifest.json: [dir] itself, or its single sub-folder. */
    fun findRoot(dir: File): File? {
        if (File(dir, "manifest.json").isFile) return dir
        val children = dir.listFiles()?.filter { it.isDirectory } ?: return null
        val only = children.singleOrNull() ?: return null
        return only.takeIf { File(it, "manifest.json").isFile && (dir.listFiles()?.size == 1) }
    }
}
