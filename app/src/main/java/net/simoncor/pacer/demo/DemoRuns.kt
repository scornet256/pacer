package net.simoncor.pacer.demo

import java.io.InputStream
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.temporal.TemporalAdjusters
import java.util.zip.GZIPInputStream
import net.simoncor.pacer.domain.RecordedRun
import net.simoncor.pacer.sync.RunImport

/**
 * A year of made-up runs all over the world: the same file as in the demo of the website, made by tools/demo in the
 * pacer-server repo. Every run moves to the last time its day of the year came around, so there are always recent ones.
 */
object DemoRuns {
    /** Passes the runs in the packed file that [open] gives to [save]. */
    fun read(open: () -> InputStream, now: Long, save: (RecordedRun) -> Unit) {
        RunImport.read({ GZIPInputStream(open()) }, emptySet()) { save(moved(it, now)) }
    }

    /** The second part of the id is the year, on the site too. */
    private val YEAR = 9 until 13

    private fun moved(run: RecordedRun, now: Long): RecordedRun {
        val from = run.id.substring(YEAR).toInt()
        val thisYear = Instant.ofEpochMilli(now).atZone(ZoneOffset.UTC).year
        val year = generateSequence(thisYear + 1) { it - 1 }.first { run.endTime + shift(from, it) <= now }
        val ms = shift(from, year)
        return run.copy(
            id = run.id.replaceRange(YEAR, year.toString()),
            startTime = run.startTime + ms,
            endTime = run.endTime + ms,
            points = run.points.map { it.copy(time = it.time + ms) },
            segments = run.segments.map { it.copy(startTime = it.startTime + ms, endTime = it.endTime + ms) },
        )
    }

    /** From a day in one year to the same day of the same ISO week in another. */
    private fun shift(from: Int, to: Int): Long = (firstWeek(to) - firstWeek(from)) * DAY_MS

    /** Week 1 is the one with 4 January in it. */
    private fun firstWeek(year: Int): Long =
        LocalDate.of(year, 1, 4).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).toEpochDay()

    private const val DAY_MS = 86_400_000L
}
