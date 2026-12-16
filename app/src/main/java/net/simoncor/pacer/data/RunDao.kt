package net.simoncor.pacer.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface RunDao {
    @Query("SELECT * FROM runs ORDER BY startTime DESC")
    fun observeRuns(): Flow<List<RunEntity>>

    @Query("SELECT * FROM runs WHERE id = :id")
    fun observeRun(id: Long): Flow<RunEntity?>

    @Query("SELECT * FROM track_points WHERE runId = :runId ORDER BY time")
    suspend fun points(runId: Long): List<TrackPointEntity>

    @Query("SELECT * FROM segments WHERE runId = :runId ORDER BY segmentIndex")
    suspend fun segments(runId: Long): List<SegmentEntity>

    @Query("SELECT * FROM runs ORDER BY startTime")
    suspend fun allRuns(): List<RunEntity>

    @Query("SELECT uuid FROM runs")
    suspend fun uuids(): List<String>

    @Query("SELECT * FROM runs WHERE syncState = 'PENDING' ORDER BY startTime")
    suspend fun pendingSync(): List<RunEntity>

    @Query("UPDATE runs SET syncState = :state, updatedAt = :now WHERE uuid = :uuid")
    suspend fun setSyncState(uuid: String, state: String, now: Long)

    @Query("SELECT COUNT(*) FROM runs WHERE isDemo = 1")
    fun observeDemoCount(): Flow<Int>

    /** Deletes runs; their track points and segments go with them (cascade). */
    @Query("DELETE FROM runs WHERE id IN (:ids)")
    suspend fun deleteRuns(ids: List<Long>)

    @Query("DELETE FROM runs WHERE isDemo = 1")
    suspend fun deleteDemoRuns()

    @Insert
    suspend fun insertRun(run: RunEntity): Long

    @Insert
    suspend fun insertPoints(points: List<TrackPointEntity>)

    @Insert
    suspend fun insertSegments(segments: List<SegmentEntity>)

    @Transaction
    suspend fun insertFull(run: RunEntity, points: List<TrackPointEntity>, segments: List<SegmentEntity>): Long {
        val id = insertRun(run)
        insertPoints(points.map { it.copy(runId = id) })
        insertSegments(segments.map { it.copy(runId = id) })
        return id
    }
}
