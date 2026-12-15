package net.simoncor.pacer.health

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.ExerciseRoute
import androidx.health.connect.client.records.ExerciseSegment
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.metadata.Device
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.units.Length
import java.time.Instant
import java.time.ZoneId
import net.simoncor.pacer.domain.RecordedRun
import net.simoncor.pacer.domain.SegmentType

/**
 * Shares finished runs with Health Connect, Android's health data store; Google Fit and other apps read it from there.
 * Only writes, never reads.
 */
object HealthConnect {
    val permissions = setOf(
        HealthPermission.getWritePermission(ExerciseSessionRecord::class),
        HealthPermission.getWritePermission(DistanceRecord::class),
        HealthPermission.PERMISSION_WRITE_EXERCISE_ROUTE,
    )

    fun available(context: Context): Boolean =
        HealthConnectClient.getSdkStatus(context) == HealthConnectClient.SDK_AVAILABLE

    suspend fun granted(context: Context): Boolean = available(context) &&
        HealthConnectClient.getOrCreate(
            context,
        ).permissionController.getGrantedPermissions().containsAll(permissions)

    /** Writes the run as a running session with its route and segments, plus its distance. Same run id, same record. */
    suspend fun write(context: Context, run: RecordedRun) {
        if (!granted(context)) return
        val zone = ZoneId.systemDefault()
        val start = Instant.ofEpochMilli(run.startTime)
        val end = Instant.ofEpochMilli(run.endTime)
        val startOffset = zone.rules.getOffset(start)
        val endOffset = zone.rules.getOffset(end)
        fun metadata(kind: String) = Metadata.activelyRecorded(
            device = Device(type = Device.TYPE_PHONE),
            clientRecordId = "${run.id}-$kind",
            clientRecordVersion = 1,
        )

        val route = run.points.map {
            ExerciseRoute.Location(
                time = Instant.ofEpochMilli(it.time),
                latitude = it.position.lat,
                longitude = it.position.lon,
                horizontalAccuracy = Length.meters(it.accuracyM.toDouble()),
                altitude = it.altitudeM?.let { a -> Length.meters(a) },
            )
        }.filter { !it.time.isBefore(start) && !it.time.isAfter(end) }
        val segments = run.segments.map {
            ExerciseSegment(
                startTime = Instant.ofEpochMilli(it.startTime),
                endTime = Instant.ofEpochMilli(it.endTime),
                segmentType = when (it.type) {
                    SegmentType.RUN -> ExerciseSegment.EXERCISE_SEGMENT_TYPE_RUNNING
                    SegmentType.WALK -> ExerciseSegment.EXERCISE_SEGMENT_TYPE_WALKING
                    SegmentType.STAND -> ExerciseSegment.EXERCISE_SEGMENT_TYPE_REST
                },
            )
        }
        fun session(withSegments: Boolean) = ExerciseSessionRecord(
            startTime = start,
            startZoneOffset = startOffset,
            endTime = end,
            endZoneOffset = endOffset,
            metadata = metadata("session"),
            exerciseType = ExerciseSessionRecord.EXERCISE_TYPE_RUNNING,
            title = run.schedule?.let { "Pacer · $it" } ?: "Pacer",
            segments = if (withSegments) segments else emptyList(),
            exerciseRoute = if (route.isEmpty()) null else ExerciseRoute(route),
        )
        // Segment types are validated against the exercise type; keep the session if one is refused.
        val sessionRecord = runCatching { session(withSegments = true) }.getOrElse { session(withSegments = false) }
        val distance = DistanceRecord(
            startTime = start,
            startZoneOffset = startOffset,
            endTime = end,
            endZoneOffset = endOffset,
            distance = Length.meters(run.totalDistanceM),
            metadata = metadata("distance"),
        )
        HealthConnectClient.getOrCreate(context).insertRecords(listOf<Record>(sessionRecord, distance))
    }
}
