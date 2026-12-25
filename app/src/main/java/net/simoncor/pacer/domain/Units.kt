package net.simoncor.pacer.domain

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt
import kotlin.math.roundToLong

enum class Units { METRIC, IMPERIAL }

enum class SpeedDisplay { PACE, SPEED }

/** 21 December, December 21 or 2026-12-21. */
enum class DateOrder {
    DAY,
    MONTH,
    ISO,
    ;

    companion object {
        /** What a region is used to, from its pattern for a day and a month, such as "MMMM d". */
        fun from(pattern: String): DateOrder {
            val month = pattern.indexOfFirst { it == 'M' || it == 'L' }
            return if (month in 0 until pattern.indexOf('d')) MONTH else DAY
        }
    }
}

/** Formats distances, durations and pace for the chosen unit system. */
data class Formatter(
    val units: Units = Units.METRIC,
    val speedDisplay: SpeedDisplay = SpeedDisplay.PACE,
    val use24h: Boolean = true,
    val dateOrder: DateOrder = DateOrder.DAY,
    val fahrenheit: Boolean = false,
) {
    /** One kilometre or one mile, in metres. */
    val unitMeters: Double get() = if (units == Units.METRIC) 1000.0 else 1609.344
    val distanceUnit: String get() = if (units == Units.METRIC) "km" else "mi"

    fun distance(meters: Double): String = "%.2f %s".format(meters / unitMeters, distanceUnit)

    /** Average step length: metres, or feet in imperial. */
    fun stepLength(meters: Double): String =
        if (units == Units.METRIC) "%.2f m".format(meters) else "%.1f ft".format(meters / 0.3048)

    /** Heights: whole metres, or feet in imperial. */
    fun height(meters: Double): String =
        if (units == Units.METRIC) "%.0f m".format(meters) else "%.0f ft".format(meters / 0.3048)

    fun temperature(celsius: Double): String =
        if (fahrenheit) "${(celsius * 9 / 5 + 32).roundToInt()} °F" else "${celsius.roundToInt()} °C"

    fun wind(kmh: Double): String =
        if (units == Units.METRIC) "${kmh.roundToInt()} km/h" else "${(kmh / 1.609344).roundToInt()} mph"

    /** Pace (min per km/mi) or speed (km/h, mph), depending on [speedDisplay]. */
    fun pace(meters: Double, millis: Long): String {
        if (meters < 1 || millis <= 0) return "–"
        return if (speedDisplay == SpeedDisplay.PACE) {
            val secPerUnit = (millis / 1000.0) / (meters / unitMeters)
            "${clock(secPerUnit.roundToLong() * 1000)} /$distanceUnit"
        } else {
            val perHour = (meters / unitMeters) / (millis / 3_600_000.0)
            "%.1f %s".format(perHour, if (units == Units.METRIC) "km/h" else "mph")
        }
    }

    /** Time of day, 18:30 or 6:30 PM. */
    fun timeOfDay(millis: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        DateTimeFormatter.ofPattern(if (use24h) "HH:mm" else "h:mm a", Locale.getDefault())
            .format(Instant.ofEpochMilli(millis).atZone(zone))

    /** Monday 21 December 2026. */
    fun fullDate(millis: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        date(millis, zone, day = "EEEE d MMMM yyyy", month = "EEEE, MMMM d, yyyy")

    /** 21 December. */
    fun shortDate(millis: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        date(millis, zone, day = "d MMMM", month = "MMMM d")

    private fun date(millis: Long, zone: ZoneId, day: String, month: String): String {
        val pattern = when (dateOrder) {
            DateOrder.DAY -> day
            DateOrder.MONTH -> month
            DateOrder.ISO -> "yyyy-MM-dd"
        }
        return DateTimeFormatter.ofPattern(pattern, Locale.getDefault())
            .format(Instant.ofEpochMilli(millis).atZone(zone))
    }

    /** Speed in metres per second as pace or speed. */
    fun speed(mps: Double?): String = if (mps == null || mps < 0.3) "–" else pace(mps * 1000, 1000_000)

    companion object {
        /** 42:17 or 1:02:17. */
        fun clock(millis: Long): String {
            val total = (millis + 500) / 1000
            val h = total / 3600
            val m = (total % 3600) / 60
            val s = total % 60
            return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
        }
    }
}
