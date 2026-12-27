package net.simoncor.pacer

import com.sun.net.httpserver.HttpServer
import java.net.InetAddress
import java.net.InetSocketAddress
import kotlinx.coroutines.runBlocking
import net.simoncor.pacer.ui.settings.UpdateLevel
import net.simoncor.pacer.ui.settings.isNewer
import net.simoncor.pacer.ui.settings.latestRelease
import net.simoncor.pacer.ui.settings.updateLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateCheckTest {
    @Test
    fun asksTheNextSourceWhenOneDoesNotAnswer() {
        val asked = mutableListOf<String>()
        val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)
        fun answer(path: String, status: Int, body: String) = server.createContext(path) {
            asked += path + " " + it.requestHeaders.getFirst("User-Agent")
            it.sendResponseHeaders(status, body.length.toLong())
            it.responseBody.use { out -> out.write(body.toByteArray()) }
        }
        fun release(tag: String) =
            """{"tag_name":"$tag","html_url":"u","assets":[{"name":"a.txt","browser_download_url":"t"},""" +
                """{"name":"pacer.apk","size":3,"browser_download_url":"a"}]}"""
        answer("/busy", 403, "{}")
        answer("/odd", 200, "<html>")
        answer("/first", 200, release("v1.2.3"))
        answer("/second", 200, release("v1.2.2"))
        server.start()
        try {
            fun ask(vararg paths: String) =
                runBlocking { latestRelease(paths.map { "http://127.0.0.1:${server.address.port}$it" }) }
            val first = ask("/first", "/second")!!
            assertEquals("1.2.3", first.version)
            assertEquals("a", first.apk?.url)
            assertEquals(listOf("/first Pacer"), asked)
            assertEquals("1.2.2", ask("/busy", "/odd", "/second")?.version)
            assertNull(ask("/busy", "/odd"))
        } finally {
            server.stop(0)
        }
        assertNull(runBlocking { latestRelease(listOf("http://127.0.0.1:1/")) })
    }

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
