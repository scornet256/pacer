package net.simoncor.pacer.tracking

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.decodeFromString
import net.simoncor.pacer.MainActivity
import net.simoncor.pacer.PacerApplication
import net.simoncor.pacer.R
import net.simoncor.pacer.domain.BlockType
import net.simoncor.pacer.domain.Formatter
import net.simoncor.pacer.domain.LatLon
import net.simoncor.pacer.domain.Schedule
import net.simoncor.pacer.domain.ScheduleClock
import net.simoncor.pacer.domain.SegmentType
import net.simoncor.pacer.health.HealthConnect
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
    private var schedule: Schedule? = null
    private var settings = Settings()
    private var ticker: Job? = null
    private var settingsJob: Job? = null
    private var lastCueMs = -1L
    private var lastNotifiedSecond = -1L
    private var lastCheckpoint = 0L
    private var route: List<LatLon> = emptyList()
    private var wakeLock: PowerManager.WakeLock? = null
    private val cues by lazy { CuePlayer(this) }
    private val fused by lazy { LocationServices.getFusedLocationProviderClient(this) }

    private val locationCallback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            result.locations.forEach { onLocation(it) }
        }
    }

    private val stepListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            val ageMs = (SystemClock.elapsedRealtimeNanos() - event.timestamp) / 1_000_000
            tracker?.onStep(System.currentTimeMillis() - ageMs)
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
                it.toggleBreak(System.currentTimeMillis())
                update(System.currentTimeMillis(), force = true)
            } ?: stopSelf()
            ACTION_STOP -> finish()
            else -> if (tracker == null) stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun begin(plan: Schedule?) {
        val now = System.currentTimeMillis()
        val run = RunTracker(startTime = now)
        tracker = run
        schedule = plan
        createChannel()
        try {
            startForeground(NOTIFICATION_ID, notification(null), ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
        } catch (e: Exception) {
            // No location permission or not allowed from the background: nothing to record.
            tracker = null
            stopSelf()
            return
        }
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "pacer:run")
            .apply { acquire(6 * 60 * 60 * 1000L) }
        startLocation()
        startSteps()
        settingsJob = scope.launch {
            app.settings.settings.collect {
                settings = it
                tracker?.autoBreaks = it.autoBreaks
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

    private fun startLocation() {
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) return
        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 1000)
            .setMinUpdateIntervalMillis(1000)
            .setWaitForAccurateLocation(false)
            .build()
        fused.requestLocationUpdates(request, locationCallback, Looper.getMainLooper())
    }

    private fun startSteps() {
        if (checkSelfPermission(Manifest.permission.ACTIVITY_RECOGNITION) != PackageManager.PERMISSION_GRANTED) return
        val sensors = getSystemService(SensorManager::class.java)
        sensors.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR)?.let {
            sensors.registerListener(stepListener, it, SensorManager.SENSOR_DELAY_FASTEST)
        }
    }

    private fun onLocation(location: Location) {
        val altitude = when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && location.hasMslAltitude() ->
                location.mslAltitudeMeters
            location.hasAltitude() -> location.altitude
            else -> null
        }
        tracker?.onFix(
            Fix(
                time = location.time,
                position = LatLon(location.latitude, location.longitude),
                accuracyM = if (location.hasAccuracy()) location.accuracy else 99f,
                speedMps = if (location.hasSpeed()) location.speed else null,
                altitudeM = altitude,
            ),
        )
    }

    private fun tick() {
        val run = tracker ?: return
        val now = System.currentTimeMillis()
        run.tick(now)
        val elapsed = now - run.startTime
        schedule?.let { plan ->
            // After a long stall play only the latest cue, not a burst.
            ScheduleClock.cues(plan, lastCueMs, elapsed).lastOrNull()?.let { cues.play(it, settings.alarms) }
        }
        lastCueMs = elapsed
        update(now, force = false)
        if (now - lastCheckpoint > CHECKPOINT_MS) {
            lastCheckpoint = now
            val checkpoint = run.checkpoint(now, schedule?.label)
            app.appScope.launch(Dispatchers.IO) { Checkpoints.write(this@TrackingService, checkpoint) }
        }
    }

    private fun update(now: Long, force: Boolean) {
        val run = tracker ?: return
        if (route.size != run.pointCount) route = run.route()
        val live = LiveRun(
            startTime = run.startTime,
            stats = run.stats(now),
            schedule = schedule,
            position = schedule?.let { ScheduleClock.at(it, now - run.startTime) },
            route = route,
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
        val now = System.currentTimeMillis()
        val recorded = run.finish(now, schedule?.label)
        Tracking.publish(null)
        app.appScope.launch {
            Checkpoints.delete(this@TrackingService)
            val keep = recorded.points.size >= 2 && recorded.endTime - recorded.startTime >= MIN_RUN_MS
            Tracking.finished(Finished(if (keep) app.runs.save(recorded) else null))
            if (keep && settings.healthConnect) {
                runCatching { HealthConnect.write(this@TrackingService, recorded) }
                    .onSuccess { Log.i(TAG, "run ${recorded.id} written to Health Connect") }
                    .onFailure { Log.w(TAG, "Health Connect write failed", it) }
            }
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun cleanup() {
        ticker?.cancel()
        settingsJob?.cancel()
        fused.removeLocationUpdates(locationCallback)
        getSystemService(SensorManager::class.java).unregisterListener(stepListener)
        wakeLock?.takeIf { it.isHeld }?.release()
        wakeLock = null
    }

    override fun onDestroy() {
        // Killed without Stop: save what we have.
        if (tracker != null) finish()
        scope.cancel()
        super.onDestroy()
    }

    private fun createChannel() {
        val channel =
            NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel),
                NotificationManager.IMPORTANCE_LOW,
            )
        channel.lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        channel.setShowBadge(false)
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun notification(live: LiveRun?): Notification {
        val format = Formatter(settings.units, settings.speedDisplay)
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val toggle = PendingIntent.getService(
            this,
            1,
            Intent(this, TrackingService::class.java).setAction(ACTION_BREAK),
            PendingIntent.FLAG_IMMUTABLE,
        )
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
            .setContentIntent(open)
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
                    toggle,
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
        private const val CHANNEL_ID = "run"
        private const val NOTIFICATION_ID = 1
        private const val CHECKPOINT_MS = 15_000L
        private const val MIN_RUN_MS = 60_000L

        // Notification.Builder#setRequestPromotedOngoing is not in the API 36 stubs yet; this is the extra it sets.
        private const val EXTRA_REQUEST_PROMOTED_ONGOING = "android.requestPromotedOngoing"
    }
}
