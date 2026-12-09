# plugins/

| Folder | What |
| --- | --- |
| [`sdk/`](sdk) | The `spatial` API every plugin page loads, the optional UI kit, and TypeScript types |
| [`starter-kit/`](starter-kit) | A complete small plugin to copy (`spk new` does it for you) |
| [`builtin/`](builtin) | Plugins that ship with the launcher: clock, weather, notes, timer, calculator, media controls, themes, room moods |
| [`system/`](system) | The plugin browser, itself a plugin with extra rights |
| [`tools/`](tools) | `spk.mjs`: new, serve, validate, pack, check-index |
| [`dev/`](dev) | The dev harness `spk serve` shows in your browser |
| [`schema/`](schema) | JSON Schema for `manifest.json` (editor autocomplete) |

Start here: [docs/plugins/README.md](../docs/plugins/README.md).

Tests: `node --test plugins/tools/test/*.test.mjs`.
