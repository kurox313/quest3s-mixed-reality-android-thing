# Contributing to Roomtop

Thanks for helping. Roomtop is a community project: bug reports, ideas, translations, code and
plugins all count.

## Reporting a bug

Open an issue with the **Bug report** template. The most useful things to include:

- Headset model and Horizon OS version (Settings > System > About).
- Roomtop version (Settings > About inside Roomtop).
- Hands or controllers, and what you did right before it went wrong.
- A log if you can: `adb logcat -s Roomtop` while reproducing.

## Suggesting a feature

Use the **Feature request** template. Say what you want to do in the headset, not only how.

## Working on the code

1. Fork the repo and create a branch.
2. Open it in Android Studio, or build with `./gradlew assembleDebug`.
3. Install on your headset with Run in Android Studio or `adb install -r`.
4. Keep pull requests focused on one change and describe how you tested it in the headset.

Every pull request is built by GitHub Actions, which also runs the unit tests.

### Where things live

| Path | What it is |
| --- | --- |
| `app/src/main/java/.../RoomtopActivity.kt` | Startup, passthrough, wiring everything together |
| `panels/` | The window manager: open, close, handles, saving, sleep, cinema mode |
| `spatial/` | Room scan, room-relative positions, wall and desk snapping |
| `systems/` | Per-frame work and the palm menu gesture |
| `keyboard/` | Roomtop's floating keyboard |
| `web/` | Browser windows |
| `ui/` | Home, settings and palm menu screens (Jetpack Compose) |
| `data/` | Settings and layouts, saved to disk on every change |
| `plugins/` | Where the plugin runtime connects to the launcher |

### Code style

Kotlin with the official style (Android Studio's default formatter). Prefer small, readable
functions and comments that say *why*.

### Things to keep in mind

- Performance matters on a headset. Avoid work every frame; throttle like `PanelManager.tick` does.
- Never block the main thread with disk or network work.
- Anything the user changes must be saved right away (`JsonStore.update`).

## Plugins

Plugins are HTML/JS packages with a manifest, run sandboxed inside windows. The plugin guide
lives in `docs/plugins/` once the plugin system lands. Share plugins by opening a pull request
to the community plugin index, or an issue with the **Plugin submission** template.

## License

By contributing you agree that your contribution is licensed under the GPL-3.0, like the rest
of the project.

## Be kind

Be respectful and patient with each other. Harassment of any kind is not welcome here.
