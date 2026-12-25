package net.simoncor.pacer.sync

import java.io.OutputStream
import java.util.Locale
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import net.simoncor.pacer.domain.DateOrder
import net.simoncor.pacer.domain.SpeedDisplay
import net.simoncor.pacer.domain.Units
import net.simoncor.pacer.settings.ClockFormat
import net.simoncor.pacer.settings.Settings

/** The head of a full backup; the runs follow in the same object, see [RunExport]. */
@Serializable
data class ExportHeader(
    val schema: String = SCHEMA,
    val exportedAt: String,
    val deviceId: String,
    val appVersion: String,
    val units: ExportUnits? = null,
) {
    companion object {
        const val SCHEMA = "pacer.export/v1"
    }
}

/** How this phone writes numbers, so that a server that imports the file can do the same. */
@Serializable
data class ExportUnits(
    val imperial: Boolean,
    val speed: Boolean,
    val h12: Boolean,
    val date: String,
    val fahrenheit: Boolean,
) {
    companion object {
        /** [phone24h], [phoneDate]: what the phone itself is set to, for when the app follows it. */
        fun from(settings: Settings, phone24h: Boolean, phoneDate: DateOrder) = ExportUnits(
            imperial = settings.units == Units.IMPERIAL,
            speed = settings.speedDisplay == SpeedDisplay.SPEED,
            h12 = when (settings.clock) {
                ClockFormat.SYSTEM -> !phone24h
                ClockFormat.H24 -> false
                ClockFormat.H12 -> true
            },
            date = (settings.dateOrder ?: phoneDate).name.lowercase(Locale.ROOT),
            fahrenheit = settings.fahrenheit,
        )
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
