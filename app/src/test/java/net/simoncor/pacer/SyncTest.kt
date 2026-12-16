package net.simoncor.pacer

import java.io.File
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import net.simoncor.pacer.data.RunDetail
import net.simoncor.pacer.data.RunEntity
import net.simoncor.pacer.demo.DemoRuns
import net.simoncor.pacer.domain.LatLon
import net.simoncor.pacer.domain.RecordedRun
import net.simoncor.pacer.domain.Schedule
import net.simoncor.pacer.sync.ExportBundle
import net.simoncor.pacer.sync.MetricsExport
import net.simoncor.pacer.sync.PacerJson
import net.simoncor.pacer.sync.RunDocument
import net.simoncor.pacer.sync.RunImport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncTest {
    private val loop: List<LatLon> by lazy {
        val text = File("src/main/res/raw/demo_loop.json").readText()
        Regex("""\[(-?[\d.]+),(-?[\d.]+)]""").findAll(text).map {
            LatLon(it.groupValues[1].toDouble(), it.groupValues[2].toDouble())
        }.toList()
    }

    private fun detail(run: RecordedRun) = RunDetail(
        run = RunEntity(
            uuid = run.id,
            startTime = run.startTime,
            endTime = run.endTime,
            runDistanceM = run.runDistanceM,
            walkDistanceM = run.walkDistanceM,
            movingTimeMs = run.movingTimeMs,
            breakTimeMs = run.breakTimeMs,
            breakCount = run.breakCount,
            isDemo = run.isDemo,
            createdAt = 0,
            updatedAt = 0,
            schedule = run.schedule,
            plan = run.plan?.let { PacerJson.encodeToString(it) },
            barometer = run.barometer,
        ),
        points = run.points,
        segments = run.segments,
    )

    @Test
    fun demoIdsAreStable() {
        assertEquals(DemoRuns(loop).defaults().map { it.id }, DemoRuns(loop).defaults().map { it.id })
    }

    @Test
    fun runDocumentRoundTrips() {
        val doc = RunDocument.from(detail(DemoRuns(loop).defaults()[1]))
        val json = PacerJson.encodeToString(doc)
        assertEquals(doc, PacerJson.decodeFromString<RunDocument>(json))
        assertEquals("pacer.run/v1", doc.schema)
        assertEquals(13, doc.segments.size)
        val n = doc.track.t.size
        listOf(doc.track.lat, doc.track.lon, doc.track.speedMps, doc.track.segment, doc.track.cadenceSpm!!)
            .forEach { assertEquals(n, it.size) }
        assertEquals(4700.0, doc.summary.distanceM, 1.0)
    }

    @Test
    fun metricsAreValidVictoriaMetricsImportLines() {
        val run = detail(DemoRuns(loop).defaults()[0])
        val lines = MetricsExport.importBody(run, "device-1").lines()
        val names = lines.map {
            Json.parseToJsonElement(it).jsonObject["metric"]!!.jsonObject["__name__"]!!.jsonPrimitive.content
        }
        assertTrue(names.all { it.matches(Regex("pacer_[a-z_]+")) })
        assertTrue("pacer_speed_meters_per_second" in names)
        assertTrue("pacer_cadence_steps_per_minute" in names)
        assertTrue("pacer_run_distance_meters" in names)
        MetricsExport.series(run, "device-1").forEach {
            assertEquals(it.metric["__name__"], it.values.size, it.timestamps.size)
            assertEquals(run.run.uuid, it.metric["run_id"])
        }
    }

    @Test
    fun importRoundTripsAnExport() {
        val schedule = Schedule("p", repeats = 7, runSeconds = 210, walkSeconds = 90, warmupSeconds = 60)
        val runs = DemoRuns(loop).defaults().map {
            it.copy(schedule = schedule.label, plan = schedule, barometer = true)
        }
        val bundle = ExportBundle(
            exportedAt = "2026-12-16T12:00:00Z",
            deviceId = "d",
            appVersion = "t",
            runs = runs.map { RunDocument.from(detail(it)) },
        )
        val docs = RunImport.read(PacerJson.encodeToString(bundle))!!
        val plan = RunImport.plan(docs, emptySet())
        assertEquals(0, plan.duplicates)
        assertEquals(0, plan.invalid)
        plan.runs.zip(runs).forEach { (imported, original) ->
            assertEquals(original.id, imported.id)
            assertEquals(original.startTime, imported.startTime)
            assertEquals(original.endTime, imported.endTime)
            assertEquals(original.segments, imported.segments)
            assertEquals(original.points, imported.points)
            assertEquals(original.schedule, imported.schedule)
            assertEquals(schedule, imported.plan)
            assertTrue(imported.barometer)
            assertEquals(original.isDemo, imported.isDemo)
        }
    }

    @Test
    fun importSkipsDuplicatesAndBrokenRuns() {
        val runs = DemoRuns(loop).defaults()
        val docs = runs.map { RunDocument.from(detail(it)) }
        val broken = docs[1].copy(id = "broken", track = docs[1].track.copy(lat = docs[1].track.lat.drop(1)))
        val plan = RunImport.plan(docs + broken + docs[0], setOf(runs[0].id))
        assertEquals(listOf(runs[1].id), plan.runs.map { it.id })
        assertEquals(2, plan.duplicates)
        assertEquals(1, plan.invalid)
    }

    @Test
    fun importReadsOneRunAndRejectsOtherFiles() {
        val doc = RunDocument.from(detail(DemoRuns(loop).defaults()[0]))
        assertEquals(listOf(doc.id), RunImport.read(PacerJson.encodeToString(doc))!!.map { it.id })
        assertNull(RunImport.read("""{"hello":"world"}"""))
        assertNull(RunImport.read("not json"))
    }
}
