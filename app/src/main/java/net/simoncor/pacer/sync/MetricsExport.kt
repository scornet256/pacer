package net.simoncor.pacer.sync

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import net.simoncor.pacer.data.RunDetail
import net.simoncor.pacer.domain.Geo
import net.simoncor.pacer.domain.SegmentType

/**
 * Turns a run into time series in the VictoriaMetrics JSON line import format
 * (`POST /api/v1/import`, one series per line). Names follow Prometheus conventions:
 * `pacer_` prefix, base units in the name.
 *
 * Per-point series carry `run_id`, so every run adds about eight series. That is fine for one
 * person; for many users a `user` label and a shorter retention for per-point data would be
 * the next step. The run document stays the source of truth; metrics are for dashboards.
 */
object MetricsExport {
    @Serializable
    data class Series(val metric: Map<String, String>, val values: List<Double>, val timestamps: List<Long>)

    fun series(detail: RunDetail, deviceId: String): List<Series> {
        val run = detail.run
        val points = detail.points
        val labels = mapOf("run_id" to run.uuid, "device_id" to deviceId)
        val ts = points.map { it.time }
        val typeOf = detail.segments.associate { it.index to it.type }
        fun track(name: String, values: List<Double>) = Series(labels + ("__name__" to name), values, ts)

        var distance = 0.0
        val cumulative = points.mapIndexed { i, p ->
            if (i > 0 && points[i - 1].segmentIndex == p.segmentIndex) {
                distance += Geo.distanceM(points[i - 1].position, p.position)
            }
            distance
        }

        val perPoint = buildList {
            add(track("pacer_speed_meters_per_second", points.map { it.speedMps.toDouble() }))
            add(track("pacer_distance_meters", cumulative))
            // 0 = running, 1 = walking, 2 = standing; lets a dashboard shade the breaks.
            add(
                track(
                    "pacer_segment_type",
                    points.map { (typeOf[it.segmentIndex] ?: SegmentType.RUN).ordinal.toDouble() },
                ),
            )
            add(track("pacer_latitude_degrees", points.map { it.position.lat }))
            add(track("pacer_longitude_degrees", points.map { it.position.lon }))
            add(track("pacer_gps_accuracy_meters", points.map { it.accuracyM.toDouble() }))
            if (points.any { it.cadenceSpm != null }) {
                val withCadence = points.filter { it.cadenceSpm != null }
                add(
                    Series(
                        labels + ("__name__" to "pacer_cadence_steps_per_minute"),
                        withCadence.map { it.cadenceSpm!!.toDouble() },
                        withCadence.map { it.time },
                    ),
                )
            }
            if (points.any { it.altitudeM != null }) {
                val withAltitude = points.filter { it.altitudeM != null }
                add(
                    Series(
                        labels + ("__name__" to "pacer_altitude_meters"),
                        withAltitude.map { it.altitudeM!! },
                        withAltitude.map { it.time },
                    ),
                )
            }
        }

        // One sample per run at its end time: cheap to sum per week or month.
        fun summary(name: String, value: Double) =
            Series(labels + ("__name__" to name), listOf(value), listOf(run.endTime))
        val summaries = listOf(
            summary("pacer_run_distance_meters", run.totalDistanceM),
            summary("pacer_run_running_distance_meters", run.runDistanceM),
            summary("pacer_run_walking_distance_meters", run.walkDistanceM),
            summary("pacer_run_duration_seconds", run.durationMs / 1000.0),
            summary("pacer_run_running_seconds", run.movingTimeMs / 1000.0),
            summary("pacer_run_break_seconds", run.breakTimeMs / 1000.0),
            summary("pacer_run_breaks", run.breakCount.toDouble()),
        )
        return if (points.isEmpty()) summaries else perPoint + summaries
    }

    /** The request body for `/api/v1/import`: one JSON object per line. */
    fun importBody(detail: RunDetail, deviceId: String): String =
        series(detail, deviceId).joinToString("\n") { PacerJson.encodeToString(it) }
}
