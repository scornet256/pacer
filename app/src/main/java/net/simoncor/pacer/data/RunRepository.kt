package net.simoncor.pacer.data

import java.io.InputStream
import java.security.MessageDigest
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import net.simoncor.pacer.domain.Countries
import net.simoncor.pacer.domain.LatLon
import net.simoncor.pacer.domain.RecordedRun
import net.simoncor.pacer.domain.Segment
import net.simoncor.pacer.domain.SegmentType
import net.simoncor.pacer.domain.TrackPoint
import net.simoncor.pacer.domain.Weather
import net.simoncor.pacer.sync.PacerJson
import net.simoncor.pacer.sync.ServerRun

/** A stored run with its track, for the detail screen. */
data class RunDetail(val run: RunEntity, val points: List<TrackPoint>, val segments: List<Segment>)

class RunRepository(private val dao: RunDao) {
    val runs: Flow<List<RunEntity>> = dao.observeRuns()

    /** How many runs the server does not have yet. */
    val waitingCount: Flow<Int> = dao.observeWaiting()
    val demoCount: Flow<Int> = dao.observeDemoCount()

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

    /**
     * [toHealth]: the run still has to go to Health Connect, see [net.simoncor.pacer.health.HealthConnect.share].
     * [synced]: it comes from the server.
     */
    suspend fun save(
        run: RecordedRun,
        now: Long = System.currentTimeMillis(),
        toHealth: Boolean = false,
        synced: Boolean = false,
    ): Long = dao.insertFull(
        run = RunEntity(
            uuid = run.id,
            startTime = run.startTime,
            endTime = run.endTime,
            name = run.name,
            namedAt = run.namedAt,
            runDistanceM = run.runDistanceM,
            walkDistanceM = run.walkDistanceM,
            movingTimeMs = run.movingTimeMs,
            breakTimeMs = run.breakTimeMs,
            breakCount = run.breakCount,
            isDemo = run.isDemo,
            createdAt = now,
            updatedAt = now,
            syncState = when {
                run.isDemo -> SyncState.LOCAL
                synced -> SyncState.SYNCED
                else -> SyncState.PENDING
            }.name,
            schedule = run.schedule,
            plan = run.plan?.let { PacerJson.encodeToString(it) },
            barometer = run.barometer,
            healthPending = toHealth,
            weather = run.weather?.let { PacerJson.encodeToString(it) },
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

    suspend fun sketch(id: Long) = dao.sketch(id)

    /** The same without the demo runs. */
    suspend fun ownIds(): List<Long> = dao.ownIds()

    /** Changes with everything about the user's own runs that is in a backup; null when there are none. */
    val backupMark: Flow<String?> = dao.observeMarks().distinctUntilChanged().map { marks ->
        if (marks.isEmpty()) return@map null
        val digest = MessageDigest.getInstance("SHA-256")
        marks.forEach { digest.update(it.toString().toByteArray()) }
        digest.digest().joinToString("") { "%02x".format(it) }
    }

    /** The ids of all runs on the phone, to skip duplicates on import. */
    suspend fun uuids(): Set<String> = dao.uuids().toSet()

    suspend fun healthPending(): List<Long> = dao.healthPending()

    suspend fun setHealthWritten(id: Long) = dao.setHealthWritten(id)

    /** Sharing was turned off: runs still waiting stay on the phone. */
    suspend fun clearHealthPending() = dao.clearHealthPending()

    suspend fun withoutWeather(): List<RunMoment> = dao.withoutWeather()

    suspend fun setWeather(id: Long, weather: Weather) =
        dao.setWeather(id, PacerJson.encodeToString(weather), System.currentTimeMillis())

    /** Null until it is known. */
    fun weather(id: Long): Flow<Weather?> = dao.observeWeather(id).distinctUntilChanged().map(::weatherOf)

    fun country(id: Long): Flow<String?> = dao.observeCountry(id).distinctUntilChanged()

    /** Looks up the country of runs that have none yet, and of every run that is added from now on. Does not return. */
    suspend fun fillCountries(open: () -> InputStream) =
        dao.observeWithoutCountry().distinctUntilChanged().collectLatest { places ->
            if (places.isEmpty()) return@collectLatest
            // An import adds many, one after the other.
            delay(SETTLE_MS)
            val countries = Countries(open())
            dao.setCountries(places.associate { it.id to countries.at(LatLon(it.lat, it.lon)).orEmpty() })
        }

    /** Runs the server does not have yet. */
    suspend fun pendingSync(): List<RunEntity> = dao.pendingSync()

    /** The server has [run] as it is here, unless it changed in the meantime. */
    suspend fun markSynced(run: RunEntity) = dao.markSynced(run.uuid, run.updatedAt)

    /** This run is not to be sent (again). */
    suspend fun markLocal(uuid: String) = setSyncState(uuid, SyncState.LOCAL)

    /** Paired with a new server: every run may still have to go there. */
    suspend fun resetSync() = dao.resetSync()

    fun name(id: Long): Flow<String?> = dao.observeName(id).distinctUntilChanged()

    /** Null or blank takes the name away. */
    suspend fun rename(id: Long, name: String?, now: Long = System.currentTimeMillis()) =
        dao.rename(id, cleanName(name), now)

    /**
     * Puts right what this phone thinks the server has; [onServer] are the runs it really has. Of two names for a run,
     * the one that was chosen last stays.
     */
    suspend fun compareWith(onServer: Collection<ServerRun>) {
        val there = onServer.associateBy { it.id }
        dao.syncStates().forEach { (uuid, state, namedAt) ->
            val run = there[uuid]
            val (here, server) = (namedAt ?: 0) to (run?.namedMs ?: 0)
            if (run != null && server > here) {
                dao.takeName(uuid, cleanName(run.name), server, System.currentTimeMillis())
            }
            val wanted = if (run != null && here <= server) SyncState.SYNCED else SyncState.PENDING
            when {
                run == null && state != SyncState.SYNCED.name -> Unit
                run != null && state == SyncState.CHANGED.name -> Unit
                state != wanted.name -> setSyncState(uuid, wanted)
            }
        }
    }

    private suspend fun setSyncState(uuid: String, state: SyncState) =
        dao.setSyncState(uuid, state.name, System.currentTimeMillis())

    companion object {
        /** The server cuts off longer ones as well. */
        const val MAX_NAME = 100

        private const val SETTLE_MS = 200L

        private val spaces = Regex("""[\s\p{Cntrl}]+""")

        fun cleanName(name: String?): String? =
            name?.replace(spaces, " ")?.trim()?.take(MAX_NAME)?.trim()?.ifEmpty { null }

        /** What is in [RunEntity.weather]. */
        fun weatherOf(json: String?): Weather? =
            json?.let { runCatching { PacerJson.decodeFromString<Weather>(it) }.getOrNull() }
    }
}
