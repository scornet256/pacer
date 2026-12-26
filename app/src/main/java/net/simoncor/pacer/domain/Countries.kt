package net.simoncor.pacer.domain

import java.io.InputStream
import java.util.Locale
import java.util.zip.GZIPInputStream
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min

/**
 * Tells in which country a place is, without asking anyone. The borders are of Natural Earth: the same file as on the
 * server, made by tools/country in the pacer-server repo. They take a few MB of memory, so do not hold on to this.
 */
class Countries(packed: InputStream) {
    /** Corners as x, y, x, y… in steps of 1/[GRID] degree. */
    private class Country(val code: String, val rings: List<IntArray>) {
        val minX = rings.minOf { ring -> (ring.indices step 2).minOf { ring[it] } }
        val maxX = rings.maxOf { ring -> (ring.indices step 2).maxOf { ring[it] } }
        val minY = rings.minOf { ring -> (1 until ring.size step 2).minOf { ring[it] } }
        val maxY = rings.maxOf { ring -> (1 until ring.size step 2).maxOf { ring[it] } }

        /** Counts how many borders are crossed on the way out; a hole crosses one more. */
        fun holds(x: Double, y: Double): Boolean {
            var inside = false
            sides { ax, ay, bx, by ->
                if ((ay > y) != (by > y) && x < (bx - ax) * (y - ay) / (by - ay) + ax) inside = !inside
            }
            return inside
        }

        /** To the border, in steps of latitude. */
        fun distance(x: Double, y: Double): Double {
            val squeeze = cos(Math.toRadians(y / GRID))
            var least = Double.MAX_VALUE
            sides { ax, ay, bx, by ->
                val px = (x - ax) * squeeze
                val py = y - ay
                val dx = (bx - ax) * squeeze
                val dy = by - ay
                val size = dx * dx + dy * dy
                val f = if (size > 0) ((px * dx + py * dy) / size).coerceIn(0.0, 1.0) else 0.0
                least = min(least, hypot(px - f * dx, py - f * dy))
            }
            return least
        }

        private inline fun sides(visit: (Double, Double, Double, Double) -> Unit) = rings.forEach { ring ->
            var ax = ring[ring.size - 2].toDouble()
            var ay = ring[ring.size - 1].toDouble()
            for (i in ring.indices step 2) {
                val bx = ring[i].toDouble()
                val by = ring[i + 1].toDouble()
                visit(ax, ay, bx, by)
                ax = bx
                ay = by
            }
        }
    }

    private val countries: List<Country> = GZIPInputStream(packed).use { Reader(it.readBytes()).countries() }

    /** The code of the country at [place], such as NL; null when that is nowhere near one. */
    fun at(place: LatLon): String? {
        val x = place.lon * GRID
        val y = place.lat * GRID
        val near = countries.filter {
            x in it.minX - NEAR..it.maxX + NEAR && y in it.minY - NEAR..it.maxY + NEAR
        }
        near.firstOrNull { it.holds(x, y) }?.let { return it.code }
        // A run along the sea may be just outside a simplified coast.
        return near.map { it.code to it.distance(x, y) }.filter { it.second < NEAR }.minByOrNull { it.second }?.first
    }

    /** Per country: two letters, the name, and its rings as steps. Every number is a varint, steps are zigzag. */
    private class Reader(private val bytes: ByteArray) {
        private var at = 0

        fun countries(): List<Country> = buildList {
            while (at < bytes.size) {
                val code = String(bytes, at, 2, Charsets.US_ASCII)
                at += 2
                val nameSize = number()
                at += nameSize
                add(Country(code, List(number()) { ring() }))
            }
        }

        private fun ring(): IntArray {
            val ring = IntArray(number() * 2)
            for (i in ring.indices) ring[i] = step() + if (i > 1) ring[i - 2] else 0
            return ring
        }

        private fun step(): Int = number().let { (it ushr 1) xor -(it and 1) }

        private fun number(): Int {
            var value = 0
            var shift = 0
            while (true) {
                val byte = bytes[at++].toInt()
                value = value or ((byte and 0x7F) shl shift)
                if (byte >= 0) return value
                shift += 7
            }
        }
    }

    companion object {
        private const val GRID = 500.0

        /** 0.1 degree. */
        private const val NEAR = 50.0

        /** The emoji for a [code]: the same two letters, in the alphabet for flags. Vatican City gets a church. */
        fun flag(code: String): String = when {
            code == "VA" -> "⛪"
            code.length != 2 -> ""
            else -> code.map { String(Character.toChars(REGIONAL_A + (it - 'A'))) }.joinToString("")
        }

        /** In the language of the phone. */
        fun name(code: String): String = Locale.Builder().setRegion(code).build().displayCountry

        private const val REGIONAL_A = 0x1F1E6
    }
}
