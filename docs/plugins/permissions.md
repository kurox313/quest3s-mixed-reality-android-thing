# Permissions

A plugin gets nothing it did not ask for in its manifest, and nothing the user did not allow.

| Permission | Allows | Shown to the user as |
| --- | --- | --- |
| *(none)* | Its own windows, its own storage, alarms list, opening https links in a browser window | – |
| `network:api.example.com` | `fetch`, WebSocket, images and media from exactly that host, over https | "Connect to api.example.com" |
| `network:*.example.com` | Any sub-domain of example.com (not example.com itself). Avoid if you can. | "Connect to any address ending in .example.com" |
| `notifications` | `spatial.notify` and `spatial.alarms` | "Show notifications" |
| `clipboard.write` | Replace the clipboard text. Never read it. | "Copy to your clipboard" |
| `media.control` | See what is playing; play, pause, skip | "Control music and video" |
| `apps` | List installed apps and open them | "See and open your apps" |

Things no plugin can do, whatever it asks for: camera, microphone, location, files on the
headset, other plugins' data or pages, reading the clipboard, plain `http` requests, pop-up
windows, or loading code from the internet.

## When users are asked

- **Install:** the plugin browser lists `permissions` before the user taps Install. The user
  agrees to what the downloaded package really contains (the launcher reads its manifest; it
  does not trust the list).
- **Update:** permissions the new version adds are marked **new**, and the update needs a yes.
- **Later:** `optionalPermissions` are asked with `spatial.permissions.request()` in the headset.
- **Any time:** Plugins → Installed → Permissions switches each one on or off. Your plugin
  should keep working, with less, when one is off.

## Asking well

- Ask for as little as possible. One exact host beats a wildcard.
- Make rarely used things optional and ask at the moment they are needed.
- Say in your description why you need each permission.
