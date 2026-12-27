# Sync and backup format

Pacer keeps everything on the phone. From Settings you can export all runs as a JSON file, have them backed up to a
folder, or connect to a server of your own that keeps a copy.

## Run state

Every run has a UUID (`uuid`), `createdAt`, `updatedAt` and a `syncState`:

- `LOCAL`: not to be sent: demo runs, and runs that were deleted on the server.
- `PENDING`: recorded or changed, waiting for upload; also without a server.
- `CHANGED`: the server has it, but not what was added since, such as the weather.
- `SYNCED`: the server has this version.

The device has a random `deviceId`, created once on first use.

## Run document (`pacer.run/v1`)

One JSON document per run, in `sync/RunDocument.kt`, for backup files. The server gets it in three parts, see below.

- `id`, `startTime`, `endTime` (ISO 8601), `demo`.
- `name`, what the user calls the run, and `namedAt`, when that was chosen. Absent for a run without a name.
- `weather`, once it was looked up: `code` (WMO 4677), `tempC`, `windKmh`, `windFrom` (degrees), `day`.
- `summary`: `distanceM`, `runDistanceM`, `walkDistanceM`, `durationS`, `movingS`, `breakS`, `breaks`.
- `segments`: `index`, `type` (`RUN`, `WALK`, `STAND`), `startTime`, `endTime`, `distanceM`, `auto`.
- `track`: columns of equal length, not a list of objects, so a 1-hour run stays small: `t` (ms since start),
  `lat`, `lon`, `accuracyM`, `speedMps`, `segment`, and optional `altitudeM`, `cadenceSpm`.

An export file is a `pacer.export/v1` bundle: `exportedAt`, `deviceId`, `appVersion`, `units` and `runs`. The
`units` (`imperial`, `speed`, `h12`, `date`, `fahrenheit`) are the choices from Settings; a server that imports the
file takes them over.

Settings > Import data reads an export bundle (`pacer.export/v1`) or one run document back (`sync/RunImport.kt`).
The run id decides: a run already on the phone is skipped. The file may be compressed with gzip.

## Automatic backup

Settings > Automatic backup writes the same bundle, compressed, to a folder from Android's own picker
(`sync/FolderBackup.kt`). It does not need the server or a connection, and leaves out the demo runs.

- *When.* About a minute after a run was added, renamed or deleted, or got its weather. Without such a change there is
  no new file.
- *What stays.* `pacer-backup.json.gz`, replaced every time, or one `pacer-YYYY-MM-DD.json.gz` per day: the newest 7, the
  newest 30 or all. Other files in the folder are never touched.
- *Replacing.* The new file is written as a whole (`.part`) before the old one goes. In a folder of another app, such as
  one picked inside Nextcloud, Pacer writes straight to the file: Nextcloud refuses names that end in `.part`.
- *A phone without runs* writes nothing. When the folder already has a backup with runs that are not on the phone, Pacer
  asks whether to import it first.
- *Trouble.* When the folder is gone, or a backup failed three times in a row, there is a notification.

Restoring is *Import data*, in the app or on the website of the server. After installing Pacer again the folder has to be
picked again: Android forgets that permission.

## Metrics (Prometheus / VictoriaMetrics)

`sync/MetricsExport.kt` turns a run into series in the VictoriaMetrics JSON line format for `/api/v1/import`.
Every series has the labels `run_id` and `device_id`.

Per track point (1 sample per second):

| Metric                            | Meaning                      |
|-----------------------------------|------------------------------|
| `pacer_speed_meters_per_second`   | GPS speed                    |
| `pacer_distance_meters`           | Cumulative distance          |
| `pacer_segment_type`              | 0 run, 1 walk, 2 stand       |
| `pacer_latitude_degrees`          | Position                     |
| `pacer_longitude_degrees`         | Position                     |
| `pacer_gps_accuracy_meters`       | Horizontal accuracy          |
| `pacer_cadence_steps_per_minute`  | Cadence, when known          |
| `pacer_altitude_meters`           | Altitude, when known         |

Per run, one sample at the end time: `pacer_run_distance_meters`, `pacer_run_running_distance_meters`,
`pacer_run_walking_distance_meters`, `pacer_run_duration_seconds`, `pacer_run_running_seconds`,
`pacer_run_break_seconds`, `pacer_run_breaks`.

`run_id` makes a new series per run. That is fine for one person (a few runs a week); for many users the server
should keep the run documents as the source and only aggregate per-run metrics into VictoriaMetrics.

## The server

[pacer-server](https://git.simoncor.net/golang/pacer-server) keeps the runs and shows them on a website. It is
optional and you run it yourself; its readme describes the API. There is no account and no password:

- *Pairing.* The website shows a QR code. After the app has scanned it, the website shows 6 digits, and typing those in
  the app gives the phone a key of its own. A phone that is new to the server gets a profile there with only its own
  runs, and the browser is logged in to it. After that, scanning the code logs a browser in.
- *The address.* It is in the QR code, so any server works without typing one. It needs HTTPS, also at home: browsers
  only encrypt with it. The exception is `http://localhost`, for trying out a server. The server has to know its address
  too, as its `PACER_URL`.
- *The recovery code.* The phone makes one for a profile that has none, and hands it to the browser when it logs in, in
  a way that the server cannot read. Everything that seals the routes follows from it, and with it someone who lost all
  phones gets back in. How that works is in `docs/encryption.md` of the server.
- *A second phone.* The code in the settings of the website connects another phone to the same runs. Each phone sends
  what it has; *Restore* gets the runs of the other.
- *Another profile.* Starting from a backup file on the login page makes a new profile. A phone that is connected to
  another one and scans the code in its settings can switch: it then sends all its runs there. The old profile stays.
- *Disconnecting.* The phone keeps its old key, which does nothing but lead back to the same runs when the code is
  scanned again. A phone that is removed on the website cannot come back that way.
- *Sealing.* A run goes to the server as `pacer.sealed/v1` (`sync/SealedRun.kt`): an open part with times, distances,
  speed and cadence, and two sealed boxes. `place` has the name, the country, the weather and the shape of the route,
  and `route` the positions with their height and accuracy. The key stays on the phones and browsers of the profile.
- *Runs from before that.* At the first sync the phone takes the runs that the server can still read, and brings them
  back sealed.
- *Sending.* `sync/ServerJob.kt` sends the `PENDING` runs after a run, or once there is a connection. The user's own
  schedules go along. *Sync now* also compares with what the server really has.
- *Weather.* The server does not know where a run was, so only the phone looks it up, and sends it along.
- *Names.* A run can get a name on the phone and on the website. The one that was chosen last wins: the phone takes over
  newer names from the server whenever it syncs.
- *Deleting.* A run deleted on the phone stays on the server. One deleted on the website stays on the phone, and is not
  sent again (`LOCAL`).
- *Restoring.* Only on request, and it only adds runs that are not on the phone.

The key is left out of Android's cloud backup. A new phone gets it only with a direct transfer.

At home the server's name can point to an address in the local network. Android 17 asks permission for that
(`ACCESS_LOCAL_NETWORK`), so Pacer asks for it when pairing.
