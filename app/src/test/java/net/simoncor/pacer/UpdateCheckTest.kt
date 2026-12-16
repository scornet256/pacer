package net.simoncor.pacer

import net.simoncor.pacer.ui.settings.isNewer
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
}
