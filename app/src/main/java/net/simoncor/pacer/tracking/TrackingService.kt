package net.simoncor.pacer.tracking

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.database.SQLException
import android.graphics.drawable.Icon
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.altitude.AltitudeConverter
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.annotation.RequiresApi
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import java.io.IOException
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.decodeFromString
import net.simoncor.pacer.BuildConfig
import net.simoncor.pacer.MainActivity
import net.simoncor.pacer.PacerApplication
import net.simoncor.pacer.R
import net.simoncor.pacer.domain.AltitudeFusion
import net.simoncor.pacer.domain.BlockType
import net.simoncor.pacer.domain.Cue
import net.simoncor.pacer.domain.Formatter
import net.simoncor.pacer.domain.LatLon
import net.simoncor.pacer.domain.RunClock
import net.simoncor.pacer.domain.Schedule
import net.simoncor.pacer.domain.ScheduleClock
import net.simoncor.pacer.domain.SegmentType
import net.simoncor.pacer.settings.Settings
import net.simoncor.pacer.sync.PacerJson

/**
 * Records a run: GPS once a second, the step detector for cadence, the schedule clock with its alarms, and the
 * ongoing notification (a Live Update on Android 16). Runs as a location foreground service with a partial wake
 * lock so the clock keeps time with the screen off.
 */
class TrackingService : Service() {
    private val scope = MainScope()
    private val app get() = application as PacerApplication
    private var tracker: RunTracker? = null
    private var journal: RunJournal? = null
    private var schedule: Schedule? = null
    private var settings = Settings()
    private var ticker: Job? = null
    private var settingsJob: Job? = null
    private var lastCueMs = -1L
    private var lastNotifiedSecond = -1L
    private var lastCheckpoint = 0L
    private var clock = RunClock(System.currentTimeMillis(), SystemClock.elapsedRealtime())
    private var wakeLock: PowerManager.WakeLock? = null

    // Debug log (Settings > Debug); null when off.
    private var trace: DebugTrace? = null
    private var traceDecided = false
    private var stepsThisSecond = 0
    private var lastStepSecond = -1L
    private var lastTickAt = 0L
    private var lastFixAt = 0L
    private var lastPowerAt = 0L

    // Barometer readings since the last fix, averaged into each one; phones without a barometer never fill these.
    private var altitude = AltitudeFusion()
    private var pressureSum = 0.0
    private var pressureCount = 0
    private var lastPressure: Float? = null
    private val cues by lazy { CuePlayer(this) }

    // Made once: the notification changes every second, and asking the system for these is not free.
    private val openApp by lazy {
        PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
    }
    private val toggleBreak by lazy {
        PendingIntent.getService(
            this,
            1,
            Intent(this, TrackingService::class.java).setAction(ACTION_BREAK),
            PendingIntent.FLAG_IMMUTABLE,
        )
    }
    private val fused by lazy { LocationServices.getFusedLocationProviderClient(this) }

    // Fixes arrive on their own thread: the sea-level conversion reads its model from disk, which the main thread
    // must not do. The tracker itself only ever runs on the main thread.
    private var locationThread: HandlerThread? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private val locationCallback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            result.locations.forEach { location ->
                addSeaLevelAltitude(location)
                mainHandler.post { onLocation(location) }
            }
        }
    }

    private val stepListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            tracker?.onStep(clock.atNanos(event.timestamp))
            stepsThisSecond++
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }

    private val pressureListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            pressureSum += event.values[0]
            pressureCount++
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> if (tracker == null) {
                begin(intent.getStringExtra(EXTRA_SCHEDULE)?.let { PacerJson.decodeFromString<Schedule>(it) })
            }
            ACTION_BREAK -> tracker?.let {
                it.toggleBreak(now())
                update(now(), force = true)
            } ?: stopSelf()
            ACTION_STOP -> finish()
            else -> if (tracker == null) stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun now() = clock.at(SystemClock.elapsedRealtime())

    private fun begin(plan: Schedule?) {
        clock = RunClock(System.currentTimeMillis(), SystemClock.elapsedRealtime())
        val run = RunTracker(startTime = now())
        tracker = run
        schedule = plan
        createChannel()
        try {
            startForeground(NOTIFICATION_ID, notification(null), ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
            journal = RunJournal.forRun(filesDir, run.id)
        } catch (e: Exception) {
            // No location permission or not allowed from the background: nothing to record.
            tracker = null
            stopSelf()
            return
        }
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "pacer:run")
            .apply { acquire(6 * 60 * 60 * 1000L) }
        // Ready before the first cue, so making the sounds does not hold up the clock.
        if (plan != null) app.appScope.launch { Cue.entries.forEach { Chime.pcm(it) } }
        startLocation()
        startSteps()
        startBarometer()
        settingsJob = scope.launch {
            app.settings.settings.collect {
                settings = it
                tracker?.autoBreaks = it.autoBreaks
                // Decided once per run, at its start.
                if (!traceDecided) {
                    traceDecided = true
                    if (it.debugLog) tracker?.let { run -> openTrace(run) }
                }
            }
        }
        lastCueMs = -1
        ticker = scope.launch {
            while (isActive) {
                tick()
                delay(500)
            }
        }
    }

    private fun openTrace(run: RunTracker) {
        val log = DebugTrace.open(DebugTrace.dir(this), run.startTime) ?: return
        trace = log
        run.trace = { type, fields -> log.event(type, fields) }
        fun granted(permission: String) = checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
        log.event(
            "start",
            mapOf(
                "run_id" to run.id,
                "app" to BuildConfig.VERSION_NAME,
                "device" to "${Build.MANUFACTURER} ${Build.MODEL}",
                "android" to Build.VERSION.RELEASE,
                "sdk" to Build.VERSION.SDK_INT,
                "schedule" to schedule?.label,
                "auto_breaks" to settings.autoBreaks,
                "alarms" to settings.alarms.name,
                "fine_location" to granted(Manifest.permission.ACCESS_FINE_LOCATION),
                "activity" to granted(Manifest.permission.ACTIVITY_RECOGNITION),
                "step_detector" to (
                    getSystemService(SensorManager::class.java)
                        .getDefaultSensor(Sensor.TYPE_STEP_DETECTOR) != null
                    ),
                "barometer" to (
                    getSystemService(SensorManager::class.java)
                        .getDefaultSensor(Sensor.TYPE_PRESSURE) != null
                    ),
                "battery_unrestricted" to getSystemService(PowerManager::class.java)
                    .isIgnoringBatteryOptimizations(packageName),
            ),
        )
        log.flush()
    }

    private fun tracePower(now: Long) {
        val log = trace ?: return
        if (now - lastPowerAt < POWER_EVERY_MS) return
        lastPowerAt = now
        val power = getSystemService(PowerManager::class.java)
        val battery = getSystemService(BatteryManager::class.java)
        log.event(
            "power",
            mapOf(
                "battery" to battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY),
                "charging" to battery.isCharging,
                "power_save" to power.isPowerSaveMode,
                "idle" to power.isDeviceIdleMode,
                "interactive" to power.isInteractive,
            ),
            now,
        )
    }

    private fun startLocation() {
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) return
        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 1000)
            .setMinUpdateIntervalMillis(1000)
            .setWaitForAccurateLocation(false)
            .build()
        val thread = HandlerThread("pacer-location").apply { start() }
        locationThread = thread
        fused.requestLocationUpdates(request, locationCallback, thread.looper)
    }

    /**
     * GPS gives height above the ellipsoid, which in the Netherlands is about 43 m above sea level. Android 14 and
     * newer convert it with an offline geoid model; this runs on the location thread.
     */
    private fun addSeaLevelAltitude(location: Location) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return
        if (!location.hasAltitude() || location.hasMslAltitude()) return
        SeaLevel.add(this, location)
    }

    /** Only on phones that have one: it makes the elevation follow every metre (see [AltitudeFusion]). */
    private fun startBarometer() {
        altitude = AltitudeFusion()
        pressureSum = 0.0
        pressureCount = 0
        lastPressure = null
        val sensors = getSystemService(SensorManager::class.java)
        sensors.getDefaultSensor(Sensor.TYPE_PRESSURE)?.let {
            sensors.registerListener(pressureListener, it, SensorManager.SENSOR_DELAY_NORMAL)
        }
    }

    private fun startSteps() {
        if (checkSelfPermission(Manifest.permission.ACTIVITY_RECOGNITION) != PackageManager.PERMISSION_GRANTED) return
        val sensors = getSystemService(SensorManager::class.java)
        sensors.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR)?.let {
            sensors.registerListener(stepListener, it, SensorManager.SENSOR_DELAY_FASTEST)
        }
    }

    private fun onLocation(location: Location) {
        val now = now()
        if (lastFixAt > 0 && now - lastFixAt > FIX_GAP_MS) trace?.event("fix_gap", mapOf("ms" to now - lastFixAt))
        lastFixAt = now
        // GPS height is only worth keeping once the receiver trusts it; the first minute is often tens of metres off.
        val vertical = if (location.hasVerticalAccuracy()) location.verticalAccuracyMeters else null
        val gpsHeight = when {
            vertical != null && vertical > MAX_VERTICAL_ACCURACY_M -> null
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && location.hasMslAltitude() ->
                location.mslAltitudeMeters
            // Without the conversion (Android 13 and older) this is height above the GPS ellipsoid, not sea level.
            location.hasAltitude() -> location.altitude
            else -> null
        }
        val pressure = if (pressureCount > 0) (pressureSum / pressureCount).toFloat() else lastPressure
        pressureSum = 0.0
        pressureCount = 0
        lastPressure = pressure
        tracker?.onFix(
            Fix(
                time = clock.atNanos(location.elapsedRealtimeNanos),
                position = LatLon(location.latitude, location.longitude),
                accuracyM = if (location.hasAccuracy()) location.accuracy else 99f,
                speedMps = if (location.hasSpeed()) location.speed else null,
                altitudeM = altitude.next(gpsHeight, pressure),
                verticalAccuracyM = vertical,
                pressureHpa = pressure,
            ),
        )
    }

    private fun tick() {
        val run = tracker ?: return
        val now = now()
        trace?.let { log ->
            // A late tick means the phone held the app back (CPU suspended, Doze).
            if (lastTickAt > 0 && now - lastTickAt > STALL_MS) log.event("stall", mapOf("ms" to now - lastTickAt))
            val second = now / 1000
            if (second != lastStepSecond) {
                if (lastStepSecond >= 0) log.event("steps", mapOf("n" to stepsThisSecond))
                stepsThisSecond = 0
                lastStepSecond = second
                log.flush()
            }
            tracePower(now)
        }
        lastTickAt = now
        run.tick(now)
        val elapsed = now - run.startTime
        schedule?.let { plan ->
            // After a long stall play only the latest cue, not a burst.
            ScheduleClock.cues(plan, lastCueMs, elapsed).lastOrNull()?.let {
                cues.play(it, settings.alarms)
                trace?.event("cue", mapOf("cue" to it.name, "from_ms" to lastCueMs, "elapsed_ms" to elapsed))
            }
        }
        lastCueMs = elapsed
        update(now, force = false)
        if (now - lastCheckpoint > CHECKPOINT_MS) {
            lastCheckpoint = now
            journal?.let { file ->
                val checkpoint = run.checkpoint(now, schedule, lastPressure != null, from = file.savedPoints)
                RunJournal.write(app.appScope) { file.append(checkpoint) }
            }
            trace?.event("checkpoint", mapOf("points" to run.pointCount, "distance" to run.distanceM))
        }
    }

    private fun update(now: Long, force: Boolean) {
        val run = tracker ?: return
        val live = LiveRun(
            startTime = run.startTime,
            stats = run.stats(now),
            schedule = schedule,
            position = schedule?.let { ScheduleClock.at(it, now - run.startTime) },
            debugLog = trace != null,
        )
        Tracking.publish(live)
        val second = now / 1000
        if (force || second != lastNotifiedSecond) {
            lastNotifiedSecond = second
            getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification(live))
        }
    }

    private fun finish() {
        val run = tracker ?: return stopSelf()
        tracker = null
        cleanup()
        val now = now()
        val recorded = run.finish(now, schedule, barometer = lastPressure != null)
        val keep = recorded.worthKeeping
        val file = journal
        journal = null
        val last = file?.let { run.checkpoint(now, schedule, lastPressure != null, from = it.savedPoints) }
        trace?.let { log ->
            log.event(
                "finish",
                mapOf(
                    "kept" to keep,
                    "points" to recorded.points.size,
                    "segments" to recorded.segments.size,
                    "run_m" to recorded.runDistanceM,
                    "walk_m" to recorded.walkDistanceM,
                    "duration_ms" to recorded.endTime - recorded.startTime,
                ),
            )
            log.close()
        }
        trace = null
        Tracking.publish(null)
        RunJournal.write(app.appScope) {
            if (!keep) {
                file?.delete()
                Tracking.finished(Finished.TooShort)
                return@write
            }
            // The journal goes only after the run is in the database, so a failure in between loses nothing.
            if (last != null) file.append(last)
            val id = try {
                app.runs.save(recorded, toHealth = settings.healthConnect)
            } catch (e: SQLException) {
                Log.e(TAG, "Saving the run failed; it stays in the journal", e)
                Tracking.finished(Finished.Failed)
                return@write
            }
            file?.delete()
            Tracking.finished(Finished.Saved(id))
            app.shareRuns()
            app.syncRuns()
            app.addWeather()
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun cleanup() {
        ticker?.cancel()
        settingsJob?.cancel()
        fused.removeLocationUpdates(locationCallback)
        locationThread?.quitSafely()
        locationThread = null
        getSystemService(SensorManager::class.java).unregisterListener(stepListener)
        getSystemService(SensorManager::class.java).unregisterListener(pressureListener)
        wakeLock?.takeIf { it.isHeld }?.release()
        wakeLock = null
    }

    override fun onDestroy() {
        // Killed without Stop: save what we have.
        if (tracker != null) {
            trace?.event("destroy")
            finish()
        }
        scope.cancel()
        super.onDestroy()
    }

    private fun createChannel() {
        // Default importance, not low: many phones hide "silent" (low) notifications on the lock screen. The channel
        // itself makes no sound and does not vibrate; the cues are played by CuePlayer.
        val channel =
            NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel),
                NotificationManager.IMPORTANCE_DEFAULT,
            )
        channel.lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        channel.setShowBadge(false)
        channel.setSound(null, null)
        channel.enableVibration(false)
        val manager = getSystemService(NotificationManager::class.java)
        // A channel's importance cannot be raised once created, so the old low-importance channel is replaced.
        manager.deleteNotificationChannel(OLD_CHANNEL_ID)
        manager.createNotificationChannel(channel)
    }

    private fun notification(live: LiveRun?): Notification {
        val format = Formatter(settings.units, settings.speedDisplay)
        val stats = live?.stats
        val onBreak = stats != null && stats.state != SegmentType.RUN
        val position = live?.position
        val title = when {
            stats == null -> getString(R.string.state_starting)
            position != null -> "${blockTitle(position.block.type, position.block.number, position.runs)} · " +
                Formatter.clock(position.remainingMs)
            live.schedule != null -> getString(R.string.schedule_done)
            onBreak -> getString(R.string.state_break)
            else -> getString(R.string.state_running)
        }
        val text = stats?.let {
            "${Formatter.clock(it.elapsedMs)} · ${format.distance(it.distanceM)} · ${format.speed(it.speedMps)}"
        } ?: getString(R.string.gps_waiting)
        val builder = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_run)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(openApp)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(
                if (Build.VERSION.SDK_INT >=
                    Build.VERSION_CODES.S
                ) {
                    Notification.CATEGORY_WORKOUT
                } else {
                    Notification.CATEGORY_STATUS
                },
            )
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(this, R.drawable.ic_stat_run),
                    getString(if (onBreak) R.string.action_resume else R.string.action_break),
                    toggleBreak,
                ).build(),
            )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
            // Android 16 Live Update: a chip in the status bar and a prominent card on the lock screen.
            builder.addExtras(Bundle().apply { putBoolean(EXTRA_REQUEST_PROMOTED_ONGOING, true) })
            builder.setShortCriticalText(
                position?.let { Formatter.clock(it.remainingMs) } ?: stats?.let { Formatter.clock(it.elapsedMs) } ?: "",
            )
        }
        return builder.build()
    }

    private fun blockTitle(type: BlockType, number: Int, runs: Int): String = when (type) {
        BlockType.WARMUP -> getString(R.string.block_warmup)
        BlockType.RUN -> getString(R.string.block_run, number, runs)
        BlockType.WALK -> getString(R.string.block_walk, number, runs - 1)
        BlockType.COOLDOWN -> getString(R.string.block_cooldown)
    }

    companion object {
        private const val TAG = "Pacer"
        const val ACTION_START = "net.simoncor.pacer.START"
        const val ACTION_BREAK = "net.simoncor.pacer.BREAK"
        const val ACTION_STOP = "net.simoncor.pacer.STOP"
        const val EXTRA_SCHEDULE = "schedule"
        private const val MAX_VERTICAL_ACCURACY_M = 10f
        private const val CHANNEL_ID = "run_live"
        private const val OLD_CHANNEL_ID = "run"
        private const val NOTIFICATION_ID = 1
        private const val CHECKPOINT_MS = 15_000L
        private const val POWER_EVERY_MS = 60_000L
        private const val STALL_MS = 2_000L
        private const val FIX_GAP_MS = 3_000L

        // Notification.Builder#setRequestPromotedOngoing needs Android 16 QPR2 (API 36.1); this is the extra it sets,
        // and that works on the first Android 16 too.
        private const val EXTRA_REQUEST_PROMOTED_ONGOING = "android.requestPromotedOngoing"
    }
}

@RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
private object SeaLevel {
    private val converter by lazy { AltitudeConverter() }

    fun add(context: Context, location: Location) {
        try {
            converter.addMslAltitudeToLocation(context, location)
        } catch (e: IOException) {
            // No model: the fix keeps its ellipsoid height.
            Log.w("Pacer", "Sea-level altitude unavailable", e)
        } catch (e: IllegalArgumentException) {
            Log.w("Pacer", "Sea-level altitude unavailable", e)
        }
    }
}
