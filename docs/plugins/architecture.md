# How the plugin system works

For people working on the launcher or reviewing its security. Plugin authors do not need this.

## Pieces

| Where | What |
| --- | --- |
| `plugins/sdk/` | `spatial-plugin.js` (the page side of the bridge), `spatial-ui.css`, TypeScript types |
| `plugins/builtin/`, `plugins/system/` | Built-in plugins, packed into the APK's assets by `pluginhost`'s `packPluginAssets` task |
| `plugins/tools/` | `spk`: new, serve (dev harness), validate, pack, check-index. Node only, no dependencies |
| `plugins/dev/` | The dev harness: a fake launcher answering every bridge call |
| `pluginhost/` | Android library: runtime, sandbox, bridge, installer, permission store |
| `app/.../plugins/PluginBridge.kt` | The launcher's side: windows, prompts, notifications, keyboard |
| `community/index.json` | The community list the plugin browser reads |

The manifest rules exist twice, in `plugins/tools/lib/manifest.mjs` and
`pluginhost/.../ManifestParser.kt`. A unit test runs the Kotlin parser over every manifest in
the repo and CI runs `spk validate` over the same folders, so they cannot drift silently.

## Sandbox

Each plugin page is a WebView:

- **Own origin per plugin:** `https://<id with dots as dashes>.plugins.invalid`. `.invalid` never
  resolves, so nothing leaves the device for it; the launcher answers those requests itself
  from the plugin folder (`PluginRuntime.serve`). Plugins cannot read each other's pages, cookies,
  localStorage or files. A plugin's request for another plugin's origin gets 403.
- **Network allowlist, enforced twice:** `shouldInterceptRequest` blocks any request whose host
  is not granted (403), and every response carries a Content-Security-Policy whose
  `connect-src`, `img-src` and `media-src` list only granted hosts (CSP also covers WebSockets
  and workers, which interception does not see). Only https.
- **No code from outside:** `script-src 'self' 'unsafe-inline'`, no `eval`, `frame-src 'none'`,
  `object-src 'none'`, `form-action 'none'`.
- **WebView settings:** no file or content access, no geolocation, no pop-ups, no mixed content;
  camera and microphone requests are denied; navigation away from the plugin origin is blocked.
- **Bridge:** `WebViewCompat.addWebMessageListener` limited to the plugin's origin, and the host
  also checks the sender is that origin's top frame. There is no `addJavascriptInterface`.
- **Crashes:** `onRenderProcessGone` is handled, so a crashing or memory-hungry page shows
  "stopped, tap to restart" instead of taking the launcher down.
- **WebRTC** is removed with a document-start script where the WebView supports it. This is best
  effort: if a future WebView lacks `DOCUMENT_START_SCRIPT`, a plugin could reach STUN/TURN
  servers outside its allowlist. Plugins from the community list are reviewed for this.

Privileged methods (`plugins.*`, used by the plugin browser) are only answered for the built-in
`launcher.plugins` loaded from the APK. A downloaded plugin with that id is rejected
(`launcher.` is reserved, and built-in ids cannot be replaced).

## Install

1. **prepare:** download (max 20 MB; https; redirects may not drop to http), check the SHA-256
   against the community list, unpack to `staging/` (zip-slip and zip-bomb checks: at most 1000
   files and 20 MB), parse the manifest, and check that id, version and permissions match the
   list entry.
2. The browser shows the permissions **from the package's manifest**.
3. **commit:** only if every required permission was accepted; move into `installed/<id>`
   (old version kept until the move succeeds), grant exactly those, drop grants the new
   version no longer declares.

Developer installs from a link skip the list checks, need developer mode, and allow plain http
only to private network addresses.

## Threading and battery

Bridge calls from pages run on one background thread in order (storage is a JSON file per
plugin, written on every change). The plugin browser's calls use a separate pool so downloads
never hold up other plugins. Window work hops to the main thread. Hidden windows get a
`visibility` event, then `WebView.onPause()`. Background pages stop after 60 s idle. Alarms
are one main-thread timer for the earliest alarm, re-armed on resume.

## Launcher contract

`PluginHostBridge` (in `pluginhost`) is everything the runtime needs from the launcher; the app
implements it in `PluginBridge.kt`. Plugin windows use window kind `plugin:<id>` with a JSON
payload `{ kind, contribution, instance, data }`, so saved layouts restore them, and windows of
a plugin that is not loaded (turned off, or uninstalled) stay in the layout until it returns.
