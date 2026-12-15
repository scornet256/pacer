package net.simoncor.pacer

import java.io.File
import net.simoncor.pacer.demo.DemoRuns
import net.simoncor.pacer.domain.Formatter
import net.simoncor.pacer.domain.Geo
import net.simoncor.pacer.domain.LatLon
import net.simoncor.pacer.domain.SegmentType
import net.simoncor.pacer.domain.SpeedDisplay
import net.simoncor.pacer.domain.Splits
import net.simoncor.pacer.domain.Units
import org.junit.Assert.assertEquals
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
}
