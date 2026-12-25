package net.simoncor.pacer.domain

import kotlinx.serialization.Serializable

enum class Sky { CLEAR, MOSTLY_CLEAR, PARTLY_CLOUDY, OVERCAST, FOG, DRIZZLE, RAIN, SNOW, SHOWERS, THUNDERSTORM }

/** The weather halfway through a run; stored with it, so it is looked up only once. */
@Serializable
data class Weather(
    /** WMO 4677, as Open-Meteo uses it. */
    val code: Int,
    val tempC: Double,
    val windKmh: Double,
    /** Degrees; 0 is a wind from the north. */
    val windFrom: Int,
    val day: Boolean,
) {
    val sky: Sky
        get() = when (code) {
            0 -> Sky.CLEAR
            1 -> Sky.MOSTLY_CLEAR
            2 -> Sky.PARTLY_CLOUDY
            3 -> Sky.OVERCAST
            in 4..48 -> Sky.FOG
            in 49..57 -> Sky.DRIZZLE
            in 58..67 -> Sky.RAIN
            in 68..77, 85, 86 -> Sky.SNOW
            in 78..82 -> Sky.SHOWERS
            else -> Sky.THUNDERSTORM
        }

    val emoji: String
        get() = when (sky) {
            Sky.CLEAR -> if (day) "☀️" else "🌙"
            Sky.MOSTLY_CLEAR -> if (day) "🌤️" else "🌙"
            Sky.PARTLY_CLOUDY -> if (day) "⛅" else "☁️"
            Sky.OVERCAST -> "☁️"
            Sky.FOG -> "🌫️"
            Sky.DRIZZLE -> if (day) "🌦️" else "🌧️"
            Sky.SHOWERS -> if (day && code == 80) "🌦️" else "🌧️"
            Sky.RAIN -> "🌧️"
            Sky.SNOW -> "🌨️"
            Sky.THUNDERSTORM -> "⛈️"
        }

    /** How far to turn an arrow that points up, to have it point where the wind blows to. */
    val arrow: Float get() = (windFrom + 180).mod(360).toFloat()
}
