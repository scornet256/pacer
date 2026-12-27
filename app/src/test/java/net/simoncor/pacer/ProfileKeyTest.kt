package net.simoncor.pacer

import java.security.GeneralSecurityException
import java.util.Base64
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import net.simoncor.pacer.seal.ProfileKey
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class ProfileKeyTest {
    @Serializable
    private class Box(val kind: String, val run: String, val text: String, val box: String)

    @Serializable
    private class Example(val code: String, val login: String, val boxes: List<Box>)

    /** The same file is in pacer-server, for the website. */
    private val examples: List<Example> =
        Json.decodeFromString(javaClass.getResource("/seal-examples.json")!!.readText())

    @Test
    fun opensWhatTheWebsiteSealed() = examples.forEach { example ->
        val key = ProfileKey.of(example.code)!!
        assertEquals(example.code, key.code)
        assertArrayEquals(Base64.getDecoder().decode(example.login), key.login)
        example.boxes.forEach { assertEquals(it.text, key.open(it.kind, it.run, Base64.getDecoder().decode(it.box))) }
    }

    @Test
    fun aBoxOnlyOpensWhereItBelongs() {
        val key = ProfileKey.new()
        val box = key.seal("place", "a", "Sloterplas é ⛅")
        assertEquals("Sloterplas é ⛅", key.open("place", "a", box))
        fun refuses(open: () -> Unit) = assertThrows(GeneralSecurityException::class.java) { open() }
        refuses { key.open("place", "b", box) }
        refuses { key.open("route", "a", box) }
        refuses { ProfileKey.new().open("place", "a", box) }
        box.indices.forEach { i ->
            refuses { key.open("place", "a", box.copyOf().also { it[i] = (it[i] + 1).toByte() }) }
        }
        refuses { key.open("place", "a", ByteArray(0)) }
        assertFalse(box.contentEquals(key.seal("place", "a", "Sloterplas é ⛅")))
    }

    @Test
    fun aTypingErrorInTheCodeIsNoticed() {
        val code = examples.first().code
        assertNotNull(ProfileKey.of(" " + code.lowercase().replace("-", " ").replace('0', 'o').replace('1', 'l')))
        assertNull(ProfileKey.of(code.dropLast(1)))
        assertNull(ProfileKey.of(code.replaceRange(3, 4, "U")))
        val other = if (code[7] == 'Z') "Y" else "Z"
        assertNull(ProfileKey.of(code.replaceRange(7, 8, other)))
    }
}
