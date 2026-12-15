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

```sh
./gradlew assembleDebug
adb install app/build/outputs/apk/debug/app-debug.apk
```

Needs JDK 21 and the Android SDK (API 36). Minimum Android version: 10 (API 29).
