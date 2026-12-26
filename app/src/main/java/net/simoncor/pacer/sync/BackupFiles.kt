package net.simoncor.pacer.sync

import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.time.LocalDate
import net.simoncor.pacer.settings.Keep

/** A folder the user picked. Everything in it throws an [IOException] when it does not work. */
interface BackupFolder {
    /** It is one of another app, that sends what is written there to its own server. */
    val remote: Boolean

    /** The files in it: name to what [open], [rename] and [delete] want. */
    fun files(): List<Entry>

    fun create(name: String): Entry

    fun open(file: Entry): OutputStream

    /** False when this kind of folder cannot do that. */
    fun rename(file: Entry, name: String): Boolean

    fun delete(file: Entry)

    data class Entry(val name: String, val id: String)
}

/** The files of the automatic backup. It leaves everything alone that does not have a name of its own. */
object BackupFiles {
    const val LATEST = "pacer-backup.json.gz"
    private const val PART = ".part"
    private val daily = Regex("""pacer-\d{4}-\d{2}-\d{2}\.json\.gz""")
    private val unfinished = Regex("""pacer-(backup|\d{4}-\d{2}-\d{2})\.json\.gz\.part.*""")

    fun name(keep: Keep, today: LocalDate): String = if (keep == Keep.LATEST) LATEST else "pacer-$today.json.gz"

    /** The backup to import from: that of the last day, or else the single file. */
    fun newest(names: List<String>): String? = names.filter(daily::matches).maxOrNull() ?: LATEST.takeIf { it in names }

    /** Which of [names] can go once [current] is there. */
    fun outdated(names: List<String>, keep: Keep, current: String): List<String> {
        val count = keep.count ?: return emptyList()
        val days = names.filter { daily.matches(it) && it != current }.sortedDescending()
        val single = names.filter { it == LATEST && it != current }
        return days.drop(count - 1) + single
    }

    /**
     * Puts [backup] in the [folder] and then removes what is outdated. The file it replaces stays until the new one is
     * there as a whole. Not in a [BackupFolder.remote] one: Nextcloud refuses the name of an unfinished file, and loses
     * one that gets another name while it is still being sent.
     */
    fun publish(folder: BackupFolder, backup: File, keep: Keep, today: LocalDate) {
        val name = name(keep, today)
        if (folder.remote) overwrite(folder, name, backup) else replace(folder, name, backup)
        val files = folder.files()
        val old = outdated(files.map { it.name }, keep, name).toSet()
        files.filter { it.name in old || unfinished.matches(it.name) }.forEach(folder::delete)
    }

    private fun overwrite(folder: BackupFolder, name: String, backup: File) {
        val file = folder.files().find { it.name == name } ?: folder.create(name)
        folder.open(file).use { out -> backup.inputStream().use { it.copyTo(out) } }
    }

    private fun replace(folder: BackupFolder, name: String, backup: File) {
        val part = folder.create(name + PART)
        write(folder, part, backup)
        folder.files().filter { it.name == name }.forEach(folder::delete)
        if (!folder.rename(part, name)) {
            write(folder, folder.create(name), backup)
            folder.delete(part)
        }
    }

    private fun write(folder: BackupFolder, to: BackupFolder.Entry, backup: File) {
        try {
            folder.open(to).use { out -> backup.inputStream().use { it.copyTo(out) } }
        } catch (e: IOException) {
            try {
                folder.delete(to)
            } catch (again: IOException) {
                e.addSuppressed(again)
            }
            throw e
        }
    }
}
