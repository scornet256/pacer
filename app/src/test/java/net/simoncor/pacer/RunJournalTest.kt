package net.simoncor.pacer

import java.io.File
import java.nio.file.Files
import net.simoncor.pacer.domain.Geo
import net.simoncor.pacer.domain.LatLon
import net.simoncor.pacer.domain.Schedule
import net.simoncor.pacer.tracking.Fix
import net.simoncor.pacer.tracking.RunJournal
import net.simoncor.pacer.tracking.RunTracker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RunJournalTest {
    private val dir = Files.createTempDirectory("journal").toFile()
    private val plan = Schedule("p", repeats = 7, runSeconds = 210, walkSeconds = 90, warmupSeconds = 60)

    /** Runs, walks and runs again, writing a checkpoint every 15 s like the service. */
    private fun record(journal: RunJournal, everyTick: (second: Int) -> Unit = {}): RunTracker {
        val tracker = RunTracker(startTime = 0)
        var at = LatLon(52.3, 4.65)
        for (s in 1..300) {
            val speed = if (s in 120..180) 1.3 else 3.0
            at = Geo.offset(at, 0.0, speed)
            tracker.onFix(Fix(s * 1000L, at, 4f, speed.toFloat(), altitudeM = 1.5))
            tracker.tick(s * 1000L)
            everyTick(s)
            if (s % 15 == 0) journal.append(tracker.checkpoint(s * 1000L, plan, true, journal.savedPoints))
        }
        return tracker
    }

    @Test
    fun aKilledRunComesBackWhole() {
        val journal = RunJournal.forRun(dir, "run")
        val direct = record(journal).finish(300_000, plan, barometer = true)
        // Three segments: the walk was dated back over points that were already on disk.
        assertEquals(3, direct.segments.size)
        assertEquals(direct, RunJournal.leftBehind(dir).single().read())
    }

    @Test
    fun aStartThatWasOffIsReplacedOnDiskToo() {
        val journal = RunJournal.forRun(dir, "run")
        val tracker = RunTracker(startTime = 0)
        for (s in 1..200) {
            // 40 m off for the first 20 s, so the first checkpoint holds only wrong points.
            val at = Geo.offset(LatLon(52.3, 4.65), if (s <= 20) 40.0 else 0.0, s * 3.0)
            tracker.onFix(Fix(s * 1000L, at, if (s <= 20) 9f else 4f, 3f))
            tracker.tick(s * 1000L)
            if (s % 15 == 0) journal.append(tracker.checkpoint(s * 1000L, plan, true, journal.savedPoints))
        }
        journal.append(tracker.checkpoint(200_000, plan, true, journal.savedPoints))
        val direct = tracker.finish(200_000, plan, barometer = true)
        assertEquals(179 * 3.0, direct.totalDistanceM, 5.0)
        assertEquals(direct, journal.read())
    }

    @Test
    fun aCheckpointHoldsOnlyTheNewPoints() {
        val journal = RunJournal.forRun(dir, "run")
        record(journal)
        val lines = File(RunJournal.dir(dir), "run.jsonl").readLines().filter { it.isNotBlank() }
        assertEquals(20, lines.size)
        assertTrue(lines.last().length < lines.first().length * 2)
    }

    @Test
    fun aLineCutShortLosesNothingWrittenLater() {
        val journal = RunJournal.forRun(dir, "run")
        val file = File(RunJournal.dir(dir), "run.jsonl")
        val tracker = record(journal) { s -> if (s == 100) file.appendText("\n{\"id\":\"ru") }
        assertEquals(tracker.finish(300_000, plan, barometer = true), journal.read())
    }

    @Test
    fun aRepeatedCheckpointAddsNoPointsTwice() {
        val journal = RunJournal.forRun(dir, "run")
        val tracker = record(journal)
        journal.append(tracker.checkpoint(300_000, plan, true, from = 200))
        assertEquals(tracker.finish(300_000, plan, barometer = true), journal.read())
    }

    @Test
    fun aRefusedWriteIsTriedAgain() {
        // A file where the folder should be: every write fails, as on a full disk.
        RunJournal.dir(dir).writeText("")
        val journal = RunJournal.forRun(dir, "run")
        val tracker = record(journal)
        assertEquals(0, journal.savedPoints)
        assertTrue(RunJournal.dir(dir).delete())
        assertTrue(journal.append(tracker.checkpoint(300_000, plan, true, journal.savedPoints)))
        assertEquals(tracker.finish(300_000, plan, barometer = true), journal.read())
    }

    @Test
    fun rubbishIsNotARun() {
        RunJournal.dir(dir).mkdirs()
        File(RunJournal.dir(dir), "x.jsonl").writeText("not json")
        assertNull(RunJournal.leftBehind(dir).single().read())
        assertFalse(RunTracker(startTime = 0).finish(120_000, null).worthKeeping)
    }
}
