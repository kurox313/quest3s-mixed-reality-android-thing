# Plugin starter kit

This folder is a complete, working plugin. Copy it and change it.

```
node plugins/tools/spk.mjs new my-plugin     # copies this folder and sets a new id
node plugins/tools/spk.mjs serve my-plugin   # opens it in a fake launcher in your browser
```

| File | What it is |
| --- | --- |
| `manifest.json` | Name, id, permissions, and what the plugin adds (widgets, panels, palm-menu buttons, themes, environments). |
| `widget.html` + `widget.js` | The counter widget. Plain HTML and JavaScript, no build step. |
| `settings.html` | A panel, opened from the palm menu button. |
| `style.css` | Your styles. Use the `--sp-*` variables so you follow the user's theme. |
| `icon.png` | Shown in the plugin browser and on the palm menu (PNG works everywhere; SVG only in the plugin browser). |

Before you edit, change `id` in `manifest.json` to something that is yours,
like `io.github.<your-github-name>.<plugin>` (lowercase letters and digits only).

Full guide: [docs/plugins/README.md](../../docs/plugins/README.md).
