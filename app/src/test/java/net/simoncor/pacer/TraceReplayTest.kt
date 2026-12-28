package net.simoncor.pacer

import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import net.simoncor.pacer.domain.Geo
import net.simoncor.pacer.domain.LatLon
import net.simoncor.pacer.domain.RecordedRun
import net.simoncor.pacer.tracking.DebugTrace
import net.simoncor.pacer.tracking.Fix
import net.simoncor.pacer.tracking.RunTracker
import org.junit.Assert.assertEquals
import org.junit.Test

/** Feeds a debug log (docs/debug-log.md) through the tracker again, to try changes in the break detection. */
object TraceReplay {
    private fun JsonObject.value(key: String) = this[key]?.jsonPrimitive

    fun replay(lines: List<String>): RecordedRun {
        val events = lines.filter { it.isNotBlank() }.map { Json.parseToJsonElement(it).jsonObject }
        val times = events.map { it.value("t")!!.long }
        val autoBreaks = events.firstOrNull()?.value("auto_breaks")?.booleanOrNull ?: true
        val tracker = RunTracker(startTime = times.first(), autoBreaks = autoBreaks)
        events.zip(times).forEach { (event, time) ->
            when (event.value("e")?.contentOrNull) {
                "fix" -> tracker.onFix(
                    Fix(
                        time = event.value("fix_t")!!.long,
                        position = LatLon(event.value("lat")!!.doubleOrNull!!, event.value("lon")!!.doubleOrNull!!),
                        accuracyM = event.value("acc")!!.floatOrNull!!,
                        speedMps = event.value("reported")?.floatOrNull,
                        altitudeM = event.value("alt")?.doubleOrNull,
                    ),
                )
                // Only the count per second is logged: spread them over that second.
                "steps" -> event.value("n")!!.int.let { n ->
                    repeat(n) { tracker.onStep(time - 1000 + 1000L * (it + 1) / n) }
                }
                "tick" -> tracker.tick(time)
                "break_button" -> tracker.toggleBreak(time)
            }
        }
        return tracker.finish(times.last(), null)
    }
}

class TraceReplayTest {
    private fun RecordedRun.summary() = segments.map { "${it.type} ${(it.startTime - startTime) / 1000}s" }

    @Test
    fun aReplayGivesTheSameRun() {
        var now = 0L
        val lines = mutableListOf(DebugTrace.line("start", mapOf("auto_breaks" to true), 0))
        val tracker = RunTracker(startTime = 0)
        tracker.trace = { type, fields -> lines += DebugTrace.line(type, fields, now) }
        var at = LatLon(52.3, 4.65)
        for (s in 1..400) {
            now = s * 1000L
            // Run, walk, run, stand still, run; the button ends the last stretch.
            val speed = when (s) {
                in 100..160 -> 1.3
                in 250..290 -> 0.0
                else -> 3.0
            }
            val steps = if (speed == 0.0) {
                0
            } else if (speed < 2) {
                2
            } else {
                3
            }
            repeat(steps) { tracker.onStep(now - 1000 + 1000L * (it + 1) / steps) }
            lines += DebugTrace.line("steps", mapOf("n" to steps), now)
            at = Geo.offset(at, 0.0, speed)
            tracker.onFix(Fix(now, at, 4f, speed.toFloat()))
            tracker.tick(now)
            if (s == 380) tracker.toggleBreak(now)
        }
        lines += DebugTrace.line("finish", emptyMap(), now)
        val direct = tracker.finish(now, null)
        assertEquals(direct.segments.toString(), 6, direct.segments.size)
        val replayed = TraceReplay.replay(lines)
        assertEquals(direct.segments, replayed.segments)
        assertEquals(direct.points.map { it.position }, replayed.points.map { it.position })
    }

    /** Real traces hold someone's route, so they are never committed; see docs/debug-log.md. */
    @Test
    fun printsTheReplayOfLocalTraces() {
        File("build/traces").listFiles { f -> f.extension == "jsonl" }.orEmpty().sorted().forEach { file ->
            val lines = file.readLines()
            println("${file.name}: recorded")
            lines.filter { "\"e\":\"segment\"" in it }.forEach { println("  $it") }
            val run = TraceReplay.replay(lines)
            println("${file.name}: replayed ${run.summary()}")
            println("  metres ${run.segments.map { it.distanceM.toInt() }}, ${run.points.size} points")
        }
    }
}
