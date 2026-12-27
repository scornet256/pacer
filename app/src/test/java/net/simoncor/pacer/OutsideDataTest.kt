package net.simoncor.pacer

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.Base64
import java.util.zip.GZIPOutputStream
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import net.simoncor.pacer.domain.LatLon
import net.simoncor.pacer.domain.Schedule
import net.simoncor.pacer.seal.LinkLock
import net.simoncor.pacer.seal.ProfileKey
import net.simoncor.pacer.sync.PacerJson
import net.simoncor.pacer.sync.RunDocument
import net.simoncor.pacer.sync.RunImport
import net.simoncor.pacer.sync.Scan
import net.simoncor.pacer.sync.SealedRun
import net.simoncor.pacer.sync.ServerSync
import net.simoncor.pacer.tracking.Fix
import net.simoncor.pacer.tracking.RunTracker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** What a server or a file may say without taking the app down. */
class OutsideDataTest {
    private val key = ProfileKey.new()
    private val run = RunTracker(startTime = 0).run {
        for (s in 1..90) onFix(Fix(s * 1000L, LatLon(52.3, 4.65 + s * 4e-5), 4f, 3f))
        RunDocument.from(SyncTest().detail(finish(90_000, plan = null)))
    }

    @Test
    fun anOpenPartThatIsNotARun() {
        val sealed = SealedRun.of(run, "NL", key)
        assertEquals(run, sealed.open(key, run.id))
        listOf(
            JsonObject(emptyMap()),
            JsonObject(sealed.open - "track"),
            JsonObject(sealed.open - "startTime"),
            JsonObject(sealed.open + ("track" to JsonPrimitive("none"))),
            JsonObject(sealed.open + ("segments" to JsonPrimitive(1))),
            JsonObject(sealed.open + ("track" to JsonObject(mapOf("t" to JsonArray(listOf(JsonPrimitive("x"))))))),
        ).forEach { open ->
            assertThrows(IOException::class.java) { sealed.copy(open = open).open(key, run.id) }
        }
    }

    @Test
    fun aRunThatSaysItIsAnother() {
        val sealed = SealedRun.of(run, "NL", key)
        val other = JsonObject(sealed.open + ("id" to JsonPrimitive("another")))
        assertThrows(IOException::class.java) { sealed.copy(open = other).open(key, run.id) }
    }

    @Test
    fun placesThatAreNotOnEarth() {
        fun at(lat: Double, lon: Double) = RunImport.toRecordedRun(
            run.copy(track = run.track.copy(lat = run.track.lat.map { lat }, lon = run.track.lon.map { lon })),
        )
        assertNull(at(1e308, 4.0))
        assertNull(at(52.0, -1e308))
        assertNull(at(90.1, 0.0))
        assertNull(at(0.0, 180.1))
        assertNotNull(at(52.3, 4.6))
        assertNotNull(at(-90.0, 180.0))
        assertNotNull(at(90.0, -180.0))
    }

    @Test
    fun aBrowserWithoutAUsableKey() {
        val offCurve = Base64.getEncoder().encodeToString(byteArrayOf(4) + ByteArray(64) { 1 })
        listOf("", "!", "AAAA", offCurve).forEach { publicKey ->
            val scan = Scan(ticket = "T", kind = "login", gives = "phone", publicKey = publicKey)
            assertThrows(IOException::class.java) { ServerSync.boxed(LinkLock("abcdefghijklmnopqrst-_"), scan, key) }
        }
    }

    @Test
    fun schedulesNobodyCanRun() {
        val good = Schedule("a", repeats = 7, runSeconds = 210, walkSeconds = 90)
        assertTrue((Schedule.starters + good).all { it.isUsable })
        listOf(
            good.copy(repeats = Int.MAX_VALUE),
            good.copy(repeats = 0),
            good.copy(runSeconds = 0),
            good.copy(runSeconds = Int.MAX_VALUE),
            good.copy(walkSeconds = -1),
            good.copy(warmupSeconds = Int.MAX_VALUE),
            good.copy(cooldownSeconds = -1),
        ).forEach {
            assertFalse(it.isUsable)
            assertNull(RunImport.toRecordedRun(run.copy(plan = it))!!.plan)
        }
        assertEquals(good, RunImport.toRecordedRun(run.copy(plan = good))!!.plan)
    }

    @Test
    fun aSmallFileWithAnEndlessRun() {
        val text = PacerJson.encodeToString(run)
        val at = text.indexOf("\"t\":[") + 5
        val zeros = "0,".repeat(1 shl 20).toByteArray()
        fun file(start: String, end: String) = ByteArrayOutputStream().also { out ->
            GZIPOutputStream(out).use { zip ->
                zip.write(start.toByteArray())
                repeat(20) { zip.write(zeros) }
                zip.write(end.toByteArray())
            }
        }.toByteArray()
        val before = """{"schema":"pacer.export/v1","runs":[$text,"""
        val saved = mutableListOf<String>()
        fun read(bytes: ByteArray) = RunImport.read({ ByteArrayInputStream(bytes) }, emptySet()) { saved += it.id }
        assertEquals(
            RunImport.Result(0, 0, 0, complete = false),
            read(file(text.substring(0, at), text.substring(at))),
        )
        assertEquals(
            RunImport.Result(1, 0, 0, complete = false),
            read(file(before + text.substring(0, at), text.substring(at) + "]}")),
        )
        assertEquals(listOf(run.id), saved)
    }

    @Test
    fun aLongHistoryIsNotTooLarge() {
        val text = PacerJson.encodeToString(run)
        val padding = " ".repeat(1 shl 20)
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { zip ->
            zip.write("""{"schema":"pacer.export/v1","runs":[""".toByteArray())
            repeat(30) { i ->
                zip.write(((if (i > 0) "," else "") + padding + text.replace(run.id, "run-$i")).toByteArray())
            }
            zip.write("]}".toByteArray())
        }
        val result = RunImport.read({ ByteArrayInputStream(out.toByteArray()) }, emptySet()) {}
        assertEquals(RunImport.Result(30, 0, 0, complete = true), result)
    }
}
