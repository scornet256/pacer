package net.simoncor.pacer

import android.content.Context
import android.content.ContextWrapper
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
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
import net.simoncor.pacer.domain.Weather
import net.simoncor.pacer.sync.RunDocument
import net.simoncor.pacer.sync.RunImport
import net.simoncor.pacer.sync.ServerRun
import net.simoncor.pacer.sync.WeatherLookup
import net.simoncor.pacer.tracking.Fix
import net.simoncor.pacer.tracking.RunTracker
import org.junit.Assert.assertEquals
import org.junit.Test

/** The real Room code on a real SQLite, on the JVM: the driver replaces Android's own database classes. */
class RunDatabaseTest {
    private val dir = Files.createTempDirectory("db").toFile()

    /** The little of Android that Room asks for. */
    private val context = object : ContextWrapper(null) {
        override fun getApplicationContext(): Context = this

        override fun getSystemService(name: String): Any? = null

        override fun getDatabasePath(name: String): File = File(dir, name)
    }

    private fun open(name: String): PacerDatabase = Room.databaseBuilder(context, PacerDatabase::class.java, name)
        .setDriver(BundledSQLiteDriver())
        .setJournalMode(RoomDatabase.JournalMode.TRUNCATE)
        .setQueryCoroutineContext(Dispatchers.IO)
        .build()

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
        val db = open("new.db")
        val runs = RunRepository(db.runDao())
        val run = run()
        val id = runs.save(run)
        assertEquals(id, runs.save(run))
        val detail = runs.detail(runs.runs.first().single())
        assertEquals(run.points, detail.points)
        assertEquals(run.segments, detail.segments)
        db.close()
    }

    @Test
    fun runsWaitUntilTheServerHasThem() = runBlocking {
        val db = open("new.db")
        val runs = RunRepository(db.runDao())
        listOf("a", "b", "deleted").forEach { runs.save(run().copy(id = it)) }
        runs.save(run().copy(id = "demo", isDemo = true))
        runs.save(run().copy(id = "restored"), synced = true)
        assertEquals(3, runs.waitingCount.first())
        runs.markSynced(runs.pendingSync().first { it.uuid == "a" })
        runs.markLocal("deleted")
        assertEquals(listOf("b"), runs.pendingSync().map { it.uuid })
        // The server has b after all, and lost a.
        runs.compareWith(listOf(ServerRun("b"), ServerRun("restored")))
        assertEquals(listOf("a"), runs.pendingSync().map { it.uuid })
        runs.resetSync()
        assertEquals(setOf("a", "b", "deleted", "restored"), runs.pendingSync().map { it.uuid }.toSet())
        db.close()
    }

    @Test
    fun theServerHearsAboutTheWeather() = runBlocking {
        val db = open("new.db")
        val runs = RunRepository(db.runDao())
        val sunny = Weather(code = 0, tempC = 20.0, windKmh = 5.0, windFrom = 90, day = true)
        val synced = runs.save(run().copy(id = "a"), synced = true)
        val demo = runs.save(run().copy(id = "demo", isDemo = true))
        listOf(synced, demo).forEach { runs.setWeather(it, sunny) }
        // That the server has the run does not mean that it has the weather.
        runs.compareWith(listOf(ServerRun("a")))
        val sent = runs.pendingSync().single()
        assertEquals("a", sent.uuid)
        // Something else changes while it is on its way.
        runs.setWeather(synced, sunny.copy(tempC = 21.0))
        runs.markSynced(sent)
        assertEquals(1, runs.waitingCount.first())
        runs.markSynced(runs.pendingSync().single())
        assertEquals(0, runs.waitingCount.first())
        db.close()
    }

    @Test
    fun theLastNameWins() = runBlocking {
        val db = open("new.db")
        val runs = RunRepository(db.runDao())
        val id = runs.save(run().copy(id = "a"), synced = true)
        val demo = runs.save(run().copy(id = "demo", isDemo = true))
        runs.rename(id, "  park run\nwith my dad ", now = 5_000)
        runs.rename(demo, "mine", now = 5_000)
        assertEquals("park run with my dad", runs.name(id).first())
        assertEquals("the server has to hear it", listOf("a"), runs.pendingSync().map { it.uuid })

        fun server(name: String?, at: Long) = listOf(ServerRun("a", name, Instant.ofEpochMilli(at).toString()))
        // The website had an older name, and later a newer one.
        runs.compareWith(server("old", 4_000))
        assertEquals("park run with my dad", runs.name(id).first())
        assertEquals(1, runs.waitingCount.first())
        runs.compareWith(server("from the site", 6_000))
        assertEquals("from the site", runs.name(id).first())
        assertEquals(0, runs.waitingCount.first())
        // Taken away there, and given again here with a clock that is behind.
        runs.compareWith(server(null, 7_000))
        assertEquals(null, runs.name(id).first())
        runs.rename(id, "here", now = 10)
        val doc = RunDocument.from(runs.detail(id)!!)
        assertEquals("here" to "1970-01-01T00:00:07.001Z", doc.name to doc.namedAt)
        assertEquals(7_001L, RunImport.toRecordedRun(doc)?.namedAt)
        db.close()
    }

    @Test
    fun runsWaitForHealthConnectUntilTheyAreWritten() = runBlocking {
        val db = open("new.db")
        val runs = RunRepository(db.runDao())
        val shared = runs.save(run().copy(id = "a"), toHealth = true)
        runs.save(run().copy(id = "b"))
        assertEquals(listOf(shared), runs.healthPending())
        runs.setHealthWritten(shared)
        assertEquals(emptyList<Long>(), runs.healthPending())
        db.close()
    }

    @Test
    fun weatherIsLookedUpOncePerRun() = runBlocking {
        val db = open("new.db")
        val runs = RunRepository(db.runDao())
        val known = Weather(3, 6.0, 12.0, 200, day = true)
        val id = runs.save(run().copy(id = "a", startTime = 3000))
        val odd = runs.save(run().copy(id = "odd", startTime = 2000))
        val imported = runs.save(run().copy(id = "b", weather = known))
        var asked = 0
        var online = false
        val lookup = WeatherLookup(runs) { _, at ->
            asked++
            if (!online) throw IOException("offline")
            known.takeIf { at.toEpochMilli() != 46_000L }
        }
        lookup.fill()
        assertEquals("stops when offline", 1, asked)
        online = true
        repeat(2) { lookup.fill() }
        assertEquals(3, asked)
        assertEquals(listOf(known, null, known), listOf(id, odd, imported).map { runs.weather(it).first() })
        assertEquals(known, RunImport.toRecordedRun(RunDocument.from(runs.detail(id)!!))?.weather)
        db.close()
    }

    @Test
    fun runsGetTheirCountry() = runBlocking {
        val db = open("new.db")
        val runs = RunRepository(db.runDao())
        val old = runs.save(run().copy(id = "old"))
        var opened = 0
        val filling = launch(Dispatchers.IO) {
            runs.fillCountries {
                opened++
                File("src/main/res/raw/borders.bin").inputStream()
            }
        }
        withTimeout(10_000) { assertEquals("NL", runs.country(old).first { it != null }) }
        val sea = run().run { copy(id = "sea", points = points.map { it.copy(position = LatLon(30.0, -40.0)) }) }
        val nowhere = runs.save(sea)
        withTimeout(10_000) { assertEquals("", runs.country(nowhere).first { it != null }) }
        assertEquals(2, opened)
        filling.cancelAndJoin()
        db.close()
    }

    /** Builds each old version from its exported schema, with a run in it, and lets Room open it as the newest. */
    @Test
    fun oldDatabasesOpenWithTheirRuns() {
        val schemas = File("schemas/net.simoncor.pacer.data.PacerDatabase").listFiles().orEmpty()
        val newest = schemas.maxOf { it.nameWithoutExtension.toInt() }
        for (version in 1 until newest) {
            create(File(dir, "v$version.db"), version)
            val db = open("v$version.db")
            val run = runBlocking { RunRepository(db.runDao()).runs.first().single() }
            assertEquals("from version $version", "old-run", run.uuid)
            assertEquals(false, run.barometer)
            db.close()
        }
    }

    private fun create(file: File, version: Int) {
        val schema = File("schemas/net.simoncor.pacer.data.PacerDatabase/$version.json").readText()
        val database = Json.parseToJsonElement(schema).jsonObject["database"]!!.jsonObject
        BundledSQLiteDriver().open(file.path).use { db ->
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
            db.execSQL("PRAGMA user_version = $version")
        }
    }

    @Test
    fun theBackupMarkFollowsTheOwnRuns() = runBlocking {
        val db = open("mark.db")
        val runs = RunRepository(db.runDao())
        assertEquals(null, runs.backupMark.first())
        runs.save(run().copy(id = "demo", isDemo = true))
        assertEquals(null, runs.backupMark.first())
        val id = runs.save(run().copy(id = "a"))
        val before = runs.backupMark.first()
        runs.markSynced(runs.pendingSync().single())
        assertEquals(before, runs.backupMark.first())
        runs.rename(id, "Dunes")
        assertEquals(false, before == runs.backupMark.first())
        assertEquals(listOf(id), runs.ownIds())
        db.close()
    }
}
