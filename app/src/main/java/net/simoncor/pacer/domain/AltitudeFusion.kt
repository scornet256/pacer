package net.simoncor.pacer.domain

import kotlin.math.pow

/**
 * Height during a run. GPS alone knows the level (above sea level) but wanders by metres from fix to fix; a barometer
 * follows every metre up or down but its level shifts with the weather. With a barometer the height is the barometer's
 * change, anchored to GPS through a slow average of the difference between the two, so GPS noise mostly averages
 * out. Without one it is the GPS height as is. Feed it once per fix.
 */
class AltitudeFusion {
    private var offset: Double? = null
    private var samples = 0

    /**
     * [gpsM]: GPS height above sea level, or null when the receiver doesn't trust it. [pressureHpa]: the barometer,
     * averaged since the last fix, or null without one. Returns the height to record, or null when there is none yet.
     */
    fun next(gpsM: Double?, pressureHpa: Float?): Double? {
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

    companion object {
        /** About two minutes at one fix a second. */
        const val ANCHOR_FIXES = 120

        /** Height in the standard atmosphere for a pressure, as android.hardware.SensorManager.getAltitude. */
        fun pressureAltitude(hpa: Float): Double = 44330.0 * (1.0 - (hpa / 1013.25).pow(1.0 / 5.255))
    }
}
