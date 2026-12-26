package net.simoncor.pacer

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.time.LocalDate
import java.util.zip.GZIPOutputStream
import net.simoncor.pacer.settings.Keep
import net.simoncor.pacer.sync.BackupFiles
import net.simoncor.pacer.sync.BackupFolder
import net.simoncor.pacer.sync.RunImport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class BackupFilesTest {
    private class Folder(vararg names: String, val renames: Boolean = true, override val remote: Boolean = false) :
        BackupFolder {
        val content = names.associateWith { "old" }.toMutableMap()
        var full = false

        override fun files() = content.keys.map { BackupFolder.Entry(it, it) }

        override fun create(name: String): BackupFolder.Entry {
            if (remote && (name in content || !name.endsWith(".gz"))) throw IOException("refused")
            content[name] = ""
            return BackupFolder.Entry(name, name)
        }

        override fun open(file: BackupFolder.Entry): OutputStream = object : ByteArrayOutputStream() {
            override fun close() {
                if (full) throw IOException("full")
                content[file.id] = toString()
            }
        }

        override fun rename(file: BackupFolder.Entry, name: String): Boolean {
            if (remote) throw IOException("still sending")
            if (renames) content[name] = content.remove(file.id).orEmpty()
            return renames
        }

        override fun delete(file: BackupFolder.Entry) {
            content.remove(file.id)
        }
    }

    private val today = LocalDate.of(2026, 12, 26)
    private val backup = File.createTempFile("backup", null).apply {
        writeText("new")
        deleteOnExit()
    }
    private val days = (20..25).map { "pacer-2026-12-$it.json.gz" }
    private val others = listOf("pacer-runs-2026-01-01.json", "pacer-2026-01-01 (1).json.gz", "holiday.jpg")

    private fun publish(folder: Folder, keep: Keep) = BackupFiles.publish(folder, backup, keep, today)

    @Test
    fun theNewestStayAndOtherFilesAreLeftAlone() {
        val folder = Folder("pacer-2026-11-01.json.gz", "pacer-2026-10-01.json.gz", *(days + others).toTypedArray())
        publish(folder, Keep.WEEK)
        assertEquals((days + others + "pacer-2026-12-26.json.gz").toSet(), folder.content.keys)
        assertEquals("new", folder.content["pacer-2026-12-26.json.gz"])
    }

    @Test
    fun aSecondBackupOnADayReplacesTheFirst() {
        val folder = Folder("pacer-2026-12-26.json.gz", "pacer-2026-12-25.json.gz")
        publish(folder, Keep.WEEK)
        assertEquals(mapOf("pacer-2026-12-26.json.gz" to "new", "pacer-2026-12-25.json.gz" to "old"), folder.content)
    }

    @Test
    fun allMeansAll() {
        val folder = Folder("pacer-backup.json.gz", *days.toTypedArray())
        publish(folder, Keep.ALL)
        assertEquals(days.size + 2, folder.content.size)
    }

    @Test
    fun theLatestIsOneFile() {
        val folder = Folder("pacer-backup.json.gz", "pacer-backup.json.gz.part (1)", *(days + others).toTypedArray())
        publish(folder, Keep.LATEST)
        assertEquals((others + "pacer-backup.json.gz").toSet(), folder.content.keys)
        assertEquals("new", folder.content["pacer-backup.json.gz"])
    }

    @Test
    fun aFolderThatCannotRenameWorksToo() {
        val folder = Folder("pacer-backup.json.gz", renames = false)
        publish(folder, Keep.LATEST)
        assertEquals(mapOf("pacer-backup.json.gz" to "new"), folder.content)
    }

    @Test
    fun aFolderOfAnotherAppGetsTheFileItself() {
        val folder = Folder("pacer-2026-12-25.json.gz", "pacer-backup.json.gz", "holiday.jpg", remote = true)
        repeat(2) { publish(folder, Keep.WEEK) }
        assertEquals(
            mapOf("pacer-2026-12-25.json.gz" to "old", "holiday.jpg" to "old", "pacer-2026-12-26.json.gz" to "new"),
            folder.content,
        )
    }

    @Test
    fun aFailedBackupLeavesTheOldOnes() {
        val folder = Folder("pacer-backup.json.gz")
        folder.full = true
        assertThrows(IOException::class.java) { publish(folder, Keep.LATEST) }
        assertEquals(mapOf("pacer-backup.json.gz" to "old"), folder.content)
    }

    @Test
    fun theNewestIsTheLastDay() {
        assertEquals(days.last(), BackupFiles.newest(others + "pacer-backup.json.gz" + days))
        assertEquals("pacer-backup.json.gz", BackupFiles.newest(others + "pacer-backup.json.gz"))
        assertEquals(null, BackupFiles.newest(others))
    }

    @Test
    fun importReadsCompressedFiles() {
        fun read(bytes: ByteArray) = RunImport.read({ ByteArrayInputStream(bytes) }, emptySet()) {}
        val text = """{"schema":"pacer.export/v1","deviceId":"${"0123456789abcdef".repeat(4000)}","runs":[]}"""
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { it.write(text.toByteArray()) }
        val whole = out.toByteArray()
        assertEquals(RunImport.Result(0, 0, 0, complete = true), read(whole))
        assertEquals(RunImport.Result(0, 0, 0, complete = false), read(whole.copyOf(whole.size - 30)))
        assertEquals(null, read(byteArrayOf()))
    }
}
