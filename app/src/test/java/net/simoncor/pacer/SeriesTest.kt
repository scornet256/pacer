package net.simoncor.pacer

import net.simoncor.pacer.domain.Formatter
import net.simoncor.pacer.domain.LatLon
import net.simoncor.pacer.domain.RunSeries
import net.simoncor.pacer.domain.Sample
import net.simoncor.pacer.domain.Segment
import net.simoncor.pacer.domain.SegmentType
import net.simoncor.pacer.domain.TrackPoint
import net.simoncor.pacer.domain.Units
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SeriesTest {
    private fun point(second: Int, segment: Int = 0, speed: Float = 3f, altitude: Double? = 5.0) =
        TrackPoint(second * 1000L, LatLon(52.0, 5.0), 5f, speed, segment, altitude, 170f)

    private fun segment(index: Int, type: SegmentType) = Segment(index, type, 0, 0, 0.0, auto = true)

    @Test
    fun steadyRunningIsAFlatLine() {
        val points = (1..60).map { point(it) }
        val pace = RunSeries.pace(points, listOf(segment(0, SegmentType.RUN)), 1000.0)
        assertEquals(60, pace.size)
        pace.forEach { assertEquals(1000.0 / 3, it.value!!, 1e-6) }
        assertEquals(10.8, RunSeries.speed(points, 1000.0).last().value!!, 1e-6)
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
        assertEquals(1000.0 / 3, pace.last { it.time <= 60_000 }.value!!, 1e-6)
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
    fun heightsFollowTheUnits() {
        assertEquals("30 m", Formatter(Units.METRIC).height(30.0))
        assertEquals("98 ft", Formatter(Units.IMPERIAL).height(30.0))
    }
}
