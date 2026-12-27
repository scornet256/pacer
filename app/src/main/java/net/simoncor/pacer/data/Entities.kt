package net.simoncor.pacer.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

enum class SyncState {
    LOCAL,
    PENDING,

    /** The server has it, but something was added on this phone, such as the weather. */
    CHANGED,
    SYNCED,
}

@Entity(tableName = "runs", indices = [Index("uuid", unique = true)])
data class RunEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** Stable id shared with the server; the Long id is local only. */
    val uuid: String,
    val startTime: Long,
    val endTime: Long,
    val name: String? = null,
    val runDistanceM: Double,
    val walkDistanceM: Double,
    val movingTimeMs: Long,
    val breakTimeMs: Long,
    val breakCount: Int,
    val isDemo: Boolean = false,
    val createdAt: Long,
    val updatedAt: Long,
    /** Demo runs stay LOCAL; recorded runs start PENDING until a server has them. */
    val syncState: String = SyncState.LOCAL.name,
    /** Label of the schedule the run followed, if any. Added in database version 2. */
    val schedule: String? = null,
    /** The whole plan as JSON (see [net.simoncor.pacer.domain.Schedule]). Added in database version 3. */
    val plan: String? = null,
    /** Elevation from the barometer; false is GPS only. Added in database version 4. */
    @ColumnInfo(defaultValue = "0") val barometer: Boolean = false,
    /** Recorded with sharing on, and not in Health Connect yet. Added in database version 5. */
    @ColumnInfo(defaultValue = "0") val healthPending: Boolean = false,
    /** As JSON (see [net.simoncor.pacer.domain.Weather]); null until it was looked up. Added in database version 6. */
    val weather: String? = null,
    /** When the user chose [name], here or on the website; null for never. Added in database version 7. */
    val namedAt: Long? = null,
    /** Code of the country it started in; empty for nowhere, null until looked up. Added in database version 8. */
    val country: String? = null,
) {
    val totalDistanceM: Double get() = runDistanceM + walkDistanceM
    val durationMs: Long get() = endTime - startTime
}

@Entity(
    tableName = "track_points",
    foreignKeys = [ForeignKey(RunEntity::class, ["id"], ["runId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("runId")],
)
data class TrackPointEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val runId: Long,
    val time: Long,
    val lat: Double,
    val lon: Double,
    val accuracyM: Float,
    val speedMps: Float,
    val segmentIndex: Int,
    val altitudeM: Double? = null,
    val cadenceSpm: Float? = null,
)

@Entity(
    tableName = "segments",
    foreignKeys = [ForeignKey(RunEntity::class, ["id"], ["runId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("runId")],
)
data class SegmentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val runId: Long,
    val segmentIndex: Int,
    val type: String,
    val startTime: Long,
    val endTime: Long,
    val distanceM: Double,
    val auto: Boolean,
)
