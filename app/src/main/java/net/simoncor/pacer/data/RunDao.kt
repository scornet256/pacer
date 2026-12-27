package net.simoncor.pacer.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow
import net.simoncor.pacer.domain.LatLon

/** What can change about a run that is in a backup; its track cannot. */
data class RunMark(val uuid: String, val name: String?, val namedAt: Long?, val weather: String?)

data class RunSyncState(val uuid: String, val syncState: String, val namedAt: Long?)

/** When and where to look up the weather for. */
data class RunMoment(val id: Long, val startTime: Long, val endTime: Long, val lat: Double, val lon: Double)

/** Where a run started. */
data class RunPlace(val id: Long, val lat: Double, val lon: Double)

@Dao
interface RunDao {
    @Query("SELECT * FROM runs ORDER BY startTime DESC")
    fun observeRuns(): Flow<List<RunEntity>>

    @Query("SELECT * FROM track_points WHERE runId = :runId ORDER BY time")
    suspend fun points(runId: Long): List<TrackPointEntity>

    /** The route in some 150 steps, enough to draw it small. */
    @Query(
        "SELECT lat, lon FROM track_points WHERE runId = :runId AND " +
            "id % MAX(1, (SELECT COUNT(*) FROM track_points WHERE runId = :runId) / 150) = 0 ORDER BY time",
    )
    suspend fun sketch(runId: Long): List<LatLon>

    @Query("SELECT * FROM segments WHERE runId = :runId ORDER BY segmentIndex")
    suspend fun segments(runId: Long): List<SegmentEntity>

    @Query("SELECT * FROM runs WHERE id = :id")
    suspend fun run(id: Long): RunEntity?

    @Query("SELECT id FROM runs ORDER BY startTime")
    suspend fun ids(): List<Long>

    @Query("SELECT id FROM runs WHERE isDemo = 0 ORDER BY startTime")
    suspend fun ownIds(): List<Long>

    @Query("SELECT uuid, name, namedAt, weather FROM runs WHERE isDemo = 0 ORDER BY uuid")
    fun observeMarks(): Flow<List<RunMark>>

    @Query("SELECT uuid FROM runs")
    suspend fun uuids(): List<String>

    @Query("SELECT * FROM runs WHERE syncState IN ('PENDING', 'CHANGED') ORDER BY startTime")
    suspend fun pendingSync(): List<RunEntity>

    /** Unless it changed again since [asOf]. */
    @Query("UPDATE runs SET syncState = 'SYNCED' WHERE uuid = :uuid AND updatedAt = :asOf")
    suspend fun markSynced(uuid: String, asOf: Long)

    @Query("UPDATE runs SET syncState = :state, updatedAt = :now WHERE uuid = :uuid")
    suspend fun setSyncState(uuid: String, state: String, now: Long)

    @Query("SELECT uuid, syncState, namedAt FROM runs WHERE isDemo = 0")
    suspend fun syncStates(): List<RunSyncState>

    @Query("UPDATE runs SET syncState = 'PENDING' WHERE isDemo = 0 AND syncState <> 'CHANGED'")
    suspend fun resetSync()

    @Query("SELECT COUNT(*) FROM runs WHERE syncState IN ('PENDING', 'CHANGED')")
    fun observeWaiting(): Flow<Int>

    @Query("SELECT id FROM runs WHERE healthPending = 1 ORDER BY startTime")
    suspend fun healthPending(): List<Long>

    @Query("UPDATE runs SET healthPending = 0 WHERE id = :id")
    suspend fun setHealthWritten(id: Long)

    @Query("UPDATE runs SET healthPending = 0")
    suspend fun clearHealthPending()

    /** Newest first; runs without a route are left out. */
    @Query(
        "SELECT runs.id, startTime, endTime, lat, lon FROM runs JOIN track_points ON track_points.id = " +
            "(SELECT MIN(id) FROM track_points WHERE runId = runs.id) WHERE weather IS NULL ORDER BY startTime DESC",
    )
    suspend fun withoutWeather(): List<RunMoment>

    /** The server does not look it up, so it has to go there. */
    @Query(
        "UPDATE runs SET weather = :weather, updatedAt = MAX(:now, updatedAt + 1), " +
            "syncState = CASE syncState WHEN 'LOCAL' THEN 'LOCAL' ELSE 'CHANGED' END WHERE id = :id",
    )
    suspend fun setWeather(id: Long, weather: String, now: Long)

    @Query("SELECT weather FROM runs WHERE id = :id")
    fun observeWeather(id: Long): Flow<String?>

    /** Runs without a route are left out. */
    @Query(
        "SELECT runs.id, lat, lon FROM runs JOIN track_points ON track_points.id = " +
            "(SELECT MIN(id) FROM track_points WHERE runId = runs.id) WHERE country IS NULL",
    )
    fun observeWithoutCountry(): Flow<List<RunPlace>>

    @Query("UPDATE runs SET country = :country WHERE id = :id")
    suspend fun setCountry(id: Long, country: String)

    /** All at once, so whoever watches the runs hears of it once. */
    @Transaction
    suspend fun setCountries(countries: Map<Long, String>) = countries.forEach { (id, code) -> setCountry(id, code) }

    @Query("SELECT country FROM runs WHERE id = :id")
    fun observeCountry(id: Long): Flow<String?>

    @Query("SELECT name FROM runs WHERE id = :id")
    fun observeName(id: Long): Flow<String?>

    /** A run the server had has to go there again. A clock that was ahead does not make this an older choice. */
    @Query(
        "UPDATE runs SET name = :name, namedAt = MAX(:now, COALESCE(namedAt, 0) + 1), updatedAt = :now, " +
            "syncState = CASE syncState WHEN 'SYNCED' THEN 'PENDING' ELSE syncState END WHERE id = :id",
    )
    suspend fun rename(id: Long, name: String?, now: Long)

    @Query("UPDATE runs SET name = :name, namedAt = :namedAt, updatedAt = :now WHERE uuid = :uuid")
    suspend fun takeName(uuid: String, name: String?, namedAt: Long, now: Long)

    @Query("SELECT COUNT(*) FROM runs WHERE isDemo = 1")
    fun observeDemoCount(): Flow<Int>

    /** Deletes runs; their track points and segments go with them (cascade). */
    @Query("DELETE FROM runs WHERE id IN (:ids)")
    suspend fun deleteRuns(ids: List<Long>)

    @Query("DELETE FROM runs WHERE isDemo = 1")
    suspend fun deleteDemoRuns()

    /** Returns -1 when a run with this uuid is already there. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertRun(run: RunEntity): Long

    @Query("SELECT id FROM runs WHERE uuid = :uuid")
    suspend fun idOf(uuid: String): Long

    @Insert
    suspend fun insertPoints(points: List<TrackPointEntity>)

    @Insert
    suspend fun insertSegments(segments: List<SegmentEntity>)

    /** Stores the run and returns its id; a run that is already stored is left as it is. */
    @Transaction
    suspend fun insertFull(run: RunEntity, points: List<TrackPointEntity>, segments: List<SegmentEntity>): Long {
        val id = insertRun(run)
        if (id == -1L) return idOf(run.uuid)
        insertPoints(points.map { it.copy(runId = id) })
        insertSegments(segments.map { it.copy(runId = id) })
        return id
    }
}
