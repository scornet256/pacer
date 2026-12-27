package net.simoncor.pacer.ui.settings

import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

const val REPO_URL = "https://git.simoncor.net/simon/pacer"

/** Where to ask, in this order. GitHub has servers all over the world; its releases are copies of our own. */
private val SOURCES = listOf(
    "https://api.github.com/repos/scornet256/pacer/releases/latest",
    "https://git.simoncor.net/api/v1/repos/simon/pacer/releases/latest",
)

/** Instead of the one of Android, which names the phone. */
const val USER_AGENT = "Pacer"
private const val TIMEOUT_MS = 5_000

@Serializable
data class Release(
    @SerialName("tag_name") val tag: String,
    @SerialName("html_url") val url: String,
    val assets: List<Asset> = emptyList(),
) {
    val version get() = tag.removePrefix("v")

    /** The APK to update with, when the release has one. */
    val apk get() = assets.firstOrNull { it.name.endsWith(".apk") }
}

@Serializable
data class Asset(val name: String, val size: Long = 0, @SerialName("browser_download_url") val url: String)

private val json = Json { ignoreUnknownKeys = true }

/** The latest published release at the first of [sources] that answers, or null when none does. */
suspend fun latestRelease(sources: List<String> = SOURCES): Release? = withContext(Dispatchers.IO) {
    sources.firstNotNullOfOrNull(::askForRelease)
}

private fun askForRelease(source: String): Release? = runCatching {
    val connection = URL(source).openConnection() as HttpURLConnection
    connection.connectTimeout = TIMEOUT_MS
    connection.readTimeout = TIMEOUT_MS
    connection.setRequestProperty("Accept", "application/json")
    connection.setRequestProperty("User-Agent", USER_AGENT)
    try {
        if (connection.responseCode != HttpURLConnection.HTTP_OK) return@runCatching null
        json.decodeFromString<Release>(connection.inputStream.bufferedReader().use { it.readText() })
    } finally {
        connection.disconnect()
    }
}.getOrNull()

/** True when [latest] is a higher x.y.z than [current]; suffixes like "-dev" are ignored. */
fun isNewer(latest: String, current: String): Boolean {
    fun parts(v: String) = v.substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
    val a = parts(latest)
    val b = parts(current)
    for (i in 0 until maxOf(a.size, b.size)) {
        val x = a.getOrElse(i) { 0 }
        val y = b.getOrElse(i) { 0 }
        if (x != y) return x > y
    }
    return false
}

enum class UpdateLevel { CURRENT, MINOR, MAJOR }

/** How far [current] is behind [latest]: a higher major version is a major update, anything else newer is minor. */
fun updateLevel(latest: String, current: String): UpdateLevel {
    fun major(v: String) = v.substringBefore('-').substringBefore('.').toIntOrNull() ?: 0
    return when {
        !isNewer(latest, current) -> UpdateLevel.CURRENT
        major(latest) > major(current) -> UpdateLevel.MAJOR
        else -> UpdateLevel.MINOR
    }
}
