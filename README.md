# Stats for Android

A colourful system monitor for Android, inspired by the macOS menu bar app [Stats by exelban](https://github.com/exelban/stats). It shows CPU, memory, storage, battery and network at a glance, and you choose what to show and how it looks.

It needs **no root and no Shizuku**. Everything it shows comes from normal Android APIs.

This is my first Android project, so expect rough edges.

| Overview | Dark mode |
|---|---|
| ![Overview in light mode](docs/screenshots/overview-light.png) | ![Overview in dark mode](docs/screenshots/overview-dark.png) |

| Settings | Home-screen widget |
|---|---|
| ![Settings screen](docs/screenshots/settings.png) | ![Home-screen widget](docs/screenshots/home-widget.png) |

*Screenshots were taken on an Android emulator, so the CPU value reads 0% there.*

## What it does

- **Five modules:** CPU, Memory, Storage, Battery and Network, each with its own page, history chart and details.
- **Colour that means something:** values shift from green to amber, orange and red as they rise. Battery works the other way round, so a low battery is red.
- **Configurable:** turn modules on or off, reorder them, pick a display style for each one (text, bar, line chart, ring, tachometer or speed), change the update interval, and choose a light, dark or system theme.
- **Live notification:** an optional notification with a one-line summary, expandable to one line per module. It only updates while the screen is on, to save battery.
- **Home-screen widget:** coloured bars for each module. Add it from Settings → "Add widget to home screen". It updates live while the notification is switched on, and otherwise about every 30 minutes.
- **Device support page:** Settings → Device support tests which sensors your phone allows and lets you copy the report.

## About the CPU number

Android stops normal apps from reading real CPU usage (`/proc/stat` is blocked since Android 8). So instead of a usage percentage, the CPU module shows **clock speed**: how far each core's current frequency sits between its minimum and maximum, averaged across cores. The details list the frequency for each cluster and core.

Whether a phone lets apps read those frequency files varies by device. If yours doesn't, the CPU card says "Not available on this device". Use **Device support** to see exactly what your phone allows.

## What it can't show

- **CPU usage percentage and top processes.** Android hides other apps' processes from normal apps. Only root or Shizuku can read them, and this app deliberately avoids both.
- **GPU load and CPU or GPU temperature** (blocked for normal apps). Battery temperature works.
- **System-wide per-app network usage.** The network card shows total device traffic speed.

## Install

You need Android 11 or newer (API 30).

1. Plug in your phone with USB debugging turned on.
2. Build and install:

   ```
   ./gradlew :app:assembleDebug
   adb install -r app/build/outputs/apk/debug/app-debug.apk
   ```

   Or open the folder in Android Studio and press Run.

## Build from source

- Android Studio (current stable) or the Android SDK with JDK 17 or newer.
- Open the project folder and let Gradle sync, or run `./gradlew :app:assembleDebug`.
- Kotlin, Jetpack Compose (Material 3) and Jetpack Glance for the widget.

### Everyday commands

```bash
./gradlew :app:assembleDebug     # compile and package -> app/build/outputs/apk/debug/app-debug.apk
./gradlew clean                  # delete build output (use when builds act weird)
./gradlew tasks                  # list every available task
adb devices                      # list connected phones and emulators
adb install -r app/build/outputs/apk/debug/app-debug.apk   # install (-r replaces an existing install)
adb logcat -d -s AndroidRuntime:E                          # show crash logs
```

`:app:assembleDebug` means the `assembleDebug` task in the `app` module. A debug build is signed with an auto-generated debug key, so it is fine for testing but not for publishing.

## How it's organised

- `core/` holds the module interface and `SampleHub`, a single shared sampler that the app, the notification and the widget all read from.
- `modules/` has one reader per metric (CPU, Memory, Storage, Battery, Network).
- `ui/` has the screens, charts and colour rules.
- `settings/` stores your choices with DataStore.
- `service/` is the live notification, and `widget/` is the home-screen widget.
- `probe/` powers the Device support page.

## Status

Early and unfinished. It has been tested on an Android emulator only so far, and there are no automated tests yet. Ideas for later: threshold alerts like the macOS app's, more widget sizes, and a proper app icon.
