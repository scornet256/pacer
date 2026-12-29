# Pacer

A native Android running app for interval training. It times your run and walk blocks with alarms, records the
route with GPS, detects breaks by itself, and shows every run on an OpenStreetMap map with pace graphs.
Your data stays on your phone.

| Run | Live run | Runs |
| --- | --- | --- |
| ![Run tab with the plan ring and Start](docs/screenshots/run.png) | ![Live run: the plan ring with the block countdown](docs/screenshots/live.png) | ![List of runs](docs/screenshots/history.png) |

| Run details | Graphs | Stretching | Settings |
| --- | --- | --- | --- |
| ![Run with its route on the map](docs/screenshots/detail.png) | ![Pace, cadence and elevation graphs](docs/screenshots/graphs.png) | ![The stretches in Settings](docs/screenshots/stretch.png) | ![Settings](docs/screenshots/settings.png) |

Development happens at [git.simoncor.net/simon/pacer](https://git.simoncor.net/simon/pacer). The
[repository on GitHub](https://github.com/scornet256/pacer) is a mirror of it, with the same releases.

## Features

- **Automatic backup** to a folder, for Nextcloud and the like ([docs/sync.md](docs/sync.md))
- **Automatic break detection**
- **Debug log** ([docs/debug-log.md](docs/debug-log.md))
- **Export/Import**
- **Health Connect**
- **Interval schedules**
- **Modern ongoing notifications**
- **Recording in the background**
- **Run details**
- **Stretches**

What comes next is in [docs/plan.md](docs/plan.md).

## Install

Download `pacer-X.Y.Z.apk` from the [latest release](https://git.simoncor.net/simon/pacer/releases/latest), here or on
[GitHub](https://github.com/scornet256/pacer/releases/latest), on the phone and open it, or from a laptop:

```sh
adb install -r pacer-X.Y.Z.apk
```

Requires a 64-bit ARM phone with Android 10 or newer and Google Play services. Built and tested for Android 16
(Motorola Edge 70).

Tip: set Pacer's battery use to *Unrestricted* in the app settings, so the phone never pauses a long run.

## Permissions

| Permission | Why |
| --- | --- |
| Precise location | Record the route and distance. Only while a run is recorded. |
| Physical activity | Count steps for cadence and break detection. |
| Notifications | The run notification on the lock screen. |
| Local network | Android 17 and later, only when connecting to a server of your own: it may be in your house. |
| Health Connect (write) | Only when sharing is turned on: exercise, route and distance. Pacer never reads health data. |

## Privacy

Runs are stored on the phone. Pacer has no account and sends nothing to a server, unless you connect it to
[one of your own](docs/sync.md); Google's code scanner, which is part of the phone, then reads the QR code. If
Android's own backup is on (system settings), Android also keeps a copy of your runs, routes included, and settings
in your Google account. All other network traffic is for map tiles from [OpenFreeMap](https://openfreemap.org), a
check for the latest release when you open Settings, and the weather of each run from
[Open-Meteo](https://open-meteo.com) (CC BY 4.0). That is asked for once per run, with the date and the place rounded to
some 10 km, and can be turned off in Settings. Health Connect sharing, JSON export and the backup to a folder happen
only when you turn them on; those files hold your routes.
The check for a release, and the download of an update, go to GitHub, or to git.simoncor.net when GitHub does not
answer. They see the address of your connection, and nothing about you or your phone.
The debug log is off by default; when on, it stays on the phone until you share it.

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

A release is only made when [Grype](https://github.com/anchore/grype) finds no known vulnerability in that SBOM. To check
one again later: `grype sbom:pacer-vX.Y.Z-sbom.cyclonedx.json`.

Dependency updates come from Renovate.

## Thanks

![Thanks to the projects below](docs/thanks.svg)

Pacer stands on the work of others. If you like it, have a look at them too:

- [Open-Meteo](https://open-meteo.com): free weather data for everyone (CC BY 4.0)
- [OpenStreetMap](https://www.openstreetmap.org/copyright): the map itself, made by its contributors (ODbL)
- [OpenFreeMap](https://openfreemap.org): hosts the map tiles, free and without a key
- [MapLibre](https://maplibre.org): draws the maps (BSD)
- [Natural Earth](https://www.naturalearthdata.com): the borders of countries, for the flags (public domain)
- [Noctalia](https://github.com/noctalia-dev/noctalia-shell): the colours, adapted
  ([MIT](docs/licences/noctalia-MIT.txt))
- [Maven Pro](https://fonts.google.com/specimen/Maven+Pro) and
  [JetBrains Mono](https://www.jetbrains.com/lp/mono/): the letters ([OFL](docs/licences/fonts-OFL.txt))
- [Kotlin](https://kotlinlang.org) and [Jetpack Compose](https://developer.android.com/compose): what the app is built with

The look follows a [design guide](https://git.simoncor.net/simon/design) of its own, free to use for your projects too.

## Licence

Copyright © 2026 Simon Cornet. Free software under the [GNU GPL](LICENSE), version 3 or later: use it, change it and
share it. Whoever shares it, changed or not, has to give the source code along under the same licence.

Additional permission under section 7 of the GNU GPL version 3: if you modify this program, or any covered work, by
linking or combining it with Google Play services or ML Kit libraries (or a modified version of those libraries), the
licensors of this program grant you additional permission to convey the resulting work.

The licence is for the code, not for the name Pacer or its logo: please give a fork a name and logo of its own.
Contributions are welcome, and fall under the same licence and permission.
