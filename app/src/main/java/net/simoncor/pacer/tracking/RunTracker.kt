package net.simoncor.pacer.tracking

import java.util.UUID
import kotlin.math.max
import kotlin.math.min
import kotlinx.serialization.Serializable
import net.simoncor.pacer.domain.Geo
import net.simoncor.pacer.domain.LatLon
import net.simoncor.pacer.domain.RecordedRun
import net.simoncor.pacer.domain.Schedule
import net.simoncor.pacer.domain.Segment
import net.simoncor.pacer.domain.SegmentType
import net.simoncor.pacer.domain.TrackPoint

/** A location fix as the tracker sees it; [time] is on the run's clock, [speedMps] is null when the receiver gives none. */
data class Fix(
    val time: Long,
    val position: LatLon,
    val accuracyM: Float,
    val speedMps: Float? = null,
    val altitudeM: Double? = null,
    /** For the debug log: how far off the receiver thinks [altitudeM] may be. */
    val verticalAccuracyM: Float? = null,
    /** For the debug log: the barometer at this fix, on phones that have one. */
    val pressureHpa: Float? = null,
)

@Serializable
data class OpenSegment(val type: SegmentType, val startTime: Long, val auto: Boolean)

data class LiveStats(
    val elapsedMs: Long,
    val distanceM: Double,
    val speedMps: Double?,
    val cadenceSpm: Float?,
    val state: SegmentType,
    val autoState: Boolean,
    val accuracyM: Float?,
    val hasFix: Boolean,
)

/**
 * Turns location fixes and steps into a track with run and break segments. Pure logic, no Android: the service
 * feeds it, the tests too.
 *
 * Automatic breaks (docs/plan.md): a break starts when cadence drops under 130 spm and speed under 7 km/h for 5 s,
 * and ends when cadence reaches 140 spm or speed passes 8 km/h for 3 s. Without a step sensor only speed counts.
 * A segment change is dated back to when the condition started.
 */
class RunTracker(val id: String = UUID.randomUUID().toString(), val startTime: Long, var autoBreaks: Boolean = true) {
    private val points = mutableListOf<TrackPoint>()
    private val segments = mutableListOf(OpenSegment(SegmentType.RUN, startTime, auto = false))
    private val speeds = ArrayDeque<Pair<Long, Double>>()
    private val steps = ArrayDeque<Long>()
    private var hasStepSensor = false
    private var candidateSince: Long? = null
    private var movingSince: Long? = null
    private var lastAccuracy: Float? = null
    private var lastTraceSecond = -1L
    private var firstFixAt: Long? = null
    private var settling = true

    /** Debug trace: every decision the tracker makes, for the debug log (docs/debug-log.md). */
    var trace: ((type: String, fields: Map<String, Any?>) -> Unit)? = null

    private fun fixTrace(fix: Fix, result: String, speed: Double? = null) = trace?.invoke(
        "fix",
        mapOf(
            "fix_t" to fix.time,
            "lat" to fix.position.lat,
            "lon" to fix.position.lon,
            "acc" to fix.accuracyM,
            "reported" to fix.speedMps,
            "speed" to speed,
            "alt" to fix.altitudeM,
            "alt_acc" to fix.verticalAccuracyM,
            "baro" to fix.pressureHpa,
            "result" to result,
        ),
    )

    var distanceM = 0.0
        private set
    var manualBreak = false
        private set

    val pointCount: Int get() = points.size
    val state: SegmentType get() = segments.last().type

    fun onStep(time: Long) {
        hasStepSensor = true
        steps.addLast(time)
        while (steps.isNotEmpty() && steps.first() < time - CADENCE_WINDOW_MS) steps.removeFirst()
    }

    fun cadence(now: Long): Float? {
        if (!hasStepSensor) return null
        return steps.count { it > now - CADENCE_WINDOW_MS } * (60_000f / CADENCE_WINDOW_MS)
    }

    /** Speed over the last [windowMs], from the receiver's speed or the distance between fixes. */
    fun speed(now: Long, windowMs: Long = 5_000): Double? {
        val recent = speeds.filter { it.first > now - windowMs }
        return if (recent.isEmpty()) null else recent.sumOf { it.second } / recent.size
    }

    /** Distance covered over the last 10 s of points, as shown on screen; steadier than single fixes. */
    private fun recentSpeed(now: Long): Double? {
        val recent = points.takeLastWhile { it.time > now - 10_000 }
        if (recent.size < 2) return speed(now, 10_000)
        val metres = recent.zipWithNext { a, b -> Geo.distanceM(a.position, b.position) }.sum()
        return metres / ((recent.last().time - recent.first().time) / 1000.0)
    }

    /** Returns false when the fix is dropped as too inaccurate or impossible. */
    fun onFix(fix: Fix): Boolean {
        lastAccuracy = fix.accuracyM
        if (fix.accuracyM > MAX_ACCURACY_M) return false.also { fixTrace(fix, "accuracy") }
        val prev = points.lastOrNull()
        val after = prev?.time ?: (startTime - 1)
        if (fix.time <= after) return false.also { fixTrace(fix, "stale") }
        val d = prev?.let { Geo.distanceM(it.position, fix.position) } ?: 0.0
        val dt = prev?.let { (fix.time - it.time) / 1000.0 } ?: 0.0
        if (settles(fix, d, dt)) {
            // The positions so far were off, not you: the track starts here instead of drawing the correction.
            points.clear()
            distanceM = 0.0
            fix.speedMps?.let { speeds.addLast(fix.time to it.toDouble()) }
            addPoint(fix, fix.speedMps?.toDouble())
            fixTrace(fix, "restart", fix.speedMps?.toDouble())
            return true
        }
        if (prev != null && d / dt > MAX_SPEED_MPS) return false.also { fixTrace(fix, "jump") }

        val moved = if (prev != null) d / dt else null
        // Some receivers report 0 while you clearly move; then the positions win.
        // Compared with ~5 s ago, real movement adds up while GPS wander does not.
        val earlier = points.lastOrNull { it.time <= fix.time - 4_000 }
        val clearlyMoved = earlier != null &&
            Geo.distanceM(earlier.position, fix.position).let { net ->
                net > fix.accuracyM + 3 && net / ((fix.time - earlier.time) / 1000.0) > 1.5
            }
        val reported = fix.speedMps?.toDouble()?.takeUnless { it < 0.3 && clearlyMoved }
        val speed = reported ?: moved
        if (speed != null) speeds.addLast(fix.time to speed)
        while (speeds.isNotEmpty() && speeds.first().first < fix.time - SPEED_HISTORY_MS) speeds.removeFirst()

        // Standing still the position wanders by a few metres; only keep a point once it is clearly further on.
        // The receiver's Doppler speed is a good "not moving" signal, better than the positions themselves.
        if (prev != null) {
            val accuracy = min(max(fix.accuracyM, prev.accuracyM), 10f)
            val still = reported != null && reported < 0.5
            if (d < accuracy * 0.5 || (still && d < accuracy * 1.5)) return true.also { fixTrace(fix, "jitter", speed) }
        }

        addPoint(fix, speed)
        distanceM += d
        fixTrace(fix, "kept", speed)
        return true
    }

    private fun addPoint(fix: Fix, speed: Double?) {
        points += TrackPoint(
            time = fix.time,
            position = fix.position,
            accuracyM = fix.accuracyM,
            speedMps = (speed ?: 0.0).toFloat(),
            segmentIndex = segments.lastIndex,
            altitudeM = fix.altitudeM,
            cadenceSpm = cadence(fix.time),
        )
    }

    /**
     * True when [fix] corrects the first positions, which can be tens of metres off: it lies [d] metres from the last
     * point, clearly further than the receiver's speed allows in [dt] seconds. Only until the receiver is sure.
     */
    private fun settles(fix: Fix, d: Double, dt: Double): Boolean {
        if (!settling) return false
        val first = firstFixAt ?: fix.time.also { firstFixAt = it }
        settling = fix.accuracyM > SETTLED_ACCURACY_M && fix.time - first < SETTLING_MS
        val reported = fix.speedMps ?: return false
        // Some receivers report 0 while you move: only believe it when the steps agree.
        if (reported < 0.3 && (cadence(fix.time) ?: BREAK_CADENCE) >= WALK_CADENCE) return false
        return points.isNotEmpty() && d - reported * dt > SETTLING_JUMP_M
    }

    /** Called about once a second; decides on automatic breaks. */
    fun tick(now: Long) {
        val speed = speed(now)
        val cadence = cadence(now)
        if (trace != null && now / 1000 != lastTraceSecond) {
            lastTraceSecond = now / 1000
            trace?.invoke(
                "tick",
                mapOf(
                    "speed" to speed,
                    "recent" to recentSpeed(now),
                    "cadence" to cadence,
                    "state" to state.name,
                    "auto" to segments.last().auto,
                    "manual" to manualBreak,
                    "candidate_ms" to candidateSince?.let { now - it },
                    "distance" to distanceM,
                ),
            )
        }
        // An automatic break that began standing still becomes a walk once you move on.
        val last = segments.last()
        if (last.type == SegmentType.STAND && last.auto && speed != null && speed > 0.8) {
            val since = movingSince ?: now.also { movingSince = it }
            if (now - since >= 3_000) {
                segments[segments.lastIndex] = last.copy(type = SegmentType.WALK)
                trace?.invoke("segment", mapOf("type" to "WALK", "auto" to true, "from" to "STAND", "at" to now))
            }
        } else {
            movingSince = null
        }

        if (!autoBreaks || manualBreak || (speed == null && cadence == null)) {
            candidateSince = null
            return
        }
        val running = state == SegmentType.RUN
        val candidate = if (running) {
            (cadence == null || cadence < BREAK_CADENCE) && (speed == null || speed < BREAK_SPEED_MPS)
        } else {
            (cadence != null && cadence >= RUN_CADENCE) || (speed != null && speed > RUN_SPEED_MPS)
        }
        if (!candidate) {
            candidateSince = null
            return
        }
        val since = candidateSince ?: now.also { candidateSince = it }
        if (now - since < if (running) 5_000 else 3_000) return
        candidateSince = null
        // The 5 s speed average lags the real change by about half its window.
        val changedAt = if (speed != null) since - SPEED_LAG_MS else since
        if (running) {
            val still = (speed ?: 0.0) < 0.6 && (cadence == null || cadence < 40)
            switchTo(if (still) SegmentType.STAND else SegmentType.WALK, changedAt, auto = true)
        } else {
            switchTo(SegmentType.RUN, changedAt, auto = true)
        }
    }

    /** The Break / Resume button. Resuming from an automatic break works too. */
    fun toggleBreak(now: Long) {
        candidateSince = null
        trace?.invoke("break_button", mapOf("state" to state.name))
        if (state == SegmentType.RUN) {
            manualBreak = true
            switchTo(SegmentType.WALK, now, auto = false)
        } else {
            manualBreak = false
            switchTo(SegmentType.RUN, now, auto = false)
        }
    }

    private fun switchTo(type: SegmentType, at: Long, auto: Boolean) {
        val current = segments.last()
        val start = max(at, current.startTime)
        trace?.invoke(
            "segment",
            mapOf("type" to type.name, "auto" to auto, "from" to current.type.name, "at" to start, "requested" to at),
        )
        // A change in the first seconds (e.g. the warm-up walk) replaces the opening segment instead of leaving a stub.
        if (start == current.startTime || (segments.size == 1 && start - current.startTime < START_GRACE_MS)) {
            segments[segments.lastIndex] = OpenSegment(type, current.startTime, auto)
            return
        }
        segments += OpenSegment(type, start, auto)
        val index = segments.lastIndex
        for (i in points.indices.reversed()) {
            if (points[i].time < start) break
            points[i] = points[i].copy(segmentIndex = index)
        }
    }

    fun stats(now: Long): LiveStats = LiveStats(
        elapsedMs = now - startTime,
        distanceM = distanceM,
        speedMps = recentSpeed(now),
        cadenceSpm = cadence(now),
        state = state,
        autoState = segments.last().auto,
        accuracyM = lastAccuracy,
        hasFix = lastAccuracy != null && lastAccuracy!! <= MAX_ACCURACY_M,
    )

    fun finish(end: Long, plan: Schedule?, barometer: Boolean = false): RecordedRun =
        assemble(id, startTime, end, points, segments, plan).copy(barometer = barometer)

    /** The state of the run and its points from index [from] on, for the [RunJournal]. */
    fun checkpoint(now: Long, plan: Schedule?, barometer: Boolean = false, from: Int = 0): Checkpoint {
        // The first points can still be replaced (see settles), so at first every checkpoint holds them all.
        val early = firstFixAt.let { it == null || now - it < 4 * SETTLING_MS }
        val new = points.subList(if (early) 0 else from.coerceIn(0, points.size), points.size)
        return Checkpoint(
            id = id,
            startTime = startTime,
            lastTime = now,
            plan = plan,
            barometer = barometer,
            segments = segments.toList(),
            from = points.size - new.size,
            t = new.map { it.time },
            lat = new.map { it.position.lat },
            lon = new.map { it.position.lon },
            accuracyM = new.map { it.accuracyM },
            speedMps = new.map { it.speedMps },
            altitudeM = new.map { it.altitudeM },
            cadenceSpm = new.map { it.cadenceSpm },
        )
    }

    companion object {
        const val MAX_ACCURACY_M = 25f
        const val START_GRACE_MS = 10_000L
        const val SETTLED_ACCURACY_M = 5f
        const val SETTLING_MS = 30_000L
        const val SETTLING_JUMP_M = 4.0
        const val MAX_SPEED_MPS = 12.0
        const val BREAK_CADENCE = 130f
        const val RUN_CADENCE = 140f
        const val WALK_CADENCE = 60f
        const val BREAK_SPEED_MPS = 7 / 3.6
        const val RUN_SPEED_MPS = 8 / 3.6
        private const val CADENCE_WINDOW_MS = 10_000L
        private const val SPEED_HISTORY_MS = 15_000L
        private const val SPEED_LAG_MS = 2_500L
    }
}

/**
 * One line of the [RunJournal]: the run's state at [lastTime] and its points from index [from] on. The points carry no
 * segment: a break is dated back over points that are already written, so [toRun] works it out from the segments.
 */
@Serializable
data class Checkpoint(
    val id: String,
    val startTime: Long,
    val lastTime: Long,
    val segments: List<OpenSegment>,
    val from: Int,
    val t: List<Long>,
    val lat: List<Double>,
    val lon: List<Double>,
    val accuracyM: List<Float>,
    val speedMps: List<Float>,
    val altitudeM: List<Double?>,
    val cadenceSpm: List<Float?>,
    val plan: Schedule? = null,
    val barometer: Boolean = false,
) {
    /** This checkpoint followed by [next]; points that are in both come from [next]. */
    operator fun plus(next: Checkpoint): Checkpoint {
        val keep = (next.from - from).coerceIn(0, t.size)
        return next.copy(
            from = from,
            t = t.take(keep) + next.t,
            lat = lat.take(keep) + next.lat,
            lon = lon.take(keep) + next.lon,
            accuracyM = accuracyM.take(keep) + next.accuracyM,
            speedMps = speedMps.take(keep) + next.speedMps,
            altitudeM = altitudeM.take(keep) + next.altitudeM,
            cadenceSpm = cadenceSpm.take(keep) + next.cadenceSpm,
        )
    }

    fun toRun(): RecordedRun {
        var segment = 0
        val points = t.indices.map { i ->
            while (segment < segments.lastIndex && segments[segment + 1].startTime <= t[i]) segment++
            TrackPoint(t[i], LatLon(lat[i], lon[i]), accuracyM[i], speedMps[i], segment, altitudeM[i], cadenceSpm[i])
        }
        val end = max(lastTime, t.lastOrNull() ?: lastTime)
        return assemble(id, startTime, end, points, segments, plan).copy(barometer = barometer)
    }
}

/**
 * Closes the segments: drops ones under a second, merges neighbours of the same type, and gives each its distance
 * (a step between two points counts for the segment of the later point).
 */
fun assemble(
    id: String,
    start: Long,
    end: Long,
    points: List<TrackPoint>,
    open: List<OpenSegment>,
    plan: Schedule?,
): RecordedRun {
    val kept = mutableListOf<OpenSegment>()
    val remap = IntArray(open.size)
    open.forEachIndexed { i, s ->
        val until = open.getOrNull(i + 1)?.startTime ?: end
        val last = kept.lastOrNull()
        if (last != null && (until - s.startTime < 1_000 || last.type == s.type)) {
            remap[i] = kept.lastIndex
        } else {
            kept += s
            remap[i] = kept.lastIndex
        }
    }
    val newPoints = points.map { it.copy(segmentIndex = remap[it.segmentIndex.coerceIn(0, open.lastIndex)]) }
    val distance = DoubleArray(kept.size)
    for ((a, b) in newPoints.zipWithNext()) distance[b.segmentIndex] += Geo.distanceM(a.position, b.position)
    val segments = kept.mapIndexed { i, s ->
        Segment(
            index = i,
            type = s.type,
            startTime = s.startTime,
            endTime = kept.getOrNull(i + 1)?.startTime ?: end,
            distanceM = distance[i],
            auto = s.auto,
        )
    }
    return RecordedRun(
        id = id,
        startTime = start,
        endTime = end,
        points = newPoints,
        segments = segments,
        schedule = plan?.label,
        plan = plan,
    )
}
