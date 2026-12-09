// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.kurox313.roomtop.pluginhost

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class BridgeDispatcherTest {
    @get:Rule val tmp = TemporaryFolder()

    private inner class Fake : BridgeServices {
        var grantedSet = mutableSetOf<String>()
        val events = mutableListOf<Triple<String, String, String?>>()
        val notifications = mutableListOf<String>()
        var answerPrompt = true
        val storages = mutableMapOf<String, PluginStorage>()
        override fun hello(view: ViewContext) = JSONObject().put("plugin", view.pluginId)
        override fun storage(pluginId: String) = storages.getOrPut(pluginId) { PluginStorage(tmp.newFile()) }
        override fun broadcast(pluginId: String, event: String, data: Any?, exceptViewId: String?) { events += Triple(pluginId, event, exceptViewId) }
        override fun granted(pluginId: String) = grantedSet
        override fun optionalPermissions(pluginId: String) = listOf("clipboard.write")
        override fun viewInfo(view: ViewContext) = JSONObject()
        override fun setTitle(view: ViewContext, title: String) {}
        override fun resize(view: ViewContext, width: Float, height: Float) {}
        override fun closeView(view: ViewContext) {}
        override fun openPanel(view: ViewContext, panelId: String, data: Any?) = "v2"
        override fun requestPermission(view: ViewContext, permission: String, done: (Boolean) -> Unit) { if (answerPrompt) grantedSet.add(permission); done(answerPrompt) }
        override fun notify(view: ViewContext, title: String, body: String) { notifications += title }
        override val alarms = AlarmBook(tmp.newFile("alarms.json").also { it.delete() })
        override fun alarmsChanged() {}
        override fun clipboardWrite(text: String) {}
        override fun mediaState() = MediaState(false)
        override fun mediaCommand(command: String) {}
        override fun listApps() = listOf(AppInfo("a.b", "AB"))
        override fun launchApp(packageName: String) {}
        override fun openUrl(view: ViewContext, url: String, done: (Boolean) -> Unit) = done(true)
        override fun inputFocus(view: ViewContext, editing: Boolean) {}
        override fun manager(view: ViewContext): PluginManagerService? = null
    }

    private val view = ViewContext("v1", "io.github.a.b", ViewKind.WIDGET, "w", "i1", null)

    private fun call(f: Fake, method: String, params: String = "{}"): JSONObject {
        var out: String? = null
        BridgeDispatcher(f) { it.run() }.handle(view, """{"v":1,"type":"call","id":7,"method":"$method","params":$params}""") { out = it }
        return JSONObject(out!!)
    }

    @Test fun storageRoundTripAndBroadcast() {
        val f = Fake()
        assertTrue(call(f, "storage.set", """{"key":"k","value":{"n":1}}""").getBoolean("ok"))
        val got = call(f, "storage.get", """{"key":"k"}""").getJSONObject("value")
        assertTrue(got.getBoolean("found"))
        assertEquals(1, got.getJSONObject("value").getInt("n"))
        assertEquals(Triple("io.github.a.b", "storage", "v1"), f.events.single())
        assertFalse(call(f, "storage.get", """{"key":"missing"}""").getJSONObject("value").getBoolean("found"))
    }

    @Test fun storageQuota() {
        val f = Fake()
        val r = call(f, "storage.set", """{"key":"k","value":"${"x".repeat(PluginStorage.QUOTA_BYTES)}"}""")
        assertEquals("quota_exceeded", r.getJSONObject("error").getString("code"))
    }

    @Test fun permissionChecks() {
        val f = Fake()
        assertEquals("permission_denied", call(f, "notify.show", """{"title":"t"}""").getJSONObject("error").getString("code"))
        f.grantedSet.add("notifications")
        assertTrue(call(f, "notify.show", """{"title":"t"}""").getBoolean("ok"))
        assertEquals(listOf("t"), f.notifications)
        assertEquals("permission_denied", call(f, "apps.list").getJSONObject("error").getString("code"))
    }

    @Test fun optionalPermissionRequest() {
        val f = Fake()
        assertEquals("not_declared", call(f, "permissions.request", """{"permission":"apps"}""").getJSONObject("error").getString("code"))
        assertTrue(call(f, "permissions.request", """{"permission":"clipboard.write"}""").getJSONObject("value").getBoolean("granted"))
        f.answerPrompt = false; f.grantedSet.clear()
        assertFalse(call(f, "permissions.request", """{"permission":"clipboard.write"}""").getJSONObject("value").getBoolean("granted"))
    }

    @Test fun privilegedMethodsAreBlocked() {
        assertEquals("permission_denied", call(Fake(), "plugins.installed").getJSONObject("error").getString("code"))
        assertEquals("unknown_method", call(Fake(), "nope").getJSONObject("error").getString("code"))
    }

    @Test fun alarmsAreCappedPerPlugin() {
        val f = Fake().apply { grantedSet.add("notifications") }
        repeat(AlarmBook.MAX_PER_PLUGIN) { assertTrue(call(f, "alarms.set", """{"id":"a$it","at":${System.currentTimeMillis() + 60000},"title":"t"}""").getBoolean("ok")) }
        assertEquals("quota_exceeded", call(f, "alarms.set", """{"id":"one-more","at":1,"title":"t"}""").getJSONObject("error").getString("code"))
        assertTrue(call(f, "alarms.set", """{"id":"a0","at":5,"title":"replace"}""").getBoolean("ok"))
        assertEquals(listOf("a0"), f.alarms.takeDue(10).map { it.id })
    }

    @Test fun ignoresGarbage() {
        var out: String? = null
        BridgeDispatcher(Fake()) { it.run() }.handle(view, "not json") { out = it }
        BridgeDispatcher(Fake()) { it.run() }.handle(view, """{"v":2,"type":"call","id":1,"method":"host.hello"}""") { out = it }
        assertEquals(null, out)
    }
}
