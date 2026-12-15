package net.simoncor.pacer.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(entities = [RunEntity::class, TrackPointEntity::class, SegmentEntity::class], version = 1)
abstract class PacerDatabase : RoomDatabase() {
    abstract fun runDao(): RunDao

    companion object {
        fun create(context: Context): PacerDatabase =
            Room.databaseBuilder(context, PacerDatabase::class.java, "pacer.db").build()
    }
}
