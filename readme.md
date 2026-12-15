# Pacer

A native Android running app: GPS tracking with automatic break detection, a live run on the lock screen,
OpenStreetMap route maps, a run history and pace coaching based on your own runs.

Status: planning. See [docs/plan.md](docs/plan.md) for the architecture and the build phases.

## Stack

- Kotlin, Jetpack Compose, Material 3 (Expressive): Android only, no cross-platform layer
- Foreground location service with GPS, step detector and accelerometer
- MapLibre Native with OpenStreetMap vector tiles
- Room (SQLite) for runs and track points; all data stays on the phone

## Install

Download `pacer-X.Y.Z.apk` from the latest release in this repo on the phone and open it, or from a laptop:

```sh
adb install -r pacer-X.Y.Z.apk
```

## Build

No local JDK or Android SDK is needed; everything runs in the Android SDK image through Docker:

```sh
tools/gradle-docker ktlintCheck lintDebug assembleDebug   # lint + debug APK
tools/emulator start                                       # headless Android 16 emulator, Edge 70 screen size
tools/emulator adb install -r /src/app/build/outputs/apk/debug/pacer-0.0.0-dev-debug.apk
tools/emulator adb exec-out screencap -p > screen.png
tools/emulator stop
```

A tag `vX.Y.Z` builds the signed release APK in Woodpecker and attaches it to a release. Minimum Android
version: 10 (API 29), target 16 (API 36).
