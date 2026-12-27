package net.simoncor.pacer.seal

import kotlin.math.cos
import kotlin.math.floor
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject
import net.simoncor.pacer.domain.Geo
import net.simoncor.pacer.domain.LatLon
import net.simoncor.pacer.sync.PacerJson
import net.simoncor.pacer.sync.RunDocument

/**
 * A run document in three parts: an [open] one, that the server may read, and two to seal with what tells a place:
 * [place] for lists and [route] for the map. The website has the same in `parts.js`; `run-parts.json` keeps the two in
 * step.
 */
class RunParts(val open: JsonObject, val place: JsonObject, val route: JsonObject) {
    /** The document as it was. Throws an [IllegalArgumentException] when the parts do not make one. */
    fun join(): RunDocument {
        val columns = requireNotNull(open["track"]) { "no track" }.jsonObject - "distanceM"
        val fields = open + place.filterKeys { it in PLACE } +
            ("schema" to JsonPrimitive(RunDocument.SCHEMA)) +
            ("track" to JsonObject(columns + route))
        return PacerJson.decodeFromJsonElement(JsonObject(fields))
    }

    companion object {
        private const val OPEN_SCHEMA = "pacer.run/v2"
        private val PLACE = setOf("name", "weather")
        private val ROUTE = setOf("lat", "lon", "accuracyM", "altitudeM")

        fun split(run: RunDocument, country: String?): RunParts {
            val whole = PacerJson.encodeToJsonElement(run).jsonObject
            val track = whole.getValue("track").jsonObject
            val route = run.track.lat.zip(run.track.lon, ::LatLon)
            val columns = track - ROUTE + ("distanceM" to PacerJson.encodeToJsonElement(distances(route)))
            return RunParts(
                open = JsonObject(
                    whole - PLACE + ("schema" to JsonPrimitive(OPEN_SCHEMA)) + ("track" to JsonObject(columns)),
                ),
                place = some(
                    whole.filterKeys { it in PLACE } +
                        ("country" to JsonPrimitive(country)) +
                        ("outline" to JsonPrimitive(outline(route))),
                ),
                route = some(track.filterKeys { it in ROUTE }),
            )
        }

        private fun some(fields: Map<String, JsonElement>) = JsonObject(fields.filterValues { it != JsonNull })

        /** How far it was at every point, as the server cannot work that out without the positions. */
        private fun distances(route: List<LatLon>): List<Double> {
            var sum = 0.0
            return route.indices.map { i ->
                if (i > 0) sum += Geo.distanceM(route[i - 1], route[i])
                floor(sum * 10 + 0.5) / 10
            }
        }

        /** The shape of the route as an SVG path in a box of 1000 by 1000. */
        private fun outline(route: List<LatLon>): String? {
            if (route.size < 2) return null
            val south = route.minOf { it.lat }
            val west = route.minOf { it.lon }
            val height = route.maxOf { it.lat } - south
            val squeeze = cos((south + route.maxOf { it.lat }) / 2 * Math.PI / 180)
            val width = (route.maxOf { it.lon } - west) * squeeze
            val size = maxOf(width, height)
            if (size == 0.0) return null
            val scale = 880 / size
            return (route.indices step maxOf(1, route.size / 150)).joinToString("") { i ->
                val x = floor(500 + ((route[i].lon - west) * squeeze - width / 2) * scale + 0.5).toInt()
                val y = floor(500 - (route[i].lat - south - height / 2) * scale + 0.5).toInt()
                "${if (i == 0) "M" else "L"}$x $y"
            }
        }
    }
}
