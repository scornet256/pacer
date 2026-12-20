package net.simoncor.pacer.domain

import kotlin.math.abs
import kotlin.math.pow

/**
 * Height during a run. GPS alone knows the level (above sea level) but wanders by metres from fix to fix; a barometer
 * follows every metre up or down but its level shifts with the weather. With a barometer the height is the barometer's
 * change, anchored to GPS through a slow average of the difference between the two, so GPS noise mostly averages
 * out. Without one it is the GPS height as is. Feed it once per fix.
 *
 * A GPS height only counts once it agrees with the median of the last few: right after the start the receiver can
 * report heights tens of metres off while still claiming a good vertical accuracy.
 */
class AltitudeFusion {
    private var offset: Double? = null
    private var samples = 0
    private val recent = ArrayDeque<Double>()

    /**
     * [gpsM]: GPS height above sea level, or null when the receiver doesn't trust it. [pressureHpa]: the barometer,
     * averaged since the last fix, or null without one. Returns the height to record, or null when there is none yet.
     */
    fun next(gpsReading: Double?, pressureHpa: Float?): Double? {
        val gpsM = gpsReading?.let(::settled)
        if (pressureHpa == null) return gpsM
        val baro = pressureAltitude(pressureHpa)
        if (gpsM != null) {
            // A plain mean over the first fixes, then a moving average of about ANCHOR_FIXES fixes.
            samples++
            val weight = 1.0 / minOf(samples, ANCHOR_FIXES)
            val difference = gpsM - baro
            offset = offset?.let { it + (difference - it) * weight } ?: difference
        }
        return offset?.let { baro + it }
    }

    /** [height] if it fits the recent readings, else null. Every reading, kept or not, joins the window. */
    private fun settled(height: Double): Double? {
        recent.addLast(height)
        if (recent.size > WINDOW) recent.removeFirst()
        if (recent.size < MIN_READINGS) return null
        val sorted = recent.sorted()
        val median = (sorted[(sorted.size - 1) / 2] + sorted[sorted.size / 2]) / 2
        return height.takeIf { abs(it - median) <= MAX_DEVIATION_M }
    }

    companion object {
        private const val WINDOW = 5
        private const val MIN_READINGS = 3

        /** GPS height noise is a few metres; a start-up outlier is tens. */
        private const val MAX_DEVIATION_M = 10.0

        /** About two minutes at one fix a second. */
        const val ANCHOR_FIXES = 120

        /** Height in the standard atmosphere for a pressure, as android.hardware.SensorManager.getAltitude. */
        fun pressureAltitude(hpa: Float): Double = 44330.0 * (1.0 - (hpa / 1013.25).pow(1.0 / 5.255))
    }
}
