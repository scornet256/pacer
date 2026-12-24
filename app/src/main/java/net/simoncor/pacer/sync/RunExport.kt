package net.simoncor.pacer.sync

import java.io.OutputStream
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

/** The head of a full backup; the runs follow in the same object, see [RunExport]. */
@Serializable
data class ExportHeader(
    val schema: String = SCHEMA,
    val exportedAt: String,
    val deviceId: String,
    val appVersion: String,
) {
    companion object {
        const val SCHEMA = "pacer.export/v1"
    }
}

/** Writes a full backup (`pacer.export/v1`) one run at a time, so its size does not matter for memory. */
object RunExport {
    /** [next] gives the runs one by one and null after the last. Returns how many were written. */
    suspend fun write(out: OutputStream, header: ExportHeader, next: suspend () -> RunDocument?): Int {
        val writer = out.bufferedWriter()
        writer.write(PacerJson.encodeToString(header).removeSuffix("}"))
        writer.write(",\"runs\":[")
        var count = 0
        while (true) {
            val run = next() ?: break
            if (count > 0) writer.write(",")
            writer.write(PacerJson.encodeToString(run))
            count++
        }
        writer.write("]}")
        writer.flush()
        return count
    }
}
