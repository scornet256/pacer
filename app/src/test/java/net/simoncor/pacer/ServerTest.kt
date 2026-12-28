package net.simoncor.pacer

import com.sun.net.httpserver.HttpServer
import java.io.IOException
import java.net.InetSocketAddress
import java.util.zip.GZIPInputStream
import kotlinx.serialization.encodeToString
import net.simoncor.pacer.domain.Schedule
import net.simoncor.pacer.seal.ProfileKey
import net.simoncor.pacer.sync.Confirmation
import net.simoncor.pacer.sync.PacerJson
import net.simoncor.pacer.sync.RunDocument
import net.simoncor.pacer.sync.SealedRun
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
        val secret = "abcdefghijklmnopqrst-_"
        val link = ServerLink("https://pacer.example.com", "ABC", secret)
        assertEquals(link, ServerLink.parse("https://pacer.example.com/link#ABC.$secret"))
        assertEquals(link, ServerLink.parse("pacer:https://pacer.example.com/link#ABC.$secret"))
        assertEquals("http://localhost:8080", ServerLink.parse("http://localhost:8080/link#A.$secret")?.base)
        listOf(
            "http://pacer.example.com/link#ABC.$secret",
            "http://192.168.1.20:8080/link#ABC.$secret",
            "http://nas:8080/link#ABC.$secret",
            "ftp://localhost/link#ABC.$secret",
            "https://pacer.example.com/link",
            "https://pacer.example.com/link#ABC",
            "https://pacer.example.com/link#ABC.short",
            "https://pacer.example.com/link#ABC.$secret.more",
            "https://pacer.example.com/other#ABC.$secret",
            "https://user@pacer.example.com/link#ABC.$secret",
            "WIFI:S:home;;",
            "not a link",
            "",
        ).forEach { assertNull(it, ServerLink.parse(it)) }
    }

    @Test
    fun pairingAsksWithoutAKey() {
        answer =
            200 to """{"ticket":"T","kind":"pair","browser":"Firefox on Linux","server":"pacer","gives":"phone",""" +
            """"publicKey":"B","keyId":"","expiresInS":9}"""
        val scan = ServerClient(base).scan("ABC", "P", needsKey = false)
        assertEquals("T", scan.ticket)
        assertFalse(scan.isLogin)
        assertTrue(scan.phoneGives)
        assertNull(keys.single())
        assertEquals("""{"token":"ABC","publicKey":"P","needsKey":false}""", bodies.single())
        answer = 200 to """{"server":"pacer","key":"K"}"""
        assertEquals("K", ServerClient(base).confirm(Confirmation("T", "012345", "Phone", "box", "proof")).key)
        assertEquals("""{"ticket":"T","code":"012345","name":"Phone","box":"box","proof":"proof"}""", bodies.last())
        assertEquals(listOf("POST /api/v1/link/scan", "POST /api/v1/link/confirm"), requests)
    }

    @Test
    fun aRunArrivesAsItIs() {
        val tracker = RunTracker(startTime = 0)
        for (s in 1..90) tracker.onFix(Fix(s * 1000L, net.simoncor.pacer.domain.LatLon(52.3, 4.65 + s * 4e-5), 4f, 3f))
        val run = RunDocument.from(SyncTest().detail(tracker.finish(90_000, plan = null)))
        val key = ProfileKey.new()
        answer = 204 to ""
        client.save(run.id, SealedRun.of(run, "NL", key))
        assertEquals("PUT /api/v1/runs/${run.id}", requests.single())
        assertEquals("Bearer secret", keys.single())
        listOf("\"lat\"", "accuracyM", "\"NL\"", "pacer.run/v1").forEach { assertFalse(it, it in bodies.single()) }
        answer = 200 to bodies.single()
        assertEquals(run, client.run(run.id).open(key, run.id))
        assertThrows(IOException::class.java) { client.run(run.id).open(ProfileKey.new(), run.id) }
        assertThrows(IOException::class.java) { client.run(run.id).open(key, "another") }
    }

    @Test
    fun aReadableRunIsReplacedByASealedOne() {
        val run = RunDocument.from(
            SyncTest().detail(RunTracker(startTime = 0).finish(90_000, plan = null)),
        ).copy(name = "Dam")
        val key = ProfileKey.new()
        answer = 200 to """{"ids":["${run.id}"]}"""
        assertEquals(listOf(run.id), client.readable())
        answer = 200 to """{"run":${PacerJson.encodeToString(run)},"country":""}"""
        val (whole, country) = client.readable(run.id)
        assertEquals(run to "", whole to country)
        val sealed = SealedRun.of(whole, country, key)
        assertEquals("Dam", SealedRun.place(key, run.id, sealed.place).name)
        answer = 204 to ""
        client.seal(run.id, sealed)
        assertEquals("PUT /api/v1/readable/${run.id}", requests.last())
        // With its quotes: the sealed text is random letters, which spell a bare Dam now and then.
        assertFalse("\"Dam\"" in bodies.last())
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
        val wrong = assertThrows(ServerException::class.java) { client.confirm(Confirmation("T", "1", "Phone")) }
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
