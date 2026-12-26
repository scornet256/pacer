package net.simoncor.pacer

import java.io.File
import net.simoncor.pacer.domain.Countries
import net.simoncor.pacer.domain.LatLon
import org.junit.Assert.assertEquals
import org.junit.Test

class CountriesTest {
    /** The same places as in the test of the server. */
    @Test
    fun placesAreInTheRightCountry() {
        val countries = Countries(File("src/main/res/raw/borders.bin").inputStream())
        listOf(
            Triple("Amsterdam", LatLon(52.3615, 4.8800), "NL"),
            Triple("the beach of Zandvoort", LatLon(52.3750, 4.5230), "NL"),
            Triple("Kleve, just over the border", LatLon(51.7880, 6.1390), "DE"),
            Triple("Paris", LatLon(48.8635, 2.3270), "FR"),
            Triple("Oslo", LatLon(59.91, 10.75), "NO"),
            Triple("Lesotho, inside South Africa", LatLon(-29.6, 28.2), "LS"),
            Triple("Cape Town", LatLon(-33.9000, 18.4080), "ZA"),
            Triple("Vatican City", LatLon(41.9034, 12.4530), "VA"),
            Triple("Singapore", LatLon(1.2868, 103.8545), "SG"),
            Triple("Honolulu", LatLon(21.2710, -157.8220), "US"),
            Triple("the Golden Gate Bridge", LatLon(37.8200, -122.4785), "US"),
            Triple("Auckland", LatLon(-36.8430, 174.7660), "NZ"),
            Triple("Fiji", LatLon(-17.7765, 177.4356), "FJ"),
            Triple("the middle of the Atlantic", LatLon(30.0, -40.0), null),
        ).forEach { (name, place, code) -> assertEquals(name, code, countries.at(place)) }
    }

    @Test
    fun flags() {
        assertEquals("\uD83C\uDDF3\uD83C\uDDF1", Countries.flag("NL"))
        assertEquals("⛪", Countries.flag("VA"))
        assertEquals("", Countries.flag(""))
    }
}
