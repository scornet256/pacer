package net.simoncor.pacer

import android.app.Application
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import net.simoncor.pacer.data.PacerDatabase
import net.simoncor.pacer.data.RunRepository
import net.simoncor.pacer.domain.Geo
import net.simoncor.pacer.domain.LatLon
import net.simoncor.pacer.domain.RecordedRun
import net.simoncor.pacer.domain.Schedule
import net.simoncor.pacer.tracking.Fix
import net.simoncor.pacer.tracking.RunTracker
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

// A plain Application: Pacer's own loads the native map library.
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class RunDatabaseTest {
    private val context get() = RuntimeEnvironment.getApplication()

    private fun run(): RecordedRun {
        val tracker = RunTracker(startTime = 0)
        var at = LatLon(52.3, 4.65)
        for (s in 1..90) {
            at = Geo.offset(at, 0.0, 3.0)
            tracker.onFix(Fix(s * 1000L, at, 4f, 3f, altitudeM = 1.5))
        }
        return tracker.finish(90_000, Schedule("p", repeats = 1, runSeconds = 60, walkSeconds = 0), barometer = true)
    }

    @Test
    fun savingTheSameRunTwiceKeepsOne() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, PacerDatabase::class.java).build()
        val runs = RunRepository(db.runDao())
        val run = run()
        val id = runs.save(run)
        assertEquals(id, runs.save(run))
        val detail = runs.detail(runs.runs.first().single())
        assertEquals(run.points, detail.points)
        assertEquals(run.segments, detail.segments)
        db.close()
    }

    /** Builds each old version from its exported schema, with a run in it, and lets Room open it as the newest. */
    @Test
    fun oldDatabasesOpenWithTheirRuns() {
        val schemas = File("schemas/net.simoncor.pacer.data.PacerDatabase").listFiles().orEmpty()
        val newest = schemas.maxOf { it.nameWithoutExtension.toInt() }
        for (version in 1 until newest) {
            val file = context.getDatabasePath("v$version.db").apply { parentFile?.mkdirs() }
            create(file, version)
            val db = Room.databaseBuilder(context, PacerDatabase::class.java, file.name).build()
            val run = runBlocking { RunRepository(db.runDao()).runs.first().single() }
            assertEquals("from version $version", "old-run", run.uuid)
            assertEquals(false, run.barometer)
            db.close()
        }
    }

    private fun create(file: File, version: Int) {
        val schema = File("schemas/net.simoncor.pacer.data.PacerDatabase/$version.json").readText()
        val database = Json.parseToJsonElement(schema).jsonObject["database"]!!.jsonObject
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            database["entities"]!!.jsonArray.map { it.jsonObject }.forEach { entity ->
                val table = entity["tableName"]!!.jsonPrimitive.content
                val indices = entity["indices"]?.jsonArray.orEmpty().map { it.jsonObject }
                (listOf(entity) + indices).forEach {
                    db.execSQL(it["createSql"]!!.jsonPrimitive.content.replace("\${TABLE_NAME}", table))
                }
            }
            database["setupQueries"]!!.jsonArray.forEach { db.execSQL(it.jsonPrimitive.content) }
            db.execSQL(
                "INSERT INTO runs (uuid, startTime, endTime, runDistanceM, walkDistanceM, movingTimeMs, breakTimeMs, " +
                    "breakCount, isDemo, createdAt, updatedAt, syncState) " +
                    "VALUES ('old-run', 0, 1000, 1, 0, 1000, 0, 0, 0, 0, 0, 'LOCAL')",
            )
            db.version = version
        }
    }
}
