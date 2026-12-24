package net.simoncor.pacer.tracking

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.BufferedWriter
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.zip.GZIPOutputStream
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

/**
 * The debug log of one run: one JSON object per line, `{"t":<epoch ms>,"e":"<type>",...}`. Written only when the
 * debug log is on; stays on the phone until shared. Event types are listed in docs/debug-log.md.
 */
class DebugTrace private constructor(val file: File) {
    // Append: a recovered run keeps writing to the same log.
    private val writer: BufferedWriter = FileOutputStream(file, true).bufferedWriter()

    @Synchronized
    fun event(type: String, fields: Map<String, Any?> = emptyMap(), time: Long = System.currentTimeMillis()) {
        try {
            writer.write(line(type, fields, time))
            writer.newLine()
        } catch (ignored: IOException) {
            // A full disk must not stop the run; the log just has a hole.
        }
    }

    @Synchronized
    fun flush() = runCatching { writer.flush() }

    @Synchronized
    fun close() {
        try {
            writer.close()
        } catch (ignored: IOException) {
            // Closing a broken trace file is best effort.
        }
        if (current === this) current = null
    }

    companion object {
        /** How many run logs are kept; older ones are deleted when a new run starts. */
        const val KEEP = 10

        /** The log of the run in progress, for the crash handler. */
        @Volatile
        var current: DebugTrace? = null
            private set

        fun dir(context: Context) = File(context.filesDir, "traces")

        fun fileFor(dir: File, startTime: Long) = File(dir, "run-$startTime.jsonl")

        /** Newest first. */
        fun list(dir: File): List<File> =
            dir.listFiles { f -> f.name.endsWith(".jsonl") }.orEmpty().sortedByDescending { it.name.timestamp() }

        /**
         * Starts (or continues) the log of the run that started at [startTime] and drops the oldest logs. Null when
         * the file cannot be made: the run goes on without a log.
         */
        fun open(dir: File, startTime: Long): DebugTrace? {
            dir.mkdirs()
            val trace = try {
                DebugTrace(fileFor(dir, startTime))
            } catch (ignored: IOException) {
                return null
            }
            list(dir).drop(KEEP).forEach { it.delete() }
            current = trace
            return trace
        }

        /** Adds one event to an existing log, e.g. after the run was recovered by a new process. */
        fun append(dir: File, startTime: Long, type: String, fields: Map<String, Any?> = emptyMap()) {
            val file = fileFor(dir, startTime)
            if (!file.exists()) return
            file.appendText(line(type, fields, System.currentTimeMillis()) + "\n")
        }

        /** Gzips the newest log into the cache and returns a URI other apps may read, or null without logs. */
        fun share(context: Context): Uri? {
            val newest = list(dir(context)).firstOrNull() ?: return null
            current?.flush()
            val out = File(context.cacheDir, "shared").apply { mkdirs() }
                .let { File(it, "pacer-${newest.nameWithoutExtension}.jsonl.gz") }
            GZIPOutputStream(out.outputStream()).use { gz -> newest.inputStream().use { it.copyTo(gz) } }
            return FileProvider.getUriForFile(context, "${context.packageName}.files", out)
        }

        internal fun line(type: String, fields: Map<String, Any?>, time: Long): String = buildJsonObject {
            put("t", JsonPrimitive(time))
            put("e", JsonPrimitive(type))
            fields.forEach { (key, value) -> put(key, json(value)) }
        }.toString()

        private fun json(value: Any?): JsonElement = when (value) {
            null -> JsonNull
            is Double -> if (value.isFinite()) JsonPrimitive(value) else JsonNull
            is Float -> if (value.isFinite()) JsonPrimitive(value) else JsonNull
            is Number -> JsonPrimitive(value)
            is Boolean -> JsonPrimitive(value)
            else -> JsonPrimitive(value.toString())
        }

        private fun String.timestamp() = removePrefix("run-").removeSuffix(".jsonl").toLongOrNull() ?: 0L
    }
}
