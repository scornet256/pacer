# Pacer

A native Android running app for interval training. It times your run and walk blocks with alarms, records the
route with GPS, detects breaks by itself, and shows every run on an OpenStreetMap map with pace graphs.
Your data stays on your phone.

| Run | Live run | History |
| --- | --- | --- |
| ![Run tab with schedules](docs/screenshots/run.png) | ![Live run with the schedule countdown](docs/screenshots/live.png) | ![Run history](docs/screenshots/history.png) |

| Run details | Graphs | Stretching | Settings |
| --- | --- | --- | --- |
| ![Run with its route on the map](docs/screenshots/detail.png) | ![Pace, cadence and elevation graphs](docs/screenshots/graphs.png) | ![Stretch during a break](docs/screenshots/stretch.png) | ![Settings](docs/screenshots/settings.png) |

## Features

- **Interval schedules**, such as 7 × 3:30 run / 1:30 walk, with optional warm-up and cool-down. A countdown on
  the screen and on the lock screen, a rising tone to run, a falling tone to walk, and ticks in the last seconds.
- **Recording in the background**: GPS once a second, steps for cadence, with the screen off and the phone in your
  pocket. An ongoing notification (a Live Update on Android 16) with a Break / Resume button.
- **Automatic breaks**: walking or standing still counts as a break, detected from cadence and speed. Manual
  Break / Resume works too.
- **Run details**: the route on an OpenStreetMap map (running solid, walking dashed), stats, pace (or speed),
  cadence and elevation graphs with the breaks shaded, intervals and splits.
- **Stretching tips** during breaks, with animated figures. Can be turned off.
- **Health Connect**: optionally share finished runs, so Google Fit and other apps see them.
- **Export** of all runs as JSON, in a format ready for a future sync server ([docs/sync.md](docs/sync.md)).
- Light and dark theme, metric or imperial, pace or speed, 24-hour or 12-hour clock.
- Runs survive a crash: the run in progress is saved every few seconds.
- Settings shows when a newer release is available, with a link to download it.

The coach (suggestions to change your schedule or pace based on earlier runs) comes next; see
[docs/plan.md](docs/plan.md).

## Install

Download `pacer-X.Y.Z.apk` from the [latest release](https://git.simoncor.net/simon/pacer/releases/latest) on the
phone and open it, or from a laptop:

```sh
adb install -r pacer-X.Y.Z.apk
```

Requires Android 10 or newer and Google Play services. Built and tested for Android 16 (Motorola Edge 70).

Tip: set Pacer's battery use to *Unrestricted* in the app settings, so the phone never pauses a long run.

## Permissions

| Permission | Why |
| --- | --- |
| Precise location | Record the route and distance. Only while a run is recorded. |
| Physical activity | Count steps for cadence and break detection. |
| Notifications | The run notification on the lock screen. |
| Health Connect (write) | Only when sharing is turned on: exercise, route and distance. Pacer never reads health data. |

## Privacy

Runs are stored only on the phone. Pacer has no account and sends nothing to a server. The only network traffic is
for map tiles from [OpenFreeMap](https://openfreemap.org), and a check for the latest release on this repo when you
open Settings. Health Connect sharing and JSON export happen only when you turn them on.

## Build

No local JDK or Android SDK is needed; everything runs in the Android SDK image through Docker:

```sh
tools/gradle-docker ktlintCheck lintDebug testDebugUnitTest assembleDebug   # checks + debug APK
tools/emulator start                                                         # headless Android 16 emulator
tools/emulator adb install -r /src/app/build/outputs/apk/debug/pacer-0.0.0-dev-debug.apk
tools/emulator adb exec-out screencap -p > screen.png
tools/emulator stop
```

The debug build installs next to the release app (`net.simoncor.pacer.debug`).

## Stack

- Kotlin, Jetpack Compose, Material 3: Android only, no cross-platform layer
- A foreground location service with the fused location provider and the step detector
- MapLibre Native with OpenStreetMap vector tiles from OpenFreeMap
- Room for runs and track points, DataStore for settings and schedules
- Health Connect client for sharing runs

## Releases

A tag `vX.Y.Z` builds the signed release APK in Woodpecker and publishes a release with:

- `pacer-X.Y.Z.apk`, signed with the Pacer release key
- `pacer-vX.Y.Z-sbom.cyclonedx.json`: the dependencies in the APK, from the CycloneDX Gradle plugin
- `pacer-vX.Y.Z-sbom.spdx.json`: the same SBOM converted to SPDX by syft

Dependency updates come from Renovate.
