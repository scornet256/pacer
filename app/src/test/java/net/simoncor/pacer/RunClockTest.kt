package net.simoncor.pacer

import net.simoncor.pacer.domain.Geo
import net.simoncor.pacer.domain.LatLon
import net.simoncor.pacer.domain.RunClock
import net.simoncor.pacer.domain.SegmentType
import net.simoncor.pacer.tracking.Fix
import net.simoncor.pacer.tracking.RunTracker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class RunClockTest {
    @Test
    fun countsFromTheStartInBootTime() {
        val clock = RunClock(startWallMs = 1_700_000_000_000, startBootMs = 5_000)
        assertEquals(1_700_000_000_000, clock.at(5_000))
        assertEquals(1_700_000_002_500, clock.at(7_500))
        assertEquals(1_700_000_002_500, clock.atNanos(7_500_999_999))
    }

    /** Fixes and ticks share the clock, so how far the phone is off from real time makes no difference. */
    @Test
    fun aWrongPhoneClockStillFindsTheWalk() {
        for (offMs in listOf(0L, 6_000L, -6_000L, 3_600_000L)) {
            val clock = RunClock(1_700_000_000_000 + offMs, startBootMs = 0)
            val tracker = RunTracker(startTime = clock.at(0))
            var at = LatLon(52.3, 4.65)
            for (s in 1..120) {
                val speed = if (s <= 60) 3.0 else 1.3
                at = Geo.offset(at, 0.0, speed)
                tracker.onFix(Fix(clock.atNanos(s * 1_000_000_000L), at, 4f, speed.toFloat()))
                tracker.tick(clock.at(s * 1000L))
            }
            assertEquals("off by $offMs ms", SegmentType.WALK, tracker.state)
        }
    }

    @Test
    fun aFixFromBeforeTheRunIsDropped() {
        val tracker = RunTracker(startTime = 10_000)
        assertFalse(tracker.onFix(Fix(9_500, LatLon(52.0, 4.0), 5f)))
        assertEquals(0, tracker.pointCount)
    }
}
