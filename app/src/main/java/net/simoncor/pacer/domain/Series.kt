package net.simoncor.pacer.domain

/** A value over time; null marks a gap (a break, or no data). */
data class Sample(val time: Long, val value: Double?)

object RunSeries {
    /**
     * Running pace in seconds per unit, smoothed over [windowMs]; null while not running.
     * One second of GPS is too jumpy to read, 20 s is what most watches show.
     */
    fun pace(points: List<TrackPoint>, segments: List<Segment>, unitM: Double, windowMs: Long = 20_000): List<Sample> {
        val running = segments.filter { it.type == SegmentType.RUN }.map { it.index }.toSet()
        return moving(points, windowMs) { point, speed ->
            if (point.segmentIndex !in running || speed < 0.5) null else unitM / speed
        }
    }

    fun speed(points: List<TrackPoint>, unitM: Double, windowMs: Long = 20_000): List<Sample> =
        moving(points, windowMs) { _, speed -> speed * 3600 / unitM }

    /**
     * Metres per second from the distance covered in the [windowMs] around each point, so the graphs agree with the
     * distance, the average and the splits. The speed the receiver reports can be more than 10% off. The window stays
     * within one segment, from the last point before it as the distance of a segment does, and does not cross a gap. A
     * point on its own only has the reported speed.
     */
    private fun moving(
        points: List<TrackPoint>,
        windowMs: Long,
        convert: (TrackPoint, Double) -> Double?,
    ): List<Sample> {
        val metres = DoubleArray(points.size)
        // The first point the window of each point may use.
        val first = IntArray(points.size)
        for (i in 1 until points.size) {
            val a = points[i - 1]
            val b = points[i]
            metres[i] = metres[i - 1] + Geo.distanceM(a.position, b.position)
            first[i] = when {
                gap(a, b) != null -> i
                a.segmentIndex != b.segmentIndex -> i - 1
                else -> first[i - 1]
            }
        }
        val half = windowMs / 2
        val out = ArrayList<Sample>(points.size)
        var from = 0
        var to = 0
        points.forEachIndexed { i, p ->
            // The point before is always in it: after standing still it can be longer ago than the window.
            while (from < first[i] || (from < i - 1 && p.time - points[from].time > half)) from++
            to = maxOf(to, i)
            while (to < points.lastIndex) {
                val next = points[to + 1]
                if (next.segmentIndex != p.segmentIndex || first[to + 1] != first[i] || next.time - p.time > half) break
                to++
            }
            val millis = points[to].time - points[from].time
            val speed = if (millis > 0) (metres[to] - metres[from]) * 1000 / millis else p.speedMps.toDouble()
            points.getOrNull(i - 1)?.let { gap(it, p) }?.let { out += it }
            out += Sample(p.time, convert(p, speed))
        }
        return out
    }

    fun cadence(points: List<TrackPoint>, windowMs: Long = 10_000): List<Sample> =
        smoothed(points, windowMs, { it.cadenceSpm?.toDouble() })

    fun altitude(points: List<TrackPoint>, windowMs: Long = 30_000): List<Sample> =
        smoothed(points, windowMs, { it.altitudeM })

    /**
     * Moving average over a time window, within one segment only so breaks don't blur in. Points without a value are
     * left out. Where nothing was recorded, a null sample marks the gap: standing still keeps no points, so its whole
     * segment can be missing, and GPS can drop out.
     */
    private fun smoothed(points: List<TrackPoint>, windowMs: Long, value: (TrackPoint) -> Double?): List<Sample> {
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
            known.getOrNull(i - 1)?.let { (before, _) -> gap(before, p) }?.let { out += it }
            out += Sample(p.time, sum / (i - from + 1))
        }
        return out
    }

    /** The null sample between two points when nothing was recorded there. */
    private fun gap(before: TrackPoint, p: TrackPoint): Sample? =
        if (p.time - before.time > GAP_MS || p.segmentIndex - before.segmentIndex > 1) {
            Sample((before.time + p.time) / 2, null)
        } else {
            null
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
