# CLAUDE.md

Guidance for AI coding agents working in this repo. Humans: see README.md.

## What this is
Android system monitor (Kotlin, Jetpack Compose Material 3, Glance widget). Package `net.honeyberries.stats`, minSdk 30, targetSdk 37. No root and no Shizuku, by design.

## Build and run
- Build: `./gradlew :app:assembleDebug` (output `app/build/outputs/apk/debug/app-debug.apk`).
- Install on the emulator or a phone: `adb install -r <apk>`. The SDK lives in `~/Android/Sdk` (see `local.properties`, which is not committed).
- Unit tests: `./gradlew :app:testDebugUnitTest` (JUnit 4, plain JVM, no `android.*`). Keep testable logic in `internal` top-level pure functions (formatters in `core/Format.kt`, `foldSample`, `parseCpuList`, `clockPosition`, `bytesPerSecond`, `evaluateAlerts`, `snapshotText`, `thermalLevel`, ...) and add tests next to them.
- Verify UI changes by building, installing and taking screenshots (`adb exec-out screencap -p`). Check `adb logcat -d -s AndroidRuntime:E` for crashes.

## Architecture
- `core/StatModule.kt`: `StatModule { id, title, samples(intervalMs): Flow<Sample> }` and `Sample(timestampMs, value: Double?, unit, details: Map<String,String>)`. A null `value` means unavailable; the reason goes in `details["status"]`.
- `core/SampleHub.kt`: one app-wide sampling pipeline (`states: SharedFlow<List<ModuleUiState>>`, `WhileSubscribed`). The ViewModel, the notification service and the widget all collect it so sensors are polled once. Do not add separate polling elsewhere.
- `modules/`: one file per metric plus `ModuleRegistry.kt` (`allModules(context)`). Module ids: `cpu`, `ram`, `storage`, `battery`, `network`, `thermal` (thermal has its own widget and a Summary row).
- `tile/StatsTileService.kt`: Quick Settings tile that toggles the live notification.
- `core/HistoryStore.kt`: pure encode/decode of graph history; `SampleHub` saves it to `filesDir/history.txt` (at most once a minute) and reloads it if under an hour old.
- `settings/SettingsRepository.kt`: DataStore settings (summary widget visibility, enabled modules, order, interval, per-module `DisplayStyle`, theme, notification flag).
- `ui/`: `Dashboard.kt` (cards and detail pages), `Widgets.kt` (Canvas charts and gauges, `formatWithUnit`), `Colors.kt` (`severityColor`, accents, icons), `SettingsScreen.kt`. `MainActivity.kt` does navigation with a state variable, not a navigation library.
- `service/StatsService.kt`: foreground service (`specialUse`) for the live notification; samples only while the screen is on.
- `widget/`: Glance widgets. `StatsWidget` (+ `StatsWidgetReceiver`) is the Summary; `Cpu/Ram/Network/Storage/Battery/ThermalWidget` each extend `ModuleWidget` and draw only `Content()`. Shared palette, `renderGraph`/`RingGauge` bitmaps, `WidgetCard` and `formatRate` live in `WidgetCommon.kt` (separate from `ui/Colors.kt`); import them, don't copy.
- `probe/`: Device support page. `runProbe(context)` tests which sysfs files and APIs are readable.

## Gotchas
- CPU is **clock position**, not usage: `/proc/stat` is blocked for normal apps. Per core `(cur-min)/(max-min)`, averaged, unit `%`. Do not average raw MHz across clusters. `CpuModule.kt` has `FORCE_UNAVAILABLE` for testing the "not readable" state; it must be `false` when committing.
- The emulator reports fake CPU frequencies (1 kHz), so CPU reads 0% there. Real-device behaviour is unconfirmed until someone runs Device support on a phone.
- `details["status"]` is reserved for the "unavailable" message. Do not use that key for ordinary data (battery uses `State`).
- Glance has two `ColorProvider`s: `androidx.glance.color.ColorProvider(day, night)` is a function, `androidx.glance.unit.ColorProvider` is the type. `StatsWidget.kt` imports both.
- Top-process lists and real CPU usage are deliberately out of scope (need root or Shizuku).
- New widget checklist: class + `*Receiver` in `widget/`, `res/xml/<id>_widget_info.xml`, a `widget_<id>_description` string, a `<receiver>` in the manifest, and a line in `updateStatsWidgets` (StatsWidget.kt). Never rename `StatsWidgetReceiver`: that removes widgets users have already placed.
- Glance has no Canvas: graphs and rings are drawn into small bitmaps (≤480×240 px, transparent background; `RemoteViews` has a memory budget, so check logcat for `TransactionTooLarge`).
- Widgets refresh live (every 30 s) only while `StatsService` runs with the screen on; otherwise about every 30 min (`updatePeriodMillis`). History lives in `SampleHub`'s process-level `savedStates` so graphs survive pipeline restarts.
- `Sample.extras` / `ModuleUiState.extraHistory` carry numeric side readings: network `"upload"`, battery `"charging"` (1.0/0.0), storage `"freeBytes"`/`"totalBytes"`, thermal `"headroom"`. Don't parse the formatted strings in `details`.
- Module widgets deep-link: `WidgetCard(route)` starts `MainActivity` with `EXTRA_ROUTE` (data URI `stats://module/<id>`); the activity is `singleTop` and handles it in `onCreate`/`onNewIntent`.
- Battery alerts (`service/AlertRules.kt`, `evaluateAlerts`) are driven by an `ACTION_BATTERY_CHANGED` receiver inside `StatsService` (a broadcast, not a second polling pipeline) so they work with the screen off, but only while the service runs.

## Conventions
- Keep code simple and well commented.
- Add dependencies through `gradle/libs.versions.toml`.
- Edit the manifest and build files in the main session; keep delegated tasks to their own files.
- For long, large tasks, prefer delegating implementation work to Haiku subagents (cheaper) and review and build the result yourself. For small tasks (a few files or a quick change), just do the work in the main session.
- When delegating files in parallel, tell subagents not to run Gradle; build once in the main session afterwards.
