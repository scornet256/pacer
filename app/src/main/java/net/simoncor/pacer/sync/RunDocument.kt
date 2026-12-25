package net.simoncor.pacer.sync

import java.time.Instant
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import net.simoncor.pacer.data.RunDetail
import net.simoncor.pacer.data.RunRepository
import net.simoncor.pacer.domain.Schedule
import net.simoncor.pacer.domain.Weather

/**
 * The wire and backup format of a run: everything needed to rebuild it on another device or
 * on the server. Versioned through [schema]; additive changes keep v1, breaking ones bump it.
 */
@Serializable
data class RunDocument(
    val schema: String = SCHEMA,
    val id: String,
    val startTime: String,
    val endTime: String,
    val name: String? = null,
    /** When the user chose the name; the last choice wins. */
    val namedAt: String? = null,
    val demo: Boolean = false,
    val schedule: String? = null,
    /** The whole plan, warm-up and cool-down included; absent for free runs and runs saved before v0.16.0. */
    val plan: Schedule? = null,
    /** Elevation from the barometer; false (or absent, before v0.18.0) is GPS only. */
    val barometer: Boolean = false,
    /** Absent until it was looked up. */
    val weather: Weather? = null,
    val summary: Summary,
    val segments: List<SegmentDoc>,
    val track: Track,
) {
    @Serializable
    data class Summary(
        val distanceM: Double,
        val runDistanceM: Double,
        val walkDistanceM: Double,
        val durationS: Double,
        val movingS: Double,
        val breakS: Double,
        val breaks: Int,
    )

    @Serializable
    data class SegmentDoc(
        val index: Int,
        val type: String,
        val startTime: String,
        val endTime: String,
        val distanceM: Double,
        val auto: Boolean,
    )

    /**
     * Columns instead of one object per point: a 30 minute run is 1800 points, and this keeps the
     * document small and easy to turn into time series. All lists have the same length.
     */
    @Serializable
    data class Track(
        /** Milliseconds since [startTime]. */
        val t: List<Long>,
        val lat: List<Double>,
        val lon: List<Double>,
        val accuracyM: List<Float>,
        val speedMps: List<Float>,
        val segment: List<Int>,
        val altitudeM: List<Double?>? = null,
        val cadenceSpm: List<Float?>? = null,
    )

    companion object {
        const val SCHEMA = "pacer.run/v1"

        fun from(detail: RunDetail): RunDocument {
            val run = detail.run
            val points = detail.points
            return RunDocument(
                id = run.uuid,
                startTime = iso(run.startTime),
                endTime = iso(run.endTime),
                name = run.name,
                namedAt = run.namedAt?.let(::iso),
                demo = run.isDemo,
                schedule = run.schedule,
                plan = run.plan?.let { runCatching { PacerJson.decodeFromString<Schedule>(it) }.getOrNull() },
                barometer = run.barometer,
                weather = RunRepository.weatherOf(run.weather),
                summary = Summary(
                    distanceM = run.totalDistanceM,
                    runDistanceM = run.runDistanceM,
                    walkDistanceM = run.walkDistanceM,
                    durationS = run.durationMs / 1000.0,
                    movingS = run.movingTimeMs / 1000.0,
                    breakS = run.breakTimeMs / 1000.0,
                    breaks = run.breakCount,
                ),
                segments = detail.segments.map {
                    SegmentDoc(it.index, it.type.name, iso(it.startTime), iso(it.endTime), it.distanceM, it.auto)
                },
                track = Track(
                    t = points.map { it.time - run.startTime },
                    lat = points.map { it.position.lat },
                    lon = points.map { it.position.lon },
                    accuracyM = points.map { it.accuracyM },
                    speedMps = points.map { it.speedMps },
                    segment = points.map { it.segmentIndex },
                    altitudeM = points.map { it.altitudeM }.takeIf { list -> list.any { it != null } },
                    cadenceSpm = points.map { it.cadenceSpm }.takeIf { list -> list.any { it != null } },
                ),
            )
        }

        private fun iso(millis: Long): String = Instant.ofEpochMilli(millis).toString()
    }
}

val PacerJson = Json {
    encodeDefaults = true
    explicitNulls = false
    ignoreUnknownKeys = true
}
