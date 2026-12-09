# The `spatial` API

Load it in every page:

```html
<script src="/__host/spatial-plugin.js"></script>
```

Everything returns a Promise. Failures reject with an `Error` whose `code` is one of the codes
at the bottom. Types for editors: [`plugins/sdk/spatial-plugin.d.ts`](../../plugins/sdk/spatial-plugin.d.ts).

## Start

### `spatial.ready()` → `HelloInfo`

Call first. It applies the user's theme to your page and tells you who you are:

```js
{
  protocol: 1,
  host: { name: "Roomtop", version: "0.1.0", platform: "quest" },
  plugin: { id, name, version },
  contribution: { kind: "widget" | "panel" | "background", id: "counter" },
  instanceId: "…",   // stable for this placed widget; use it to keep per-widget data apart
  launchData: null,  // whatever was passed to spatial.panels.open(…, { data })
  theme: { id, mode: "dark" | "light", tokens: { … } },
  permissions: { granted: [ … ], optional: [ … ] },
  locale: "en-US"
}
```

## Events

`spatial.on(name, fn)` returns a function that removes the listener. Events that arrive before
you listen are kept for 5 seconds, so a background page started by a palm button still gets the
`command` that started it.

| Event | Data | When |
| --- | --- | --- |
| `visibility` | `{ visible }` | The window went out of sight or came back. Stop timers when hidden. |
| `theme` | `Theme` | The user switched themes. The SDK already updated the CSS variables. |
| `storage` | `{ key }` | Another window of your plugin changed `key` (`null` = cleared). |
| `command` | `{ id, args }` | A palm `command` button was pressed (background page). |
| `alarm` | `{ id }` | One of your alarms fired. |
| `media` | `MediaState` | Playback changed (needs `media.control`). |
| `permissions` | `{ granted }` | The user allowed an optional permission. |

## Storage

Per plugin, shared by all its windows, kept across restarts and updates, deleted on uninstall.
Values are anything JSON. 1 MB in total; keys up to 200 characters.

```js
await spatial.storage.get(key, fallback)
await spatial.storage.set(key, value)
await spatial.storage.remove(key)
await spatial.storage.keys()
await spatial.storage.clear()
```

`localStorage` also works but is not shared with the dev harness the same way and has no
change events; prefer `spatial.storage`.

## Windows

```js
await spatial.view.info()                    // { viewId, instanceId, width, height, visible } in meters
await spatial.view.setTitle('3 notes')
await spatial.view.resize({ width: 0.5, height: 0.4 }) // clamped to minSize/maxSize
await spatial.view.close()
await spatial.panels.open('settings', { data: { tab: 'colors' } }) // → { viewId }
```

`resize` rejects with `not_supported` on launchers that cannot resize windows from code; users
can always resize windows themselves.

## Permissions

```js
await spatial.permissions.list()                 // { granted, optional }
await spatial.permissions.has('clipboard.write')
await spatial.permissions.request('clipboard.write') // → true/false; asks the user in the headset
```

`request` only works for permissions in `optionalPermissions`. Ask when the user does
something that needs it (like pressing Copy), not on start.

## Notifications and alarms (`notifications`)

```js
await spatial.notify({ title: 'Done', body: 'Your tea is ready' })
await spatial.alarms.set('tea', Date.now() + 3 * 60_000, { title: 'Tea', body: 'Ready' })
await spatial.alarms.cancel('tea')
await spatial.alarms.list()
```

Alarms are kept by the launcher, so they fire even while your window sleeps or is closed, and
after a restart. Setting an id again replaces it. Up to 20 per plugin.

## Clipboard (`clipboard.write`)

```js
await spatial.clipboard.writeText('hello')
```

Plugins can never read the clipboard.

## Media (`media.control`)

```js
await spatial.media.state()  // { available, playing, title?, artist?, app?, positionMs?, durationMs? }
await spatial.media.play() / pause() / toggle() / next() / previous()
```

The controls work for whatever app is playing. Title and artist are only filled in when the
launcher can read them.

## Apps (`apps`)

```js
await spatial.apps.list()                 // [{ packageName, label }]
await spatial.apps.launch('com.oculus.browser')
```

## Links

```js
await spatial.openUrl('https://example.com') // opens a browser window in the room
```

Only `https`. Your page itself cannot navigate away from your plugin.

## Network (`network:<host>`)

There is no special API: use `fetch`, `XMLHttpRequest`, `WebSocket` or `<img src>` as usual,
for the hosts in your permissions. Everything else is blocked. The host must send CORS headers
(`Access-Control-Allow-Origin`), like for any web page.

## Text input

Text fields work with the launcher's own keyboard automatically, as long as your page loads
the SDK. Use normal `<input>` and `<textarea>`.

## Error codes

| Code | Meaning |
| --- | --- |
| `permission_denied` | Missing permission, or the user turned it off. |
| `not_declared` | `permissions.request` for something not in `optionalPermissions`. |
| `bad_request` | Wrong or missing arguments. |
| `quota_exceeded` | Storage over 1 MB, or more than 20 alarms. |
| `not_found` | No such panel (or plugin). |
| `not_resizable`, `not_supported` | The window cannot do that. |
| `closed` | The window was closed while the call was running. |
| `no_host` | The page is not running in the launcher or the dev harness. |
| `unknown_method` | Typo, or a launcher-only method. |

## Protocol (for the curious)

Messages are JSON over Android's `WebMessageListener`:
`{ v: 1, type: "call", id, method, params }` from the page,
`{ v: 1, type: "result", id, ok, value | error: { code, message } }` and
`{ v: 1, type: "event", name, data }` from the launcher. `spatial.call(method, params)` sends a
raw call. The launcher side is `pluginhost/.../Bridge.kt`; the dev harness implements the same
methods in `plugins/dev/harness.js`.
