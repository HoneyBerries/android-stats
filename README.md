# Stats for Android

[![Build](https://img.shields.io/github/actions/workflow/status/HoneyBerries/android-stats/build.yml?branch=main&label=build&logo=github)](https://github.com/HoneyBerries/android-stats/actions)
[![Release](https://img.shields.io/github/v/release/HoneyBerries/android-stats?color=brightgreen&logo=github)](https://github.com/HoneyBerries/android-stats/releases)
[![License](https://img.shields.io/badge/license-GPL--3.0-blue.svg)](LICENSE)
[![Android](https://img.shields.io/badge/Android-11%2B-3DDC84?logo=android&logoColor=white)](https://developer.android.com/about/versions/11)
[![Kotlin](https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7F52FF?logo=kotlin&logoColor=white)](https://kotlinlang.org/)

A system monitor for Android that shows CPU, memory, storage, battery and network activity at a glance. Modules are configurable, colour-coded by severity, and available in the app, a live notification and home-screen widgets.

It requires **no root and no Shizuku**. All data comes from standard Android APIs.

## Features

- **Six modules:** CPU, Memory, Storage, Battery, Network and Thermal (battery temperature, thermal status and throttle load), each with a detail page, history chart and breakdown. A module's detail page can be shared as text.
- **Severity colouring:** values shift from green through amber and orange to red as they rise. Battery is inverted, so a low charge reads as red.
- **Configurable:** enable, disable and reorder modules; choose a display style per module (text, bar, line chart, ring, tachometer or speed); set the update interval; select a light, dark or system theme.
- **Live notification:** an optional notification with a one-line summary, expandable to one line per module. It updates only while the screen is on to conserve battery.
- **Home-screen widgets:** a Summary widget plus individual CPU, Memory, Network, Storage and Battery widgets. Widgets refresh about every 30 seconds while the notification service is running with the screen on, and roughly every 30 minutes otherwise.
- **Battery alerts:** optional notifications when charging reaches a chosen limit (80-100%) or the charge drops to a low level. They work while the live notification is on.
- **Device support report:** Settings → Device support tests which sensors and APIs your device exposes, and the report can be copied.

## CPU reading

Android blocks normal apps from reading real CPU usage (`/proc/stat` is inaccessible since Android 8). The CPU module therefore reports **clock position**: how far each core's current frequency sits between its minimum and maximum, averaged across cores. The details list the frequency of each cluster and core.

Whether frequency files are readable varies by device. Where they are not, the CPU card shows "Not available on this device". Use **Device support** to see what your device allows.

## Limitations

- **CPU usage percentage and top processes:** other apps' processes are hidden from normal apps; only root or Shizuku can read them, which this project deliberately avoids.
- **GPU load and CPU/GPU temperature:** not accessible to normal apps. Battery temperature is available.
- **Per-app network usage:** the Network module reports total device throughput only.

## Requirements

- Android 11 (API 30) or newer
- To build: Android Studio (current stable) or the Android SDK, with JDK 17 or newer

## Download

Grab the latest APK from the [Releases page](https://github.com/HoneyBerries/android-stats/releases). A release is published automatically whenever `versionName` in `app/build.gradle.kts` changes on `main`.

## Build and install

```bash
./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Alternatively, open the project in Android Studio and run it on a device or emulator. Debug builds are signed with the auto-generated debug key and are intended for testing, not distribution.

### Useful commands

```bash
./gradlew clean                                  # remove build output
./gradlew tasks                                  # list available tasks
adb devices                                      # list connected devices and emulators
adb logcat -d -s AndroidRuntime:E                # show crash logs
```

## Project structure

Built with Kotlin, Jetpack Compose (Material 3) and Jetpack Glance.

| Directory | Purpose |
|---|---|
| `core/` | Module interface and `SampleHub`, the single shared sampler used by the app, notification and widgets |
| `modules/` | One reader per metric (CPU, Memory, Storage, Battery, Network) |
| `ui/` | Screens, charts and colour rules |
| `settings/` | User preferences stored with DataStore |
| `service/` | Foreground service for the live notification |
| `widget/` | Glance home-screen widgets |
| `probe/` | Device support report |

## Status

Under active development. It has been tested on an Android emulator only, and there are no automated tests yet. Planned: threshold alerts, additional widget sizes and a custom app icon.

## License

Licensed under the [GNU General Public License v3.0](LICENSE).
