package net.simoncor.pacer

import java.io.IOException
import java.time.Instant
import net.simoncor.pacer.domain.Formatter
import net.simoncor.pacer.domain.LatLon
import net.simoncor.pacer.domain.Sky
import net.simoncor.pacer.domain.Units
import net.simoncor.pacer.domain.Weather
import net.simoncor.pacer.sync.OpenMeteo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class WeatherTest {
    private val answer = """{"latitude":52.3,"hourly_units":{"time":"iso8601"},"hourly":{
        "time":["2026-12-21T18:00","2026-12-21T19:00"],"temperature_2m":[6.4,null],"weather_code":[61,3],
        "wind_speed_10m":[14.2,10.0],"wind_direction_10m":[225,200],"is_day":[0,0]}}"""

    @Test
    fun readsTheClosestHour() {
        val hour = OpenMeteo.closestHour(Instant.parse("2026-12-21T17:41:00Z"))
        assertEquals(Weather(61, 6.4, 14.2, 225, day = false), OpenMeteo.parse(answer, hour))
        assertNull("a gap", OpenMeteo.parse(answer, hour.plusSeconds(3600)))
        assertNull("another day", OpenMeteo.parse(answer, hour.plusSeconds(86_400)))
        assertThrows(IOException::class.java) { OpenMeteo.parse("<html>", hour) }
    }

    @Test
    fun asksOnlyForTheArea() {
        val hour = Instant.parse("2026-12-21T18:00:00Z")
        val recent = OpenMeteo.address(LatLon(52.31234, 4.65432), hour, hour.plusSeconds(3600))
        assertTrue(recent, recent.startsWith("https://api.open-meteo.com/v1/forecast?latitude=52.3&longitude=4.7&"))
        assertTrue(recent, recent.contains("start_date=2026-12-21&end_date=2026-12-21"))
        val old = OpenMeteo.address(LatLon(52.31234, 4.65432), hour, hour.plusSeconds(100 * 86_400L))
        assertTrue(old, old.startsWith("https://archive-api.open-meteo.com/v1/archive?"))
    }

    @Test
    fun wordsAndNumbers() {
        val weather = Weather(2, -0.3, 16.1, 225, day = true)
        assertEquals(Sky.PARTLY_CLOUDY, weather.sky)
        assertEquals("⛅", weather.emoji)
        assertEquals("a south-west wind blows to the north-east", 45f, weather.arrow)
        assertEquals("0 °C", Formatter().temperature(weather.tempC))
        assertEquals("31 °F", Formatter(fahrenheit = true).temperature(weather.tempC))
        assertEquals("16 km/h", Formatter().wind(weather.windKmh))
        assertEquals("10 mph", Formatter(Units.IMPERIAL).wind(weather.windKmh))
    }
}
