// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.kurox313.roomtop.pluginhost

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.security.MessageDigest

class InstallerTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var store: PluginStore
    private lateinit var registry: PluginRegistry
    private val served = mutableMapOf<String, ByteArray>()
    private val fetcher = HttpFetcher { url, _ -> served[url] ?: throw java.io.IOException("404") }

    private fun manifest(version: String, perms: List<String>) = JSONObject()
        .put("manifestVersion", 1).put("id", "io.github.someone.weather").put("name", "W").put("version", version)
        .put("permissions", JSONArray(perms))
        .put("contributes", JSONObject().put("widgets", JSONArray().put(JSONObject().put("id", "w").put("name", "W").put("entry", "index.html")
            .put("size", JSONObject().put("width", 0.3).put("height", 0.3))))).toString()

    private fun pkg(version: String, perms: List<String>) = zipOf("manifest.json" to manifest(version, perms).toByteArray(), "index.html" to "<p>hi</p>".toByteArray())
    private fun sha(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }
    private fun entry(version: String, perms: List<String>, bytes: ByteArray) = IndexEntry(
        "io.github.someone.weather", "W", Semver.parse(version)!!, "", "someone", null, "https://example.com/w-$version.zip",
        sha(bytes), bytes.size.toLong(), perms, listOf("widgets"), null, null, "https://example.com", emptyList(), emptyList(), null,
    ).also { served[it.download] = bytes }

    @Before fun setUp() {
        store = PluginStore(tmp.newFolder("plugins"))
        registry = PluginRegistry(store, Semver(1, 0, 0, null))
    }

    private fun installer() = PluginInstaller(store, registry, fetcher)

    @Test fun installsAndGrantsExactlyWhatWasAccepted() {
        val b = pkg("1.0.0", listOf("network:api.example.com"))
        val inst = installer()
        val prep = inst.prepare(PluginInstaller.Source.Catalog(entry("1.0.0", listOf("network:api.example.com"), b)), developerMode = false)
        assertEquals(listOf("network:api.example.com"), prep.newPermissions)
        try { inst.commit(prep.token, emptyList()); fail("installed without consent") } catch (e: BridgeError) { assertEquals("permission_denied", e.code) }

        val prep2 = inst.prepare(PluginInstaller.Source.Catalog(entry("1.0.0", listOf("network:api.example.com"), b)), false)
        inst.commit(prep2.token, listOf("network:api.example.com"))
        assertTrue(File(store.pluginDir("io.github.someone.weather"), "index.html").isFile)
        assertEquals(setOf("network:api.example.com"), registry.granted("io.github.someone.weather"))
        assertTrue(store.stagingDir.listFiles()!!.isEmpty())
    }

    @Test fun rejectsTamperedDownload() {
        val e = entry("1.0.0", emptyList(), pkg("1.0.0", emptyList()))
        served[e.download] = pkg("1.0.0", listOf("notifications"))
        try { installer().prepare(PluginInstaller.Source.Catalog(e), false); fail() } catch (x: BridgeError) { assertTrue("hash" in x.message!!) }
    }

    @Test fun rejectsPermissionsHiddenFromTheList() {
        val b = pkg("1.0.0", listOf("notifications"))
        try { installer().prepare(PluginInstaller.Source.Catalog(entry("1.0.0", emptyList(), b)), false); fail() } catch (x: BridgeError) { assertTrue("does not show" in x.message!!) }
    }

    @Test fun updateShowsOnlyNewPermissions() {
        val inst = installer()
        val b1 = pkg("1.0.0", listOf("notifications"))
        inst.commit(inst.prepare(PluginInstaller.Source.Catalog(entry("1.0.0", listOf("notifications"), b1)), false).token, listOf("notifications"))
        val b2 = pkg("1.1.0", listOf("notifications", "media.control"))
        val prep = inst.prepare(PluginInstaller.Source.Catalog(entry("1.1.0", listOf("notifications", "media.control"), b2)), false)
        assertEquals(listOf("media.control"), prep.newPermissions)
        assertEquals("1.0.0", prep.installedVersion.toString())
        inst.commit(prep.token, prep.manifest.permissions)
        assertEquals("1.1.0", registry.get("io.github.someone.weather")!!.manifest.version.toString())
    }

    @Test fun urlInstallNeedsDeveloperMode() {
        served["https://example.com/x.zip"] = pkg("1.0.0", emptyList())
        try { installer().prepare(PluginInstaller.Source.Url("https://example.com/x.zip"), false); fail() } catch (x: BridgeError) { assertEquals("permission_denied", x.code) }
        val prep = installer().prepare(PluginInstaller.Source.Url("https://example.com/x.zip"), true)
        assertTrue(prep.warnings.any { "not reviewed" in it })
    }

    @Test fun uninstallRemovesFilesAndData() {
        val inst = installer()
        val b = pkg("1.0.0", emptyList())
        inst.commit(inst.prepare(PluginInstaller.Source.Catalog(entry("1.0.0", emptyList(), b)), false).token, emptyList())
        PluginStorage(store.dataFile("io.github.someone.weather")).set("k", "v")
        inst.uninstall("io.github.someone.weather")
        assertTrue(!store.pluginDir("io.github.someone.weather").exists() && !store.dataFile("io.github.someone.weather").exists())
        assertEquals(null, registry.get("io.github.someone.weather"))
    }

    @Test fun communityIndexInRepoParses() {
        val file = generateSequence(File("").absoluteFile) { it.parentFile }.map { File(it, "community/index.json") }.first { it.isFile }
        val index = CommunityIndex.parse(file.readText())
        assertTrue(index.skipped.isEmpty())
    }
}
