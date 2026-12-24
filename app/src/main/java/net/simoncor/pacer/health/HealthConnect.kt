package net.simoncor.pacer.health

import android.content.Context
import android.util.Log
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
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import net.simoncor.pacer.data.RunDetail
import net.simoncor.pacer.data.RunRepository
import net.simoncor.pacer.domain.SegmentType

/**
 * Shares finished runs with Health Connect, Android's health data store; Google Fit and other apps read it from there.
 * Only writes, never reads.
 */
object HealthConnect {
    private const val TAG = "Pacer"
    private val lock = Mutex()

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

    /**
     * Writes the runs that are waiting, after a run and at every app start: without access, or when Health Connect
     * refuses, they wait for the next time.
     */
    suspend fun share(context: Context, runs: RunRepository) = lock.withLock {
        val waiting = runs.healthPending()
        if (waiting.isEmpty()) return@withLock
        try {
            if (!granted(context)) {
                Log.w(TAG, "No access to Health Connect, ${waiting.size} runs wait")
                return@withLock
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Health Connect does not answer, ${waiting.size} runs wait", e)
            return@withLock
        }
        waiting.forEach { id ->
            val detail = runs.detail(id) ?: return@forEach
            try {
                write(context, detail)
                runs.setHealthWritten(id)
                Log.i(TAG, "run ${detail.run.uuid} written to Health Connect")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // The client throws whatever the service gives it; one bad run must not hold up the others.
                Log.w(TAG, "Health Connect write failed", e)
            }
        }
    }

    /** Writes the run as a running session with its route and segments, plus its distance. Same run id, same record. */
    private suspend fun write(context: Context, detail: RunDetail) {
        val run = detail.run
        val zone = ZoneId.systemDefault()
        val start = Instant.ofEpochMilli(run.startTime)
        val end = Instant.ofEpochMilli(run.endTime)
        val startOffset = zone.rules.getOffset(start)
        val endOffset = zone.rules.getOffset(end)
        fun metadata(kind: String) = Metadata.activelyRecorded(
            device = Device(type = Device.TYPE_PHONE),
            clientRecordId = "${run.uuid}-$kind",
            clientRecordVersion = 1,
        )

        val route = detail.points.map {
            ExerciseRoute.Location(
                time = Instant.ofEpochMilli(it.time),
                latitude = it.position.lat,
                longitude = it.position.lon,
                horizontalAccuracy = Length.meters(it.accuracyM.toDouble()),
                altitude = it.altitudeM?.let { a -> Length.meters(a) },
            )
        }.filter { !it.time.isBefore(start) && it.time.isBefore(end) }
        val segments = detail.segments.map {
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
