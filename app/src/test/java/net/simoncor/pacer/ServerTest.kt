package net.simoncor.pacer

import com.sun.net.httpserver.HttpServer
import java.io.IOException
import java.net.InetSocketAddress
import java.util.zip.GZIPInputStream
import net.simoncor.pacer.domain.Schedule
import net.simoncor.pacer.sync.PacerJson
import net.simoncor.pacer.sync.RunDocument
import net.simoncor.pacer.sync.ServerClient
import net.simoncor.pacer.sync.ServerException
import net.simoncor.pacer.sync.ServerLink
import net.simoncor.pacer.tracking.Fix
import net.simoncor.pacer.tracking.RunTracker
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerTest {
    private val requests = mutableListOf<String>()
    private val bodies = mutableListOf<String>()
    private val keys = mutableListOf<String?>()
    private var answer: Pair<Int, String> = 200 to "{}"
    private val server: HttpServer = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/") { exchange ->
            requests += "${exchange.requestMethod} ${exchange.requestURI}"
            keys += exchange.requestHeaders.getFirst("Authorization")
            val zipped = exchange.requestHeaders.getFirst("Content-Encoding") == "gzip"
            val body = if (zipped) GZIPInputStream(exchange.requestBody) else exchange.requestBody
            bodies += body.readBytes().decodeToString()
            val (code, text) = answer
            if (code == 302) exchange.responseHeaders.add("Location", "/elsewhere")
            exchange.sendResponseHeaders(code, if (code == 204) -1 else text.toByteArray().size.toLong())
            exchange.responseBody.use { if (code != 204) it.write(text.toByteArray()) }
        }
        start()
    }
    private val base = "http://127.0.0.1:${server.address.port}"
    private val client = ServerClient(base, "secret")

    @After
    fun stop() = server.stop(0)

    @Test
    fun onlyTheQrCodeOfAServerIsALink() {
        val link = ServerLink("https://pacer.example.com", "ABC")
        assertEquals(link, ServerLink.parse("https://pacer.example.com/link#ABC"))
        assertEquals(link, ServerLink.parse("pacer:https://pacer.example.com/link#ABC"))
        listOf(
            "http://192.168.1.20:8080", "http://10.0.2.2:8080", "http://172.16.0.1", "http://100.100.1.2:8080",
            "http://[fd00::1]:8080", "http://[fe80::1]", "http://localhost:8080", "http://nas:8080",
            "http://pacer01.example.internal:8080", "http://Pacer.local",
        ).forEach {
            val home = ServerLink.parse("$it/link#A")
            assertEquals(it, home?.base)
            assertEquals(false, home?.encrypted)
        }
        listOf(
            "http://pacer.example.com/link#ABC",
            "http://8.8.8.8:8080/link#ABC",
            "http://172.32.0.1/link#ABC",
            "http://192.168.1.example.com/link#ABC",
            "http://[2001:db8::1]/link#ABC",
            "ftp://192.168.1.20/link#ABC",
            "https://pacer.example.com/link",
            "https://pacer.example.com/other#ABC",
            "https://user@pacer.example.com/link#ABC",
            "WIFI:S:home;;",
            "not a link",
            "",
        ).forEach { assertNull(it, ServerLink.parse(it)) }
    }

    @Test
    fun pairingAsksWithoutAKey() {
        answer = 200 to """{"ticket":"T","kind":"pair","browser":"Firefox on Linux","server":"pacer","expiresInS":9}"""
        val scan = ServerClient(base).scan("ABC")
        assertEquals("T", scan.ticket)
        assertFalse(scan.isLogin)
        assertNull(keys.single())
        assertEquals("""{"token":"ABC"}""", bodies.single())
        answer = 200 to """{"server":"pacer","key":"K"}"""
        assertEquals("K", ServerClient(base).confirm("T", "012345", "Phone").key)
        assertEquals("""{"ticket":"T","code":"012345","name":"Phone"}""", bodies.last())
        assertEquals(listOf("POST /api/v1/link/scan", "POST /api/v1/link/confirm"), requests)
    }

    @Test
    fun aRunArrivesAsItIs() {
        val tracker = RunTracker(startTime = 0)
        for (s in 1..90) tracker.onFix(Fix(s * 1000L, net.simoncor.pacer.domain.LatLon(52.3, 4.65 + s * 4e-5), 4f, 3f))
        val run = RunDocument.from(SyncTest().detail(tracker.finish(90_000, plan = null)))
        answer = 204 to ""
        client.save(run)
        assertEquals("PUT /api/v1/runs/${run.id}", requests.single())
        assertEquals("Bearer secret", keys.single())
        assertEquals(run, PacerJson.decodeFromString<RunDocument>(bodies.single()))
        answer = 200 to bodies.single()
        assertEquals(run, client.run(run.id))
    }

    @Test
    fun listsAreRead() {
        answer = 200 to """{"runs":[{"id":"a","startTime":"2026-12-24T18:00:00Z","distanceM":5000},{"id":"b"}]}"""
        assertEquals(listOf("a", "b"), client.runs().map { it.id })
        answer = 200 to """[{"id":"p","repeats":7,"runSeconds":210,"walkSeconds":90}]"""
        assertEquals(listOf(Schedule("p", 7, 210, 90)), client.schedules())
    }

    @Test
    fun problemsAreIoExceptionsWithTheReason() {
        answer = 403 to """{"error":"wrong_code","message":"that code is not right"}"""
        val wrong = assertThrows(ServerException::class.java) { client.confirm("T", "1", "Phone") }
        assertEquals(403 to "wrong_code", wrong.status to wrong.error)
        answer = 502 to "<html>proxy</html>"
        assertEquals("", assertThrows(ServerException::class.java) { client.runs() }.error)
        answer = 200 to "<html>a hotel wifi page</html>"
        assertThrows(IOException::class.java) { client.runs() }
    }

    @Test
    fun theKeyIsNotSentToWhereARedirectPoints() {
        answer = 302 to ""
        assertThrows(ServerException::class.java) { client.runs() }
        assertTrue(requests.none { "elsewhere" in it })
    }
}
