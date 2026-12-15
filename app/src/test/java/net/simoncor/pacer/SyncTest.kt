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
import net.simoncor.pacer.domain.SegmentType
import net.simoncor.pacer.sync.MetricsExport
import net.simoncor.pacer.sync.PacerJson
import net.simoncor.pacer.sync.RunDocument
import org.junit.Assert.assertEquals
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
            breakCount = run.segments.count { it.type != SegmentType.RUN },
            isDemo = run.isDemo,
            createdAt = 0,
            updatedAt = 0,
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
}
