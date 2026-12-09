// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.kurox313.roomtop.pluginhost

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File

class ManifestParserTest {
    private val minimal = """
        {"manifestVersion":1,"id":"io.github.someone.thing","name":"Thing","version":"1.2.3",
         "contributes":{"widgets":[{"id":"w","name":"W","entry":"index.html","size":{"width":0.3,"height":0.3}}]}}
    """.trimIndent()

    private fun ok(json: String, files: Set<String>? = null, reserved: Boolean = false): PluginManifest =
        when (val r = ManifestParser.parse(json, files?.let { f -> { p: String -> p in f } }, reserved)) {
            is ManifestParser.Result.Ok -> r.manifest
            is ManifestParser.Result.Invalid -> { fail("expected valid, got ${r.errors}"); throw AssertionError() }
        }

    private fun errors(json: String, files: Set<String>? = null): List<String> =
        when (val r = ManifestParser.parse(json, files?.let { f -> { p: String -> p in f } })) {
            is ManifestParser.Result.Ok -> { fail("expected errors"); emptyList() }
            is ManifestParser.Result.Invalid -> r.errors
        }

    @Test fun parsesMinimal() {
        val m = ok(minimal)
        assertEquals("io.github.someone.thing", m.id)
        assertEquals(Semver(1, 2, 3, null), m.version)
        assertEquals(1, m.widgets.size)
        assertTrue(m.widgets[0].resizable)
        assertEquals(Placement.FLOAT, m.widgets[0].placement)
    }

    @Test fun rejectsReservedIdUnlessBuiltin() {
        val json = minimal.replace("io.github.someone.thing", "launcher.thing")
        assertTrue(errors(json).any { "reserved" in it })
        ok(json, reserved = true)
    }

    @Test fun rejectsBadIdsAndPaths() {
        assertTrue(errors(minimal.replace("io.github.someone.thing", "Thing")).any { it.startsWith("id") })
        assertTrue(errors(minimal.replace("io.github.someone.thing", "io.git-hub.x")).any { it.startsWith("id") })
        assertTrue(errors(minimal.replace("index.html", "../evil.html")).any { "relative path" in it })
        assertTrue(errors(minimal.replace("index.html", "/abs.html")).any { "relative path" in it })
        assertTrue(errors(minimal, files = emptySet()).any { "not in the plugin folder" in it })
    }

    @Test fun checksPermissions() {
        val json = minimal.replace("\"contributes\"", "\"permissions\":[\"network:api.example.com\",\"camera\"],\"contributes\"")
        assertEquals(1, errors(json).count { "unknown permission" in it })
    }

    @Test fun palmActionNeedsExistingPanelOrBackground() {
        val opens = minimal.replace("]}}", "],\"palmActions\":[{\"id\":\"a\",\"label\":\"A\",\"opens\":\"nope\"}]}}")
        assertTrue(errors(opens).any { "not in contributes.panels" in it })
        val command = minimal.replace("]}}", "],\"palmActions\":[{\"id\":\"a\",\"label\":\"A\",\"command\":\"go\"}]}}")
        assertTrue(errors(command).any { "background" in it })
    }

    @Test fun validatesThemeTokens() {
        val theme = """{"manifestVersion":1,"id":"a.b","name":"T","version":"1.0.0","contributes":{"themes":[{"id":"t","name":"T","tokens":{"accent":"red; background:url(x)"}}]}}"""
        assertTrue(errors(theme).any { "invalid value" in it })
    }

    /** Every manifest shipped in this repo must pass the Kotlin parser too (the JS validator checks them in CI). */
    @Test fun repoManifestsAreValid() {
        val pluginsDir = generateSequence(File("").absoluteFile) { it.parentFile }.map { File(it, "plugins") }.first { File(it, "builtin").isDirectory }
        val dirs = listOf("builtin", "system").flatMap { File(pluginsDir, it).listFiles()!!.filter(File::isDirectory) } + File(pluginsDir, "starter-kit")
        assertTrue(dirs.size >= 9)
        for (dir in dirs) {
            val files = dir.walkTopDown().filter { it.isFile }.map { it.relativeTo(dir).invariantSeparatorsPath }.toSet()
            when (val r = ManifestParser.parse(File(dir, "manifest.json").readText(), { it in files }, allowReserved = dir.name != "starter-kit")) {
                is ManifestParser.Result.Invalid -> fail("${dir.name}: ${r.errors}")
                is ManifestParser.Result.Ok -> {}
            }
        }
    }

    @Test fun semverOrdering() {
        val v = { s: String -> Semver.parse(s)!! }
        assertTrue(v("1.0.0-beta") < v("1.0.0"))
        assertTrue(v("1.10.0") > v("1.9.9"))
        assertEquals(null, Semver.parse("1.0"))
    }
}
