package net.simoncor.pacer.data

import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.encodeToString
import net.simoncor.pacer.domain.LatLon
import net.simoncor.pacer.domain.RecordedRun
import net.simoncor.pacer.domain.Segment
import net.simoncor.pacer.domain.SegmentType
import net.simoncor.pacer.domain.TrackPoint
import net.simoncor.pacer.sync.PacerJson

/** A stored run with its track, for the detail screen. */
data class RunDetail(val run: RunEntity, val points: List<TrackPoint>, val segments: List<Segment>)

class RunRepository(private val dao: RunDao) {
    val runs: Flow<List<RunEntity>> = dao.observeRuns()
    val demoCount: Flow<Int> = dao.observeDemoCount()

    fun run(id: Long): Flow<RunEntity?> = dao.observeRun(id)

    suspend fun detail(run: RunEntity): RunDetail = RunDetail(
        run = run,
        points = dao.points(run.id).map {
            TrackPoint(
                time = it.time,
                position = LatLon(it.lat, it.lon),
                accuracyM = it.accuracyM,
                speedMps = it.speedMps,
                segmentIndex = it.segmentIndex,
                altitudeM = it.altitudeM,
                cadenceSpm = it.cadenceSpm,
            )
        },
        segments = dao.segments(run.id).map {
            Segment(it.segmentIndex, SegmentType.valueOf(it.type), it.startTime, it.endTime, it.distanceM, it.auto)
        },
    )

    /** [toHealth]: the run still has to go to Health Connect, see [net.simoncor.pacer.health.HealthConnect.share]. */
    suspend fun save(run: RecordedRun, now: Long = System.currentTimeMillis(), toHealth: Boolean = false): Long =
        dao.insertFull(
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
                createdAt = now,
                updatedAt = now,
                syncState = if (run.isDemo) SyncState.LOCAL.name else SyncState.PENDING.name,
                schedule = run.schedule,
                plan = run.plan?.let { PacerJson.encodeToString(it) },
                barometer = run.barometer,
                healthPending = toHealth,
            ),
            points = run.points.map {
                TrackPointEntity(
                    runId = 0,
                    time = it.time,
                    lat = it.position.lat,
                    lon = it.position.lon,
                    accuracyM = it.accuracyM,
                    speedMps = it.speedMps,
                    segmentIndex = it.segmentIndex,
                    altitudeM = it.altitudeM,
                    cadenceSpm = it.cadenceSpm,
                )
            },
            segments = run.segments.map {
                SegmentEntity(
                    runId = 0,
                    segmentIndex = it.index,
                    type = it.type.name,
                    startTime = it.startTime,
                    endTime = it.endTime,
                    distanceM = it.distanceM,
                    auto = it.auto,
                )
            },
        )

    suspend fun deleteDemoRuns() = dao.deleteDemoRuns()

    suspend fun delete(ids: Collection<Long>) = dao.deleteRuns(ids.toList())

    suspend fun detail(id: Long): RunDetail? = dao.run(id)?.let { detail(it) }

    /** Oldest first; an export reads the runs one by one. */
    suspend fun ids(): List<Long> = dao.ids()

    /** The ids of all runs on the phone, to skip duplicates on import. */
    suspend fun uuids(): Set<String> = dao.uuids().toSet()

    suspend fun healthPending(): List<Long> = dao.healthPending()

    suspend fun setHealthWritten(id: Long) = dao.setHealthWritten(id)

    /** Sharing was turned off: runs still waiting stay on the phone. */
    suspend fun clearHealthPending() = dao.clearHealthPending()

    /** Runs a server does not have yet. Nothing reads this until sync exists. */
    suspend fun pendingSync(): List<RunEntity> = dao.pendingSync()

    suspend fun markSynced(uuid: String) = dao.setSyncState(uuid, SyncState.SYNCED.name, System.currentTimeMillis())
}
