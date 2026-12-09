# Community plugin list

`index.json` is the list every headset's plugin browser shows under **Discover**. It starts
empty: your plugin can be the first.

To add yours, follow [docs/plugins/publishing.md](../docs/plugins/publishing.md). In short:
pack it with `node plugins/tools/spk.mjs pack`, attach the zip to a GitHub release, and open a
pull request adding its entry here. CI runs `spk check-index` on every change.
