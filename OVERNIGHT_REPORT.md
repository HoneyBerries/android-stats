# Overnight report

- **Branch:** `claude/magical-ptolemy-uo7bd7` (this environment required that branch name instead of `overnight/polish-and-features`; nothing touched `main`).
- **Starting commit:** `ad71204` (inspect with `git diff ad71204..HEAD`, undo with `git reset --hard ad71204` on a copy of the branch).
- **Plan:** `OVERNIGHT_PLAN.md` (T01–T32, written by an Opus audit). Work was done by Haiku agents, batched Opus reviews found follow-up fixes (all applied).

## Results

| Check | Result |
|---|---|
| `./gradlew :app:assembleDebug` | Pass |
| `./gradlew :app:testDebugUnitTest` | Pass, 111 tests (there were none before) |
| `./gradlew :app:lintDebug` | Pass, 0 errors, warnings only (unused colour resources, outdated dependencies, `targetCell*` on API 30, missing monochrome icon). All pre-existing; I left them alone to avoid churn. |
| On a device or emulator | **Not run.** This container has no emulator or device. Everything UI or sensor related was checked by compiling and by review only. |

Setup note: the container had no Android SDK. I installed one under `/opt/android-sdk` (outside the repo) and wrote an untracked `local.properties`.

## Bug fixes
- `385b557` T01 a module that throws once now recovers instead of staying dead; pure `foldSample`
- `dd7d52c` T02 corrupt DataStore no longer crashes; unknown module ids dropped (`03e12cd` adds a `ReplaceFileCorruptionHandler`)
- `440db17` T03 system Back goes up one level instead of leaving the app
- `1d53dfd` T04 `startForeground` guarded, sticky restart honours settings, locale-safe notification numbers
- `018b732` T05 one failing widget update no longer skips the rest; Summary rows tidied
- `d75fa24` T06 battery: static reads and reflection cached, read failures caught
- `c9566ea` T07 CPU: offline cores included, pure clock math
- `d4ac816` T08 network: `bytesPerSecond` rejects unsupported counters
- `0ce597d` T09 network shows "Measuring…" instead of "Not available" on the first sample
- `c6cfd9e` T10 detail icons (↓/↑) now match on the network page
- `8c9fe29` T11 usage-access button can't crash when the settings intent is missing
- `03e12cd` review fixes: service start race, cancellation handling in widget updates and `SampleHub`
- `5f4a0ce` `1023.9 B/s` no longer prints as "1024 B/s" (unit chosen after rounding)

## Cleanup
- `d27dff7` T12 one set of formatters in `core/Format.kt`; `c2b927a` T15 shared `ModuleTitle`, `.entries`, AutoMirrored icons
- `fbc9bbe` T13 storage free/total via `extras`; `0e67b93` T14 battery `charging` flag via `extras`
- `9a9e262` T32 CLAUDE.md and README updated

## Polish and features
- `1f1be7b` T16 accessibility; `2958f8e` T17/T18 Speed style only for network and feedback when notifications are blocked; `08fccdd` T19 Device support loading state; `7009288` T20 no theme flash at startup; `bab901e` review follow-ups
- `5a1ecf9` T21 battery time-to-full and charging power
- `51bd7ca` + `e3bb281` T22/T23 new **Thermal** module (battery temperature, thermal status, throttle load, readable thermal zones), shown on the dashboard and in the Summary widget (`7e7740b` fixes found in review)
- `0a23051` T24 share a module snapshot as text
- `182e362` + `52775f4` + `2c26e25` + `b1df80b` T25/T26 battery alerts (charge limit, low battery), driven by a battery broadcast so they work with the screen off
- `79f7f47` T27 tapping a module widget opens that module's page (manifest `singleTop` added); `114d4cb` Summary rows capped by widget height, deep link ignored when replayed from Recents

## Tests
`baac773` formatters, CPU math, network rate, `SampleHub` fold; `949314f` settings parsing, thermal helpers, severity bands. Alert rules and snapshot tests came in with their features (`52775f4`, `0a23051`).

## Skipped or deliberately not done
- Opus review finding "first denial of notification permission also jumps to system settings": kept as the plan specified.
- Summary widget silently drops rows that don't fit (a freshly placed 2x2 shows about 4 of 6); no "+N more" hint yet.
- The thermal "whole degrees if under 1000" heuristic could misread a tiny millidegree value (rare, documented in code).
- Nothing was reverted; no task was blocked.

## Second round (follow-ups, decided and built)
- `8a3cdfb` Battery current: readings under 10 000 are treated as milliamps (some phones report mA). Still needs a real-device check.
- `62ba671` Thermal home-screen widget; the Summary widget shows "+N more" when modules do not fit.
- Summary widget module picker (Settings, "Summary widget" chips).
- Graph history is saved to `filesDir/history.txt` (at most once a minute) and reloaded on start if under an hour old, so graphs survive process death and short restarts.
- Quick Settings tile "Live stats" toggles the live notification. If notification permission is missing it opens the app. Starting a foreground service from a tile is untested on a device.
- Low-battery alert now uses the real charge status instead of "plugged in", so a weak charger that still drains the battery no longer blocks it.

## Decisions made
- Thermal zones: the headline value is the battery temperature and every readable zone is its own row, so no max/allowlist rule is needed.
- Alerts still need the live notification: Android does not allow a manifest receiver for battery changes, and the alternative (WorkManager) is a new dependency. Left as is and documented in Settings.

## Still needs you
1. **Real-device check** of CPU clock position, battery current units, thermal zones, alerts and the tile (all only compile-checked here).
2. Release (R8) build: check the battery design capacity still shows.
3. Alerts without the live notification (needs WorkManager or similar) if you want it.
