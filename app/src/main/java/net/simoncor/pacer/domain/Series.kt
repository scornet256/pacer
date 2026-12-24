package net.simoncor.pacer.domain

/** A value over time; null marks a gap (a break, or no data). */
data class Sample(val time: Long, val value: Double?)

object RunSeries {
    /**
     * Running pace in seconds per unit, smoothed over [windowMs]; null while not running.
     * Raw 1 s GPS speed is too jumpy to read, 20 s is what most watches show.
     */
    fun pace(points: List<TrackPoint>, segments: List<Segment>, unitM: Double, windowMs: Long = 20_000): List<Sample> {
        val running = segments.filter { it.type == SegmentType.RUN }.map { it.index }.toSet()
        return smoothed(points, windowMs, { it.speedMps.toDouble() }) { point, speed ->
            if (point.segmentIndex !in running || speed < 0.5) null else unitM / speed
        }
    }

    fun speed(points: List<TrackPoint>, unitM: Double, windowMs: Long = 20_000): List<Sample> =
        smoothed(points, windowMs, { it.speedMps.toDouble() }) { _, speed -> speed * 3600 / unitM }

    fun cadence(points: List<TrackPoint>, windowMs: Long = 10_000): List<Sample> =
        smoothed(points, windowMs, { it.cadenceSpm?.toDouble() })

    fun altitude(points: List<TrackPoint>, windowMs: Long = 30_000): List<Sample> =
        smoothed(points, windowMs, { it.altitudeM })

    /**
     * Moving average over a time window, within one segment only so breaks don't blur in. Points without a value are
     * left out. Where nothing was recorded, a null sample marks the gap: standing still keeps no points, so its whole
     * segment can be missing, and GPS can drop out.
     */
    private fun smoothed(
        points: List<TrackPoint>,
        windowMs: Long,
        value: (TrackPoint) -> Double?,
        convert: (TrackPoint, Double) -> Double? = { _, average -> average },
    ): List<Sample> {
        val known = points.mapNotNull { p -> value(p)?.let { p to it } }
        val out = ArrayList<Sample>(known.size)
        var from = 0
        var sum = 0.0
        known.forEachIndexed { i, (p, v) ->
            sum += v
            while (p.time - known[from].first.time > windowMs || known[from].first.segmentIndex != p.segmentIndex) {
                sum -= known[from].second
                from++
            }
            val before = known.getOrNull(i - 1)?.first
            if (before != null && (p.time - before.time > GAP_MS || p.segmentIndex - before.segmentIndex > 1)) {
                out += Sample((before.time + p.time) / 2, null)
            }
            out += Sample(p.time, convert(p, sum / (i - from + 1)))
        }
        return out
    }

    /** At most [max] samples, so a long run draws quickly; a gap anywhere in a step stays a gap. */
    fun downsample(samples: List<Sample>, max: Int = 400): List<Sample> {
        if (samples.size <= max) return samples
        val step = samples.size.toDouble() / max
        return List(max) { i ->
            val part = samples.subList((i * step).toInt(), ((i + 1) * step).toInt().coerceAtMost(samples.size))
            part.firstOrNull { it.value == null } ?: part.first()
        }
    }

    /** The value nearest to [time]; null in a gap. */
    fun valueAt(samples: List<Sample>, time: Long): Double? = nearest(samples, time) { it.time }?.value

    /** The point nearest to [time]. */
    fun pointAt(points: List<TrackPoint>, time: Long): TrackPoint? = nearest(points, time) { it.time }

    /** [items] are in order of time. */
    private inline fun <T> nearest(items: List<T>, time: Long, crossinline timeOf: (T) -> Long): T? {
        val found = items.binarySearch { timeOf(it).compareTo(time) }
        if (found >= 0) return items[found]
        val after = items.getOrNull(-found - 1)
        val before = items.getOrNull(-found - 2)
        return when {
            before == null -> after
            after == null -> before
            else -> if (time - timeOf(before) <= timeOf(after) - time) before else after
        }
    }

    /** Longer than the pauses the GPS jitter filter leaves in a slow walk (up to about 15 s). */
    private const val GAP_MS = 30_000L
}
