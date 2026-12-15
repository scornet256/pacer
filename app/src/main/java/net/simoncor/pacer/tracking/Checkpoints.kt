package net.simoncor.pacer.tracking

import android.content.Context
import java.io.File
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import net.simoncor.pacer.domain.RecordedRun
import net.simoncor.pacer.sync.PacerJson

/** The run in progress on disk, so a run survives the app being killed. */
object Checkpoints {
    private fun file(context: Context) = File(context.filesDir, "current-run.json")

    fun write(context: Context, checkpoint: Checkpoint) {
        val tmp = File(context.filesDir, "current-run.json.tmp")
        tmp.writeText(PacerJson.encodeToString(checkpoint))
        tmp.renameTo(file(context))
    }

    fun delete(context: Context) {
        file(context).delete()
    }

    /** A run left behind by a killed app, removed from disk as it is returned. */
    fun recover(context: Context): RecordedRun? {
        val f = file(context)
        if (!f.exists()) return null
        val run = runCatching { PacerJson.decodeFromString<Checkpoint>(f.readText()).toRun() }.getOrNull()
        f.delete()
        return run?.takeIf { it.points.size >= 2 }
    }
}
