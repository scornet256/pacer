package net.simoncor.pacer

import net.simoncor.pacer.domain.Formatter
import net.simoncor.pacer.domain.Geo
import net.simoncor.pacer.domain.LatLon
import net.simoncor.pacer.domain.RunSeries
import net.simoncor.pacer.domain.Sample
import net.simoncor.pacer.domain.Segment
import net.simoncor.pacer.domain.SegmentType
import net.simoncor.pacer.domain.TrackPoint
import net.simoncor.pacer.domain.Units
import net.simoncor.pacer.ui.history.Outline
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SeriesTest {
    private fun point(
        second: Int,
        segment: Int = 0,
        speed: Float = 3f,
        altitude: Double? = 5.0,
        metres: Double = second * speed.toDouble(),
    ) = TrackPoint(second * 1000L, Geo.offset(LatLon(52.0, 5.0), metres, 0.0), 5f, speed, segment, altitude, 170f)

    private fun segment(index: Int, type: SegmentType) = Segment(index, type, 0, 0, 0.0, auto = true)

    @Test
    fun steadyRunningIsAFlatLine() {
        val points = (1..60).map { point(it) }
        val pace = RunSeries.pace(points, listOf(segment(0, SegmentType.RUN)), 1000.0)
        assertEquals(60, pace.size)
        pace.forEach { assertEquals(1000.0 / 3, it.value!!, 1e-3) }
        assertEquals(10.8, RunSeries.speed(points, 1000.0).last().value!!, 1e-3)
    }

    @Test
    fun theDistanceCountsNotTheReportedSpeed() {
        // The receiver says 2.4 m/s, the positions 2.75.
        val points = (1..60).map { point(it, speed = 2.4f, metres = it * 2.75) }
        RunSeries.speed(points, 1000.0).forEach { assertEquals(9.9, it.value!!, 1e-3) }
        val pace = RunSeries.pace(points, listOf(segment(0, SegmentType.RUN)), 1000.0)
        pace.forEach { assertEquals(1000 / 2.75, it.value!!, 1e-3) }
    }

    @Test
    fun aChangeOfSpeedShowsWhenItHappens() {
        val points = (0..120).map { point(it, metres = if (it <= 60) it * 2.0 else 120 + (it - 60) * 4.0) }
        val speed = RunSeries.speed(points, 3600.0)
        assertEquals(2.0, RunSeries.valueAt(speed, 50_000)!!, 1e-3)
        assertEquals(3.0, RunSeries.valueAt(speed, 60_000)!!, 1e-3)
        assertEquals(4.0, RunSeries.valueAt(speed, 70_000)!!, 1e-3)
    }

    @Test
    fun aShortStopIsADip() {
        // Standing still for 8 s keeps no points; the break only has the seconds of speeding up again.
        val points = (1..30).map { point(it) } +
            (38..40).map { point(it, segment = 1, metres = 90 + (it - 37) * 3.0) } +
            (41..70).map { point(it, segment = 2, metres = 99 + (it - 40) * 3.0) }
        val stop = RunSeries.speed(points, 3600.0).filter { it.time in 31_000L..40_000L }
        assertEquals(3, stop.size)
        stop.forEach { assertEquals(0.9, it.value!!, 1e-3) }
    }

    @Test
    fun aStandWithoutPointsIsAGap() {
        // Segment 1 (standing) kept no points at all.
        val points = (1..20).map { point(it) } + (35..60).map { point(it, segment = 2) }
        val gap = RunSeries.speed(points, 1000.0).single { it.value == null }
        assertTrue(gap.time in 20_000L..35_000L)
    }

    @Test
    fun lostGpsIsAGapButAFewMissingSecondsAreNot() {
        assertEquals(1, RunSeries.speed(listOf(point(1), point(2), point(40)), 1000.0).count { it.value == null })
        assertEquals(0, RunSeries.speed(listOf(point(1), point(2), point(17)), 1000.0).count { it.value == null })
    }

    @Test
    fun aSkippedHeightDoesNotBreakTheLine() {
        val points = (1..20).map { point(it, altitude = if (it == 10) null else 5.0) }
        assertEquals(19, RunSeries.altitude(points).count { it.value == 5.0 })
        assertTrue(RunSeries.altitude(points).none { it.value == null })
        assertEquals(emptyList<Sample>(), RunSeries.altitude((1..20).map { point(it, altitude = null) }))
    }

    @Test
    fun aWalkIsNotInThePaceAndDoesNotBlurIntoIt() {
        val points = (1..60).map { point(it) } + (61..120).map { point(it, segment = 1, speed = 1.3f) }
        val pace = RunSeries.pace(points, listOf(segment(0, SegmentType.RUN), segment(1, SegmentType.WALK)), 1000.0)
        assertEquals(1000.0 / 3, pace.last { it.time <= 60_000 }.value!!, 1e-3)
        assertTrue(pace.filter { it.time > 60_000 }.all { it.value == null })
    }

    @Test
    fun downsamplingKeepsGapsAndSize() {
        val samples = (0 until 4001).map { Sample(it.toLong(), if (it == 2005) null else 1.0) }
        val small = RunSeries.downsample(samples)
        assertEquals(400, small.size)
        assertNull(small.single { it.value == null }.value)
        assertNotNull(small.first().value)
    }

    @Test
    fun theNearestMomentIsPicked() {
        val samples = listOf(Sample(10, 1.0), Sample(20, null), Sample(40, 3.0))
        assertEquals(1.0, RunSeries.valueAt(samples, 0)!!, 0.0)
        assertEquals(1.0, RunSeries.valueAt(samples, 15)!!, 0.0)
        assertNull(RunSeries.valueAt(samples, 29))
        assertEquals(3.0, RunSeries.valueAt(samples, 31)!!, 0.0)
        assertEquals(3.0, RunSeries.valueAt(samples, 99)!!, 0.0)
        assertNull(RunSeries.valueAt(emptyList(), 5))
        assertEquals(2000L, RunSeries.pointAt(listOf(point(1), point(2), point(9)), 2400)?.time)
    }

    @Test
    fun theOutlineKeepsItsShape() {
        fun at(lat: Double, lon: Double) = TrackPoint(0, LatLon(lat, lon), 5f, 3f, 0, null, null)
        assertNull(Outline.of(listOf(at(52.0, 5.0))))
        assertNull(Outline.of(listOf(at(52.0, 5.0), at(52.0, 5.0))))
        // Twice as high as wide on the ground: a degree of longitude at 60 degrees north is half as long.
        val outline = Outline.of(listOf(at(59.98, 5.0), at(60.0, 5.02)))!!
        val (first, last) = outline.line.first() to outline.line.last()
        assertEquals(1f, first.y, 1e-3f)
        assertEquals(0f, last.y, 1e-3f)
        assertEquals(0.25f, first.x, 1e-3f)
        assertEquals(0.75f, last.x, 1e-3f)
    }

    @Test
    fun heightsFollowTheUnits() {
        assertEquals("30 m", Formatter(Units.METRIC).height(30.0))
        assertEquals("98 ft", Formatter(Units.IMPERIAL).height(30.0))
    }
}
