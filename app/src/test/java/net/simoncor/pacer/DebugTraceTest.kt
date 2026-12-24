package net.simoncor.pacer

import java.nio.file.Files
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import net.simoncor.pacer.tracking.DebugTrace
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DebugTraceTest {
    @Test
    fun writesOneJsonObjectPerLine() {
        val dir = Files.createTempDirectory("traces").toFile()
        val trace = DebugTrace.open(dir, 1_000)!!
        trace.event("fix", mapOf("acc" to 4.5f, "speed" to Double.NaN, "result" to "kept", "n" to null), time = 1_500)
        trace.event("tick", mapOf("state" to "RUN"), time = 2_000)
        trace.close()
        DebugTrace.append(dir, 1_000, "recovered", mapOf("points" to 3))

        val lines = DebugTrace.fileFor(dir, 1_000).readLines().map { Json.parseToJsonElement(it).jsonObject }
        assertEquals(listOf("fix", "tick", "recovered"), lines.map { it["e"]!!.jsonPrimitive.content })
        assertEquals("1500", lines[0]["t"]!!.jsonPrimitive.content)
        assertEquals("kept", lines[0]["result"]!!.jsonPrimitive.content)
        // Not-a-number becomes null so every line stays valid JSON.
        assertEquals("null", lines[0]["speed"].toString())
    }

    @Test
    fun keepsTheNewestLogs() {
        val dir = Files.createTempDirectory("traces").toFile()
        for (start in 1L..15L) DebugTrace.open(dir, start * 1_000)!!.close()
        val kept = DebugTrace.list(dir)
        assertEquals(DebugTrace.KEEP, kept.size)
        assertTrue(kept.first().name.contains("15000"))
        assertTrue(kept.none { it.name == "run-1000.jsonl" })
    }
}
