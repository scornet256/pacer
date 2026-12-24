package net.simoncor.pacer.tracking

import android.util.Log
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import net.simoncor.pacer.domain.RecordedRun
import net.simoncor.pacer.sync.PacerJson

/**
 * The run in progress on disk, so a run survives the app being killed. One file per run; each line is a [Checkpoint]
 * with the state of the run and the points since the previous line, so a long run costs no more to write than a short
 * one. The file is deleted only once the run is in the database.
 */
class RunJournal(private val file: File) {
    /** Points that are safely on disk; the next checkpoint starts here. */
    @Volatile
    var savedPoints = 0
        private set

    /** Returns false when the disk refuses (full); the same points are tried again with the next checkpoint. */
    fun append(checkpoint: Checkpoint): Boolean = try {
        file.parentFile?.mkdirs()
        FileOutputStream(file, true).use { out ->
            // The newline comes first, so a line cut short by an earlier failure cannot spoil this one.
            out.write(("\n" + PacerJson.encodeToString(checkpoint)).toByteArray())
            out.fd.sync()
        }
        savedPoints = checkpoint.from + checkpoint.t.size
        true
    } catch (e: IOException) {
        Log.w("Pacer", "Checkpoint failed", e)
        false
    }

    fun delete() {
        file.delete()
    }

    /** The run as far as it was written, or null when there is nothing usable in the file. */
    fun read(): RecordedRun? {
        val lines = file.readLines().filter { it.isNotBlank() }.mapNotNull { line ->
            // A line cut short by a kill or a full disk does not parse; the ones around it still count.
            runCatching { PacerJson.decodeFromString<Checkpoint>(line) }.getOrNull()
        }
        return lines.reduceOrNull(Checkpoint::plus)?.toRun()
    }

    companion object {
        // One at a time, in order: a checkpoint never lands after the delete that follows it.
        private val writer = Dispatchers.IO.limitedParallelism(1)

        fun dir(filesDir: File) = File(filesDir, "current-run")

        fun forRun(filesDir: File, id: String) = RunJournal(File(dir(filesDir), "$id.jsonl"))

        /** Runs left behind by a process that was killed, or whose save failed. */
        fun leftBehind(filesDir: File): List<RunJournal> =
            dir(filesDir).listFiles { f -> f.extension == "jsonl" }.orEmpty().sorted().map { RunJournal(it) }

        /** Runs [block] on the journal's own queue. */
        fun write(scope: CoroutineScope, block: suspend () -> Unit): Job = scope.launch(writer) { block() }
    }
}
