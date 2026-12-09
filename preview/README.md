# Roomtop preview

Try Roomtop on a computer, without a headset. It shows the launcher in a pretend room in
Chrome (or Edge, or Firefox): the home window, windows you can move and resize, snapping to
walls and desks, cinema mode, room moods, themes, the palm menu, and **every real plugin**,
running against the same `spatial` API as on the headset.

Meta's own [Spatial Simulator](https://developers.meta.com/horizon/documentation/android-apps/spatial-sim-overview/)
only runs flat 2D Android apps, so it can't open Roomtop. This preview fills that gap.

## Start it

You need [Node.js](https://nodejs.org) 20 or newer. Nothing else to install.

```
node preview/server.mjs
```

Then open <http://localhost:5180> in Chrome. On Windows you can also double-click
`preview/start-preview.cmd`.

To try your own plugins too, point it at their folder (a plugin folder, or a folder of them):

```
node preview/server.mjs --plugins ../my-plugins
```

Plugin files reload by themselves when you save them.

## Controls

| Do this | To |
| --- | --- |
| Drag empty space | Look around |
| <kbd>W</kbd> <kbd>A</kbd> <kbd>S</kbd> <kbd>D</kbd> or arrow keys | Walk |
| Drag the bar under a window | Move it. Scroll while dragging to push it away or pull it closer. Let go near a wall or desk to snap onto it. |
| Drag a window's bottom right corner | Resize it |
| ✕ under a window | Close it |
| ⋯ under a window | Cinema mode (big, room dimmed, others hidden). <kbd>Esc</kbd> leaves. |
| <kbd>Tab</kbd> or the ✋ button | Palm menu: home, gather windows, cinema, room moods, themes, plugin buttons |
| <kbd>H</kbd> | Bring the home window in front of you |
| Room picker (top left) | Switch rooms. Each room keeps its own layout, like on the headset. |

Layouts, settings and plugin storage are saved in the browser, so a reload brings everything back
where you left it. "Reset storage" in the palm menu clears them.

## What is different from the headset

- No passthrough camera, hands, controllers or room scan: the room is drawn, and the mouse
  stands in for your hands.
- Quest apps can't run here, so app tiles only say what would open.
- Many websites refuse to be shown inside other pages on a computer, so some website windows stay
  blank. On the headset they open normally.
- The plugin browser (`plugins/system`) needs launcher-only rights and is left out.
- Your computer keyboard types into fields directly instead of Roomtop's floating keyboard.

## How it works

`server.mjs` serves the page and every plugin from its own origin
(`http://<plugin>.plugin.localhost:5180/`), with the same Content-Security-Policy the headset
sends, so a plugin that works here behaves the same there. `math.js` holds the geometry (camera,
rays, placement, snapping). `preview.js` draws the room with CSS 3D transforms, which is what
lets real plugin pages run inside the windows, and answers the plugin bridge calls like
`pluginhost` does on the headset.

Tests: `node --test preview/test/*.test.mjs`.
