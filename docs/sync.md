# Sync and backup format

Pacer keeps everything on the phone. A server (for example `pacer.simoncor.net`) for a web dashboard and backups
comes later; the app is already shaped for it. Today you can export all runs from Settings as a JSON file.

## Run state

Every run has a UUID (`uuid`), `createdAt`, `updatedAt` and a `syncState`:

- `LOCAL`: never synced (demo runs stay here).
- `PENDING`: recorded or changed, waiting for upload.
- `SYNCED`: the server has this version.

The device has a random `deviceId`, created once on first use.

## Run document (`pacer.run/v1`)

The backup and source of truth on the server. One JSON document per run, in `sync/RunDocument.kt`:

- `id`, `startTime`, `endTime` (ISO 8601), `name`, `demo`.
- `summary`: `distanceM`, `runDistanceM`, `walkDistanceM`, `durationS`, `movingS`, `breakS`, `breaks`.
- `segments`: `index`, `type` (`RUN`, `WALK`, `STAND`), `startTime`, `endTime`, `distanceM`, `auto`.
- `track`: columns of equal length, not a list of objects, so a 1-hour run stays small: `t` (ms since start),
  `lat`, `lon`, `accuracyM`, `speedMps`, `segment`, and optional `altitudeM`, `cadenceSpm`.

An export file is a `pacer.export/v1` bundle: `exportedAt`, `deviceId`, `appVersion` and `runs`.

Settings > Import runs reads an export bundle (`pacer.export/v1`) or one run document back (`sync/RunImport.kt`).
The run id decides: a run already on the phone is skipped.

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

## Later: the server

- `POST /api/v1/runs` with a run document, idempotent on `id`; the app marks the run `SYNCED` on 2xx.
- The server writes the metrics to VictoriaMetrics itself, so the phone never talks to it directly.
- Auth with a per-device token, set in Settings.
