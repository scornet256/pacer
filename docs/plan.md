# Pacer build plan

## Feasibility

Everything asked for works with standard Android APIs, so no part of it is a research project. The hard parts are
not the features. They are:

1. **Keeping GPS alive with the screen off.** This needs a foreground service of type `location`, the right
   permissions and battery-optimisation handling. Some OEMs (Samsung, Xiaomi, OnePlus) kill background work
   aggressively.
2. **Telling a break apart from GPS noise.** A standing runner still "moves" 2-10 m per fix on raw GPS. You need
   to filter the fixes and use the step sensor as a second opinion.
3. **Coaching that is honest.** This is rule-based advice from your own history, not a medical or AI coach.

## Test device

The main test device is a **Motorola Edge 70**: Android 16 (Hello UI), Snapdragon 7 Gen 4, 4800 mAh. What that
means for the plan:

- **Android 16 out of the box:** the lock-screen Live Update is a v1 feature, not a stretch goal.
- **Play services present:** Google Play services is a requirement, so fused location and Activity Recognition
  are used directly, with no fallback for phones without Google.
- **Probably no barometer** (spec sheets don't list one; check with `SensorManager` in phase 0): elevation gain
  comes from smoothed GPS altitude, and is shown as approximate.
- **Hello UI battery management:** Motorola is milder than Samsung or Xiaomi, but phase 1 still tests a 60-minute
  screen-off run with and without the battery-optimisation exemption, and with adaptive battery on.

## Technical choices

| Area | Choice | Why |
| --- | --- | --- |
| Language / UI | Kotlin 2.x, Jetpack Compose, Material 3 Expressive | The most native Android feel; Expressive has the floating bottom toolbar |
| Min / target SDK | 29 / 37 | API 29 has foreground service types; the test phone runs Android 16 (API 36) |
| Location | `FusedLocationProviderClient`, 1 s interval, high accuracy | Best fixes and battery use; Play services is required |
| Sensors | `TYPE_STEP_DETECTOR`, `TYPE_STEP_COUNTER`, accelerometer | Cadence and auto-pause confirmation; works offline |
| Activity hints | Activity Recognition Transition API | An extra signal for running vs still; not relied on alone |
| Map | MapLibre Native Android + OpenFreeMap vector tiles (OSM data) | Free, no API key, allowed for apps; the tile.openstreetmap.org policy forbids heavy app use |
| Storage | Room (SQLite), run + track point + segment tables | Local only, no account, no cloud |
| Background | Foreground service (`location` type) + ongoing notification | Required for screen-off tracking |
| Lock screen | Ongoing notification with live stats and Pause/Resume/Stop actions; Android 16 Live Update (`ProgressStyle`, promoted ongoing) where available | The official way to show a live activity on the lock screen |
| DI / state | Hilt, ViewModel + StateFlow, Coroutines | Standard, testable |
| Settings | DataStore | Units (metric default, imperial optional), auto-pause sensitivity, coach goals |
| Build / CI | Gradle (Kotlin DSL, version catalog), Woodpecker: gitleaks, markdownlint, ktlint, Android lint (warnings are errors), unit tests, signed APK on a tag | Same pipeline style as the other repos |
| Distribution | A signed APK, installed by hand; no Play Store | See Delivery |

### Permissions

- `ACCESS_FINE_LOCATION`, `ACCESS_COARSE_LOCATION`: asked in-app before the first run.
- `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_LOCATION`.
- `POST_NOTIFICATIONS` (Android 13+): needed for the lock-screen notification.
- `ACTIVITY_RECOGNITION` (Android 10+): needed for the step sensors.
- No `ACCESS_BACKGROUND_LOCATION`: the foreground service starts from a visible screen, so it isn't needed.
- A one-time prompt to exempt the app from battery optimisation, with a link to dontkillmyapp.com for the
  phone's brand.

## Delivery

The output of every phase is an APK that you install by hand on the phone.

- A git tag `vX.Y.Z` makes Woodpecker build a **signed release APK** (`pacer-X.Y.Z.apk`) and attach it to a
  Forgejo release in this repo. Download it on the phone and tap it to install ("install unknown apps" allowed
  once for the browser or file manager), or use `adb install` from the laptop.
- From v0.19.0 on, Settings > App version has an **Update** button: it downloads the new APK into the app's cache,
  hands it to Android's installer (Pacer needs "install unknown apps" once) and deletes it afterwards. Android
  only accepts an APK with the same signature. It is hidden during a run.
- Signing: one release keystore, created once and kept in Vaultwarden, with the keystore and passwords as
  Woodpecker secrets. Every APK has the same signature, so a new version installs over the old one and keeps
  all runs. Losing the keystore means uninstalling, so back it up.
- `versionCode` comes from the tag, so Android always sees a newer version as an update.
- A push to `main` builds a debug APK too, for quick testing (`pacer-debug.apk`, a separate app id
  `net.simoncor.pacer.debug`, so it installs next to the release version without touching real runs).
- R8 minify and resource shrinking keep the release APK small.

## App structure

```text
app/
  ui/            Compose screens, theme, floating navigation
    run/         live run screen
    history/     run list + run detail
    coach/       schedule and suggestions
    settings/
  tracking/      foreground service, location + sensor sources, state machine
  domain/        filters, auto-pause detector, pace/split maths, coach rules (pure Kotlin, unit tested)
  data/          Room entities, DAOs, repositories, GPX export
```

`domain/` has no Android imports, so the hard logic is tested with plain JUnit, and with recorded GPX files replayed
through the same code path.

### Data model

- `Run`: id, start time, end time, total distance, moving time, break time, average pace, best pace, average
  cadence, name (defaults to the date), notes.
- `TrackPoint`: run id, timestamp, lat, lon, altitude, accuracy, speed, segment index.
- `Segment`: run id, index, type (`RUN`, `WALK` or `STAND`), start, end, distance, how it started (`MANUAL` or
  `AUTO`).
- `Split`: derived per kilometre, computed on save.
- Every run has a UUID, `createdAt`/`updatedAt` and a sync state (`LOCAL`, `PENDING`, `SYNCED`), so it can be
  pushed to a server later. Track points carry optional altitude and cadence. See [sync.md](sync.md).

## UX

Navigation is a floating, pill-shaped bottom bar (M3 Expressive "floating toolbar" style) with four tabs:
**Run**, **History**, **Coach**, **Settings**. Material You dynamic colour,
edge-to-edge, predictive back, light and dark.

### Run tab

- Before the run: the map centred on your position, a GPS-quality indicator ("waiting for GPS" until accuracy is
  under 15 m) and one large Start button.
- During the run: the plan ring stays, now as progress (blocks done drawn full, the rest dimmed, a dot going round)
  with the current block counting down in the circle: blue running, amber walking, grey warm-up/cool-down. A free
  run fills the ring once per kilometre. Under it one strip: distance, pace now, steps/min. Take a break/Resume
  and Stop (long-press so it isn't hit by accident). No map: the route is for afterwards, in History.
- The state is clear at a glance: running, on a break (manual), on a break (auto, with a hint "resumes when you
  run").

### Lock screen

An ongoing notification shows elapsed time, distance and pace, refreshed every second, with Pause/Resume and Stop
buttons. On Android 16+ it is a Live Update chip in the status bar and on the lock screen. The run screen also
has a "keep screen on" toggle.

### History tab

A list sorted newest first. Each item:

- Primary line: the date, e.g. "Tuesday 15 December 2026" (or a custom name if given).
- Secondary line, in a smaller font: **duration** in the primary colour and **distance** in the tertiary colour,
  e.g. `42:17 · 7.84 km`.
- Grouped by month with a monthly total in the group header.

Tapping an item opens the run detail screen:

1. The OSM map at the top, fitted to the route. The route is coloured by pace (slow to fast), breaks show as
   markers, and start and finish are marked.
2. Below the map: a summary (time, distance, moving time, break time, average and best pace, cadence, elevation
   gain).
3. Graphs with break bands: pace (or speed), cadence and elevation (shown when it varies by 3 m or more).
4. The list of intervals, and splits per km with a pace bar.
5. Actions: rename, export GPX, delete.

### Coach tab

See the coaching section below.

### Settings tab

Theme (system, light, dark), units (metric, imperial) and pace or speed, the stretches, backup and sync (JSON export
now, server sync later), demo runs, and a sensor check.

### Stretches

Six stretches to swipe through in Settings, each an animated stick figure with a one-line cue: calf, quad,
hamstring, hip flexor, side stretch, leg swings. They used to show on the run screen during breaks; since the live
screen became the plan ring (v0.15.0) there is no room, and they are for before or after a run.

## Run tracking logic

### State machine

`IDLE -> ACQUIRING_GPS -> RUNNING <-> PAUSED_MANUAL / PAUSED_AUTO -> FINISHED`

- A manual pause always wins: auto-resume never ends a manual pause.
- Every change of state opens a new `Segment`, so breaks are visible later.

### Filtering GPS

1. Drop fixes with accuracy over 25 m and fixes that are older than the last one.
2. Drop jumps that imply over 30 km/h (not a running speed).
3. Smooth with a small Kalman filter (position + velocity) before measuring distance.
4. Run distance only counts while `RUNNING`. Walked distance is counted apart, and only from steps-confirmed
   movement, so GPS drift while standing adds no metres.

### Automatic break detection

Walking counts as a break, the same as standing still. So the detector separates *running* from *not running*,
and step cadence is the main signal, because it separates the two much better than speed: walking is about
100-125 steps/min, running is 150+ even at a slow jog.

- **Running:** cadence at or over 140 steps/min, or smoothed speed over 8 km/h.
- **Break:** cadence under 130 steps/min and speed under 7 km/h, for 5 s in a row.
- Resume to running when the running condition holds for 3 s.
- The gap between the thresholds (hysteresis) stops it flapping at a slow jog. The values live in `domain/`, can be
  adjusted in settings, and get tuned with recorded runs.

A break is stored as `WALK` (stepping) or `STAND` (no steps), so the run detail shows both. Distance covered while
walking is kept apart: run distance and pace only count running, and the walked distance shows separately. The
route on the map stays one continuous line, with walking parts drawn dashed.

Start and stop of the whole run stay manual. After a long auto-pause (10 min) the app asks in a notification
"Finished? Stop run". It never stops a run on its own.

## Coaching

Rule-based, from your own data, and every suggestion says *why* (which numbers it's based on).

Inputs per run: distance, moving time, average pace, pace variation (the spread of the splits), break count and
break time, the run/break ratio, cadence, and days since the last run.

Weekly load: distance per week, and acute load (7 days) against chronic load (28-day average).

Example rules:

- **Load:** don't grow weekly distance by more than about 10%. If the 7-day load is over 1.3x the 28-day average,
  suggest an easy week.
- **Run/break balance:** if the last 3 runs have fewer than 2 breaks and steady splits, suggest longer run
  intervals (e.g. from 4 min run / 1 min break to 5/1). If breaks are getting longer or splits fade in the second
  half, suggest more rest or a slower start.
- **Pace:** if the average pace improved over 3 or more runs and the splits stay steady, suggest a
  slightly faster target pace; if splits fade by more than 8%, suggest a slower start pace.
- **Consistency:** a gap of over 7 days means the next run is easy and shorter.

Output:

- A short card list of "Next run" suggestions: target distance, target pace, and run/break intervals.
- A simple weekly plan (3-4 runs) you can accept. An accepted plan becomes the run screen's interval guide,
  with an alarm at each interval change (see Alarms).
- Optional goals: "run 5 km without a break", "5 km under 30 min". The plan works towards the goal.

### Schedules

Predefined interval schedules that time the run for you, e.g. **7 × 3:30 run / 1:30 walk**.

- A schedule is a list of blocks (run or walk, each with a duration), with optional warm-up and cool-down walks.
  The editor has a quick form for the common case: repeats, run time, walk time.
- Pick a schedule (or "free run") on the Run tab before Start. During the run the screen and the lock-screen
  notification show the current block, a countdown to the next change, and "run 3 of 7".
- The alarms below fire at every change, with three short ticks in the last 3 seconds. The clock runs in the
  foreground service, so it keeps time with the screen off.
- The schedule is a clock, not a judge: if you keep walking when it says run, the timer goes on and the recorded
  segments still come from what you actually did (manual or automatic breaks).
- Each run remembers its schedule, so history can show "7 × 3:30 / 1:30" and the coach can compare plan and
  reality. The coach's weekly plans (see Coaching) are just schedules it suggests, e.g. 6 × 4:00 / 1:30 next.
- Starter schedules: 7 × 3:30 / 1:30, 8 × 1:00 / 1:30 (beginner), 5 × 5:00 / 1:00, and a continuous 30:00.

### Alarms

The app makes no sound except a short alarm that tells you to change what you're doing:

- **Start running:** a rising two-tone signal plus a long vibration.
- **Take a break:** a falling two-tone signal plus two short vibrations.
- They fire on the interval guide's changes (start/stop of the run part, start/stop of a break) and for the
  start of a planned run. Nothing else plays: no spoken stats, no km announcements, no sound when an
  automatic break is detected.
- Played on the alarm audio stream with a short transient audio focus, so music ducks for a second and resumes.
- Settings: alarm volume, tone only, vibration only, or both.

No heart rate: there is no wearable, so coaching relies only on pace, splits, cadence and breaks.

## Phases

Each phase ends with something you can install and use.

### Phase 0: skeleton (done 2026-12-15, v0.1.0)

- Gradle project, Compose, M3 theme with dynamic colour, the floating bottom bar with three empty tabs.
- Woodpecker pipeline: gitleaks, markdownlint, ktlint, Android lint, unit tests; signed release APK on a tag, attached
  to a Forgejo release.
- Release keystore created and stored in Vaultwarden and in Woodpecker secrets.
- **Check:** tag `v0.1.0`, download the APK on the Edge 70, install it by hand, open the three tabs.
- Renovate for Gradle dependencies.

### Phase 1: tracking core (done 2026-12-15, v0.3.0)

- Permissions flow, foreground location service, ongoing notification.
- GPS filter, distance, time and pace; manual start/pause/resume/stop.
- Save to Room. A test with the screen off and the phone in a pocket for 30+ minutes.
- **Check:** distance within about 2% of a known route, no gaps after 30 min with the screen off.

### Phase 2: lock screen, live UI and schedules (done 2026-12-15, v0.3.0)

- Live notification with actions, the Android 16 Live Update, the run screen with a live map (MapLibre +
  OpenFreeMap).
- Schedules: editor, picker on the Run tab, countdown on screen and lock screen, the change alarms.

Notes from the build:

- The schedule clock, alarms and checkpoints live in the foreground service with a partial wake lock. The run in
  progress is written to disk every 15 s; a killed app saves it on the next start.
- Some receivers report a speed of 0 while you move (the emulator always does); when the positions show clear
  movement over 5 s the tracker trusts them instead.
- The Android 16 Live Update is requested through the `android.requestPromotedOngoing` extra, because
  `setRequestPromotedOngoing` only exists from API 36.1.
- Not yet tested on the Edge 70 outdoors: the first real run is the phase 1 check.

### Phase 3: history

- The history list (date, coloured time and distance), run detail with the route map, summary, splits and chart.
- Rename, delete, GPX export (and GPX import, to bring in old runs from other apps).

### Phase 4: automatic breaks

- Step detector + speed state machine, segments, break markers on the map.
- Tuning with recorded runs: a GPX + sensor log replay harness in the unit tests.

### Phase 5: coach

- Metrics per run and per week, the rules engine, the Coach tab with suggestion cards.
- Interval guide with the start/stop alarms (tone + vibration) on the run screen.

### Phase 6: polish

- Settings (units, thresholds, alarm tone/vibration), backup/restore of the database to a file, widgets, a home-screen
  shortcut for "Start run", a battery check, and release 1.0.0.

## Risks

| Risk | Mitigation |
| --- | --- |
| OEM battery killers stop the service | Battery-optimisation prompt, foreground service, a test on the actual phone in phase 1 |
| GPS drift makes wrong breaks or distance | Kalman filter, accuracy gate, the step sensor as a second signal |
| Tile provider limits or changes | MapLibre can switch tile URLs in settings; tiles of past routes are cached |
| Coach gives bad advice | Simple, explained rules; it only suggests, it never changes a plan on its own |

## Sharing and releases

- **Debug log** (2026-12-16, v0.9.0): an opt-in JSON Lines trace per run, shared through the share sheet; see
  [debug-log.md](debug-log.md). Phase B, receiving traces and runs on pacer.simoncor.net, is still to be decided.
- **Import**: Settings > Import runs reads an export (or a single run document) back; runs already on the phone
  (same id) are skipped, never overwritten.
- **Health Connect** (opt-in in Settings): finished runs are written as a running session with route and
  segments, plus distance. Google Fit reads them from there; the Google Fit APIs themselves are retired. Pacer
  asks for write permissions only.
- **SBOM**: every release carries a CycloneDX SBOM of the release runtime classpath (CycloneDX Gradle plugin) and
  an SPDX copy converted by syft, like the Go projects.

## Decisions

1. **Test device:** Motorola Edge 70, Android 16 (see Test device).
2. **Google Play services:** required; no fallback for phones without it.
3. **Walking:** counts as a break (see Automatic break detection).
4. **Units:** metric by default (km, min/km, m); imperial (mi, min/mi, ft) as an option in settings.
5. **Audio:** only alarms to start/stop running and breaks (see Alarms).
6. **Heart rate:** none, there is no wearable.
