package net.simoncor.pacer.sync

import java.time.Instant
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import net.simoncor.pacer.domain.LatLon
import net.simoncor.pacer.domain.RecordedRun
import net.simoncor.pacer.domain.Segment
import net.simoncor.pacer.domain.SegmentType
import net.simoncor.pacer.domain.TrackPoint

/** Reads an export (or a single run document) back into runs: the inverse of the JSON export. */
object RunImport {
    /** What an import will do: the runs to save, and how many were skipped. */
    data class Plan(val runs: List<RecordedRun>, val duplicates: Int, val invalid: Int)

    /**
     * The run documents in [json]: a full export (`pacer.export/v1`) or one run (`pacer.run/v1`).
     * Null when it is not a Pacer file.
     */
    fun read(json: String): List<RunDocument>? = runCatching {
        val root = PacerJson.parseToJsonElement(json).jsonObject
        when (root.schema()?.substringBefore('/')) {
            "pacer.export" -> PacerJson.decodeFromJsonElement(ExportBundle.serializer(), root).runs
            "pacer.run" -> listOf(PacerJson.decodeFromJsonElement(RunDocument.serializer(), root))
            else -> null
        }
    }.getOrNull()

    /** Skips runs already on the phone (same id) and runs that do not convert; never overwrites. */
    fun plan(documents: List<RunDocument>, existingIds: Set<String>): Plan {
        val seen = existingIds.toMutableSet()
        var duplicates = 0
        var invalid = 0
        val runs = documents.mapNotNull { doc ->
            when {
                doc.id in seen -> null.also { duplicates++ }
                else -> toRecordedRun(doc)?.also { seen += doc.id } ?: null.also { invalid++ }
            }
        }
        return Plan(runs, duplicates, invalid)
    }

    /** The run in [doc], or null when its track columns do not line up or its times do not parse. */
    fun toRecordedRun(doc: RunDocument): RecordedRun? = runCatching {
        val start = Instant.parse(doc.startTime).toEpochMilli()
        val track = doc.track
        val size = track.t.size
        val columns = listOfNotNull(
            track.lat.size,
            track.lon.size,
            track.accuracyM.size,
            track.speedMps.size,
            track.segment.size,
            track.altitudeM?.size,
            track.cadenceSpm?.size,
        )
        if (columns.any { it != size }) return null
        RecordedRun(
            id = doc.id,
            startTime = start,
            endTime = Instant.parse(doc.endTime).toEpochMilli(),
            points = List(size) { i ->
                TrackPoint(
                    time = start + track.t[i],
                    position = LatLon(track.lat[i], track.lon[i]),
                    accuracyM = track.accuracyM[i],
                    speedMps = track.speedMps[i],
                    segmentIndex = track.segment[i],
                    altitudeM = track.altitudeM?.get(i),
                    cadenceSpm = track.cadenceSpm?.get(i),
                )
            },
            segments = doc.segments.map {
                Segment(
                    index = it.index,
                    type = SegmentType.valueOf(it.type),
                    startTime = Instant.parse(it.startTime).toEpochMilli(),
                    endTime = Instant.parse(it.endTime).toEpochMilli(),
                    distanceM = it.distanceM,
                    auto = it.auto,
                )
            },
            isDemo = doc.demo,
            schedule = doc.schedule,
            plan = doc.plan,
            barometer = doc.barometer,
        )
    }.getOrNull()

    private fun JsonObject.schema() = this["schema"]?.jsonPrimitive?.contentOrNull
}
