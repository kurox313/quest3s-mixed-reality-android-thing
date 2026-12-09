// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.kurox313.roomtop.pluginhost

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.util.concurrent.Executor

/** An error the plugin sees as a rejected promise with err.code. */
class BridgeError(val code: String, message: String) : RuntimeException(message)

/** One open plugin page: a widget, a panel or the hidden background page. */
data class ViewContext(
    val viewId: String,
    val pluginId: String,
    val kind: ViewKind,
    val contributionId: String,
    val instanceId: String,
    val launchData: Any?,
)

data class MediaState(
    val available: Boolean,
    val playing: Boolean = false,
    val title: String? = null,
    val artist: String? = null,
    val app: String? = null,
    val positionMs: Long? = null,
    val durationMs: Long? = null,
) {
    fun toJson(): JSONObject = JSONObject().put("available", available).put("playing", playing)
        .putOpt("title", title).putOpt("artist", artist).putOpt("app", app)
        .putOpt("positionMs", positionMs).putOpt("durationMs", durationMs)
}

data class AppInfo(val packageName: String, val label: String)

/** What the dispatcher needs from the runtime. PluginRuntime implements it; tests use a fake. */
interface BridgeServices {
    fun hello(view: ViewContext): JSONObject
    fun storage(pluginId: String): PluginStorage
    fun broadcast(pluginId: String, event: String, data: Any?, exceptViewId: String? = null)
    fun granted(pluginId: String): Set<String>
    fun optionalPermissions(pluginId: String): List<String>
    fun viewInfo(view: ViewContext): JSONObject
    fun setTitle(view: ViewContext, title: String)
    fun resize(view: ViewContext, width: Float, height: Float)
    fun closeView(view: ViewContext)
    fun openPanel(view: ViewContext, panelId: String, data: Any?): String
    fun requestPermission(view: ViewContext, permission: String, done: (Boolean) -> Unit)
    fun notify(view: ViewContext, title: String, body: String)
    val alarms: AlarmBook
    fun alarmsChanged()
    fun clipboardWrite(text: String)
    fun mediaState(): MediaState
    fun mediaCommand(command: String)
    fun listApps(): List<AppInfo>
    fun launchApp(packageName: String)
    fun openUrl(view: ViewContext, url: String, done: (Boolean) -> Unit)
    fun inputFocus(view: ViewContext, editing: Boolean)
    /** Non-null only for the privileged plugin browser. */
    fun manager(view: ViewContext): PluginManagerService?
}

/**
 * Turns {v:1,type:"call",id,method,params} messages from a plugin page into service calls,
 * checking permissions first, and answers with {v:1,type:"result",id,ok,value|error}.
 * The method list is the contract documented in docs/plugins/api.md.
 */
class BridgeDispatcher(private val services: BridgeServices, private val worker: Executor) {
    fun interface Reply { fun send(json: String) }

    fun handle(view: ViewContext, raw: String, reply: Reply) {
        val msg = try { JSONObject(raw) } catch (e: JSONException) { return }
        if (msg.optInt("v") != 1 || msg.optString("type") != "call") return
        val id = msg.opt("id") ?: return
        val method = msg.optString("method")
        val params = msg.optJSONObject("params") ?: JSONObject()
        var answered = false
        val respond = { ok: Boolean, value: Any?, err: BridgeError? ->
            synchronized(this) {
                if (!answered) {
                    answered = true
                    val out = JSONObject().put("v", 1).put("type", "result").put("id", id).put("ok", ok)
                    if (ok) out.put("value", value ?: JSONObject.NULL)
                    else out.put("error", JSONObject().put("code", err!!.code).put("message", err.message ?: err.code))
                    reply.send(out.toString())
                }
            }
        }
        worker.execute {
            try {
                call(view, method, params, { result -> respond(true, result, null) }, { e -> respond(false, null, e) })
            } catch (e: BridgeError) {
                respond(false, null, e)
            } catch (e: Exception) {
                respond(false, null, BridgeError("internal", e.message ?: e.javaClass.simpleName))
            }
        }
    }

    private fun need(view: ViewContext, permission: String) {
        if (permission !in services.granted(view.pluginId)) {
            throw BridgeError("permission_denied", "\"$permission\" is not granted. Add it to permissions in manifest.json, or the user turned it off.")
        }
    }

    private fun JSONObject.str(key: String, max: Int = 10_000): String {
        val v = opt(key) as? String ?: throw BridgeError("bad_request", "$key must be a string")
        if (v.length > max) throw BridgeError("bad_request", "$key is too long")
        return v
    }

    private fun JSONObject.num(key: String): Double =
        (opt(key) as? Number)?.toDouble()?.takeIf { it.isFinite() } ?: throw BridgeError("bad_request", "$key must be a number")

    /** [done] or [fail] may be called later, from any thread (e.g. after the user answers a prompt). */
    private fun call(view: ViewContext, method: String, p: JSONObject, done: (Any?) -> Unit, fail: (BridgeError) -> Unit) {
        val pid = view.pluginId
        when (method) {
            "host.hello" -> done(services.hello(view))

            "storage.get" -> {
                val (found, value) = services.storage(pid).get(p.str("key", PluginStorage.MAX_KEY))
                done(JSONObject().put("found", found).put("value", value ?: JSONObject.NULL))
            }
            "storage.set" -> {
                val key = p.str("key", PluginStorage.MAX_KEY)
                services.storage(pid).set(key, p.opt("value"))
                services.broadcast(pid, "storage", JSONObject().put("key", key), view.viewId)
                done(null)
            }
            "storage.remove" -> {
                val key = p.str("key", PluginStorage.MAX_KEY)
                services.storage(pid).remove(key)
                services.broadcast(pid, "storage", JSONObject().put("key", key), view.viewId)
                done(null)
            }
            "storage.keys" -> done(JsonFiles.array(services.storage(pid).keys()))
            "storage.clear" -> {
                services.storage(pid).clear()
                services.broadcast(pid, "storage", JSONObject().put("key", JSONObject.NULL), view.viewId)
                done(null)
            }

            "view.info" -> done(services.viewInfo(view))
            "view.setTitle" -> { services.setTitle(view, p.str("title", 60)); done(null) }
            "view.resize" -> { services.resize(view, p.num("width").toFloat(), p.num("height").toFloat()); done(null) }
            "view.close" -> { services.closeView(view); done(null) }
            "panels.open" -> {
                val viewId = services.openPanel(view, p.str("panel", 32), p.opt("data").takeUnless { it == JSONObject.NULL })
                done(JSONObject().put("viewId", viewId))
            }

            "permissions.list" -> done(permissionsJson(pid))
            "permissions.request" -> {
                val perm = p.str("permission", 300)
                if (perm !in services.optionalPermissions(pid)) throw BridgeError("not_declared", "$perm is not in optionalPermissions in manifest.json")
                if (perm in services.granted(pid)) done(JSONObject().put("granted", true))
                else services.requestPermission(view, perm) { ok ->
                    if (ok) services.broadcast(pid, "permissions", permissionsJson(pid))
                    done(JSONObject().put("granted", ok))
                }
            }

            "notify.show" -> {
                need(view, PluginPermission.NOTIFICATIONS)
                services.notify(view, p.str("title", 100), (p.opt("body") as? String ?: "").take(300))
                done(null)
            }
            "alarms.set" -> {
                need(view, PluginPermission.NOTIFICATIONS)
                val at = p.num("at").toLong()
                if (at <= 0) throw BridgeError("bad_request", "at must be a time in milliseconds")
                services.alarms.set(AlarmBook.Alarm(pid, p.str("id", 100), at, p.str("title", 100), (p.opt("body") as? String ?: "")))
                services.alarmsChanged()
                done(null)
            }
            "alarms.cancel" -> { services.alarms.cancel(pid, p.str("id", 100)); services.alarmsChanged(); done(null) }
            "alarms.list" -> {
                need(view, PluginPermission.NOTIFICATIONS)
                val arr = JSONArray()
                services.alarms.list(pid).forEach { arr.put(JSONObject().put("id", it.id).put("at", it.at).put("title", it.title).put("body", it.body)) }
                done(arr)
            }

            "clipboard.writeText" -> { need(view, PluginPermission.CLIPBOARD_WRITE); services.clipboardWrite(p.str("text", 100_000)); done(null) }

            "media.state" -> { need(view, PluginPermission.MEDIA_CONTROL); done(services.mediaState().toJson()) }
            "media.command" -> {
                need(view, PluginPermission.MEDIA_CONTROL)
                val c = p.str("command", 20)
                if (c !in setOf("play", "pause", "toggle", "next", "previous")) throw BridgeError("bad_request", "unknown media command $c")
                services.mediaCommand(c)
                done(null)
            }

            "apps.list" -> {
                need(view, PluginPermission.APPS)
                val arr = JSONArray()
                services.listApps().forEach { arr.put(JSONObject().put("packageName", it.packageName).put("label", it.label)) }
                done(arr)
            }
            "apps.launch" -> { need(view, PluginPermission.APPS); services.launchApp(p.str("packageName", 255)); done(null) }

            "input.focus" -> { services.inputFocus(view, p.optBoolean("editing")); done(null) }

            "host.openUrl" -> {
                val url = p.str("url", 2000)
                if (!url.startsWith("https://")) throw BridgeError("bad_request", "Only https links can be opened")
                services.openUrl(view, url) { opened -> if (opened) done(null) else fail(BridgeError("cancelled", "The user did not open the link")) }
            }

            else -> {
                if (method.startsWith("plugins.")) {
                    val manager = services.manager(view) ?: throw BridgeError("permission_denied", "plugins.* is only for the launcher's plugin browser")
                    manager.handle(method, p, done, fail)
                } else {
                    throw BridgeError("unknown_method", "No method $method")
                }
            }
        }
    }

    private fun permissionsJson(pid: String) = JSONObject()
        .put("granted", JsonFiles.array(services.granted(pid).sorted()))
        .put("optional", JsonFiles.array(services.optionalPermissions(pid)))
}
