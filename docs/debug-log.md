# Debug log

Settings > Debug > **Debug log** makes every run also write a trace of what the tracker saw and decided. It is off
by default, stays on the phone (`files/traces/run-<start ms>.jsonl`, outside Android backup) and is only shared
with **Share debug log**, which sends the newest trace as `pacer-run-<start ms>.jsonl.gz`. The 10 newest traces
are kept.

A trace is JSON Lines: one object per line, `t` the phone's time in epoch milliseconds and `e` the event type. Fields
can be `null` (no value yet, or not a number). It is what the future server will accept for debugging, so new fields
are added, never renamed.

## Events

| `e` | When | Fields |
| --- | --- | --- |
| `start` | Run starts | `run_id`, `app`, `device`, `android`, `sdk`, `schedule`, `auto_breaks`, `alarms`, `fine_location`, `activity`, `step_detector`, `barometer`, `battery_unrestricted` |
| `fix` | Every GPS fix | `fix_t` (fix time, on the run's clock), `lat`, `lon`, `acc` (m), `reported` (receiver speed, m/s), `speed` (speed used), `alt` (m above sea level on Android 14+), `alt_acc` (vertical accuracy, m), `baro` (hPa, phones with a barometer), `result` |
| `tick` | Once a second | `speed` (5 s average), `recent` (10 s from positions), `cadence` (spm), `state`, `auto`, `manual`, `candidate_ms` (how long a break or resume has been pending), `distance` (m) |
| `steps` | Once a second | `n`: steps from the step detector in that second |
| `segment` | Run, walk or stand starts | `type`, `auto`, `from`, `at` (start time used), `requested` (before clamping) |
| `break_button` | Break / Resume pressed | `state` before the press |
| `cue` | An alarm plays | `cue` (`RUN`, `WALK`, `DONE`, `TICK`), `from_ms`, `elapsed_ms` (the cue was due in between) |
| `power` | Every 60 s | `battery` (%), `charging`, `power_save`, `idle` (Doze), `interactive` (screen on) |
| `stall` | The 0.5 s clock ran late by more than 2 s | `ms`: the gap; the phone held the app back |
| `fix_gap` | No GPS fix for more than 3 s | `ms`: the gap |
| `checkpoint` | Every 15 s | `points`, `distance` |
| `finish` | Stop | `kept`, `points`, `segments`, `run_m`, `walk_m`, `duration_ms` |
| `destroy` | The service ended without Stop | |
| `recovered` | The next app start saved a killed run | `points`, `end` |
| `crash` | The app crashed during the run | `thread`, `error` (stack trace) |

`fix.result` is `kept`, `restart` (GPS was still settling and the earlier points were off, so the track starts again
here), or why the fix was dropped: `accuracy` (worse than 25 m), `stale` (from before the run, or
not newer than the last point), `jump` (faster than 12 m/s from the last point) or `jitter` (within GPS wander of
the last point).

## Reading a trace

```sh
gunzip -c pacer-run-*.jsonl.gz | jq -c 'select(.e == "segment" or .e == "cue")'
gunzip -c pacer-run-*.jsonl.gz | jq -r 'select(.e == "fix") | .result' | sort | uniq -c
```

`TraceReplayTest` runs a trace through the tracker again. To see what a change in the break detection does to a real
run, put its unpacked trace in `app/build/traces/` and run the test: it prints the segments before and after.
