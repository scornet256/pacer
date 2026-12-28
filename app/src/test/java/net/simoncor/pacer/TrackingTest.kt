package net.simoncor.pacer

import net.simoncor.pacer.domain.BlockType
import net.simoncor.pacer.domain.Cue
import net.simoncor.pacer.domain.Geo
import net.simoncor.pacer.domain.LatLon
import net.simoncor.pacer.domain.Schedule
import net.simoncor.pacer.domain.ScheduleClock
import net.simoncor.pacer.domain.SegmentType
import net.simoncor.pacer.tracking.Chime
import net.simoncor.pacer.tracking.Fix
import net.simoncor.pacer.tracking.RunTracker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackingTest {
    private val sevenByThree = Schedule("t", repeats = 7, runSeconds = 210, walkSeconds = 90)

    @Test
    fun scheduleBlocksAndLabel() {
        val blocks = sevenByThree.blocks
        assertEquals(13, blocks.size)
        assertEquals(7 * 210 + 6 * 90, sevenByThree.totalSeconds)
        assertEquals("7 × 3:30 / 1:30", sevenByThree.label)
        assertEquals("30:00", Schedule("c", 1, 1800, 0).label)
        val warm = Schedule("w", 2, 60, 30, warmupSeconds = 300, cooldownSeconds = 120)
        assertEquals(
            listOf(BlockType.WARMUP, BlockType.RUN, BlockType.WALK, BlockType.RUN, BlockType.COOLDOWN),
            warm.blocks.map {
                it.type
            },
        )
    }

    @Test
    fun chimesAreSoftAndStartWithoutAClick() {
        Cue.entries.forEach { cue ->
            val pcm = Chime.pcm(cue)
            val peak = pcm.maxOf { kotlin.math.abs(it.toInt()) } / Short.MAX_VALUE.toDouble()
            assertTrue("$cue too loud: $peak", peak <= Chime.PEAK + 0.01)
            assertTrue("$cue silent", peak > 0.1)
            assertEquals("$cue starts with a click", 0, pcm.first().toInt())
            assertTrue("$cue ends with a click", kotlin.math.abs(pcm.last().toInt()) < 200)
        }
        assertTrue(Chime.pcm(Cue.TICK).size < Chime.pcm(Cue.RUN).size)
    }

    @Test
    fun scheduleTotalsLeaveOutWarmupAndCooldown() {
        assertEquals(24 * 60 + 30, sevenByThree.runTotalSeconds)
        assertEquals(9 * 60, sevenByThree.walkTotalSeconds)
        val warm = Schedule("w", 2, 60, 30, warmupSeconds = 300, cooldownSeconds = 120)
        assertEquals(120, warm.runTotalSeconds)
        assertEquals(30, warm.walkTotalSeconds)
        assertEquals(570, warm.totalSeconds)
        assertEquals(0, Schedule("c", 1, 1800, 0).walkTotalSeconds)
    }

    @Test
    fun schedulePosition() {
        val p = ScheduleClock.at(sevenByThree, 250_000)!!
        assertEquals(BlockType.WALK, p.block.type)
        assertEquals(1, p.block.number)
        assertEquals(50_000, p.remainingMs)
        assertEquals(BlockType.RUN, p.next!!.type)
        assertNull(ScheduleClock.at(sevenByThree, sevenByThree.totalSeconds * 1000L))
    }

    @Test
    fun cuesAtChangesWithTicks() {
        assertEquals(listOf(Cue.RUN), ScheduleClock.cues(sevenByThree, -1, 0))
        assertEquals(listOf(Cue.TICK, Cue.TICK, Cue.TICK, Cue.WALK), ScheduleClock.cues(sevenByThree, 206_500, 210_000))
        assertEquals(emptyList<Cue>(), ScheduleClock.cues(sevenByThree, 100_000, 200_000))
        val end = sevenByThree.totalSeconds * 1000L
        assertEquals(listOf(Cue.DONE), ScheduleClock.cues(sevenByThree, end - 500, end))
    }

    /** Moves east along a line at the given speeds, one fix per second. */
    private fun feed(tracker: RunTracker, start: Long, speeds: List<Double>, from: LatLon): LatLon {
        var p = from
        speeds.forEachIndexed { i, v ->
            p = Geo.offset(p, 0.0, v)
            val t = start + (i + 1) * 1000L
            tracker.onFix(Fix(t, p, 4f, v.toFloat()))
            tracker.tick(t)
        }
        return p
    }

    @Test
    fun autoBreakFromSpeedIsDatedBack() {
        val t0 = 1_000_000L
        val tracker = RunTracker(startTime = t0)
        var at = feed(tracker, t0, List(120) { 3.0 }, LatLon(52.3, 4.65))
        at = feed(tracker, t0 + 120_000, List(60) { 1.3 }, at)
        feed(tracker, t0 + 180_000, List(120) { 3.0 }, at)
        val run = tracker.finish(t0 + 300_000, null)
        assertEquals(
            run.segments.toString(),
            listOf(SegmentType.RUN, SegmentType.WALK, SegmentType.RUN),
            run.segments.map { it.type },
        )
        // The walk starts within a few seconds of the real change, not 5 s later.
        assertTrue(run.segments[1].startTime - (t0 + 120_000) in 0..3_000)
        assertEquals(360.0 + 78.0 + 360.0, run.totalDistanceM, 10.0)
        assertEquals(78.0, run.walkDistanceM, 8.0)
    }

    @Test
    fun aWarmUpWalkReplacesTheOpeningRun() {
        val t0 = 1_000_000L
        val tracker = RunTracker(startTime = t0)
        val at = feed(tracker, t0, List(60) { 1.3 }, LatLon(52.3, 4.65))
        feed(tracker, t0 + 60_000, List(60) { 3.0 }, at)
        val run = tracker.finish(t0 + 120_000, null)
        // No stub run of under a second before the walk.
        assertEquals(run.segments.toString(), listOf(SegmentType.WALK, SegmentType.RUN), run.segments.map { it.type })
        assertEquals(t0, run.segments[0].startTime)
    }

    @Test
    fun standingStillAddsNoDistance() {
        val t0 = 0L
        val tracker = RunTracker(startTime = t0)
        val here = LatLon(52.3, 4.65)
        // GPS wandering by up to 2 m around one spot for two minutes.
        for (i in 1..120) {
            val p = Geo.offset(here, (i % 5 - 2).toDouble(), ((i * 7) % 5 - 2).toDouble())
            tracker.onFix(Fix(i * 1000L, p, 6f, 0.2f))
            tracker.tick(i * 1000L)
        }
        assertTrue("distance ${tracker.distanceM}", tracker.distanceM < 10)
        assertEquals(SegmentType.STAND, tracker.state)
    }

    /** Walks east at 1.4 m/s; the first positions are [offNorthM] metres off while the receiver finds out. */
    private fun settle(tracker: RunTracker, offNorthM: List<Double>, seconds: Int, speed: Float?) {
        for (s in 1..seconds) {
            val off = offNorthM.getOrElse(s - 1) { 0.0 }
            val at = Geo.offset(LatLon(52.3, 4.65), off, s * 1.4)
            tracker.onFix(Fix(s * 1000L, at, if (s <= offNorthM.size) 9f else 4f, speed))
            tracker.tick(s * 1000L)
        }
    }

    @Test
    fun theFirstPositionsMayBeOff() {
        val tracker = RunTracker(startTime = 0)
        settle(tracker, listOf(40.0, 26.0, 12.0, 25.0, 12.0, 0.0), 60, 1.4f)
        val run = tracker.finish(60_000, null)
        // From the first good position on, without the way there.
        assertEquals(54 * 1.4, run.totalDistanceM, 4.0)
        assertEquals(tracker.distanceM, run.totalDistanceM, 0.01)
    }

    @Test
    fun aJumpAfterSettlingKeepsTheRun() {
        val tracker = RunTracker(startTime = 0)
        settle(tracker, emptyList(), 60, 1.4f)
        val before = tracker.pointCount
        tracker.onFix(Fix(61_000, Geo.offset(LatLon(52.3, 4.65), 10.0, 61 * 1.4), 9f, 1.4f))
        assertTrue(tracker.pointCount >= before)
    }

    @Test
    fun aReceiverWithoutSpeedKeepsItsStart() {
        val tracker = RunTracker(startTime = 0)
        // Always 9 m accurate and always 0 m/s, while the steps say otherwise.
        var at = LatLon(52.3, 4.65)
        for (s in 1..60) {
            repeat(3) { tracker.onStep(s * 1000L - 900 + it * 300) }
            at = Geo.offset(at, 0.0, 3.0)
            tracker.onFix(Fix(s * 1000L, at, 9f, 0f))
            tracker.tick(s * 1000L)
        }
        assertEquals(59 * 3.0, tracker.distanceM, 16.0)
    }

    @Test
    fun manualBreakHoldsUntilResume() {
        val t0 = 0L
        val tracker = RunTracker(startTime = t0)
        var at = feed(tracker, t0, List(30) { 3.0 }, LatLon(52.3, 4.65))
        tracker.toggleBreak(30_000)
        // Still running fast during a manual break: no automatic resume.
        at = feed(tracker, 30_000, List(20) { 3.0 }, at)
        assertEquals(SegmentType.WALK, tracker.state)
        tracker.toggleBreak(50_000)
        feed(tracker, 50_000, List(30) { 3.0 }, at)
        val plan = Schedule("p", repeats = 2, runSeconds = 30, walkSeconds = 20)
        val run = tracker.finish(80_000, plan)
        assertEquals(listOf(SegmentType.RUN, SegmentType.WALK, SegmentType.RUN), run.segments.map { it.type })
        assertTrue(run.segments.none { it.auto })
        assertEquals(plan.label, run.schedule)
        assertEquals(plan, run.plan)
    }

    @Test
    fun badFixesAreDropped() {
        val tracker = RunTracker(startTime = 0)
        val a = LatLon(52.3, 4.65)
        tracker.onFix(Fix(1000, a, 5f))
        assertTrue(!tracker.onFix(Fix(2000, Geo.offset(a, 0.0, 3.0), 60f)))
        assertTrue(!tracker.onFix(Fix(3000, Geo.offset(a, 0.0, 200.0), 5f)))
        assertTrue(tracker.onFix(Fix(4000, Geo.offset(a, 0.0, 9.0), 5f)))
        assertEquals(9.0, tracker.distanceM, 0.5)
    }

    @Test
    fun checkpointRestoresTheRun() {
        val tracker = RunTracker(startTime = 0)
        feed(tracker, 0, List(90) { 3.0 }, LatLon(52.3, 4.65))
        val plan = Schedule("p", repeats = 7, runSeconds = 210, walkSeconds = 90, warmupSeconds = 60)
        val restored = tracker.checkpoint(90_000, plan, barometer = true).toRun()
        val direct = tracker.finish(90_000, plan, barometer = true)
        assertEquals(direct.totalDistanceM, restored.totalDistanceM, 0.01)
        assertEquals(direct.points.size, restored.points.size)
        assertEquals(direct.id, restored.id)
        assertEquals(plan, restored.plan)
        assertTrue(restored.barometer && direct.barometer)
    }

    @Test
    fun traceExplainsDecisions() {
        val events = mutableListOf<Pair<String, Map<String, Any?>>>()
        val t0 = 0L
        val tracker = RunTracker(startTime = t0).apply { trace = { type, fields -> events += type to fields } }
        val a = LatLon(52.3, 4.65)
        tracker.onFix(Fix(1000, a, 5f))
        tracker.onFix(Fix(2000, Geo.offset(a, 0.0, 3.0), 60f))
        tracker.onFix(Fix(3000, Geo.offset(a, 0.0, 200.0), 5f))
        tracker.onFix(Fix(4000, Geo.offset(a, 0.0, 0.5), 5f, 0.1f))
        val results = events.filter { it.first == "fix" }.map { it.second["result"] }
        assertEquals(listOf("kept", "accuracy", "jump", "jitter"), results)

        events.clear()
        var at = feed(tracker, 4_000, List(60) { 3.0 }, a)
        feed(tracker, 64_000, List(30) { 1.3 }, at)
        val segment = events.single { it.first == "segment" }.second
        assertEquals("WALK", segment["type"])
        assertEquals(true, segment["auto"])
        // One tick event per second, not per call.
        assertEquals(90, events.count { it.first == "tick" })
    }
}
