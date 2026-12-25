package net.simoncor.pacer.domain

import kotlin.math.roundToInt

enum class SegmentType { RUN, WALK, STAND }

data class TrackPoint(
    val time: Long,
    val position: LatLon,
    val accuracyM: Float,
    val speedMps: Float,
    val segmentIndex: Int,
    val altitudeM: Double? = null,
    val cadenceSpm: Float? = null,
)

data class Segment(
    val index: Int,
    val type: SegmentType,
    val startTime: Long,
    val endTime: Long,
    val distanceM: Double,
    val auto: Boolean,
) {
    val durationMs: Long get() = endTime - startTime
}

/** A recorded (or generated) run before it is stored. */
data class RecordedRun(
    /** Stable id across devices and the future server; never reused. */
    val id: String = java.util.UUID.randomUUID().toString(),
    val startTime: Long,
    val endTime: Long,
    val points: List<TrackPoint>,
    val segments: List<Segment>,
    val isDemo: Boolean = false,
    /** The schedule's label when the run followed one, e.g. "7 × 3:30 / 1:30". */
    val schedule: String? = null,
    /** The whole plan, warm-up and cool-down included; null for a free run and for runs saved before v0.16.0. */
    val plan: Schedule? = null,
    /** Elevation came from the barometer (anchored to GPS); false means GPS only, and less accurate. */
    val barometer: Boolean = false,
    /** Known already when the run comes from a file or the server. */
    val weather: Weather? = null,
    /** What the user calls it; some demo runs have one too. */
    val name: String? = null,
    /** When the user chose the name, in milliseconds. */
    val namedAt: Long? = null,
) {
    val runDistanceM: Double get() = segments.filter { it.type == SegmentType.RUN }.sumOf { it.distanceM }
    val walkDistanceM: Double get() = segments.filter { it.type == SegmentType.WALK }.sumOf { it.distanceM }
    val movingTimeMs: Long get() = segments.filter { it.type == SegmentType.RUN }.sumOf { it.durationMs }

    /** Stops and off-plan walks; the walks the plan asked for are not breaks. */
    val breaks: List<Segment> get() = PlanWalks.breaks(segments, startTime, plan)
    val breakTimeMs: Long get() = breaks.sumOf { it.durationMs }
    val breakCount: Int get() = breaks.size
    val totalDistanceM: Double get() = segments.sumOf { it.distanceM }

    /** Long enough to be a run, not a mistaken tap on Start. */
    val worthKeeping: Boolean get() = points.size >= 2 && endTime - startTime >= MIN_RUN_MS

    private companion object {
        const val MIN_RUN_MS = 60_000L
    }
}

/**
 * Steps over a run, added up from the cadence sampled at each track point (about once a second), so runs recorded
 * before steps were shown get a count too. Null when the run has no cadence, i.e. the phone has no step sensor.
 */
object Steps {
    /** A longer gap between points counts as this long, so one lost stretch of GPS cannot inflate the total. */
    private const val MAX_GAP_MS = 30_000L

    fun total(points: List<TrackPoint>): Int? {
        if (points.none { it.cadenceSpm != null }) return null
        var steps = 0.0
        for ((a, b) in points.zipWithNext()) {
            val cadence = listOfNotNull(a.cadenceSpm, b.cadenceSpm).takeIf { it.isNotEmpty() }?.average() ?: continue
            steps += cadence * (b.time - a.time).coerceIn(0, MAX_GAP_MS) / 60_000.0
        }
        return steps.roundToInt()
    }
}

data class Split(val number: Int, val distanceM: Double, val durationMs: Long)

object Splits {
    /** Splits over running segments only, every [unitM] metres; the last one may be partial. */
    fun of(points: List<TrackPoint>, segments: List<Segment>, unitM: Double): List<Split> {
        val running = segments.filter { it.type == SegmentType.RUN }.map { it.index }.toSet()
        val splits = mutableListOf<Split>()
        var distance = 0.0
        var time = 0L
        var prev: TrackPoint? = null
        for (p in points) {
            val last = prev
            prev = p
            if (last == null || last.segmentIndex != p.segmentIndex || p.segmentIndex !in running) continue
            distance += Geo.distanceM(last.position, p.position)
            time += p.time - last.time
            if (distance >= unitM) {
                // Interpolate the time at exactly one unit; the rest carries over.
                val step = Geo.distanceM(last.position, p.position)
                val over = distance - unitM
                val stepTime = p.time - last.time
                val overTime = if (step > 0) (stepTime * over / step).toLong() else 0L
                splits += Split(splits.size + 1, unitM, time - overTime)
                distance = over
                time = overTime
            }
        }
        if (distance > unitM * 0.05) splits += Split(splits.size + 1, distance, time)
        return splits
    }
}
