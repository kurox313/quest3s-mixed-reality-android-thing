# manifest.json

Every plugin folder has a `manifest.json` at its top level. Add
`"$schema": "https://raw.githubusercontent.com/kurox313/quest3s-mixed-reality-android-thing/main/plugins/schema/manifest.schema.json"`
to get autocomplete in VS Code. `spk validate` and the launcher enforce exactly the rules below.

```json
{
  "manifestVersion": 1,
  "id": "io.github.yourname.pomodoro",
  "name": "Pomodoro",
  "version": "1.0.0",
  "description": "25 minutes on, 5 off.",
  "author": { "name": "Your name", "url": "https://github.com/yourname" },
  "license": "GPL-3.0-or-later",
  "homepage": "https://github.com/yourname/pomodoro",
  "icon": "icon.png",
  "minHostVersion": "0.1.0",
  "permissions": ["notifications"],
  "optionalPermissions": ["clipboard.write"],
  "background": "background.html",
  "contributes": {
    "widgets": [],
    "panels": [],
    "themes": [],
    "environments": [],
    "palmActions": []
  }
}
```

## Top level

| Field | Required | Rules |
| --- | --- | --- |
| `manifestVersion` | yes | Always `1`. |
| `id` | yes | Lowercase letters and digits, at least two parts joined by dots, at most 63 characters. Reverse domain style: `io.github.<you>.<plugin>`. No dashes or underscores. Ids starting with `launcher.` are reserved. Never change it after publishing: storage and updates are tied to it. |
| `name` | yes | 1 to 40 characters. |
| `version` | yes | `MAJOR.MINOR.PATCH`, optionally `-beta.1`. Raise it for every release. |
| `description` | no | Up to 300 characters, shown in the plugin browser. |
| `author` | no | A name, or `{ "name", "url" }` with an `https://` url. |
| `license` | no | An SPDX id such as `MIT` or `GPL-3.0-or-later`. |
| `homepage` | no | `https://` link. |
| `icon` | no | `.png`, `.svg` or `.webp` in your folder, square, at most 64 KB. Use PNG (128×128): the palm menu and Home cannot draw SVG. |
| `minHostVersion` | no | Lowest launcher version your plugin works with. Older launchers will not offer it. |
| `permissions` | no | What the plugin needs to work. Shown before install. See [permissions.md](permissions.md). |
| `optionalPermissions` | no | Asked for later with `spatial.permissions.request()`, only when needed. |
| `background` | no | An `.html` page with no window. Needed to receive palm-menu `command`s. It is started when needed and stopped after a minute of doing nothing. |
| `contributes` | yes | At least one widget, panel, theme, environment or palm action. |

All paths are relative to the plugin folder, with forward slashes, no leading `/` and no `..`.
Every referenced file must exist.

## Widgets and panels

Both are windows showing one of your HTML pages. Widgets are what people add from the widget
list and leave around the room; panels are opened by your code (`spatial.panels.open`) or by a
palm-menu button. Both are saved in the room layout and come back after a restart.

| Field | Required | Rules |
| --- | --- | --- |
| `id` | yes | Lowercase letters, digits and dashes, starting with a letter, max 32. Unique within its list. |
| `name` | yes | 1 to 40 characters. |
| `description` | no | Up to 200 characters. |
| `entry` | yes | The `.html` page. |
| `size` | yes | `{ "width": 0.4, "height": 0.3 }` in **meters**, 0.1 to 3. One meter is about 1000 CSS pixels. |
| `minSize`, `maxSize` | no | Limits for resizing. Must contain `size`. |
| `resizable` | no | Default `true`. |
| `placement` | no | `float` (default), `wall` or `table`: a hint for where the launcher puts it first. |
| `transparent` | no | Default `false`. `true` means your page draws its own background (like the clock and notes). |

Each placed widget gets its own `instanceId` (from `spatial.ready()`), so two clocks or two
notes can keep separate settings.

## Themes

No code. A theme sets CSS variables in every plugin window, including other people's plugins.

```json
{ "id": "midnight", "name": "Midnight", "mode": "dark",
  "tokens": { "background": "rgba(10, 14, 30, 0.7)", "accent": "#8c9eff", "accentText": "#0a0e1e" } }
```

`mode` is `dark` (default) or `light`; tokens you leave out come from the default theme of
that mode. Tokens and their CSS variables:

| Token | CSS variable | Value |
| --- | --- | --- |
| `background` | `--sp-background` | color: window background (keep it a bit transparent) |
| `surface` | `--sp-surface` | color: cards, inputs |
| `surfaceStrong` | `--sp-surface-strong` | color: buttons, borders |
| `text` | `--sp-text` | color |
| `textMuted` | `--sp-text-muted` | color |
| `accent` | `--sp-accent` | color: primary buttons, highlights |
| `accentText` | `--sp-accent-text` | color: text on accent |
| `danger` | `--sp-danger` | color |
| `radius` | `--sp-radius` | corner radius like `28px` |
| `font` | `--sp-font` | a font family list |

Colors are `#rgb`, `#rrggbb`, `#rrggbbaa`, `rgb(...)` or `rgba(...)`.

## Environments (room moods)

```json
{ "id": "cinema", "name": "Cinema", "tint": "#000000b0", "passthrough": 1 }
```

| Field | Rules |
| --- | --- |
| `tint` | `#RRGGBBAA` laid over passthrough. The alpha is how strong it is. |
| `passthrough` | 0 to 1, default 1. How much of your real room stays visible. |
| `skybox` | Equirectangular `.jpg`, `.png` or `.webp` around you. |
| `model` | A `.glb` model placed in the room. |
| `ambientSound` | `.ogg` or `.mp3`, looped. |

At least one of `tint`, `skybox` or `model` is required. Launcher 0.1 applies `tint` and
`passthrough`. `skybox`, `model` and `ambientSound` are part of the format and handed to the
launcher, but not drawn yet, so for now build moods from tints.

## Palm actions

A button in the palm menu. Exactly one of:

```json
{ "id": "open-settings", "label": "Pomodoro", "icon": "icon.png", "opens": "settings" }
{ "id": "quick", "label": "Quick timer", "command": "start-quick" }
```

`opens` names one of your panels. `command` sends a `command` event to your `background`
page (`spatial.on('command', ({ id }) => ...)`), starting it if needed. `label` is at most
24 characters.

## Package limits

At most 1000 files and 20 MB unpacked. Hidden files (starting with `.`), `dist/` and
`node_modules/` are left out by `spk pack`.
