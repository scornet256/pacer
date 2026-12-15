package net.simoncor.pacer.domain

import kotlin.math.roundToLong

enum class Units { METRIC, IMPERIAL }

enum class SpeedDisplay { PACE, SPEED }

/** Formats distances, durations and pace for the chosen unit system. */
data class Formatter(val units: Units = Units.METRIC, val speedDisplay: SpeedDisplay = SpeedDisplay.PACE) {
    private val unitM: Double get() = if (units == Units.METRIC) 1000.0 else 1609.344
    val distanceUnit: String get() = if (units == Units.METRIC) "km" else "mi"

    fun distance(meters: Double): String = "%.2f %s".format(meters / unitM, distanceUnit)

    /** Pace (min per km/mi) or speed (km/h, mph), depending on [speedDisplay]. */
    fun pace(meters: Double, millis: Long): String {
        if (meters < 1 || millis <= 0) return "–"
        return if (speedDisplay == SpeedDisplay.PACE) {
            val secPerUnit = (millis / 1000.0) / (meters / unitM)
            "${clock(secPerUnit.roundToLong() * 1000)} /$distanceUnit"
        } else {
            val perHour = (meters / unitM) / (millis / 3_600_000.0)
            "%.1f %s".format(perHour, if (units == Units.METRIC) "km/h" else "mph")
        }
    }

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
