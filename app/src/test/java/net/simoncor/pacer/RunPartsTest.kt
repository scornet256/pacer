package net.simoncor.pacer

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import net.simoncor.pacer.seal.RunParts
import net.simoncor.pacer.sync.PacerJson
import net.simoncor.pacer.sync.RunDocument
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class RunPartsTest {
    /** The same file is in pacer-server, for the website. */
    private val example = Json.parseToJsonElement(javaClass.getResource("/run-parts.json")!!.readText()).jsonObject
    private val run: RunDocument = PacerJson.decodeFromJsonElement(example.getValue("run"))
    private val parts = example.getValue("parts").jsonObject

    private fun part(name: String) = parts.getValue(name).jsonObject

    @Test
    fun splitsAsTheWebsiteDoes() {
        val mine = RunParts.split(run, example.getValue("country").jsonPrimitive.content)
        assertEquals(plain(part("open")), plain(mine.open))
        assertEquals(plain(part("place")), plain(mine.place))
        assertEquals(plain(part("route")), plain(mine.route))
    }

    @Test
    fun joinsWhatTheWebsiteSplit() = assertEquals(run, RunParts(part("open"), part("place"), part("route")).join())

    @Test
    fun theOpenPartTellsNoPlace() {
        val open = RunParts.split(run, "MA").open.toString()
        listOf(run.name!!, "lat", "lon", "altitude", "accuracy", "weather", "country").forEach {
            assertFalse(it, it in open)
        }
    }

    @Test
    fun aRunWithoutARoute() {
        val track = RunDocument.Track(emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList())
        val empty = run.copy(name = null, weather = null, track = track)
        val split = RunParts.split(empty, null)
        assertEquals(JsonObject(emptyMap()), split.place)
        assertEquals(empty, split.join())
    }

    /** 5 and 5.0 are the same number. */
    private fun plain(json: JsonElement): Any? = when (json) {
        JsonNull -> null
        is JsonObject -> json.mapValues { plain(it.value) }
        is JsonArray -> json.map(::plain)
        is JsonPrimitive -> if (json.isString) json.content else json.doubleOrNull ?: json.content
    }
}
