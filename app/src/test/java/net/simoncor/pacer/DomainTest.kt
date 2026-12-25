package net.simoncor.pacer

import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import net.simoncor.pacer.demo.DemoRuns
import net.simoncor.pacer.domain.AltitudeFusion
import net.simoncor.pacer.domain.DateOrder
import net.simoncor.pacer.domain.Formatter
import net.simoncor.pacer.domain.Geo
import net.simoncor.pacer.domain.LatLon
import net.simoncor.pacer.domain.PlanWalks
import net.simoncor.pacer.domain.Schedule
import net.simoncor.pacer.domain.Segment
import net.simoncor.pacer.domain.SegmentType
import net.simoncor.pacer.domain.SpeedDisplay
import net.simoncor.pacer.domain.Splits
import net.simoncor.pacer.domain.Steps
import net.simoncor.pacer.domain.TrackPoint
import net.simoncor.pacer.domain.Units
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DomainTest {
    private val loop: List<LatLon> by lazy {
        // Same file the app ships; a tiny parser keeps org.json (Android-only) out of the JVM test.
        val text = File("src/main/res/raw/demo_loop.json").readText()
        Regex("""\[(-?[\d.]+),(-?[\d.]+)]""").findAll(text).map {
            LatLon(it.groupValues[1].toDouble(), it.groupValues[2].toDouble())
        }.toList()
    }

    @Test
    fun distanceOfOneDegreeLatitude() {
        assertEquals(111_195.0, Geo.distanceM(LatLon(52.0, 4.6), LatLon(53.0, 4.6)), 50.0)
    }

    @Test
    fun stepsFromCadence() {
        fun point(second: Int, cadence: Float?) =
            TrackPoint(second * 1000L, LatLon(52.0, 5.0), 5f, 3f, 0, cadenceSpm = cadence)
        // Ten minutes at 170 steps a minute.
        assertEquals(1700, Steps.total((0..600).map { point(it, 170f) }))
        // A two-minute GPS gap counts as at most 30 seconds.
        val gap = listOf(point(0, 160f), point(120, 160f))
        assertEquals(80, Steps.total(gap))
        // No step sensor: no count.
        assertNull(Steps.total((0..60).map { point(it, null) }))
        assertEquals("1.02 m", Formatter(Units.METRIC).stepLength(1.02))
        assertEquals("3.3 ft", Formatter(Units.IMPERIAL).stepLength(1.0))
    }

    @Test
    fun dates() {
        val zone = ZoneId.of("UTC")
        val at = Instant.parse("2026-12-21T08:00:00Z").toEpochMilli()
        val before = Locale.getDefault()
        Locale.setDefault(Locale.ENGLISH)
        try {
            assertEquals("Monday 21 December 2026", Formatter().fullDate(at, zone))
            assertEquals("21 December", Formatter().shortDate(at, zone))
            val month = Formatter(dateOrder = DateOrder.MONTH)
            assertEquals("Monday, December 21, 2026", month.fullDate(at, zone))
            assertEquals("December 21", month.shortDate(at, zone))
            assertEquals("2026-12-21", Formatter(dateOrder = DateOrder.ISO).fullDate(at, zone))
        } finally {
            Locale.setDefault(before)
        }
        assertEquals(DateOrder.MONTH, DateOrder.from("MMMM d"))
        assertEquals(DateOrder.DAY, DateOrder.from("d MMMM"))
        assertEquals(DateOrder.DAY, DateOrder.from("d 'de' MMMM"))
    }

    @Test
    fun formatting() {
        assertEquals("42:17", Formatter.clock(2_537_000))
        assertEquals("1:02:17", Formatter.clock(3_737_000))
        val metric = Formatter()
        assertEquals("5.02 km", metric.distance(5020.0))
        assertEquals("6:00 /km", metric.pace(1000.0, 360_000))
        assertEquals("10.0 km/h", Formatter(speedDisplay = SpeedDisplay.SPEED).pace(1000.0, 360_000))
        assertEquals("3.12 mi", Formatter(Units.IMPERIAL).distance(5020.0))
    }

    @Test
    fun demoLoopIsAroundTheLake() {
        val length = loop.zipWithNext().sumOf { (a, b) -> Geo.distanceM(a, b) }
        assertEquals(3458.0, length, 25.0)
    }

    @Test
    fun steadyDemoRun() {
        val run = DemoRuns(loop).defaults()[0]
        assertEquals(1, run.segments.size)
        assertEquals(5020.0, run.runDistanceM, 1.0)
        assertEquals(30 * 60 + 12, run.points.size)
        // The GPS track (with noise) should measure close to the true distance.
        val gps = run.points.zipWithNext().sumOf { (a, b) -> Geo.distanceM(a.position, b.position) }
        assertEquals(5020.0, gps, 5020.0 * 0.06)
        val splits = Splits.of(run.points, run.segments, 1000.0)
        // 5 full km; the last 20 m is too short to count as a split.
        assertEquals(5, splits.size)
        splits.forEach {
            assertTrue("split ${it.number} ${it.durationMs}", it.durationMs in 300_000..420_000)
        }
    }

    @Test
    fun intervalDemoRun() {
        val run = DemoRuns(loop).defaults()[1]
        assertEquals(13, run.segments.size)
        assertEquals(7, run.segments.count { it.type == SegmentType.RUN && it.durationMs == 210_000L })
        assertEquals(6, run.segments.count { it.type == SegmentType.WALK && it.durationMs == 90_000L })
        assertEquals(4700.0, run.runDistanceM + run.walkDistanceM, 1.0)
        assertEquals(33 * 60_000L + 30_000L, run.endTime - run.startTime)
    }

    /** The first outdoor run (2026-12-16): 1:00 warm-up, 5 × 3:30 / 1:30, stopped after 14 minutes. */
    @Test
    fun plannedWalksAreNotBreaks() {
        val plan = Schedule("p", repeats = 5, runSeconds = 210, walkSeconds = 90, warmupSeconds = 60)
        fun seg(i: Int, type: SegmentType, from: Double, to: Double) =
            Segment(i, type, (from * 1000).toLong(), (to * 1000).toLong(), 0.0, auto = true)
        val segments = listOf(
            seg(0, SegmentType.WALK, 0.0, 69.7),
            seg(1, SegmentType.RUN, 69.7, 276.2),
            seg(2, SegmentType.WALK, 276.2, 369.6),
            seg(3, SegmentType.RUN, 369.6, 576.2),
            seg(4, SegmentType.WALK, 576.2, 671.1),
            seg(5, SegmentType.RUN, 671.1, 832.0),
            seg(6, SegmentType.WALK, 832.0, 841.0),
        )
        // Only the walk before Stop, in the middle of run 3, was a break.
        assertEquals(listOf(6), PlanWalks.breaks(segments, 0, plan).map { it.index })
        // Without the plan every walk counts, as before.
        assertEquals(4, PlanWalks.breaks(segments, 0, null).size)
        // Standing still where the plan says run is a break too.
        assertEquals(1, PlanWalks.breaks(listOf(seg(0, SegmentType.STAND, 100.0, 130.0)), 0, plan).size)
    }

    @Test
    fun withoutABarometerTheHeightIsGps() {
        val fusion = AltitudeFusion()
        // The first readings only fill the window.
        assertNull(fusion.next(-4.0, null))
        assertNull(fusion.next(-4.0, null))
        assertEquals(-4.0, fusion.next(-4.0, null)!!, 1e-9)
        assertNull(fusion.next(null, null))
    }

    @Test
    fun startUpOutliersAreDropped() {
        // The first heights of the 18 Dec run: about 40 m low, then settling towards the real -5 m.
        val fusion = AltitudeFusion()
        val kept = listOf(-47.4, -45.0, -18.6, -15.1, -5.0, -5.0, -5.0, -4.0, -6.0, -2.0)
            .mapNotNull { fusion.next(it, null) }
        assertEquals(listOf(-5.0, -4.0, -6.0, -2.0), kept)
        // Once settled, a single wild reading is skipped too.
        assertNull(fusion.next(-40.0, null))
        assertEquals(-5.0, fusion.next(-5.0, null)!!, 1e-9)
    }

    @Test
    fun theBarometerGivesTheShapeAndGpsTheLevel() {
        val fusion = AltitudeFusion()
        // Weather puts the barometer's own level far off; GPS (about -4 m, noisy) sets it.
        val base = 1020f
        val baseHeight = AltitudeFusion.pressureAltitude(base)
        var last = 0.0
        repeat(300) { i ->
            val noise = if (i % 2 == 0) 3.0 else -3.0
            fusion.next(-4.0 + noise, base)?.let { last = it }
        }
        assertEquals(-4.0, last, 0.5)
        // Climbing 10 m shows at once, before GPS catches up.
        val up = (1013.25 * Math.pow(1 - (baseHeight + 10) / 44330.0, 5.255)).toFloat()
        val climbed = fusion.next(-4.0, up)!!
        assertEquals(6.0, climbed, 0.5)
        // Without GPS heights it keeps following the barometer.
        assertEquals(climbed, fusion.next(null, up)!!, 1e-9)
    }
}
