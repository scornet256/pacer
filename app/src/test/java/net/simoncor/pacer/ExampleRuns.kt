package net.simoncor.pacer

import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random
import net.simoncor.pacer.domain.Geo
import net.simoncor.pacer.domain.LatLon
import net.simoncor.pacer.domain.RecordedRun
import net.simoncor.pacer.domain.Segment
import net.simoncor.pacer.domain.SegmentType
import net.simoncor.pacer.domain.TrackPoint

/**
 * Runs to test with: generates believable ones along a closed loop (the path around the Toolenburgerplas, routed on
 * OpenStreetMap data), with 1 s GPS points and a little GPS noise.
 */
class ExampleRuns(private val loop: List<LatLon>) {
    private val cumulative: DoubleArray = DoubleArray(loop.size).also { acc ->
        for (i in 1 until loop.size) acc[i] = acc[i - 1] + Geo.distanceM(loop[i - 1], loop[i])
    }
    private val loopLength = cumulative.last()

    data class Block(val type: SegmentType, val seconds: Int)

    /** Position at [distance] metres along the loop, wrapping around; [reverse] runs it the other way. */
    fun positionAt(distance: Double, reverse: Boolean = false): LatLon {
        var d = distance % loopLength
        if (reverse) d = loopLength - d
        var i = cumulative.binarySearch(d).let { if (it >= 0) it else -it - 2 }.coerceIn(0, loop.size - 2)
        while (i < loop.size - 2 && cumulative[i + 1] < d) i++
        val span = cumulative[i + 1] - cumulative[i]
        val f = if (span > 0) (d - cumulative[i]) / span else 0.0
        val a = loop[i]
        val b = loop[i + 1]
        return LatLon(a.lat + (b.lat - a.lat) * f, a.lon + (b.lon - a.lon) * f)
    }

    /**
     * Builds a run from [blocks]; running speeds are scaled so the total distance is [totalM].
     * Walking is ~5.4 km/h. Speeds wobble a little so splits and pace look real.
     */
    fun generate(start: Long, blocks: List<Block>, totalM: Double, seed: Int, reverse: Boolean = false): RecordedRun {
        val random = Random(seed)
        val walkMps = 1.5
        val runSeconds = blocks.filter { it.type == SegmentType.RUN }.sumOf { it.seconds }

        // Raw speed profile per second, then scale running seconds to hit the distance exactly.
        // The wobble runs on the clock of the whole run, so each interval looks different; runners
        // also fade a little towards the end.
        val total = blocks.sumOf { it.seconds }.toDouble()
        var elapsed = 0
        val raw = blocks.map { block ->
            DoubleArray(block.seconds) { s ->
                val at = elapsed + s
                val wobble = 1 + 0.035 * sin(2 * PI * at / 310.0) + 0.02 * sin(2 * PI * at / 97.0 + 1.3) +
                    random.nextDouble(-0.02, 0.02) - 0.04 * (at / total)
                when (block.type) {
                    SegmentType.RUN -> wobble * (if (s < 12) 0.9 + 0.008 * s else 1.0)
                    SegmentType.WALK -> walkMps * (1 + random.nextDouble(-0.05, 0.05))
                    SegmentType.STAND -> 0.0
                }
            }.also { elapsed += block.seconds }
        }
        val runRaw = raw.zip(blocks).filter { it.second.type == SegmentType.RUN }.sumOf { it.first.sum() }
        val walkM = raw.zip(blocks).filter { it.second.type == SegmentType.WALK }.sumOf { it.first.sum() }
        val runScale = (totalM - walkM) / runRaw
        require(runSeconds > 0 && runScale > 0) { "no running time" }

        val points = mutableListOf<TrackPoint>()
        val segments = mutableListOf<Segment>()
        var distance = 0.0
        var time = start
        var noiseN = 0.0
        var noiseE = 0.0
        blocks.forEachIndexed { index, block ->
            val segStart = time
            val segStartDistance = distance
            raw[index].forEach { v ->
                val speed = if (block.type == SegmentType.RUN) v * runScale else v
                distance += speed
                time += 1000
                // GPS noise as a slow random walk, kept within a few metres.
                noiseN = (noiseN + random.nextDouble(-0.6, 0.6)).coerceIn(-3.0, 3.0)
                noiseE = (noiseE + random.nextDouble(-0.6, 0.6)).coerceIn(-3.0, 3.0)
                // Cadence follows speed a little, as it does for real runners.
                val cadence = when (block.type) {
                    SegmentType.RUN -> 150 + 6 * speed + random.nextDouble(-2.0, 2.0)
                    SegmentType.WALK -> 104 + 4 * speed + random.nextDouble(-2.0, 2.0)
                    SegmentType.STAND -> 0.0
                }
                // Fake terrain: Hoofddorp is flat, so a couple of gentle rises (a dike, a bridge) of a few metres.
                val along = (distance % loopLength) / loopLength
                val altitude = -4.0 + 3.0 * sin(2 * PI * along) + 1.2 * sin(6 * PI * along + 1.0) +
                    random.nextDouble(-0.2, 0.2)
                points += TrackPoint(
                    time = time,
                    position = Geo.offset(positionAt(distance, reverse), noiseN, noiseE),
                    accuracyM = random.nextDouble(3.5, 8.0).toFloat(),
                    speedMps = speed.toFloat(),
                    segmentIndex = index,
                    cadenceSpm = cadence.toFloat(),
                    altitudeM = altitude,
                )
            }
            segments += Segment(index, block.type, segStart, time, distance - segStartDistance, auto = true)
        }
        // Fixed ids, so demo runs keep the same id after remove and re-add.
        val id = java.util.UUID.nameUUIDFromBytes("pacer-demo-$seed".toByteArray()).toString()
        return RecordedRun(id, start, time, points, segments, isDemo = true)
    }

    /** The two runs asked for: a steady ~5 km and a 7 x 3:30 / 6 x 1:30 interval run of 4.7 km. */
    fun defaults(zone: ZoneId = ZoneId.of("Europe/Amsterdam")): List<RecordedRun> {
        val steady = generate(
            start = LocalDateTime.of(2026, 12, 4, 20, 0).atZone(zone).toInstant().toEpochMilli(),
            blocks = listOf(Block(SegmentType.RUN, 30 * 60 + 12)),
            totalM = 5020.0,
            seed = 4,
        )
        val intervals = generate(
            start = LocalDateTime.of(2026, 12, 15, 18, 30).atZone(zone).toInstant().toEpochMilli(),
            blocks = (0 until 13).map { if (it % 2 == 0) Block(SegmentType.RUN, 210) else Block(SegmentType.WALK, 90) },
            totalM = 4700.0,
            seed = 15,
            reverse = true,
        )
        return listOf(steady, intervals)
    }
}
