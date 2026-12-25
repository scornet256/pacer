package net.simoncor.pacer

import java.io.File
import java.time.Instant
import java.time.ZoneOffset
import java.time.temporal.IsoFields
import net.simoncor.pacer.demo.DemoRuns
import net.simoncor.pacer.domain.Geo
import net.simoncor.pacer.domain.RecordedRun
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DemoRunsTest {
    private fun at(time: String): List<RecordedRun> = buildList {
        DemoRuns.read({
            File("src/main/res/raw/demo_runs.bin").inputStream()
        }, Instant.parse(time).toEpochMilli(), ::add)
    }

    private fun RecordedRun.day() = Instant.ofEpochMilli(startTime).atZone(ZoneOffset.UTC)

    @Test
    fun aYearOfRuns() {
        val runs = at("2026-12-25T12:00:00Z")
        assertTrue("${runs.size} runs", runs.size in 55..80)
        assertEquals(runs.size, runs.map { it.id }.toSet().size)
        val weeks = runs.groupBy { it.day().get(IsoFields.WEEK_OF_WEEK_BASED_YEAR) }
        assertTrue("at most two a week", weeks.values.all { it.size <= 2 })
        runs.forEach { run ->
            assertTrue(run.isDemo)
            assertNotNull(run.weather)
            val gps = run.points.zipWithNext().sumOf { (a, b) -> Geo.distanceM(a.position, b.position) }
            assertEquals(run.name ?: run.id, run.totalDistanceM, gps, run.totalDistanceM * 0.03)
        }
    }

    @Test
    fun runsMoveAlongWithTheCalendar() {
        listOf("2027-06-01T12:00:00Z", "2032-01-01T00:00:00Z").forEach { now ->
            val moment = Instant.parse(now)
            at(now).forEach {
                val age = (moment.toEpochMilli() - it.endTime) / 86_400_000.0
                assertTrue("$now ${it.name} $age", age in 0.0..372.0)
                assertEquals(it.startTime, it.segments.first().startTime)
                assertEquals(it.endTime, it.segments.last().endTime)
                assertTrue(it.points.last().time in it.startTime..it.endTime)
            }
            val marathon = at(now).single { it.name == "New York City Marathon" }
            assertEquals(7, marathon.day().dayOfWeek.value)
            assertTrue(marathon.day().monthValue in 10..11)
        }
    }
}
