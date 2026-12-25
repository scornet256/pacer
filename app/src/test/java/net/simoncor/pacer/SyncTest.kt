package net.simoncor.pacer

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import net.simoncor.pacer.data.RunDetail
import net.simoncor.pacer.data.RunEntity
import net.simoncor.pacer.demo.DemoRuns
import net.simoncor.pacer.domain.DateOrder
import net.simoncor.pacer.domain.LatLon
import net.simoncor.pacer.domain.RecordedRun
import net.simoncor.pacer.domain.Schedule
import net.simoncor.pacer.domain.SpeedDisplay
import net.simoncor.pacer.domain.Units
import net.simoncor.pacer.settings.ClockFormat
import net.simoncor.pacer.settings.Settings
import net.simoncor.pacer.sync.ExportHeader
import net.simoncor.pacer.sync.ExportUnits
import net.simoncor.pacer.sync.MetricsExport
import net.simoncor.pacer.sync.PacerJson
import net.simoncor.pacer.sync.RunDocument
import net.simoncor.pacer.sync.RunExport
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

    internal fun detail(run: RecordedRun) = RunDetail(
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
        val (result, imported) = import(export(runs.map { RunDocument.from(detail(it)) }))
        assertEquals(RunImport.Result(2, 0, 0, complete = true), result)
        imported.zip(runs).forEach { (imported, original) ->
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
        val (result, imported) = import(export(docs + broken + docs[0]), setOf(runs[0].id))
        assertEquals(listOf(runs[1].id), imported.map { it.id })
        assertEquals(RunImport.Result(1, 2, 1, complete = true), result)
    }

    @Test
    fun importReadsOneRunAndRejectsOtherFiles() {
        val doc = RunDocument.from(detail(DemoRuns(loop).defaults()[0]))
        assertEquals(listOf(doc.id), import(PacerJson.encodeToString(doc)).second.map { it.id })
        assertNull(import("""{"hello":"world"}""").first)
        assertNull(import("not json").first)
    }

    @Test
    fun anEmptyExportIsStillAnExport() {
        assertEquals(RunImport.Result(0, 0, 0, complete = true), import(export(emptyList())).first)
    }

    /** Runs before the damage are kept and the result says the file was not complete. */
    @Test
    fun importKeepsTheRunsBeforeTheDamage() {
        val runs = DemoRuns(loop).defaults()
        val good = export(runs.map { RunDocument.from(detail(it)) })
        val (result, imported) = import(good.replaceAfterLast("\"lon\"", "oops"))
        assertEquals(listOf(runs[0].id), imported.map { it.id })
        assertEquals(RunImport.Result(1, 0, 0, complete = false), result)
    }

    /** The runs arrive while the file is still being read, so its size does not matter for memory. */
    @Test
    fun importHandsOverEachRunBeforeReadingTheNext() {
        val json = export(DemoRuns(loop).defaults().map { RunDocument.from(detail(it)) }).toByteArray()
        var read = 0
        val readAtSave = mutableListOf<Int>()
        fun open() = object : ByteArrayInputStream(json) {
            override fun read(b: ByteArray, off: Int, len: Int) = super.read(b, off, len).also { read += it }
        }.also { read = 0 }
        RunImport.read(::open, emptySet()) { readAtSave += read }
        assertEquals(2, readAtSave.size)
        assertTrue("read ${readAtSave[0]} of ${json.size}", readAtSave[0] < json.size * 0.6)
    }

    @Test
    fun exportTellsHowNumbersAreWritten() {
        val settings = Settings(units = Units.IMPERIAL, speedDisplay = SpeedDisplay.SPEED)
        assertEquals(
            ExportUnits(imperial = true, speed = true, h12 = true, date = "month", fahrenheit = false),
            ExportUnits.from(settings, phone24h = false, DateOrder.MONTH),
        )
        assertEquals(false, ExportUnits.from(settings, phone24h = true, DateOrder.DAY).h12)
        val chosen = settings.copy(clock = ClockFormat.H24, dateOrder = DateOrder.ISO, fahrenheit = true)
        assertEquals(
            ExportUnits(imperial = true, speed = true, h12 = false, date = "iso", fahrenheit = true),
            ExportUnits.from(chosen, phone24h = false, DateOrder.MONTH),
        )
        val json = export(listOf(RunDocument.from(detail(DemoRuns(loop).defaults().first()))))
        val units = Json.parseToJsonElement(json).jsonObject.getValue("units").jsonObject
        assertEquals(setOf("imperial", "speed", "h12", "date", "fahrenheit"), units.keys)
        assertEquals(1, import(json).first?.imported)
    }

    private fun export(docs: List<RunDocument>): String {
        val out = ByteArrayOutputStream()
        val left = docs.iterator()
        val header = ExportHeader(
            exportedAt = "2026-12-16T12:00:00Z",
            deviceId = "d",
            appVersion = "t",
            units = ExportUnits(imperial = false, speed = true, h12 = false, date = "day", fahrenheit = false),
        )
        val count = runBlocking { RunExport.write(out, header) { if (left.hasNext()) left.next() else null } }
        assertEquals(docs.size, count)
        return out.toString("UTF-8")
    }

    private fun import(json: String, existing: Set<String> = emptySet()): Pair<RunImport.Result?, List<RecordedRun>> {
        val runs = mutableListOf<RecordedRun>()
        return RunImport.read({ json.byteInputStream() }, existing) { runs += it } to runs
    }
}
