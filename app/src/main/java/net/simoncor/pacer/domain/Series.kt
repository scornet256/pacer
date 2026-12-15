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
        return smoothed(points, windowMs) { it.speedMps.toDouble() }.mapIndexed { i, s ->
            val speed = s.value
            if (points[i].segmentIndex !in running || speed == null || speed < 0.5) {
                Sample(s.time, null)
            } else {
                Sample(s.time, unitM / speed)
            }
        }
    }

    fun speed(points: List<TrackPoint>, unitM: Double, windowMs: Long = 20_000): List<Sample> =
        smoothed(points, windowMs) { it.speedMps.toDouble() }.map { s ->
            Sample(s.time, s.value?.let { it * 3600 / unitM })
        }

    fun cadence(points: List<TrackPoint>, windowMs: Long = 10_000): List<Sample> =
        smoothed(points, windowMs) { it.cadenceSpm?.toDouble() }

    fun altitude(points: List<TrackPoint>, windowMs: Long = 30_000): List<Sample> =
        smoothed(points, windowMs) { it.altitudeM }

    /** Moving average over a time window, within one segment only so breaks don't blur in. */
    private fun smoothed(points: List<TrackPoint>, windowMs: Long, value: (TrackPoint) -> Double?): List<Sample> {
        val out = ArrayList<Sample>(points.size)
        var from = 0
        var sum = 0.0
        var count = 0
        for (i in points.indices) {
            val p = points[i]
            value(p)?.let {
                sum += it
                count++
            }
            while (from < i && (p.time - points[from].time > windowMs || points[from].segmentIndex != p.segmentIndex)) {
                value(points[from])?.let {
                    sum -= it
                    count--
                }
                from++
            }
            out += Sample(p.time, if (count > 0 && value(p) != null) sum / count else null)
        }
        return out
    }

    /** At most [max] samples, keeping gaps, so a long run draws quickly. */
    fun downsample(samples: List<Sample>, max: Int = 400): List<Sample> {
        if (samples.size <= max) return samples
        val step = samples.size.toDouble() / max
        return List(max) { samples[(it * step).toInt()] }
    }
}
