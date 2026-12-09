# Roomtop

A mixed reality home for Meta Quest 3 and 3S. Your room stays visible, and your apps, websites
and widgets float in it as windows you can grab, resize and leave exactly where you want them.
Walk away, reboot, come back: they are still on your wall.

Built with the [Meta Spatial SDK](https://developers.meta.com/horizon/develop/spatial-sdk) in
Kotlin. Free software under the GPL-3.0 license. Community plugins are on the way.

> Working name. Roomtop is an independent project and is not affiliated with Apple or Meta.

## What it does

- **Home grid** of every app on your headset plus your favorite websites. Pin, hide and search.
  Tapping an app launches it (Quest does not let one app draw another app inside its windows).
- **Windows in your room.** Grab the handle under any window with your hand or a controller to
  move it, drag a corner to resize it, tap ✕ to close it.
- **They stay put.** Window positions are saved relative to your headset's room scan, so they
  come back to the same physical spot. Each room gets its own layout automatically, and you can
  keep several named layouts per room ("Desk", "Bed").
- **Snap to walls and desks.** Let go of a window near a wall and it lies flat on it; near a desk
  and it stands on it.
- **Cinema mode.** One tap (or a video going fullscreen) moves the window back, makes it big,
  hides the others and dims your room.
- **Palm menu.** Show your palm to open a quick menu (Home, gather windows, cinema, settings). With
  controllers, press the left menu button.
- **A keyboard that works.** Roomtop's own floating dark keyboard types into web pages and search
  boxes, or switch to the system keyboard in settings.
- **Easy on the battery.** Windows you are not looking at stop drawing (audio keeps playing), and
  the default refresh rate is 72 Hz.
- **Settings that save.** Every change is written to disk immediately.

## Install

Download the latest APK from [Releases](../../releases) (or the `roomtop-debug-apk` artifact of
the latest [build](../../actions)) and install it with SideQuest or:

```
adb install -r roomtop.apk
```

On first start, allow "spatial data" so windows can be tied to your room. If you have never set
up your room, tap "Scan your room" on the home window.

## Build it yourself

1. Install [Android Studio](https://developer.android.com/studio) (it brings JDK 17 and the Android SDK).
2. Open this folder in Android Studio and let Gradle sync.
3. Put your Quest in developer mode, connect it with a USB cable, and press Run.

From a terminal: `./gradlew assembleDebug` builds `app/build/outputs/apk/debug/app-debug.apk`.

## Try it without a headset

`node preview/server.mjs`, then open <http://localhost:5180>: the launcher and all plugins in a
pretend room in your browser. See [preview/README.md](preview/README.md).

## Contributing

Bug reports, ideas, code and plugins are all welcome. See [CONTRIBUTING.md](CONTRIBUTING.md).
