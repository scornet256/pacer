package net.simoncor.pacer.sync

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URISyntaxException
import java.net.URL
import java.time.Instant
import java.util.zip.GZIPOutputStream
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.decodeFromStream
import kotlinx.serialization.json.encodeToStream
import net.simoncor.pacer.domain.Schedule

/**
 * What the QR code of a Pacer server says: where the server is, a token that works once, and a secret of the browser that
 * the server does not know.
 */
data class ServerLink(val base: String, val token: String, val secret: String) {
    companion object {
        /**
         * Reads `https://host/link#token.secret`, also with `pacer:` in front; null for any other QR code. Plain `http`
         * is only for trying out a server on the same computer, as browsers seal nothing without HTTPS.
         */
        fun parse(text: String): ServerLink? {
            val uri = try {
                URI(text.trim().removePrefix("pacer:"))
            } catch (ignored: URISyntaxException) {
                return null
            }
            val secure = uri.scheme == "https" || (uri.scheme == "http" && uri.host == "localhost")
            val (token, secret) = uri.fragment.orEmpty().split('.').takeIf { it.size == 2 } ?: return null
            val path = uri.path.orEmpty()
            if (!secure ||
                uri.host == null ||
                uri.userInfo != null ||
                token.isEmpty() ||
                !path.endsWith("/link") ||
                !Regex("[A-Za-z0-9_-]{22}").matches(secret)
            ) {
                return null
            }
            return ServerLink("${uri.scheme}://${uri.authority}${path.removeSuffix("/link")}", token, secret)
        }
    }
}

/** The server said no; [error] is its short name for why, such as `wrong_code`. */
class ServerException(val status: Int, val error: String) : IOException("server answered $status $error")

/**
 * The answer to a scan. [kind] is `pair` or `login`, [browser] the one that shows the QR code. [move]: that browser is
 * logged in to another profile than the one this phone is connected to. [gives] is `phone` or `browser`: who has the key
 * of the profile. [keyId] is the key that the profile of this phone has already, empty when it has none.
 */
@Serializable
data class Scan(
    val ticket: String,
    val kind: String,
    val browser: String = "",
    val server: String = "",
    val move: Boolean = false,
    val publicKey: String = "",
    val gives: String = "",
    val keyId: String = "",
) {
    val phoneGives: Boolean get() = gives == "phone"
    val isLogin: Boolean get() = kind == "login"
}

/** A run on the server. [name] and [namedAt] are only there when the user chose a name, or took it away. */
data class ServerRun(val id: String, val name: String? = null, val namedAt: String? = null) {
    /** 0 without a name, as for a time that does not parse. */
    val namedMs: Long
        get() = namedAt?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() } ?: 0
}

/** A run in the list of the server; [place] has the name, sealed, and is only there with [namedAt]. */
@Serializable
data class ListedRun(val id: String, val namedAt: String? = null, val place: String? = null)

/** A run from before routes were sealed, and the code of the [country] it was in. */
@Serializable
data class ReadableRun(val run: RunDocument, val country: String = "")

/** [key] is only there after pairing, [box] when the browser gave the key of the profile. */
@Serializable
data class Confirmed(val server: String = "", val key: String? = null, val box: String? = null)

/** What the phone sends along with the digits. [box] and [proof] when it is the one that gives the key. */
@Serializable
data class Confirmation(
    val ticket: String,
    val code: String,
    val name: String,
    val box: String? = null,
    val proof: String? = null,
)

/** [keyId] is empty when the profile has no key yet, and null on a server from before there were keys. */
@Serializable
data class ServerStatus(val keyId: String? = null)

/**
 * The calls to a Pacer server (`golang/pacer-server`), with the [key] this phone got when it was paired. Everything here
 * blocks, so call it from an IO thread. Whatever goes wrong comes out as an [IOException].
 */
@OptIn(ExperimentalSerializationApi::class)
class ServerClient(private val base: String, private val key: String? = null) {
    /** [needsKey]: this phone does not have the key of its profile. */
    fun scan(token: String, publicKey: String, needsKey: Boolean): Scan =
        decode(send("POST", "/link/scan", ScanRequest(token, publicKey, needsKey)))

    fun confirm(confirmation: Confirmation): Confirmed = decode(send("POST", "/link/confirm", confirmation))

    fun status(): ServerStatus = decode(send("GET", "/status"))

    /** Tells which key a profile without one has from now on. */
    fun saveProof(proof: String) {
        send("PUT", "/key", mapOf("proof" to proof))
    }

    /** The runs on the server. */
    fun runs(): List<ListedRun> = decode<RunList>(send("GET", "/runs")).runs

    fun run(id: String): SealedRun = decode(send("GET", "/runs/$id"))

    fun save(id: String, run: SealedRun) = put("/runs/$id", run)

    /** The ids of runs that the server can still read. */
    fun readable(): List<String> = decode<Ids>(send("GET", "/readable")).ids

    fun readable(id: String): ReadableRun = decode(send("GET", "/readable/$id"))

    /** Puts the sealed [run] in the place of the readable one. */
    fun seal(id: String, run: SealedRun) = put("/readable/$id", run)

    private fun put(path: String, run: SealedRun) {
        val connection = open("PUT", path)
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
        LimitedStream(connection.inputStream).use { PacerJson.decodeFromStream<T>(it) }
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
        val problem = runCatching {
            errorStream?.let { stream -> LimitedStream(stream).use { PacerJson.decodeFromStream<Problem>(it) } }
        }.getOrNull()
        throw ServerException(responseCode, problem?.error.orEmpty())
    }

    @Serializable
    private data class ScanRequest(val token: String, val publicKey: String, val needsKey: Boolean)

    @Serializable
    private data class RunList(val runs: List<ListedRun> = emptyList())

    @Serializable
    private data class Ids(val ids: List<String> = emptyList())

    @Serializable
    private data class Problem(val error: String = "")

    private companion object {
        const val JSON = "application/json"
        const val CONNECT_TIMEOUT_MS = 10_000
        const val TIMEOUT_MS = 30_000
    }
}
