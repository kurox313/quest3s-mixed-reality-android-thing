// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.kurox313.roomtop.pluginhost

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

fun zipOf(vararg files: Pair<String, ByteArray>): ByteArray {
    val out = ByteArrayOutputStream()
    ZipOutputStream(out).use { z -> files.forEach { (n, d) -> z.putNextEntry(ZipEntry(n)); z.write(d); z.closeEntry() } }
    return out.toByteArray()
}

class SecurityTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun hostMatching() {
        assertTrue(PluginPermission.hostAllowed("api.example.com", listOf("api.example.com")))
        assertTrue(PluginPermission.hostAllowed("API.example.com.", listOf("api.example.com")))
        assertFalse(PluginPermission.hostAllowed("evil-api.example.com", listOf("api.example.com")))
        assertFalse(PluginPermission.hostAllowed("api.example.com.evil.net", listOf("api.example.com")))
        assertTrue(PluginPermission.hostAllowed("a.example.com", listOf("*.example.com")))
        assertFalse(PluginPermission.hostAllowed("example.com", listOf("*.example.com")))
        assertFalse(PluginPermission.hostAllowed("badexample.com", listOf("*.example.com")))
    }

    @Test fun originsRoundTripAndNeverCollide() {
        assertEquals("io-github-a-b.plugins.invalid", PluginOrigins.host("io.github.a.b"))
        assertEquals("io.github.a.b", PluginOrigins.pluginIdForHost("io-github-a-b.plugins.invalid"))
        assertNull(PluginOrigins.pluginIdForHost("x.io-github-a-b.plugins.invalid"))
        assertNull(PluginOrigins.pluginIdForHost("example.com"))
    }

    @Test fun cspListsOnlyGrantedHosts() {
        val csp = PluginCsp.build(listOf("network:api.open-meteo.com", "notifications"))
        assertTrue("connect-src 'self' https://api.open-meteo.com wss://api.open-meteo.com" in csp)
        assertTrue("frame-src 'none'" in csp)
        assertFalse("unsafe-eval" in csp)
        assertTrue("connect-src 'self';" in PluginCsp.build(emptyList()))
    }

    @Test fun extractorBlocksZipSlip() {
        for (bad in listOf("../evil.txt", "a/../../evil.txt", "/abs.txt", "a\\..\\..\\evil.txt")) {
            val target = tmp.newFolder()
            try {
                PackageExtractor.extract(zipOf("manifest.json" to "{}".toByteArray(), bad to "x".toByteArray()).inputStream(), target)
                fail("accepted $bad")
            } catch (e: PackageExtractor.BadPackage) { /* expected */ }
            assertFalse(File(target.parentFile, "evil.txt").exists())
        }
    }

    @Test fun extractorLimitsSize() {
        val big = ByteArray((PackageExtractor.MAX_TOTAL_BYTES + 1).toInt())
        try {
            PackageExtractor.extract(zipOf("big.bin" to big).inputStream(), tmp.newFolder())
            fail("accepted a zip bomb")
        } catch (e: PackageExtractor.BadPackage) { assertTrue("MB" in e.message!!) }
    }

    @Test fun extractorFindsNestedRoot() {
        val dir = tmp.newFolder()
        PackageExtractor.extract(zipOf("my-plugin/manifest.json" to "{}".toByteArray(), "my-plugin/a.html" to ByteArray(1)).inputStream(), dir)
        assertEquals(File(dir, "my-plugin"), PackageExtractor.findRoot(dir))
    }

    @Test fun devLinksOnlyLocalForHttp() {
        PluginInstaller.checkDevUrl("http://192.168.1.20:8000/p.zip")
        PluginInstaller.checkDevUrl("https://example.com/p.zip")
        for (bad in listOf("http://example.com/p.zip", "file:///sdcard/p.zip", "http://8.8.8.8/p.zip")) {
            try { PluginInstaller.checkDevUrl(bad); fail("accepted $bad") } catch (e: BridgeError) { /* expected */ }
        }
    }
}
