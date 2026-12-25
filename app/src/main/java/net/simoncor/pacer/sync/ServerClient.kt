package net.simoncor.pacer.sync

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URISyntaxException
import java.net.URL
import java.util.zip.GZIPOutputStream
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.decodeFromStream
import kotlinx.serialization.json.encodeToStream
import net.simoncor.pacer.domain.Schedule

/** What the QR code of a Pacer server says: where the server is, and a token that works once. */
data class ServerLink(val base: String, val token: String) {
    companion object {
        /** Reads `https://host/link#token`, also with `pacer:` in front; null for any other QR code. */
        fun parse(text: String, allowHttp: Boolean): ServerLink? {
            val uri = try {
                URI(text.trim().removePrefix("pacer:"))
            } catch (ignored: URISyntaxException) {
                return null
            }
            val secure = uri.scheme == "https" || (allowHttp && uri.scheme == "http")
            val token = uri.fragment.orEmpty()
            val path = uri.path.orEmpty()
            if (!secure || uri.host == null || uri.userInfo != null || token.isEmpty() || !path.endsWith("/link")) {
                return null
            }
            return ServerLink("${uri.scheme}://${uri.authority}${path.removeSuffix("/link")}", token)
        }
    }
}

/** The server said no; [error] is its short name for why, such as `wrong_code`. */
class ServerException(val status: Int, val error: String) : IOException("server answered $status $error")

/**
 * The answer to a scan. [kind] is `pair` or `login`, [browser] the one that shows the QR code. [move]: that browser is
 * logged in to another profile than the one this phone is connected to.
 */
@Serializable
data class Scan(
    val ticket: String,
    val kind: String,
    val browser: String = "",
    val server: String = "",
    val move: Boolean = false,
) {
    val isLogin: Boolean get() = kind == "login"
}

/** [key] is only there after pairing. */
@Serializable
data class Confirmed(val server: String = "", val key: String? = null)

/**
 * The calls to a Pacer server (`golang/pacer-server`), with the [key] this phone got when it was paired. Everything here
 * blocks, so call it from an IO thread. Whatever goes wrong comes out as an [IOException].
 */
@OptIn(ExperimentalSerializationApi::class)
class ServerClient(private val base: String, private val key: String? = null) {
    fun scan(token: String): Scan = decode(send("POST", "/link/scan", mapOf("token" to token)))

    fun confirm(ticket: String, code: String, name: String): Confirmed =
        decode(send("POST", "/link/confirm", mapOf("ticket" to ticket, "code" to code, "name" to name)))

    /** The ids of the runs on the server. */
    fun runs(): Set<String> = decode<RunList>(send("GET", "/runs")).runs.map { it.id }.toSet()

    fun run(id: String): RunDocument = decode(send("GET", "/runs/$id"))

    fun save(run: RunDocument) {
        val connection = open("PUT", "/runs/${run.id}")
        connection.doOutput = true
        connection.setRequestProperty("Content-Type", JSON)
        connection.setRequestProperty("Content-Encoding", "gzip")
        connection.setChunkedStreamingMode(0)
        GZIPOutputStream(connection.outputStream).use { PacerJson.encodeToStream(run, it) }
        connection.checked().disconnect()
    }

    fun schedules(): List<Schedule> = decode(send("GET", "/schedules"))

    fun saveSchedules(schedules: List<Schedule>) {
        send("PUT", "/schedules", schedules).disconnect()
    }

    /** Makes the server forget this phone and its key. */
    fun unpair() = send("DELETE", "/device").disconnect()

    private inline fun <reified T> decode(connection: HttpURLConnection): T = try {
        connection.inputStream.use { PacerJson.decodeFromStream<T>(it) }
    } catch (e: SerializationException) {
        throw IOException("the server gave an answer Pacer does not know", e)
    }

    private inline fun <reified T> send(method: String, path: String, body: T): HttpURLConnection {
        val connection = open(method, path)
        connection.doOutput = true
        connection.setRequestProperty("Content-Type", JSON)
        connection.outputStream.use { it.write(PacerJson.encodeToString(body).toByteArray()) }
        return connection.checked()
    }

    private fun send(method: String, path: String): HttpURLConnection = open(method, path).checked()

    private fun open(method: String, path: String) =
        (URL("$base/api/v1$path").openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            // The key is for this server only, not for wherever it might point to.
            instanceFollowRedirects = false
            if (key != null) setRequestProperty("Authorization", "Bearer $key")
        }

    private fun HttpURLConnection.checked(): HttpURLConnection {
        if (responseCode in 200..299) return this
        val text = errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
        val problem = runCatching { PacerJson.decodeFromString<Problem>(text) }.getOrNull()
        throw ServerException(responseCode, problem?.error.orEmpty())
    }

    @Serializable
    private data class RunList(val runs: List<Item> = emptyList()) {
        @Serializable
        data class Item(val id: String)
    }

    @Serializable
    private data class Problem(val error: String = "")

    private companion object {
        const val JSON = "application/json"
        const val CONNECT_TIMEOUT_MS = 10_000
        const val TIMEOUT_MS = 30_000
    }
}
