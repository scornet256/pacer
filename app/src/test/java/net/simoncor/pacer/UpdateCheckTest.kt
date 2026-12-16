package net.simoncor.pacer

import net.simoncor.pacer.ui.settings.UpdateLevel
import net.simoncor.pacer.ui.settings.isNewer
import net.simoncor.pacer.ui.settings.updateLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateCheckTest {
    @Test
    fun comparesVersions() {
        assertTrue(isNewer("0.7.0", "0.6.0"))
        assertTrue(isNewer("0.10.0", "0.9.3"))
        assertTrue(isNewer("1.0.0", "0.0.0-dev"))
        assertFalse(isNewer("0.6.0", "0.6.0"))
        assertFalse(isNewer("0.6.0", "0.7.0"))
    }

    @Test
    fun levels() {
        assertEquals(UpdateLevel.CURRENT, updateLevel("0.7.0", "0.7.0"))
        assertEquals(UpdateLevel.CURRENT, updateLevel("0.6.0", "0.7.0"))
        assertEquals(UpdateLevel.MINOR, updateLevel("0.8.0", "0.7.0"))
        assertEquals(UpdateLevel.MINOR, updateLevel("1.2.1", "1.2.0"))
        assertEquals(UpdateLevel.MAJOR, updateLevel("2.0.0", "1.9.9"))
    }
}
