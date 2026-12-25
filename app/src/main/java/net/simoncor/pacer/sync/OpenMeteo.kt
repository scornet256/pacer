package net.simoncor.pacer.sync

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.decodeFromString
import net.simoncor.pacer.domain.LatLon
import net.simoncor.pacer.domain.Weather

/** Asks open-meteo.com what the weather was. */
object OpenMeteo {
    private const val TIMEOUT_MS = 15_000

    // The archive runs some days behind; the forecast address also knows the last months.
    private const val RECENT = "https://api.open-meteo.com/v1/forecast"
    private const val PAST = "https://archive-api.open-meteo.com/v1/archive"
    private val recentFor = Duration.ofDays(80)

    /** The weather at the hour closest to [at], or null when there is none to be had (yet). */
    @Throws(IOException::class)
    fun weather(place: LatLon, at: Instant): Weather? {
        val hour = closestHour(at)
        val connection = URL(address(place, hour, Instant.now())).openConnection() as HttpURLConnection
        connection.connectTimeout = TIMEOUT_MS
        connection.readTimeout = TIMEOUT_MS
        try {
            return when (val status = connection.responseCode) {
                HttpURLConnection.HTTP_OK -> parse(connection.inputStream.bufferedReader().use { it.readText() }, hour)
                // A date it does not have.
                HttpURLConnection.HTTP_BAD_REQUEST -> null
                else -> throw IOException("open-meteo answered $status")
            }
        } finally {
            connection.disconnect()
        }
    }

    fun closestHour(at: Instant): Instant = at.plus(30, ChronoUnit.MINUTES).truncatedTo(ChronoUnit.HOURS)

    /**
     * The place is rounded to a tenth of a degree, some 10 km: enough for the weather, and it does not tell where
     * someone runs.
     */
    fun address(place: LatLon, hour: Instant, now: Instant): String {
        val base = if (Duration.between(hour, now) < recentFor) RECENT else PAST
        val day = hour.atZone(ZoneOffset.UTC).toLocalDate()
        return base + "?latitude=%.1f&longitude=%.1f".format(Locale.ROOT, place.lat, place.lon) +
            "&hourly=temperature_2m,weather_code,wind_speed_10m,wind_direction_10m,is_day" +
            "&start_date=$day&end_date=$day&timezone=GMT"
    }

    @Throws(IOException::class)
    fun parse(text: String, hour: Instant): Weather? {
        val hours = try {
            PacerJson.decodeFromString<Answer>(text).hourly
        } catch (e: SerializationException) {
            throw IOException("open-meteo sent something else", e)
        }
        // Such as 2026-12-21T18:00.
        val i = hours.time.indexOf(hour.atZone(ZoneOffset.UTC).toLocalDateTime().toString())
        return Weather(
            code = hours.code.getOrNull(i) ?: return null,
            tempC = hours.temperature.getOrNull(i) ?: return null,
            windKmh = hours.windSpeed.getOrNull(i) ?: return null,
            windFrom = hours.windDirection.getOrNull(i) ?: return null,
            day = hours.isDay.getOrNull(i) == 1,
        )
    }

    @Serializable
    private class Answer(val hourly: Hours)

    @Serializable
    private class Hours(
        val time: List<String>,
        @SerialName("temperature_2m") val temperature: List<Double?>,
        @SerialName("weather_code") val code: List<Int?>,
        @SerialName("wind_speed_10m") val windSpeed: List<Double?>,
        @SerialName("wind_direction_10m") val windDirection: List<Int?>,
        @SerialName("is_day") val isDay: List<Int?>,
    )
}
