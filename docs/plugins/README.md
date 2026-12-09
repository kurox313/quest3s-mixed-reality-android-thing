# Making plugins

A plugin is a folder with a `manifest.json` and some HTML, CSS and JavaScript. No Android
Studio, no build step, no Kotlin. If you can make a web page, you can make a plugin.

Plugins can add:

| Kind | What it is | Example |
| --- | --- | --- |
| **Widgets** | Small windows people place around their room | clock, sticky note, timer |
| **Panels** | Bigger windows your plugin or the palm menu opens | settings, a game board |
| **Themes** | Colors and corner radius for every plugin window | "Midnight", "High contrast" |
| **Room moods** | A tint over passthrough, or a skybox or 3D model around you | "Cinema", "Warm evening" |
| **Palm menu buttons** | A button in the menu over your palm | "Quick note", "Plugins" |

Every plugin runs in its own sandbox. It only gets what the user allowed when installing it
(see [permissions](permissions.md)), and it can never see other plugins, your files or the web
at large.

## Five-minute start

You need [Node.js](https://nodejs.org) 18 or newer and a browser. From the repository folder:

```sh
node plugins/tools/spk.mjs new my-plugin
node plugins/tools/spk.mjs serve my-plugin
```

Open the link it prints. You get a fake launcher: your widget is drawn at its real size
(1 meter = 1000 pixels), with buttons to switch themes, hide windows, fire palm-menu buttons,
untick permissions and watch every call your plugin makes. Edit files and the page reloads.

Open `my-plugin/manifest.json` and change `id` to something that is yours, like
`io.github.yourname.myplugin` (lowercase letters and digits, dots between parts).

When it looks right:

```sh
node plugins/tools/spk.mjs validate my-plugin
node plugins/tools/spk.mjs pack my-plugin
```

`pack` makes `my-plugin/dist/<id>-<version>.zip` and prints the entry for the community list.

## Try it in the headset

1. In the launcher, open **Plugins** (palm menu), go to **Installed** and turn on
   **Developer mode** at the bottom. A **Developer** tab appears.
2. On your computer, serve the zip on your home network, for example
   `python -m http.server 8000` inside `my-plugin/dist`.
3. Type `http://<your computer's IP>:8000/<file>.zip` in the Developer tab and install.

Plain `http` links only work for addresses on your home network (`192.168.x.x`, `10.x.x.x`,
`172.16-31.x.x`). With developer mode on you can also debug plugin pages from Chrome on your
computer at `chrome://inspect` while the headset is connected over USB.

## A plugin, file by file

```
my-plugin/
  manifest.json   what the plugin is and what it adds (see manifest.md)
  widget.html     a page per widget or panel
  widget.js
  style.css
  icon.svg        shown in the plugin browser and the palm menu
```

Every page loads the SDK from the launcher, never from your folder:

```html
<link rel="stylesheet" href="/__host/spatial-ui.css">   <!-- optional: the launcher look -->
<script src="/__host/spatial-plugin.js"></script>      <!-- required: the `spatial` API -->
```

Then:

```js
const info = await spatial.ready();          // always first: applies the user's theme
const count = await spatial.storage.get('count', 0);
await spatial.storage.set('count', count + 1); // saved on the headset
spatial.on('visibility', ({ visible }) => {}); // pause work nobody can see
```

The whole API is in [api.md](api.md). The built-in plugins in [`plugins/builtin`](../../plugins/builtin)
are real, small examples: clock (SVG and timers), weather (network permission), notes
(per-widget storage), timer (alarms that fire while the widget sleeps), calculator (keyboard
input), media (system media keys) and themes and room moods (no code at all).

## Rules of thumb for headsets

- **Big targets.** Buttons at least 64 px (6.4 cm). Hands are less precise than a mouse.
- **Big text.** 22 px is the default body size in `spatial-ui.css`; do not go below 16 px.
- **Stop when hidden.** Listen for `visibility` and stop timers and animations. The launcher
  also pauses hidden pages, but stopping your own work saves the most battery.
- **Follow the theme.** Use the `--sp-*` CSS variables instead of fixed colors.
- **Expect to be resized.** Size things with `vmin`, `%` or flexbox, not fixed pixels.
- **Ship everything.** Scripts and fonts from the internet are blocked. Put them in your folder.
- **No `eval`.** It is blocked by the sandbox.

## Share it

See [publishing.md](publishing.md): put the zip in a GitHub release and add one entry to
`community/index.json` with a pull request. After review it shows up in every headset's
plugin browser.

## Reference

- [manifest.md](manifest.md): every manifest field
- [api.md](api.md): the `spatial` JavaScript API and events
- [permissions.md](permissions.md): what each permission allows
- [architecture.md](architecture.md): how the sandbox and the launcher side work
- [publishing.md](publishing.md): the community list
