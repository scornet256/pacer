package net.simoncor.pacer.data

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [RunEntity::class, TrackPointEntity::class, SegmentEntity::class],
    version = 8,
    autoMigrations = [
        AutoMigration(from = 1, to = 2),
        AutoMigration(from = 2, to = 3),
        AutoMigration(from = 3, to = 4),
        AutoMigration(from = 4, to = 5),
        AutoMigration(from = 5, to = 6),
        AutoMigration(from = 6, to = 7),
        AutoMigration(from = 7, to = 8),
    ],
)
abstract class PacerDatabase : RoomDatabase() {
    abstract fun runDao(): RunDao

    companion object {
        fun create(context: Context): PacerDatabase =
            Room.databaseBuilder(context, PacerDatabase::class.java, "pacer.db").build()
    }
}
