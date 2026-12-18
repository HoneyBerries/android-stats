# Overnight plan: android-stats

Audit of commit `ad71204`. CLAUDE.md is authoritative and wins over anything here.

**Rules for every task**
- Build: `./gradlew :app:assembleDebug`. Tests (from T27 on): `./gradlew :app:testDebugUnitTest`.
- Delegated (Haiku) tasks touch only the files they list and do **not** run Gradle. The orchestrator builds after each task.
- Tasks marked **MAIN-SESSION** touch the manifest, Gradle files or CLAUDE.md and are done by the orchestrator.
- Keep the code style: KDoc on every function, short comments, `Locale.US` in every `String.format`, no new dependencies.
- `details["status"]` is only for the "unavailable" message. Numeric side readings go in `Sample.extras`, not in parsed strings.
- Unit tests run on the plain JVM. Code under test must not call `android.*` or Compose. That is why several tasks below move logic into `internal` top-level pure functions.
- JUnit 4 (`libs.junit`) is already a `testImplementation`, so tests need no build changes.

Line numbers are from `ad71204`. They move once earlier tasks land, so search for the quoted code.

---

## Priority 1: bugs, edge cases, reliability

### T01 [P1] SampleHub: a module that throws once stays dead until restart
- **Files:** `app/src/main/java/net/honeyberries/stats/core/SampleHub.kt`
- **Problem:** `module.samples(...).catch { emit(errorSample) }` (≈L72-76) ends that module's flow after the first exception. `combine` then shows the error sample until the whole pipeline restarts.
- **Goal:**
  1. Replace `.catch` with `.retryWhen { cause, _ -> emit(<same error Sample>); delay(config.intervalMs); true }`. Rethrow if `cause is CancellationException`.
  2. Move the `runningFold` body into a pure function: `internal fun foldSample(state: ModuleUiState, sample: Sample, historySize: Int = HISTORY_SIZE): ModuleUiState`. It must not write to `savedStates`; the caller does that in `.also {}`. Make `HISTORY_SIZE` `internal const`.
- **Verify:** the build passes. Behaviour is unchanged, apart from modules now recovering. T29 tests `foldSample`.

### T02 [P1] SettingsRepository: a corrupt DataStore crashes the app; unknown ids get through
- **Files:** `app/src/main/java/net/honeyberries/stats/settings/SettingsRepository.kt`
- **Problem:** `settings` (≈L139) has no `.catch`, so an `IOException` from a corrupt or unreadable prefs file crashes every collector (UI, service, widgets). Ids saved in `order`/`enabled` that are no longer in `ALL_MODULE_IDS` pass straight through. The bottom bar in `MainActivity` and `enabledInOrder` would then show unknown ids.
- **Goal:**
  1. Put `.catch { if (it is IOException) emit(emptyPreferences()) else throw it }` before `.map`.
  2. Filter both lists to known ids: `order = (saved + ALL_MODULE_IDS).distinct().filter { it in ALL_MODULE_IDS }`, `enabled = ... .filter { it in ALL_MODULE_IDS }.toSet()`.
  3. Move the comma-list parsing out of the class as `internal fun parseIdList(raw: String?): List<String>?`, so tests can reach it (null input returns null, which means "use the default").
- **Verify:** the build passes. The defaults and the "empty string = none enabled" behaviour stay the same.

### T03 [P1] MainActivity: the system Back gesture leaves the app from every sub-page
- **Files:** `app/src/main/java/net/honeyberries/stats/MainActivity.kt`
- **Problem:** navigation is a `route` state variable (≈L127) with no `BackHandler`. Back on a module detail page, on Settings or on Device support closes the activity instead of going back.
- **Goal:** in `MainScaffold`, add `BackHandler(enabled = backTarget != null) { route = backTarget!! }` (`androidx.activity.compose.BackHandler`, which is already available through activity-compose).
- **Verify:** the build passes. On the emulator, Back goes detail → Overview, Settings → Overview and Device support → Settings, and exits only from Overview.

### T04 [P1] StatsService: startForeground can throw, sticky restarts ignore the settings, notification numbers depend on locale
- **Files:** `app/src/main/java/net/honeyberries/stats/service/StatsService.kt`
- **Problems:**
  - `startForeground(...)` (≈L61) can throw `ForegroundServiceStartNotAllowedException` (API 31+, e.g. on a `START_STICKY` restart from the background) or `SecurityException`. Either one crashes the process.
  - On a sticky restart (`intent == null`) the service comes back even if the user has since turned the notification off or revoked POST_NOTIFICATIONS.
  - `valueText()` (≈L152-164) uses `"%.1f".format(...)` with the default locale (a comma decimal separator in many locales) and copies the formatting logic from `ui/Widgets.kt`.
- **Goal:**
  1. Wrap `startForeground` in try/catch (`Exception`). On failure, `stopSelf()` and return `START_NOT_STICKY`.
  2. In `onStartCommand`, after `startForeground` succeeds, launch on `scope`: read `SettingsRepository(applicationContext).settings.first().notificationEnabled`. If it is false, `stopSelf()`.
  3. Change `valueText` to `sample.value?.let { formatWithUnit(it, sample.unit) }` (import `net.honeyberries.stats.ui.formatWithUnit`). Keep "…" and "n/a".
- **Verify:** the build passes. The notification still shows `CPU 12%  ·  Memory 54% …`, and network values use `KB/s`/`MB/s` with a dot decimal.

### T05 [P1] Summary widget: one failing updateAll skips the rest; labelFor duplicates moduleTitle; network shows "n/a" while it measures
- **Files:** `app/src/main/java/net/honeyberries/stats/widget/StatsWidget.kt`
- **Problems:**
  - In `updateStatsWidgets` (≈L78-85), if one `updateAll` throws, every widget after it is skipped.
  - `labelFor` (≈L172) copies `settings.moduleTitle`.
  - `ModuleRow` shows "n/a" for the network's first sample, which is null because it is still measuring, not because it is unsupported.
  - `ModuleRow` hard-codes `"${value.roundToInt()}%"` for every non-network module. This breaks any non-% module, such as T22's thermal module.
- **Goal:**
  1. Wrap each `updateAll` in its own `runCatching { }`.
  2. Delete `labelFor` and use `moduleTitle(state.id)`.
  3. The value text is "…" when `value == null` and `details` has no `"status"`, and "n/a" when there is a status. When there is a value: use `formatRate` for unit `"B/s"`, `"${roundToInt()}%"` for `"%"`, and otherwise `"${roundToInt()} ${unit}"`.
  4. Base the progress-bar branch on `unit == "%"`, not on `!isNetwork`.
- **Verify:** the build passes. The summary widget looks the same as before for the 5 existing modules.

### T06 [P1] BatteryModule: hidden-API reflection and static sysfs reads run on every sample; an exception kills the module
- **Files:** `app/src/main/java/net/honeyberries/stats/modules/BatteryModule.kt`
- **Problems:**
  - `designCapacityMah()` (≈L262) builds a `PowerProfile` by reflection, which parses the framework XML on **every** sample (every 1-5 s).
  - `charge_full_design`, `manufacturing_date` and `first_usage_date` never change but are read from sysfs every sample.
  - `readBattery` has no try/catch, so any unexpected exception ends the flow (see T01).
  - `designMah` is parsed back out of a formatted string (`details["design capacity"]?.substringBefore(" ")`, ≈L177), which goes against CLAUDE.md.
- **Goal:**
  1. Add `private val designCapacity: Double? by lazy { designCapacityMah() }` and lazies for the static sysfs values (`charge_full_design`, `manufacturing_date`, `first_usage_date`). Keep `charge_full` and `cycle_count` live.
  2. Keep the design capacity in mAh as a local `Double?`, and stop parsing the details string.
  3. In the `samples` loop, wrap `readBattery(bm)` in try/catch and emit `Sample(now, null, "%", mapOf("status" to "Battery info not available"))` on failure.
- **Verify:** the build passes. The battery detail page shows the same rows as before.

### T07 [P1] CpuModule: offline (hot-plugged) cores are missed; extract the pure math
- **Files:** `app/src/main/java/net/honeyberries/stats/modules/CpuModule.kt`
- **Problem:** `(0 until Runtime.getRuntime().availableProcessors())` (≈L76) counts only cores that are **online**. Phones often switch big cores off, so cluster labels and indices shift (e.g. cores 6-7 disappear).
- **Goal:**
  1. Add `internal fun parseCpuList(text: String): List<Int>`, which parses the kernel format `"0-3,5,7-8"` (it ignores whitespace and returns an empty list on garbage).
  2. Get the core indices from `/sys/devices/system/cpu/possible` (fall back to `present`, then to `availableProcessors()`). Cache the list in a `lazy`, because it never changes.
  3. Turn `positionOf` into `internal fun clockPosition(curKhz: Double?, minKhz: Double?, maxKhz: Double?): Double?` (the same maths: `(cur-min)/(max-min)`, `cur/max` when `max <= min`, clamped to 0..1).
  4. Make `formatMhz` and `coreRange` `internal` top-level functions.
  5. An offline core (whose `scaling_cur_freq` cannot be read) is already skipped by `readable`. Keep that behaviour.
  6. `FORCE_UNAVAILABLE` stays `false`.
- **Verify:** the build passes. On the emulator the CPU still reads 0% (fake clocks) and per-core rows appear. T28 tests these functions.

### T08 [P1] NetworkModule: extract the rate maths
- **Files:** `app/src/main/java/net/honeyberries/stats/modules/NetworkModule.kt`
- **Problem:** the rate maths (≈L76-89) are inline and untested. A counter reset is clamped, but the `UNSUPPORTED` (-1) check runs only on the current reading: if the previous reading was -1, `rx - (-1)` gives a wrong positive spike.
- **Goal:** add `internal fun bytesPerSecond(prev: Long, cur: Long, seconds: Double): Double?`. It returns null when `seconds <= 0`, when either value is `< 0`, or when the result is not finite; it returns `0.0` when `cur < prev` (counter reset), and otherwise `(cur - prev) / seconds`. Use it for download and upload. Leave the formatting to T12.
- **Verify:** the build passes. Network speeds still show on the emulator (generate traffic with `adb shell ping` or a browser).

### T09 [P1] Dashboard shows "Not available on this device" while network is just measuring
- **Files:** `app/src/main/java/net/honeyberries/stats/ui/Widgets.kt`
- **Problem:** the network's first sample is `value = null` with **no** `status`, because it needs two readings. `StyledValue` (≈L231) treats any null value as unavailable and shows the "Not available on this device" card for one interval at every start. `ModuleWidget` already tells the two cases apart.
- **Goal:** in `StyledValue`, when `value == null` and `"status" !in sample.details`, show `Text("Measuring…")` in the same style as "Waiting for data...". Keep `Unavailable(sample)` for when the status is present.
- **Verify:** the build passes. Open the Network page: it shows "Measuring…" for about 2 s, then the speed, and never the unavailable card.

### T10 [P1] Detail icons never match the network rows
- **Files:** `app/src/main/java/net/honeyberries/stats/ui/Colors.kt`
- **Problem:** `iconForDetail` (≈L69-76) checks `"download"`/`"upload"`, but NetworkModule writes `"Download"`/`"Upload"`, so the arrows never appear.
- **Goal:** compare on `key.lowercase()` (and keep the `cpu\d+` regex). Also hoist the regex into a `private val CORE_KEY = Regex("cpu\\d+")` so it is not recompiled on every row.
- **Verify:** the build passes. The Network detail page shows ↓/↑ icons on the Download and Upload rows.

### T11 [P1] The "Grant access" button can crash on some devices
- **Files:** `app/src/main/java/net/honeyberries/stats/ui/Dashboard.kt`
- **Problem:** `UsageAccessCard` (≈L258-265) calls `startActivity(Intent(ACTION_USAGE_ACCESS_SETTINGS, "package:..."))`. Some OEM builds have no activity for the `package:` data, which throws `ActivityNotFoundException`.
- **Goal:** try the intent with data. On `ActivityNotFoundException`, retry without data, and if that also fails, show a `Toast` ("Open Settings › Apps › Special access › Usage access").
- **Verify:** the build passes. On the emulator the button still opens the usage access screen.

---

## Priority 2: cleanup and consistency (incremental only)

### T12 [P2] One set of byte, rate and size formatters
- **Files:** new `app/src/main/java/net/honeyberries/stats/core/Format.kt`; `modules/NetworkModule.kt`, `modules/RamModule.kt`, `modules/StorageModule.kt`, `ui/Widgets.kt`, `widget/WidgetCommon.kt`
- **Problem:** there are three different `formatRate`s (NetworkModule ≈L156, ui/Widgets.kt L66, widget/WidgetCommon.kt L168), two `formatGb`s (Ram, Storage) and one `formatBytes`. They round differently, so the same speed shows differently on the detail page, the widget and in the notification.
- **Goal:**
  1. `core/Format.kt` holds pure functions (no android imports): `formatBytes(bytes: Long)`, `formatRate(bytesPerSec: Double)` (copy the **ui/Widgets.kt** version, which uses abs, rounds below 1 to "0 B/s" and goes up to GB/s) and `formatGb(bytes: Long, wholeFrom: Double)` (one decimal below `wholeFrom`, whole numbers from it up).
  2. Delete the private copies in the three modules and call the core ones. RAM keeps `wholeFrom = 10.0` and Storage keeps `100.0`, so the output does not change.
  3. `ui/Widgets.kt formatRate` and `widget/WidgetCommon.kt formatRate` become one-line delegates (or are removed, with call sites importing `core.formatRate`). CLAUDE.md names `formatRate` in WidgetCommon, so keeping a delegate there is the simplest option.
- **Verify:** the build passes. `grep -rn "fun formatRate\|fun formatGb\|fun formatBytes"` shows only `core/Format.kt` (plus the delegates, if kept).

### T13 [P2] The Storage widget parses the "Space" string
- **Files:** `modules/StorageModule.kt`, `widget/StorageWidget.kt`
- **Problem:** `StorageWidget` (≈L68-79) runs `Regex("(.+) free of (.+)")` on `details["Space"]`, which CLAUDE.md forbids ("Don't parse the formatted strings in details").
- **Goal:** StorageModule adds `extras = mapOf("freeBytes" to free.toDouble(), "totalBytes" to total.toDouble())`. StorageWidget formats those with `core.formatGb` (T12) as "Free space" / "Capacity" rows. Remove the regex.
- **Depends on:** T12.
- **Verify:** the build passes. A medium Storage widget still shows the Free space and Capacity rows.

### T14 [P2] The battery "charging" flag is a string in `details`
- **Files:** `modules/BatteryModule.kt`, `ui/Widgets.kt` (`severity()`, ≈L121), `ui/Dashboard.kt` (detail filter, ≈L185), `widget/BatteryWidget.kt` (≈L49)
- **Problem:** `details["charging"] = "true"` is a machine flag smuggled into the display map. Every reader has to filter it out or compare strings.
- **Goal:** BatteryModule emits `extras = mapOf("charging" to if (charging) 1.0 else 0.0)` and no longer writes `details["charging"]`. Readers use `sample.extras["charging"] == 1.0`. Dashboard filters only `"status"`.
- **Depends on:** T06 (same file; do T06 first).
- **Verify:** the build passes. Battery shows green while charging on the emulator (`adb shell dumpsys battery set ac 1`, reset with `adb shell dumpsys battery reset`).

### T15 [P2] Small consistency fixes in the UI files
- **Files:** `ui/Dashboard.kt`, `ui/SettingsScreen.kt`, `probe/ProbeScreen.kt`
- **Goal:**
  1. The CPU "Clock speed" subtitle is duplicated in `ModuleCard` and `ModuleDetailScreen` (Dashboard ≈L89-97, ≈L135-141). Move it into one `@Composable private fun ModuleTitle(id: String, style: TextStyle)`.
  2. Replace `DisplayStyle.values()` and `ThemeMode.values()` with `.entries` (SettingsScreen ≈L156, ≈L273).
  3. Replace the deprecated `Icons.Filled.ArrowBack` with `Icons.AutoMirrored.Filled.ArrowBack` (ProbeScreen ≈L70).
- **Verify:** the build passes with no new warnings for these lines. The UI looks the same.

---

## Priority 3: targeted polish, UX and accessibility

### T16 [P3] Accessibility: cards, charts and widget images
- **Files:** `ui/Widgets.kt`, `ui/Dashboard.kt`, `widget/WidgetCommon.kt`
- **Goal:**
  1. `StatCard`: when `onClick != null`, use `clickable(role = Role.Button, onClick = ...)`.
  2. `ModuleCard`: put `Modifier.semantics(mergeDescendants = true) { contentDescription = "<title>, <value text>" }` on the card, so TalkBack reads "CPU, 43%" and not the separate pieces. The `StatCard` `modifier` parameter is the place to add it.
  3. `LineChart`: `Modifier.semantics { contentDescription = "History chart, min X, max Y" }` (using `formatWithUnit`).
  4. `StatusDot`: give it `contentDescription` "Status" or mark it decorative with `clearAndSetSemantics {}`. Pick one and keep it consistent.
  5. Glance `GraphImage` and `RingGauge` take a `contentDescription: String? = null` parameter and pass it to `Image`. The callers in this file need no changes.
- **Verify:** the build passes. Optional: `adb shell uiautomator dump` shows the content descriptions.

### T17 [P3] The "Speed" style makes no sense for percent modules
- **Files:** `settings/SettingsRepository.kt`, `ui/SettingsScreen.kt`
- **Problem:** every module offers `DisplayStyle.SPEED`, which draws a ↓ arrow (meant for network) next to CPU, RAM or battery values.
- **Goal:**
  1. Add `fun allowedStyles(id: String): List<DisplayStyle>`: every style for `"network"`, everything except `SPEED` for the rest.
  2. `AppSettings.styleFor` falls back to `defaultStyle(id)` when the saved style is not allowed. The settings parsing applies the same rule.
  3. The SettingsScreen chips iterate `allowedStyles(id)`.
- **Depends on:** T02 (same file).
- **Verify:** the build passes. CPU settings show 5 chips and Network shows 6.

### T18 [P3] Denied notification permission gives no feedback
- **Files:** `ui/SettingsScreen.kt`
- **Problem:** if POST_NOTIFICATIONS is denied (or "don't ask again" is set), the switch flips back silently (≈L106-108). The switch's `checked` also calls `checkSelfPermission` during composition, so it does not refresh after the user returns from system settings.
- **Goal:**
  1. When `granted == false`: show a Toast "Notifications are blocked for Stats" and open `Settings.ACTION_APP_NOTIFICATION_SETTINGS` with `EXTRA_APP_PACKAGE` (wrapped in a try/catch for `ActivityNotFoundException`).
  2. Re-check the permission on `Lifecycle.Event.ON_RESUME` (`LocalLifecycleOwner` + `DisposableEffect`, or `LifecycleResumeEffect` if the lifecycle-runtime-compose version allows; otherwise the DisposableEffect observer) and keep the result in a `mutableStateOf`.
- **Verify:** the build passes. On API 33+: deny the permission, see the toast and the settings screen. Grant it there, return, and the switch can be turned on.

### T19 [P3] Device support page: no loading state
- **Files:** `probe/ProbeScreen.kt`
- **Problem:** while `runProbe` runs (≈L47-49), the list is empty and gives no hint. Re-run gives no feedback either.
- **Goal:** add a `running` state. Show a `LinearProgressIndicator` while it is true, and disable "Re-run" and "Copy report" while running or when the results are empty. Also show a one-line summary ("23 of 41 checks readable").
- **Verify:** the build passes. Re-run shows the progress bar for a moment.

### T20 [P3] Theme flash at startup
- **Files:** `MainActivity.kt`
- **Problem:** `collectAsState(initial = AppSettings())` (≈L83) draws one frame with the default Indigo/System theme, and with every module, before DataStore loads. Users with a dark or custom palette see a flash.
- **Goal:** collect `repo.settings` as `AppSettings?` (with `initial = null`). While it is null, draw just `Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background))` inside a `StatsTheme` that follows the system dark mode, and no scaffold. DataStore loads in a few ms.
- **Depends on:** T03 (same file).
- **Verify:** the build passes. With the Dark theme chosen and the phone in light mode, cold start shows no light flash.

---

## Priority 4: features (they fit a no-root monitor)

### T21 [P4] Battery: time-to-full estimate and charging power
- **Files:** `modules/BatteryModule.kt`
- **Goal:** while charging, add `details["time to full"]` from `bm.computeChargeTimeRemaining()` (API 28+; -1 means unknown, so leave the row out), formatted as "1 h 20 min" or "35 min". Add `details["power"]` = |voltage V × current A|, formatted `"%.1f W"`, only when both readings are valid and current is not `Int.MIN_VALUE`. Put the duration formatter in `core/Format.kt` as `internal fun formatDuration(ms: Long): String` (pure, testable).
- **Depends on:** T06, T14 (same file), T12 (Format.kt).
- **Verify:** the build passes. Emulator: `adb shell dumpsys battery set ac 1`. The time-to-full row may still be missing on the emulator, which is acceptable.

### T22 [P4] New "Thermal" module (module code)
- **Files:** new `modules/ThermalModule.kt`, `modules/ModuleRegistry.kt`
- **Goal:** add `ThermalModule(context)` with `id = "thermal"` and `title = "Thermal"`. Its value is the **battery temperature in °C** (`EXTRA_TEMPERATURE / 10`), which is always readable without root, with unit `"°C"`. Details:
  - `"Thermal status"`: from `PowerManager.currentThermalStatus` (None, Light, Moderate, Severe, Critical, Emergency, Shutdown).
  - `"Headroom"`: `getThermalHeadroom(10)` × 100 formatted `"%.0f %%"`, where 100 % means throttling. It returns NaN when it is unsupported or called too often, so keep the last good value and drop the row if there never was one.
  - One row per **readable** `/sys/class/thermal/thermal_zone*/temp`, labelled by its `type` file. Values are millidegrees; skip unreadable or absurd ones (outside -20..150 °C). Scan the zones once (in a `lazy`) and re-read only the readable ones.
  - `extras["headroom"]` (a fraction) when known.
  - Value null plus `status` only when the battery broadcast is missing.

  Wrap every read in try/catch. Register it last in `allModules`.
- **Verify:** the build passes (the module is not visible until T23).

### T23 [P4] Thermal module wiring (UI, colours, widget palette)
- **Files:** `settings/SettingsRepository.kt` (`ALL_MODULE_IDS`, `moduleTitle`, `defaultStyle` → `LINE`), `ui/Colors.kt` (`accentColor` red-orange `0xFFFF5722`, `moduleIcon` `Icons.Filled.Thermostat`, `severityColor` for `"thermal"`: <35 green, 35-40 amber, 40-45 orange, >45 red, `gaugeGradient`), `ui/Widgets.kt` (`fraction()` and `LineChart` scale `"°C"` against a fixed 0..60 so bars and rings make sense), `widget/WidgetCommon.kt` (`widgetAccent`, and `severity` for thermal using the same thresholds), `widget/StatsWidget.kt` (`SummaryContent` `take(5)` → `take(6)`)
- **Goal:** Thermal appears in Settings (enabled by default for new installs; existing users who saved an enabled list must switch it on, which is fine), on the Overview, on its own detail page, in the notification line and in the Summary widget. No separate home-screen widget yet (see follow-ups).
- **Depends on:** T05, T17 (same files), T22.
- **Verify:** the build passes. On the emulator a Thermal card shows about 25 °C with a chart. The Summary widget lists 6 rows when it is large enough. `logcat` shows no `TransactionTooLarge`.

### T24 [P4] Share a module snapshot from its detail page
- **Files:** new `ui/Snapshot.kt`, `ui/Dashboard.kt`
- **Goal:**
  1. `internal fun snapshotText(state: ModuleUiState): String`. It is pure, with no android or Compose imports beyond the `ModuleUiState` data class and `formatWithUnit`. It returns the title, the current value and unit, the avg/min/max of the history, and every detail row except `status`. If `formatWithUnit` lives in a Compose-importing file, move it and `formatValue` to `core/Format.kt` first, keeping a delegate.
  2. In `ModuleDetailScreen`, add an `OutlinedButton("Share")` with the `Icons.Filled.Share` icon at the bottom. It fires `Intent.createChooser(Intent(ACTION_SEND).setType("text/plain").putExtra(EXTRA_TEXT, snapshotText(state)), null)`.
- **Depends on:** T12, T15, T16 (same files).
- **Verify:** the build passes. Tapping Share opens the chooser with readable text.

### T25 [P4] Battery alerts: settings
- **Files:** `settings/SettingsRepository.kt`, `ui/SettingsScreen.kt`
- **Goal:** add `chargeLimitAlert: Int` (0 = off, else one of 80, 85, 90, 95, 100) and `lowBatteryAlert: Int` (0 = off, else 10, 15, 20) to `AppSettings`, with DataStore keys and setters. Add a Settings section "Alerts" with two chip rows, and a caption saying "Alerts work while the live notification is on".
- **Depends on:** T17, T18, T23 (same files).
- **Verify:** the build passes. The chips save and survive an app restart.

### T26 [P4] Battery alerts: evaluation and notification
- **Files:** new `service/AlertRules.kt`, `service/StatsService.kt`
- **Goal:**
  1. Pure `internal fun evaluateAlerts(percent: Double?, charging: Boolean, chargeLimit: Int, lowLimit: Int, alreadyFired: Set<String>): Pair<List<String>, Set<String>>`. It returns the alert ids to post now and the new fired set, with hysteresis: `"charge_limit"` fires once when `charging && percent >= limit` and re-arms when unplugged; `"low_battery"` fires once when `!charging && percent <= low` and re-arms when `percent > low + 5` or when charging.
  2. StatsService: in `startCollecting`, combine `SampleHub.states` with the `SettingsRepository.settings` flow. Read the battery state from the list (`extras["charging"]` from T14), call `evaluateAlerts`, and post to a new `"alerts"` channel (`IMPORTANCE_DEFAULT`, auto-cancel, tap opens the app; ids 100/101). Keep the fired set as a field of the service.
- **Depends on:** T04, T14, T25.
- **Verify:** the build passes. Emulator: set the limit to 80, `adb shell dumpsys battery set ac 1; adb shell dumpsys battery set level 85`, and exactly one alert appears. Then `dumpsys battery reset`.

### T27 [P4] Tapping a module widget opens that module's page
- **Files:** `widget/WidgetCommon.kt`, `MainActivity.kt`
- **Goal:**
  1. `WidgetCard(route: String? = null, content)`. With a route, click with `actionStartActivity(Intent(context, MainActivity::class.java).setData("stats://module/$route".toUri()).putExtra(EXTRA_ROUTE, route).addFlags(FLAG_ACTIVITY_NEW_TASK or FLAG_ACTIVITY_CLEAR_TOP or FLAG_ACTIVITY_SINGLE_TOP))`. A unique data URI per module keeps the PendingIntents apart. `ModuleWidget.provideGlance` passes `moduleId`. The Summary widget keeps `null`, which opens the Overview.
  2. MainActivity: `const val EXTRA_ROUTE = "route"`. Keep a `mutableStateOf<String?>` request set from `onCreate(intent)` and `onNewIntent`. `MainScaffold` reads it in a `LaunchedEffect`, sets `route`, and clears the request. Unknown or disabled ids already fall back to the Overview.
- **Depends on:** T03, T20 (MainActivity), T16 (WidgetCommon).
- **Verify:** the build passes. Tapping the CPU widget while the app is in the background opens the CPU detail page. Tapping the Summary widget opens the Overview. No duplicate activity on Back.

---

## Priority 5: unit tests (`./gradlew :app:testDebugUnitTest`)

All tests go in `app/src/test/java/net/honeyberries/stats/...`, use JUnit 4 (`org.junit.Test`, `org.junit.Assert.*`), and touch no android APIs. You may delete `ExampleUnitTest.kt` once real tests exist.

### T28 [P5] Formatter tests
- **Files:** new `app/src/test/java/net/honeyberries/stats/core/FormatTest.kt`
- **Cases:** `formatRate`: 0, 0.4, 512, 1023.9, 1024, 1.5 MiB, 2 GiB, a negative input (abs). `formatBytes`: the unit boundaries. `formatGb`: both `wholeFrom` thresholds. `formatDuration` (T21): 0, 59 s, 35 min, 1 h 20 min. `formatWithUnit` if it was moved to core in T24: "%" rounding (43.02 → "43%", 7.5 → "7.5%"), "B/s", "°C", zero.
- **Depends on:** T12 (and T21 and T24 for their parts).
- **Verify:** `./gradlew :app:testDebugUnitTest` passes.

### T29 [P5] CPU and network maths tests
- **Files:** new `app/src/test/java/net/honeyberries/stats/modules/CpuMathTest.kt`, `.../modules/NetworkRateTest.kt`
- **Cases:**
  - `parseCpuList`: "0-7", "0-3,6-7", "0,2,5", " 0-3\n", "", "garbage".
  - `clockPosition`: mid-range, cur < min (clamps to 0), cur > max (clamps to 1), min == max, null cur, null max, null min (treated as 0).
  - `coreRange`: single, contiguous, gapped.
  - `formatMhz`: 999.6 → "1000 MHz"? (pin down whatever the current behaviour is), 2400 → "2.40 GHz".
  - `bytesPerSecond`: normal, counter reset → 0, seconds 0 → null, negative prev → null.
- **Depends on:** T07, T08.
- **Verify:** the tests pass.

### T30 [P5] SampleHub fold tests
- **Files:** new `app/src/test/java/net/honeyberries/stats/core/SampleHubFoldTest.kt`
- **Cases:** a null value keeps the history but updates the sample; history is capped at `HISTORY_SIZE` (feed 70 samples and expect the last 60 in order); extras build per-key histories, also capped; a key missing from one sample keeps its old history.
- **Depends on:** T01. (`ModuleUiState` is in `ui/DashboardViewModel.kt`; the data class itself is pure. If importing it pulls Compose into the test classpath, that is fine, because the classes are not touched at runtime.)
- **Verify:** the tests pass.

### T31 [P5] Settings parsing, alert rules and snapshot tests
- **Files:** new `app/src/test/java/net/honeyberries/stats/settings/SettingsParseTest.kt`, `.../service/AlertRulesTest.kt`, `.../ui/SnapshotTest.kt`
- **Cases:**
  - `parseIdList`: null, "", "cpu,,ram", " cpu ".
  - `allowedStyles` and `styleFor` fallback (a saved SPEED on cpu gives LINE).
  - `evaluateAlerts`: fires once, does not repeat, re-arms after unplugging, low-battery hysteresis, limit 0 = off.
  - `snapshotText`: contains the title and value, excludes `status`.
- **Depends on:** T02, T17, T26, T24.
- **Verify:** the tests pass.

### T32 [P5] MAIN-SESSION: update the docs
- **Files:** `CLAUDE.md`, `README.md`
- **Goal:** replace "There are no unit tests yet" with the test command and the rule that pure logic lives in `internal` top-level functions. Add `thermal` to the module ids, document `extras` keys (`upload`, `charging`, `freeBytes`, `totalBytes`, `headroom`), the widget deep link (`EXTRA_ROUTE`) and the alerts. Mention the thermal module in the README feature list.
- **Verify:** this is docs only.

---

## Suggested execution order and file groups

| Batch | Tasks | Main files |
|---|---|---|
| A | T01, T02, T03, T04, T05 | SampleHub, SettingsRepository, MainActivity, StatsService, StatsWidget |
| B | T06, T07, T08 | BatteryModule, CpuModule, NetworkModule |
| C | T09, T10, T11 | Widgets.kt, Colors.kt, Dashboard.kt |
| **Opus review 1** | | |
| D | T12, T13, T14, T15 | Format.kt, modules, widgets, UI |
| E | T16, T17, T18, T19, T20 | UI polish |
| **Opus review 2** | | |
| F | T21, T22, T23, T24 | battery, thermal, share |
| G | T25, T26, T27 | alerts, widget deep link |
| **Opus review 3** | | |
| H | T28-T31, T32 | tests, docs, final review |

Tasks inside A, B and C touch separate files and can run in parallel, as long as Gradle is not run by the subagents. From D on, the tasks share files: run them one after another.

## Follow-ups that need the owner's input (do not implement overnight)
1. **Battery current units:** some devices report `CURRENT_NOW` in mA, not µA, so "0 mA" shows. A magnitude heuristic is guesswork, so it needs a real device.
2. **Dedicated Thermal home-screen widget:** needs the full new-widget checklist (manifest receiver, xml info, string). It is easy, but it is a product decision.
3. **Quick Settings tile** to toggle the live notification: Android 14+ limits starting a foreground service from a tile click, so it needs testing on a device.
4. **Persist history across process death** (a small file in `filesDir`): it would let graphs survive reboots, but adds I/O and a format to maintain.
5. **Real-device CPU validation:** the CPU clock-position maths have only run on the emulator (fake 1 kHz clocks).
6. **Release R8 and the PowerProfile reflection:** it is framework code, so it is probably safe, but check that a release build still shows the design capacity.
7. **Alerts only run while StatsService runs with the screen on.** Background alerts would need a separate receiver for `ACTION_BATTERY_CHANGED`, which cannot be registered in the manifest, or a WorkManager job, which means a new dependency.
